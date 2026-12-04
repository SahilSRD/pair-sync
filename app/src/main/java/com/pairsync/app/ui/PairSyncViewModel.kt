package com.pairsync.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pairsync.app.data.local.AppPreferences
import com.pairsync.app.data.local.PinStore
import com.pairsync.app.data.local.SharingSettings
import com.pairsync.app.data.model.ActivityFeedEntity
import com.pairsync.app.data.model.ActivityFilter
import com.pairsync.app.data.model.ActivityItem
import com.pairsync.app.data.model.ActivityType
import com.pairsync.app.data.model.DeviceSnapshot
import com.pairsync.app.data.model.DeviceStatusEntity
import com.pairsync.app.data.model.ViewMode
import com.pairsync.app.data.model.toAppUsageEntries
import com.pairsync.app.data.remote.PairRepository
import com.pairsync.app.data.remote.SupabaseProvider
import com.pairsync.app.service.SyncForegroundService
import com.pairsync.app.service.UsageStatsCollector
import com.pairsync.app.service.WallpaperSyncManager
import com.pairsync.app.util.Constants
import com.pairsync.app.util.ImageCompressor
import com.pairsync.app.util.MediaSaver
import com.pairsync.app.util.PairCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Top level navigation state of the application. */
sealed interface AppState {
    data object Loading : AppState
    data object Setup : AppState
    data object Locked : AppState
    data object Home : AppState
}

/** Steps of the first launch wizard. */
enum class SetupStep {
    Welcome,
    CreatePin,
    Pair,
    Permissions
}

/** State rendered by the dashboard. */
data class HomeUiState(
    val loading: Boolean = false,
    val configured: Boolean = true,
    val displayName: String = "",
    val pairCode: String? = null,
    val partner: DeviceSnapshot? = null,
    val me: DeviceSnapshot? = null,
    val activity: List<ActivityItem> = emptyList(),
    val filter: ActivityFilter = ActivityFilter.ALL,
    val viewMode: ViewMode = ViewMode.PARTNER,
    val waitingForPartner: Boolean = false,
    val lastSyncError: String? = null
)

/**
 * ViewModel owning the complete PairSync state: setup, lock screen, pairing, live dashboard,
 * sharing switches and wallpaper control.
 */
class PairSyncViewModel(application: Application) : AndroidViewModel(application) {

    private val preferences = AppPreferences(application)
    private val pinStore = PinStore(application)
    private val repository: PairRepository? = SupabaseProvider.clientOrNull()?.let { PairRepository(it) }

    private val _appState = MutableStateFlow<AppState>(AppState.Loading)
    val appState: StateFlow<AppState> = _appState.asStateFlow()

    private val _setupStep = MutableStateFlow(SetupStep.Welcome)
    val setupStep: StateFlow<SetupStep> = _setupStep.asStateFlow()

    private val _homeState = MutableStateFlow(HomeUiState(configured = SupabaseProvider.isConfigured))
    val homeState: StateFlow<HomeUiState> = _homeState.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    val settings: StateFlow<SharingSettings> = preferences.settings

    private var pollJob: Job? = null
    private var pairingJob: Job? = null
    private var lockSuppressed = false
    private var stateBeforeLock: AppState = AppState.Home

    init {
        _appState.value = if (pinStore.hasPin()) AppState.Locked else AppState.Setup
        _homeState.update {
            it.copy(
                displayName = preferences.displayName,
                pairCode = preferences.pairCode,
                configured = SupabaseProvider.isConfigured
            )
        }
    }

    /* ------------------------------------------------------------------- lock */

    /**
     * Skips the next automatic lock. Used when PairSync opens a system picker (image selection)
     * so the user does not have to enter the PIN again right after choosing a wallpaper.
     */
    fun suppressNextLock() {
        lockSuppressed = true
    }

