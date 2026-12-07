package com.pairsync.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pairsync.app.data.local.AppPreferences
import com.pairsync.app.data.local.PinStore
import com.pairsync.app.data.local.SharingSettings
import com.pairsync.app.data.model.ActivityFilter
import com.pairsync.app.data.model.ActivityItem
import com.pairsync.app.data.model.ActivityType
import com.pairsync.app.data.model.DeviceSnapshot
import com.pairsync.app.data.model.ViewMode
import com.pairsync.app.data.remote.ActivityRow
import com.pairsync.app.data.remote.ChatMessageRow
import com.pairsync.app.data.remote.DeviceStatusRow
import com.pairsync.app.data.remote.PairRepository
import com.pairsync.app.data.remote.RoomRow
import com.pairsync.app.data.remote.SupabaseProvider
import com.pairsync.app.data.remote.toAppUsageEntries
import com.pairsync.app.service.SyncForegroundService
import com.pairsync.app.service.UsageStatsCollector
import com.pairsync.app.service.WallpaperSyncManager
import com.pairsync.app.util.Constants
import com.pairsync.app.util.ImageCompressor
import com.pairsync.app.util.MediaSaver
import com.pairsync.app.util.NotificationHelper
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
    val lastSyncError: String? = null,
    val chatMessages: List<ChatMessageRow> = emptyList(),
    val unreadChatCount: Int = 0,
    val chatError: String? = null
)

/**
 * ViewModel owning the complete PairSync state: setup, lock screen, pairing, live dashboard,
 * sharing switches and wallpaper control.
 *
 * All Supabase access goes through [SupabaseProvider.rest], which uses direct Ktor REST calls
 * with compile-time kotlinx.serialization serializers — zero runtime reflection.
 */
class PairSyncViewModel(application: Application) : AndroidViewModel(application) {

    private val preferences = AppPreferences(application)
    private val pinStore = PinStore(application)

    /** The Supabase REST API, or null when credentials are not configured. */
    private val rest: com.pairsync.app.data.remote.SupabaseRestApi? =
        SupabaseProvider.restOrNull()

    private val _appState = MutableStateFlow<AppState>(AppState.Loading)
    val appState: StateFlow<AppState> = _appState.asStateFlow()

    private val _setupStep = MutableStateFlow(SetupStep.Welcome)
    val setupStep: StateFlow<SetupStep> = _setupStep.asStateFlow()

    private val _homeState = MutableStateFlow(HomeUiState(configured = SupabaseProvider.isConfigured))
    val homeState: StateFlow<HomeUiState> = _homeState.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    val settings: StateFlow<SharingSettings> = preferences.settings

    /** Stable local user id used to align chat bubbles and detect partner messages. */
    val myUserId: String
        get() = preferences.userId

    private var pollJob: Job? = null
    private var pairingJob: Job? = null
    private var chatJob: Job? = null
    private var chatVisible = false
    private var chatPrimed = false
    private var lastChatId: Long = 0L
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