    /** Locks the app. Called on every ON_START of the hosting activity. */
    fun lock() {
        if (lockSuppressed) {
            lockSuppressed = false
            return
        }
        if (!pinStore.hasPin()) {
            _appState.value = AppState.Setup
            return
        }
        if (_appState.value != AppState.Locked) {
            stateBeforeLock = _appState.value
            _appState.value = AppState.Locked
        }
    }

    /** Verifies the entered PIN. Returns true when the app was unlocked. */
    fun unlock(pin: String): Boolean {
        if (!pinStore.verifyPin(pin)) return false
        val restored = stateBeforeLock
        _appState.value = restored
        if (restored == AppState.Home) onEnteredHome()
        return true
    }

    /**
     * Resets the PIN. This is destructive: it unpairs the device, wipes the pairing code and
     * display name, stops the background sync service and restarts the setup wizard. An
     * unauthorized user therefore cannot bypass the PIN without losing the existing pairing.
     */
    fun resetPin() {
        val repo = repository
        val pairCode = preferences.pairCode
        viewModelScope.launch {
            if (repo != null && pairCode != null) {
                runCatching { repo.detachFromRoom(pairCode, preferences.userId) }
            }
            preferences.clearPairing()
            preferences.setDisplayName("")
            pinStore.clearPin()
            stopSyncService()
            pollJob?.cancel()
            pairingJob?.cancel()
            _appState.value = AppState.Setup
            _setupStep.value = SetupStep.Welcome
            _homeState.update {
                HomeUiState(
                    configured = SupabaseProvider.isConfigured,
                    filter = it.filter,
                    viewMode = it.viewMode
                )
            }
        }
    }

    /* ------------------------------------------------------------------ setup */

    /** Stores the display name chosen during setup. */
    fun saveDisplayName(name: String) {
        preferences.setDisplayName(name)
        _homeState.update { it.copy(displayName = name) }
    }

    /** Persists the newly created PIN and continues to the pairing step. */
    fun createPin(pin: String): Boolean {
        if (pin.length != 4 || pin.any { !it.isDigit() }) return false
        pinStore.savePin(pin)
        _setupStep.value = SetupStep.Pair
        return true
    }

    /** Moves the wizard to the PIN creation step. */
    fun continueToPin() {
        _setupStep.value = SetupStep.CreatePin
    }

    /** Moves the wizard to the permissions checklist. */
    fun continueToPermissions() {
        _setupStep.value = SetupStep.Permissions
    }

    /** Finishes the wizard and opens the dashboard. */
    fun finishSetup() {
        _setupStep.value = SetupStep.Permissions
        _appState.value = AppState.Home
        onEnteredHome()
    }

    /* --------------------------------------------------------------- pairing */

    /** Creates a new room and waits for the partner to join. */
    fun createPairCode() {
        val repo = repository
        if (repo == null) {
            emit("Supabase is not configured for this build")
            return
        }
        viewModelScope.launch {
            _homeState.update { it.copy(loading = true) }
            var created: String? = null
            var lastError: String? = null
            for (attempt in 0 until 6) {
                val candidate = generatePairCode()
                val result = runCatching { repo.createRoom(candidate, preferences.userId) }
                if (result.getOrDefault(false)) {
                    created = candidate
                    break
                }
                lastError = result.exceptionOrNull()?.message
            }
            if (created == null) {
                val message = lastError
                    ?.let { "Could not create a pair code: ${it.take(140)}" }
                    ?: "Could not create a pair code, please try again"
                _homeState.update { it.copy(loading = false, lastSyncError = message) }
                emit(message)
                return@launch
            }
            preferences.setPairCode(created)
            _homeState.update { it.copy(loading = false, pairCode = created, waitingForPartner = true) }
            publishOwnStatus(repo)
            startPairingWatcher(created)
            emit("Pair code $created created - waiting for your partner")
        }
    }

    /** Joins an existing room using the partner's pair code. */
    fun joinPairCode(code: String) {
        val repo = repository
        if (repo == null) {
            emit("Supabase is not configured for this build")
            return
        }
        val normalized = PairCode.normalize(code)
        if (normalized.length != Constants.PAIR_CODE_LENGTH) {
            emit("Pair codes have ${Constants.PAIR_CODE_LENGTH} characters")
            return
        }
        viewModelScope.launch {
            _homeState.update { it.copy(loading = true) }
            val room = runCatching { repo.fetchRoom(normalized) }.getOrNull()
            if (room == null) {
                _homeState.update { it.copy(loading = false, lastSyncError = "No pair found for $normalized") }
                emit("No pair found for code $normalized")
                return@launch
            }
            if (room.userAId == preferences.userId) {
                preferences.setPairCode(normalized)
                _homeState.update { it.copy(loading = false, pairCode = normalized, waitingForPartner = room.userBId == null) }
                if (room.userBId == null) startPairingWatcher(normalized)
                emit("This device already created code $normalized")
                return@launch
            }
            if (room.userBId != null && room.userBId != preferences.userId) {
                _homeState.update { it.copy(loading = false, lastSyncError = "This code is already in use") }
                emit("This pair code is already in use")
                return@launch
            }
            val updated = runCatching { repo.assignPartner(normalized, preferences.userId) }.isSuccess
            if (!updated) {
                _homeState.update { it.copy(loading = false, lastSyncError = "Could not join the pair") }
                emit("Could not join the pair, please try again")
                return@launch
            }
            preferences.setPairCode(normalized)
            _homeState.update { it.copy(loading = false, pairCode = normalized, waitingForPartner = false) }
            publishOwnStatus(repo)
            emit("Paired with code $normalized")
        }
    }

    /** Removes the pairing and stops the background service. */
    fun unpair() {
        val repo = repository
        val pairCode = preferences.pairCode
        viewModelScope.launch {
            if (repo != null && pairCode != null) {
                runCatching { repo.detachFromRoom(pairCode, preferences.userId) }
            }
            preferences.clearPairing()
            stopSyncService()
            pollJob?.cancel()
            pairingJob?.cancel()
            _homeState.update {
                HomeUiState(
                    configured = SupabaseProvider.isConfigured,
                    displayName = preferences.displayName,
                    filter = it.filter,
                    viewMode = it.viewMode
                )
            }
            emit("This device is unpaired")
        }
    }

    /* ----------------------------------------------------------------- home */

    /** Switches between the partner and the own device view. */
    fun setViewMode(mode: ViewMode) {
        _homeState.update { it.copy(viewMode = mode) }
    }

    /** Applies a filter chip to the activity feed. */
    fun setFilter(filter: ActivityFilter) {
        _homeState.update { it.copy(filter = filter) }
    }

    /** Forces a refresh of the dashboard. */
    fun refresh() {
        viewModelScope.launch { refreshInternal() }
    }