    /** Skips the next automatic lock. Used when PairSync opens a system picker. */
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
     * Resets the PIN. Destructive: unpairs the device, wipes pairing code/display name/PIN,
     * stops the sync service, restarts the setup wizard.
     */
    fun resetPin() {
        val pairCode = preferences.pairCode
        viewModelScope.launch {
            if (rest != null && pairCode != null) {
                runCatching { rest.detachFromRoom(pairCode, preferences.userId) }
            }
            preferences.clearPairing()
            preferences.setDisplayName("")
            pinStore.clearPin()
            stopSyncService()
            pollJob?.cancel()
            pairingJob?.cancel()
            chatJob?.cancel()
            chatPrimed = false
            lastChatId = 0L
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
        val api = rest
        if (api == null) {
            emit("Supabase is not configured for this build")
            return
        }
        viewModelScope.launch {
            _homeState.update { it.copy(loading = true) }
            var created: String? = null
            var lastError: String? = null
            for (attempt in 0 until 6) {
                val candidate = generatePairCode()
                val result = runCatching { api.createRoom(candidate, preferences.userId) }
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
            publishOwnStatus(api)
            startPairingWatcher(created, api)
            emit("Pair code $created created - waiting for your partner")
        }
    }

    /** Joins an existing room using the partner's pair code. */
    fun joinPairCode(code: String) {
        val api = rest
        if (api == null) {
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
            val room = runCatching { api.fetchRoom(normalized) }.getOrNull()
            if (room == null) {
                _homeState.update { it.copy(loading = false, lastSyncError = "No pair found for $normalized") }
                emit("No pair found for code $normalized")
                return@launch
            }
            if (room.user_a_id == preferences.userId) {
                preferences.setPairCode(normalized)
                _homeState.update { it.copy(loading = false, pairCode = normalized, waitingForPartner = room.user_b_id == null) }
                if (room.user_b_id == null) startPairingWatcher(normalized, api)
                emit("This device already created code $normalized")
                return@launch
            }
            if (room.user_b_id != null && room.user_b_id != preferences.userId) {
                _homeState.update { it.copy(loading = false, lastSyncError = "This code is already in use") }
                emit("This pair code is already in use")
                return@launch
            }
            runCatching { api.assignPartner(normalized, preferences.userId) }
            preferences.setPairCode(normalized)
            _homeState.update { it.copy(loading = false, pairCode = normalized, waitingForPartner = false) }
            publishOwnStatus(api)
            emit("Paired with code $normalized")
        }
    }

    /** Removes the pairing and stops the background service. */
    fun unpair() {
        val pairCode = preferences.pairCode
        viewModelScope.launch {
            if (rest != null && pairCode != null) {
                runCatching { rest.detachFromRoom(pairCode, preferences.userId) }
            }
            preferences.clearPairing()
            stopSyncService()
            pollJob?.cancel()
            pairingJob?.cancel()
            chatJob?.cancel()
            chatPrimed = false
            lastChatId = 0L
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
        viewModelScope.launch {
            refreshInternal()
            // A manual refresh also publishes a changed live wallpaper right away and rescans
            // the call log / SMS providers for anything the background loop missed.
            syncOwnWallpaperNow()
            runCatching {
                com.pairsync.app.service.ActivityHistorySyncer.syncNow(getApplication())
            }
        }
    }

    /**
     * Called when PairSync becomes visible again. Publishes the live wallpaper when the user
     * changed it while the app was in the background.
     */
    fun onAppOpened() {
        viewModelScope.launch {
            syncOwnWallpaperNow()
            runCatching { com.pairsync.app.service.ActivityHistorySyncer.syncNow(getApplication()) }
        }
    }

    /** Uploads the current wallpaper when it differs from the last uploaded one. */
    private suspend fun syncOwnWallpaperNow() {
        val api = rest ?: return
        val pairCode = preferences.pairCode?.takeIf { it.isNotBlank() } ?: return
        runCatching {
            WallpaperSyncManager(getApplication(), api, preferences)
                .syncOwnCurrentWallpaperIfChanged(getApplication(), preferences.userId, pairCode)
        }
    }

    /** Pushes the picked image to the partner's phone. */
    fun pushWallpaperToPartner(uri: Uri) {
        val api = rest
        if (api == null) {
            emit("No partner connected yet")
            return
        }
        if (!preferences.allowRemoteWallpaperControl) {
            emit("Remote wallpaper control is disabled")
            return
        }
        val partnerId = _homeState.value.partner?.userId
        if (partnerId.isNullOrBlank()) {
            emit("No partner connected yet — ask them to join with your pair code")
            return
        }
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                ImageCompressor.decodeUri(getApplication(), uri)
            } ?: run {
                emit("Could not read the selected image")
                return@launch
            }
            val manager = WallpaperSyncManager(getApplication(), api, preferences)
            val url = manager.pushWallpaperToPartner(partnerId, bitmap)
            if (url == null) {
                emit("Could not upload the wallpaper")
            } else {
                emit("Wallpaper sent to your partner")
                refreshInternal()
            }
        }
    }

    /**
     * Applies the picked image to this device first and then publishes exactly the same JPEG, so
     * "Set My Wallpaper" also updates the partner's view of this phone on every Android version.
     */
    fun changeOwnWallpaper(uri: Uri) {
        if (rest == null) {
            emit("Supabase is not configured for this build")
            return
        }
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                ImageCompressor.decodeUri(getApplication(), uri, maxDimension = 2400)
            } ?: run {
                emit("Could not read the selected image")
                return@launch
            }
            val manager = WallpaperSyncManager(getApplication(), rest!!, preferences)
            val result = runCatching { manager.setOwnWallpaperAndPublish(bitmap) }.getOrNull()
            if (result == null) {
                emit("Could not set or upload the wallpaper")
                return@launch
            }
            when {
                result.url == null && !result.appliedLocally ->
                    emit("Could not set or upload the wallpaper")
                result.url == null ->
                    emit("Wallpaper applied locally, but the upload failed")
                !result.appliedLocally ->
                    emit("Wallpaper uploaded, but this device refused to apply it")
                else -> {
                    emit("Your wallpaper was updated")
                    refreshInternal()
                }
            }
        }
    }

    /** Saves the shown wallpaper into the gallery. */
    fun downloadWallpaper(url: String?, label: String) {
        if (url.isNullOrBlank() || rest == null) {
            emit("Nothing to download yet")
            return
        }
        viewModelScope.launch {
            val manager = WallpaperSyncManager(getApplication(), rest!!, preferences)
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

    /** Sends a chat message to the partner via Supabase chat_messages. */
    fun sendChatMessage(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val api = rest ?: run {
            emit("Supabase is not configured for this build")
            return
        }
        val pairCode = preferences.pairCode ?: run {
            emit("Pair with your partner to chat")
            return
        }
        viewModelScope.launch {
            runCatching { api.sendChatMessage(pairCode, preferences.userId, trimmed) }
                .onSuccess {
                    _homeState.update { it.copy(chatError = null) }
                    refreshChat(notify = false)
                }
                .onFailure { error ->
                    val detail = error.message?.takeIf { it.isNotBlank() } ?: "unknown error"
                    _homeState.update { it.copy(chatError = "Send failed: $detail") }
                    emit("Could not send the message")
                }
        }
    }

    /** Clears the chat error banner after the user dismisses it. */
    fun clearChatError() {
        _homeState.update { it.copy(chatError = null) }
    }

    /**
     * Tells the ViewModel whether the chat tab is currently visible. Drives 3 second polling
     * while chatting and 10 second polling in the background, and clears the unread badge.
     */
    fun setChatVisible(visible: Boolean) {
        chatVisible = visible
        if (visible) {
            _homeState.update { it.copy(unreadChatCount = 0) }
            viewModelScope.launch { refreshChat(notify = false) }
        }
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
        startChatPolling()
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
                delay(5_000L)
            }
        }
    }

    private fun startChatPolling() {
        chatJob?.cancel()
        chatJob = viewModelScope.launch {
            while (isActive) {
                refreshChat(notify = !chatVisible)
                delay(if (chatVisible) 3_000L else 10_000L)
            }
        }
    }

    private suspend fun refreshChat(notify: Boolean) {
        val api = rest ?: return
        val pairCode = preferences.pairCode
        if (pairCode.isNullOrBlank()) {
            chatPrimed = false
            lastChatId = 0L
            _homeState.update { it.copy(chatMessages = emptyList(), unreadChatCount = 0) }
            return
        }
        val messages = runCatching { api.fetchChatMessages(pairCode, 1000) }
            .getOrElse { error ->
                val detail = error.message?.takeIf { it.isNotBlank() } ?: "unknown error"
                _homeState.update { current ->
                    if (current.chatError == null) {
                        current.copy(chatError = "Chat load failed: $detail")
                    } else {
                        current
                    }
                }
                return
            }

        if (_homeState.value.chatError?.startsWith("Chat load failed") == true) {
            _homeState.update { it.copy(chatError = null) }
        }

        val maxId = messages.maxOfOrNull { it.id ?: 0L } ?: 0L

        if (!chatPrimed) {
            chatPrimed = true
            lastChatId = maxId
            _homeState.update { it.copy(chatMessages = messages) }
            return
        }

        val fresh = messages.filter {
            val id = it.id ?: 0L
            id > lastChatId && it.sender_id != preferences.userId
        }
        lastChatId = maxId

        if (fresh.isEmpty()) {
            if (_homeState.value.chatMessages != messages) {
                _homeState.update { it.copy(chatMessages = messages) }
            }
            return
        }

        val added = if (chatVisible) 0 else fresh.size
        _homeState.update {
            it.copy(
                chatMessages = messages,
                unreadChatCount = if (chatVisible) 0 else it.unreadChatCount + added
            )
        }

        if (notify && !preferences.mutedNotifications) {
            val latest = fresh.last()
            NotificationHelper.showChatMessage(
                getApplication(),
                "New message",
                latest.message
            )
        }
    }

    private fun startPairingWatcher(pairCode: String, api: com.pairsync.app.data.remote.SupabaseRestApi) {
        pairingJob?.cancel()
        pairingJob = viewModelScope.launch {
            while (isActive) {
                delay(5_000L)
                val room = runCatching { api.fetchRoom(pairCode) }.getOrNull() ?: continue
                if (room.user_b_id != null && room.user_b_id != preferences.userId) {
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
        val api = rest
        if (api == null) {
            _homeState.update { it.copy(loading = false, configured = false) }
            return
        }
        val pairCode = preferences.pairCode
        if (pairCode.isNullOrBlank()) {
            _homeState.update { it.copy(loading = false, pairCode = null, partner = null) }
            return
        }

        _homeState.update { it.copy(loading = true) }

        // Fetch room to check pairing state (user_b_id / user_a_id updates when partner joins)
        val room = runCatching { api.fetchRoom(pairCode) }.getOrNull()

        // Fetch partner status directly by pair_code — doesn't depend on rooms.user_b_id,
        // so the creator's phone sees the partner as soon as they upload their first status.
        val partnerStatus = runCatching { api.fetchPartnerStatus(pairCode, preferences.userId) }.getOrNull()
        val ownStatus = runCatching { api.fetchDeviceStatus(preferences.userId) }.getOrNull()
        val feedResult = runCatching { api.fetchActivity(pairCode, 150) }
        val feedRows = feedResult.getOrNull()
        val feedError = feedResult.exceptionOrNull()?.message

        val partnerId = partnerStatus?.user_id
            ?: room?.let { candidate ->
                if (candidate.user_a_id == preferences.userId) candidate.user_b_id else candidate.user_a_id
            }

        val partnerName = partnerStatus?.display_name?.takeIf { it.isNotBlank() }
            ?: partnerId?.take(6)?.let { "Partner $it" }
            ?: "Partner"

        val battery = UsageStatsCollector.readBattery(getApplication())
        val mySnapshot = DeviceSnapshot(
            userId = preferences.userId,
            displayName = preferences.displayName.ifBlank { "Me" },
            batteryLevel = ownStatus?.battery_level?.takeIf { it > 0 } ?: battery.level,
            isCharging = ownStatus?.is_charging ?: battery.charging,
            wallpaperUrl = ownStatus?.current_wallpaper_url,
            topApps = ownStatus?.app_usage_json?.toAppUsageEntries().orEmpty(),
            lastSeen = ownStatus?.last_seen
        )

        val partnerSnapshot = partnerStatus?.let { row ->
            PairRepository(api, preferences).toSnapshot(row, partnerName)
        } ?: DeviceSnapshot(
            userId = partnerId.orEmpty(),
            displayName = partnerName,
            batteryLevel = 0,
            isCharging = false,
            wallpaperUrl = null,
            topApps = emptyList(),
            lastSeen = null
        )

        // Apply a wallpaper that the partner pushed into the local device_status row.
        if (preferences.allowRemoteWallpaperControl) {
            val myWallpaperUrl = ownStatus?.current_wallpaper_url
            if (!myWallpaperUrl.isNullOrBlank() &&
                myWallpaperUrl != preferences.lastAppliedWallpaperUrl
            ) {
                runCatching {
                    WallpaperSyncManager(getApplication(), api, preferences)
                        .applyRemoteWallpaperFromRow(ownStatus)
                }
            }
        }

        _homeState.update { current ->
            current.copy(
                loading = false,
                configured = true,
                displayName = preferences.displayName,
                pairCode = pairCode,
                partner = partnerSnapshot,
                me = mySnapshot,
                activity = feedRows?.map { entry ->
                    entry.toItem(preferences.userId, partnerName, preferences.displayName)
                } ?: current.activity,
                lastSyncError = feedError?.let { "Activity sync failed: $it" },
                waitingForPartner = room != null && partnerStatus == null
            )
        }
    }

    private fun ActivityRow.toItem(myUserId: String, partnerName: String, myName: String): ActivityItem {
        val isMine = user_id == myUserId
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
    private suspend fun publishOwnStatus(api: com.pairsync.app.data.remote.SupabaseRestApi) {
        runCatching { UsageStatsCollector.collectAndUpload(getApplication(), api, preferences) }
    }

    private fun generatePairCode(): String = PairCode.generate()

    private fun emit(message: String) {
        _messages.tryEmit(message)
    }

    override fun onCleared() {
        pollJob?.cancel()
        pairingJob?.cancel()
        chatJob?.cancel()
        super.onCleared()
    }
}