    /** Pushes the picked image to the partner's phone. */
    fun pushWallpaperToPartner(uri: Uri) {
        val repo = repository
        val partnerId = _homeState.value.partner?.userId
        if (repo == null || partnerId.isNullOrBlank()) {
            emit("No partner connected yet")
            return
        }
        if (!preferences.allowRemoteWallpaperControl) {
            emit("Remote wallpaper control is disabled")
            return
        }
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                ImageCompressor.decodeUri(getApplication(), uri)
            } ?: run {
                emit("Could not read the selected image")
                return@launch
            }
            val manager = WallpaperSyncManager(getApplication(), repo, preferences)
            val url = manager.pushWallpaperToPartner(partnerId, bitmap)
            if (url == null) {
                emit("Could not upload the wallpaper")
            } else {
                emit("Wallpaper sent to your partner")
                refreshInternal()
            }
        }
    }

    /** Applies the picked image to this device and publishes it. */
    fun changeOwnWallpaper(uri: Uri) {
        val repo = repository
        if (repo == null) {
            emit("Supabase is not configured for this build")
            return
        }
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                ImageCompressor.decodeUri(getApplication(), uri)
            } ?: run {
                emit("Could not read the selected image")
                return@launch
            }
            val manager = WallpaperSyncManager(getApplication(), repo, preferences)
            manager.applyBitmapLocally(bitmap)
            val url = manager.pushOwnWallpaper(bitmap)
            if (url == null) {
                emit("Could not upload the wallpaper")
            } else {
                emit("Your wallpaper was updated")
                refreshInternal()
            }
        }
    }

    /** Saves the shown wallpaper into the gallery. */
    fun downloadWallpaper(url: String?, label: String) {
        val repo = repository
        if (url.isNullOrBlank() || repo == null) {
            emit("Nothing to download yet")
            return
        }
        viewModelScope.launch {
            val manager = WallpaperSyncManager(getApplication(), repo, preferences)
            val bytes = manager.downloadBytes(url)
            if (bytes == null) {
                emit("Download failed")
                return@launch
            }
            val saved = MediaSaver.saveToGallery(getApplication(), bytes, "PairSync_${label}_${System.currentTimeMillis()}")
            if (saved != null) emit("Saved to Pictures/PairSync") else emit("Could not save the wallpaper")
        }
    }

    /* -------------------------------------------------------------- settings */

    /** Enables or disables all local PairSync notifications. */
    fun setMutedNotifications(muted: Boolean) {
        preferences.setMutedNotifications(muted)
        SyncForegroundService.refreshNotification(getApplication())
    }

    /** Toggles sharing of notifications. */
    fun setShareNotifications(enabled: Boolean) = preferences.setShareNotifications(enabled)

    /** Toggles sharing of calls. */
    fun setShareCalls(enabled: Boolean) = preferences.setShareCalls(enabled)

    /** Toggles sharing of SMS. */
    fun setShareSms(enabled: Boolean) = preferences.setShareSms(enabled)

    /** Toggles sharing of app usage statistics. */
    fun setShareAppUsage(enabled: Boolean) = preferences.setShareAppUsage(enabled)

    /** Toggles accepting wallpapers pushed by the partner. */
    fun setAllowRemoteWallpaperControl(enabled: Boolean) =
        preferences.setAllowRemoteWallpaperControl(enabled)

    /** Changes the local PIN. Returns true when the change succeeded. */
    fun changePin(currentPin: String, newPin: String): Boolean {
        if (!pinStore.verifyPin(currentPin)) return false
        if (newPin.length != 4 || newPin.any { !it.isDigit() }) return false
        pinStore.savePin(newPin)
        return true
    }

    /* --------------------------------------------------------------- internal */

    private fun onEnteredHome() {
        _homeState.update {
            it.copy(
                displayName = preferences.displayName,
                pairCode = preferences.pairCode,
                configured = SupabaseProvider.isConfigured
            )
        }
        startSyncService()
        startPolling()
        refresh()
    }

    private fun startSyncService() {
        if (preferences.pairCode.isNullOrBlank()) return
        SyncForegroundService.start(getApplication())
    }

    private fun stopSyncService() {
        val context = getApplication<Application>()
        context.stopService(android.content.Intent(context, SyncForegroundService::class.java))
    }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            while (isActive) {
                refreshInternal()
                delay(Constants.PARTNER_POLL_INTERVAL_MS)
            }
        }
    }

    private fun startPairingWatcher(pairCode: String) {
        pairingJob?.cancel()
        pairingJob = viewModelScope.launch {
            val repo = repository ?: return@launch
            while (isActive) {
                delay(5_000L)
                val room = runCatching { repo.fetchRoom(pairCode) }.getOrNull() ?: continue
                if (room.userBId != null && room.userBId != preferences.userId) {
                    _homeState.update { it.copy(waitingForPartner = false) }
                    emit("Your partner joined the pair")
                    startSyncService()
                    refreshInternal()
                    break
                }
            }
        }
    }

    private suspend fun refreshInternal() {
        val repo = repository
        if (repo == null) {
            _homeState.update { it.copy(loading = false, configured = false) }
            return
        }
        val pairCode = preferences.pairCode
        if (pairCode.isNullOrBlank()) {
            _homeState.update { it.copy(loading = false, pairCode = null, partner = null) }
            return
        }

        _homeState.update { it.copy(loading = true) }
        val room = runCatching { repo.fetchRoom(pairCode) }.getOrNull()
        val partnerId = room?.let { candidate ->
            if (candidate.userAId == preferences.userId) candidate.userBId else candidate.userAId
        }
        val partnerStatus = partnerId?.let { id ->
            runCatching { repo.fetchDeviceStatus(id) }.getOrNull()
        }
        val ownStatus = runCatching { repo.fetchDeviceStatus(preferences.userId) }.getOrNull()
        val feed = runCatching { repo.fetchActivity(pairCode, 100) }.getOrDefault(emptyList())

        val partnerName = partnerStatus?.displayName?.takeIf { it.isNotBlank() }
            ?: partnerId?.take(6)?.let { "Partner $it" }
            ?: "Partner"

        val battery = UsageStatsCollector.readBattery(getApplication())
        val mySnapshot = DeviceSnapshot(
            userId = preferences.userId,
            displayName = preferences.displayName.ifBlank { "Me" },
            batteryLevel = ownStatus?.batteryLevel?.takeIf { it > 0 } ?: battery.level,
            isCharging = ownStatus?.isCharging ?: battery.charging,
            wallpaperUrl = ownStatus?.currentWallpaperUrl,
            topApps = ownStatus?.appUsageJson?.toAppUsageEntries().orEmpty(),
            lastSeen = ownStatus?.lastSeen
        )

        val partnerSnapshot = partnerStatus?.toSnapshot(partnerName) ?: DeviceSnapshot(
            userId = partnerId.orEmpty(),
            displayName = partnerName,
            batteryLevel = 0,
            isCharging = false,
            wallpaperUrl = null,
            topApps = emptyList(),
            lastSeen = null
        )

        _homeState.update { current ->
            current.copy(
                loading = false,
                configured = true,
                displayName = preferences.displayName,
                pairCode = pairCode,
                partner = partnerSnapshot,
                me = mySnapshot,
                activity = feed.map { entry -> entry.toItem(preferences.userId, partnerName, preferences.displayName) },
                lastSyncError = null
            )
        }
    }

    private fun DeviceStatusEntity.toSnapshot(fallbackName: String): DeviceSnapshot = DeviceSnapshot(
        userId = userId,
        displayName = displayName?.takeIf { it.isNotBlank() } ?: fallbackName,
        batteryLevel = batteryLevel,
        isCharging = isCharging,
        wallpaperUrl = currentWallpaperUrl,
        topApps = appUsageJson.toAppUsageEntries(),
        lastSeen = lastSeen
    )

    private fun ActivityFeedEntity.toItem(myUserId: String, partnerName: String, myName: String): ActivityItem {
        val isMine = userId == myUserId
        return ActivityItem(
            id = id,
            type = ActivityType.fromWire(type),
            title = title?.takeIf { it.isNotBlank() } ?: "Unknown",
            body = body.orEmpty(),
            timestamp = timestamp,
            ownerName = if (isMine) myName.ifBlank { "Me" } else partnerName,
            isMine = isMine
        )
    }

    /** Publishes the local device status so the partner can see this device immediately. */
    private suspend fun publishOwnStatus(repo: PairRepository) {
        runCatching { UsageStatsCollector.collectAndUpload(getApplication(), repo, preferences) }
    }

    private fun generatePairCode(): String = PairCode.generate()

    private fun emit(message: String) {
        _messages.tryEmit(message)
    }

    override fun onCleared() {
        pollJob?.cancel()
        pairingJob?.cancel()
        super.onCleared()
    }
}
