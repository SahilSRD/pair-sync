package com.pairsync.app.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pairsync.app.BuildConfig
import com.pairsync.app.data.local.AppPreferences
import com.pairsync.app.data.local.OfflineActivityQueue
import com.pairsync.app.data.local.PinStore
import com.pairsync.app.data.local.SharingSettings
import com.pairsync.app.data.model.ActivityFilter
import com.pairsync.app.data.model.ActivityItem
import com.pairsync.app.data.model.ActivityType
import com.pairsync.app.data.model.DeviceSnapshot
import com.pairsync.app.data.model.SecretLetter
import com.pairsync.app.data.model.SecretLetterInsertRow
import com.pairsync.app.data.model.SecretLetterQueue
import com.pairsync.app.data.model.ViewMode
import com.pairsync.app.data.model.toAppUsageEntries
import com.pairsync.app.data.model.toDomain
import com.pairsync.app.data.remote.ActivityRow
import com.pairsync.app.data.remote.DeviceStatusRow
import com.pairsync.app.data.remote.SupabaseProvider
import com.pairsync.app.data.remote.SupabaseRestApi
import com.pairsync.app.service.ActivityHistorySyncer
import com.pairsync.app.service.ActivityLogger
import com.pairsync.app.service.ActivityQueueFlusher
import com.pairsync.app.service.SyncForegroundService
import com.pairsync.app.service.UsageStatsCollector
import com.pairsync.app.service.WallpaperSyncManager
import com.pairsync.app.util.Constants
import com.pairsync.app.util.ImageCompressor
import com.pairsync.app.util.MediaSaver
import com.pairsync.app.util.PairCode
import com.pairsync.app.util.SecretLetterAuth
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
enum class SetupStep(val key: String) {
    Welcome("welcome"),
    CreatePin("create_pin"),
    Pair("pair"),
    Permissions("permissions");

    companion object {
        fun fromKey(key: String?): SetupStep? = entries.firstOrNull { it.key == key }
    }
}

/** State rendered by the dashboard. */
data class HomeUiState(
    val loading: Boolean = false,
    val refreshing: Boolean = false,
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
    val pinUsingFallbackStorage: Boolean = false
)

/**
 * ViewModel owning PairSync state: setup, lock screen, pairing, live dashboard, sharing switches,
 * wallpaper control, and the hidden one-time letter workflow.
 */
class PairSyncViewModel(application: Application) : AndroidViewModel(application) {

    private val preferences = AppPreferences(application)
    private val pinStore = PinStore(application)
    private val offlineQueue = OfflineActivityQueue.get(application)

    private val rest: SupabaseRestApi? = SupabaseProvider.restOrNull()

    private val _appState = MutableStateFlow<AppState>(AppState.Loading)
    val appState: StateFlow<AppState> = _appState.asStateFlow()

    private val _setupStep = MutableStateFlow(SetupStep.Welcome)
    val setupStep: StateFlow<SetupStep> = _setupStep.asStateFlow()

    private val _homeState = MutableStateFlow(
        HomeUiState(
            configured = SupabaseProvider.isConfigured,
            pinUsingFallbackStorage = pinStore.isUsingFallbackStorage
        )
    )
    val homeState: StateFlow<HomeUiState> = _homeState.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _pinLockoutSeconds = MutableStateFlow(0)
    val pinLockoutSeconds: StateFlow<Int> = _pinLockoutSeconds.asStateFlow()

    // Secret one-time letters
    private val _incomingLetter = MutableStateFlow<SecretLetter?>(null)
    val incomingLetter: StateFlow<SecretLetter?> = _incomingLetter.asStateFlow()

    private val _outgoingLetters = MutableStateFlow<List<SecretLetter>>(emptyList())
    val outgoingLetters: StateFlow<List<SecretLetter>> = _outgoingLetters.asStateFlow()

    private val _composerLoading = MutableStateFlow(false)
    val composerLoading: StateFlow<Boolean> = _composerLoading.asStateFlow()

    private val _composerError = MutableStateFlow<String?>(null)
    val composerError: StateFlow<String?> = _composerError.asStateFlow()

    val settings: StateFlow<SharingSettings> = preferences.settings

    val isSecretFeatureConfigured: Boolean
        get() = SecretLetterAuth.isConfigured(
            salt = BuildConfig.SECRET_LETTER_SALT,
            expectedHashHex = BuildConfig.SECRET_LETTER_HASH
        )

    private var pollJob: Job? = null
    private var pairingJob: Job? = null
    private var lockoutJob: Job? = null
    private var suppressLockUntilMs: Long = 0L
    private var stateBeforeLock: AppState = AppState.Home
    private var letterShownThisVisit: Boolean = false
    private var checkingLetter: Boolean = false

    init {
        val savedStepKey = preferences.setupProgress
        when {
            !pinStore.hasPin() -> {
                _setupStep.value = when (savedStepKey) {
                    SetupStep.CreatePin.key -> SetupStep.CreatePin
                    else -> SetupStep.Welcome
                }
                _appState.value = AppState.Setup
            }
            savedStepKey == SetupStep.Pair.key || savedStepKey == SetupStep.Permissions.key -> {
                _setupStep.value = SetupStep.fromKey(savedStepKey) ?: SetupStep.Pair
                stateBeforeLock = AppState.Setup
                _appState.value = AppState.Locked
            }
            else -> {
                stateBeforeLock = AppState.Home
                _appState.value = AppState.Locked
            }
        }
        _homeState.update {
            it.copy(
                displayName = preferences.displayName,
                pairCode = preferences.pairCode,
                configured = SupabaseProvider.isConfigured,
                pinUsingFallbackStorage = pinStore.isUsingFallbackStorage
            )
        }
        syncLockoutTicker()
    }

    /* ------------------------------------------------------------------- lock */

    /** Skips the next automatic lock briefly (used when opening the system image picker). */
    fun suppressNextLock() {
        suppressLockUntilMs = System.currentTimeMillis() + LOCK_SUPPRESS_WINDOW_MS
    }

    /** Locks the app on ON_START and pauses foreground polling. */
    fun lock() {
        val now = System.currentTimeMillis()
        if (suppressLockUntilMs > 0L) {
            val active = now <= suppressLockUntilMs
            suppressLockUntilMs = 0L
            if (active) return
        }
        if (!pinStore.hasPin()) {
            _appState.value = AppState.Setup
            return
        }
        pollJob?.cancel()
        pollJob = null
        letterShownThisVisit = false
        _incomingLetter.value = null
        if (_appState.value != AppState.Locked) {
            stateBeforeLock = _appState.value
            _appState.value = AppState.Locked
        }
        syncLockoutTicker()
    }

    /** Verifies the entered PIN. Returns true when unlocked. */
    fun unlock(pin: String): Boolean {
        if (!pinStore.verifyPin(pin)) {
            syncLockoutTicker()
            return false
        }
        _pinLockoutSeconds.value = 0
        lockoutJob?.cancel()
        val restored = stateBeforeLock
        _appState.value = restored
        if (restored == AppState.Home) onEnteredHome()
        return true
    }

    private fun syncLockoutTicker() {
        val remaining = pinStore.remainingLockoutSeconds()
        _pinLockoutSeconds.value = remaining
        if (remaining <= 0) {
            lockoutJob?.cancel()
            return
        }
        if (lockoutJob?.isActive == true) return
        lockoutJob = viewModelScope.launch {
            while (isActive) {
                val left = pinStore.remainingLockoutSeconds()
                _pinLockoutSeconds.value = left
                if (left <= 0) break
                delay(500L)
            }
        }
    }

    /**
     * Resets the PIN. Destructive: unpairs the device, clears cursors/toggles/pending queue/PIN,
     * stops the sync service, and restarts the setup wizard.
     */
    fun resetPin() {
        val pairCode = preferences.pairCode
        viewModelScope.launch {
            if (rest != null && pairCode != null) {
                runCatching { rest.detachFromRoom(pairCode, preferences.userId) }
            }
            preferences.resetAllForPinReset()
            offlineQueue.clearPendingActivities()
            ActivityLogger.clearCaches()
            pinStore.clearPin()
            stopSyncService()
            pollJob?.cancel()
            pairingJob?.cancel()
            lockoutJob?.cancel()
            _pinLockoutSeconds.value = 0
            _incomingLetter.value = null
            clearComposerState()
            letterShownThisVisit = false
            _setupStep.value = SetupStep.Welcome
            _appState.value = AppState.Setup
            _homeState.update {
                HomeUiState(
                    configured = SupabaseProvider.isConfigured,
                    pinUsingFallbackStorage = pinStore.isUsingFallbackStorage
                )
            }
        }
    }

    /* ------------------------------------------------------------------ setup */

    fun saveDisplayName(name: String) {
        preferences.setDisplayName(name)
        _homeState.update { it.copy(displayName = name.trim()) }
    }

    fun continueToPin() {
        preferences.setupProgress = SetupStep.CreatePin.key
        _setupStep.value = SetupStep.CreatePin
    }

    fun backToWelcome() {
        preferences.setupProgress = SetupStep.Welcome.key
        _setupStep.value = SetupStep.Welcome
    }

    fun createPin(pin: String): Boolean {
        if (pin.length != 4 || pin.any { !it.isDigit() }) return false
        pinStore.savePin(pin)
        preferences.setupProgress = SetupStep.Pair.key
        _setupStep.value = SetupStep.Pair
        return true
    }

    fun continueToPermissions() {
        preferences.setupProgress = SetupStep.Permissions.key
        _setupStep.value = SetupStep.Permissions
    }

    fun finishSetup() {
        preferences.setupProgress = SETUP_DONE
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
            _homeState.update { it.copy(loading = true, lastSyncError = null) }
            var created: String? = null
            var lastError: String? = null
            for (attempt in 0 until 6) {
                val candidate = PairCode.generate()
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
            _homeState.update {
                it.copy(
                    loading = false,
                    pairCode = created,
                    waitingForPartner = true,
                    lastSyncError = null
                )
            }
            publishOwnStatus(api)
            startSyncService()
            startPairingWatcher(created, api)
            if (_appState.value == AppState.Home) startPolling()
            emit("Pair code $created created")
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
            _homeState.update { it.copy(loading = true, lastSyncError = null) }
            val room = runCatching { api.fetchRoom(normalized) }.getOrNull()
            if (room == null) {
                _homeState.update {
                    it.copy(loading = false, lastSyncError = "No pair found for $normalized")
                }
                emit("No pair found for code $normalized")
                return@launch
            }
            if (room.user_a_id == preferences.userId) {
                preferences.setPairCode(normalized)
                _homeState.update {
                    it.copy(
                        loading = false,
                        pairCode = normalized,
                        waitingForPartner = room.user_b_id == null,
                        lastSyncError = null
                    )
                }
                startSyncService()
                if (room.user_b_id == null) startPairingWatcher(normalized, api)
                if (_appState.value == AppState.Home) startPolling()
                emit("This device already created code $normalized")
                return@launch
            }
            if (room.user_b_id != null && room.user_b_id != preferences.userId) {
                _homeState.update {
                    it.copy(loading = false, lastSyncError = "This code is already in use")
                }
                emit("This pair code is already in use")
                return@launch
            }
            val assignResult = runCatching { api.assignPartner(normalized, preferences.userId) }
            if (assignResult.isFailure || assignResult.getOrDefault(false).not()) {
                val message = assignResult.exceptionOrNull()?.message
                    ?.let { "Could not join pair: ${it.take(120)}" }
                    ?: "Could not join pair code $normalized — please try again"
                _homeState.update { it.copy(loading = false, lastSyncError = message) }
                emit(message)
                return@launch
            }
            preferences.setPairCode(normalized)
            _homeState.update {
                it.copy(
                    loading = false,
                    pairCode = normalized,
                    waitingForPartner = false,
                    lastSyncError = null
                )
            }
            publishOwnStatus(api)
            startSyncService()
            if (_appState.value == AppState.Home) {
                startPolling()
                refresh()
            }
            emit("Paired with code $normalized")
        }
    }

    /** Removes the pairing, resets sync cursors/caches, and stops the background service. */
    fun unpair() {
        val pairCode = preferences.pairCode
        viewModelScope.launch {
            if (rest != null && pairCode != null) {
                runCatching { rest.detachFromRoom(pairCode, preferences.userId) }
            }
            preferences.clearPairing()
            offlineQueue.clearPendingActivities()
            ActivityLogger.clearCaches()
            stopSyncService()
            pollJob?.cancel()
            pairingJob?.cancel()
            _incomingLetter.value = null
            clearComposerState()
            letterShownThisVisit = false
            _homeState.update {
                HomeUiState(
                    configured = SupabaseProvider.isConfigured,
                    displayName = preferences.displayName,
                    filter = it.filter,
                    viewMode = it.viewMode,
                    pinUsingFallbackStorage = pinStore.isUsingFallbackStorage
                )
            }
            emit("This device is unpaired")
        }
    }

    /* ----------------------------------------------------------------- home */

    fun setViewMode(mode: ViewMode) {
        _homeState.update { it.copy(viewMode = mode) }
    }

    fun setFilter(filter: ActivityFilter) {
        _homeState.update { it.copy(filter = filter) }
    }

    /** Forces a dashboard refresh (used by refresh button & pull-to-refresh). */
    fun refresh() {
        viewModelScope.launch {
            _homeState.update { it.copy(refreshing = true) }
            refreshInternal()
            syncOwnWallpaperNow()
            runCatching { ActivityHistorySyncer.syncNow(getApplication()) }
            _homeState.update { it.copy(refreshing = false) }
        }
    }

    /** Runs only when the activity resumes while already unlocked in [AppState.Home]. */
    fun onAppOpened() {
        if (_appState.value != AppState.Home) return
        viewModelScope.launch {
            syncOwnWallpaperNow()
            runCatching { ActivityHistorySyncer.syncNow(getApplication()) }
            checkForIncomingLetter()
        }
    }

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

    /** Applies the picked image locally and publishes the exact JPEG to Supabase. */
    fun changeOwnWallpaper(uri: Uri) {
        val api = rest
        if (api == null) {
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
            val manager = WallpaperSyncManager(getApplication(), api, preferences)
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

    fun downloadWallpaper(url: String?, label: String) {
        val api = rest
        if (url.isNullOrBlank() || api == null) {
            emit("Nothing to download yet")
            return
        }
        viewModelScope.launch {
            val manager = WallpaperSyncManager(getApplication(), api, preferences)
            val bytes = manager.downloadBytes(url)
            if (bytes == null) {
                emit("Download failed")
                return@launch
            }
            val saved = MediaSaver.saveToGallery(
                getApplication(),
                bytes,
                "PairSync_${label}_${System.currentTimeMillis()}"
            )
            if (saved != null) emit("Saved to Pictures/PairSync") else emit("Could not save the wallpaper")
        }
    }

    /* -------------------------------------------------------- secret letters */

    fun verifySecretPassphrase(candidate: String): Boolean =
        SecretLetterAuth.verify(
            candidate = candidate,
            salt = BuildConfig.SECRET_LETTER_SALT,
            expectedHashHex = BuildConfig.SECRET_LETTER_HASH
        )

    /** Checks silently for at most one unread letter per app open/unlock. */
    private fun checkForIncomingLetter() {
        if (letterShownThisVisit || checkingLetter || _incomingLetter.value != null) return
        val api = rest ?: return
        val pairCode = preferences.pairCode?.takeIf { it.isNotBlank() } ?: return
        checkingLetter = true

        viewModelScope.launch {
            try {
                // Retry any offline deletes first so consumed letters stay gone.
                ActivityQueueFlusher.flushLetterDeletes(getApplication())
                val rows = runCatching { api.fetchSecretLetters(pairCode) }.getOrNull() ?: return@launch
                val consumed = offlineQueue.getConsumedLetterIds()
                val next = SecretLetterQueue.nextIncomingLetter(
                    letters = rows.map { it.toDomain() },
                    myUserId = preferences.userId,
                    consumedIds = consumed
                )
                if (next != null && !letterShownThisVisit && _appState.value == AppState.Home) {
                    letterShownThisVisit = true
                    _incomingLetter.value = next
                }
            } finally {
                checkingLetter = false
            }
        }
    }

    /**
     * Permanently marks [letter] consumed on this device and deletes it from Supabase (retrying
     * automatically if currently offline).
     */
    fun consumeAndDeleteIncomingLetter(letter: SecretLetter) {
        val pairCode = letter.pairCode.ifBlank { preferences.pairCode.orEmpty() }
        offlineQueue.markLetterConsumedAndQueueDelete(letter.id, pairCode)
        letterShownThisVisit = true
        _incomingLetter.value = null
        viewModelScope.launch {
            ActivityQueueFlusher.flushLetterDeletes(getApplication())
        }
    }

    /** Loads unread letters sent by this device for the hidden composer. */
    fun loadOutgoingLetters() {
        val api = rest ?: run {
            _composerError.value = "Supabase is not configured"
            return
        }
        val pairCode = preferences.pairCode?.takeIf { it.isNotBlank() } ?: run {
            _composerError.value = "Pair your device first"
            return
        }
        viewModelScope.launch {
            _composerLoading.value = true
            _composerError.value = null
            runCatching { api.fetchSecretLetters(pairCode) }
                .onSuccess { rows ->
                    _outgoingLetters.value = SecretLetterQueue.outgoingPendingLetters(
                        letters = rows.map { it.toDomain() },
                        myUserId = preferences.userId
                    )
                }
                .onFailure { error ->
                    _composerError.value = error.message ?: "Could not load pending letters"
                }
            _composerLoading.value = false
        }
    }

    /** Publishes a new silent one-time letter to the queue. */
    fun publishLetter(title: String, body: String, signature: String, onSuccess: () -> Unit) {
        val api = rest ?: run {
            _composerError.value = "Supabase is not configured"
            return
        }
        val pairCode = preferences.pairCode?.takeIf { it.isNotBlank() } ?: run {
            _composerError.value = "Pair your device first"
            return
        }
        val cleanBody = body.trim()
        if (cleanBody.isBlank()) {
            _composerError.value = "Write something before publishing"
            return
        }
        viewModelScope.launch {
            _composerLoading.value = true
            _composerError.value = null
            val result = runCatching {
                api.insertSecretLetter(
                    SecretLetterInsertRow(
                        pair_code = pairCode,
                        sender_id = preferences.userId,
                        title = title.trim().ifBlank { null },
                        body = cleanBody,
                        signature = signature.trim().ifBlank { null }
                    )
                )
            }
            _composerLoading.value = false
            result.onSuccess {
                onSuccess()
                loadOutgoingLetters()
            }.onFailure { error ->
                _composerError.value = error.message ?: "Could not publish letter"
            }
        }
    }

    /** Updates an unread letter sent by this device. */
    fun updateLetter(id: Long, title: String, body: String, signature: String, onSuccess: () -> Unit) {
        val api = rest ?: run {
            _composerError.value = "Supabase is not configured"
            return
        }
        val cleanBody = body.trim()
        if (cleanBody.isBlank()) {
            _composerError.value = "Letter body cannot be empty"
            return
        }
        viewModelScope.launch {
            _composerLoading.value = true
            _composerError.value = null
            val result = runCatching {
                api.updateSecretLetter(
                    id = id,
                    senderId = preferences.userId,
                    title = title.trim().ifBlank { null },
                    body = cleanBody,
                    signature = signature.trim().ifBlank { null }
                )
            }
            _composerLoading.value = false
            result.onSuccess { updated ->
                if (updated) {
                    onSuccess()
                    loadOutgoingLetters()
                } else {
                    _composerError.value = "This letter was already opened and deleted"
                    loadOutgoingLetters()
                }
            }.onFailure { error ->
                _composerError.value = error.message ?: "Could not update letter"
            }
        }
    }

    /** Deletes a pending unread letter authored by this device. */
    fun cancelLetter(id: Long) {
        val api = rest ?: return
        viewModelScope.launch {
            _composerLoading.value = true
            _composerError.value = null
            runCatching { api.deleteOwnSecretLetter(id, preferences.userId) }
                .onSuccess { loadOutgoingLetters() }
                .onFailure { error ->
                    _composerError.value = error.message ?: "Could not cancel letter"
                    _composerLoading.value = false
                }
        }
    }

    fun clearComposerState() {
        _outgoingLetters.value = emptyList()
        _composerError.value = null
        _composerLoading.value = false
    }

    /* -------------------------------------------------------------- settings */

    fun setMutedNotifications(muted: Boolean) {
        preferences.setMutedNotifications(muted)
        SyncForegroundService.refreshNotification(getApplication())
    }

    fun setShareNotifications(enabled: Boolean) = preferences.setShareNotifications(enabled)

    fun setShareCalls(enabled: Boolean) = preferences.setShareCalls(enabled)

    fun setShareSms(enabled: Boolean) = preferences.setShareSms(enabled)

    fun setShareAppUsage(enabled: Boolean) = preferences.setShareAppUsage(enabled)

    fun setAllowRemoteWallpaperControl(enabled: Boolean) =
        preferences.setAllowRemoteWallpaperControl(enabled)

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
                configured = SupabaseProvider.isConfigured,
                pinUsingFallbackStorage = pinStore.isUsingFallbackStorage
            )
        }
        startSyncService()
        startPolling()
        refresh()
        checkForIncomingLetter()
    }

    private fun startSyncService() {
        if (preferences.pairCode.isNullOrBlank()) return
        SyncForegroundService.start(getApplication())
    }

    private fun stopSyncService() {
        val context = getApplication<Application>()
        context.stopService(Intent(context, SyncForegroundService::class.java))
    }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            while (isActive) {
                delay(Constants.PARTNER_POLL_INTERVAL_MS)
                if (_appState.value == AppState.Home) {
                    refreshInternal()
                }
            }
        }
    }

    private fun startPairingWatcher(pairCode: String, api: SupabaseRestApi) {
        pairingJob?.cancel()
        pairingJob = viewModelScope.launch {
            while (isActive) {
                delay(Constants.PARTNER_POLL_INTERVAL_MS)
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

        // Flush any offline deletes quietly on foreground ticks too.
        runCatching { ActivityQueueFlusher.flushLetterDeletes(getApplication()) }

        val room = runCatching { api.fetchRoom(pairCode) }.getOrNull()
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

        val partnerSnapshot = partnerStatus?.toSnapshot(partnerName)
            ?: DeviceSnapshot(
                userId = partnerId.orEmpty(),
                displayName = partnerName,
                batteryLevel = 0,
                isCharging = false,
                wallpaperUrl = null,
                topApps = emptyList(),
                lastSeen = null
            )

        // Only apply wallpapers specifically pushed by the partner (`_remote.jpg`).
        if (preferences.allowRemoteWallpaperControl) {
            val myWallpaperUrl = ownStatus?.current_wallpaper_url
            if (!myWallpaperUrl.isNullOrBlank() &&
                myWallpaperUrl.contains(Constants.REMOTE_WALLPAPER_SUFFIX) &&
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

    private fun DeviceStatusRow.toSnapshot(fallbackName: String): DeviceSnapshot = DeviceSnapshot(
        userId = user_id,
        displayName = display_name?.takeIf { it.isNotBlank() } ?: fallbackName,
        batteryLevel = battery_level,
        isCharging = is_charging,
        wallpaperUrl = current_wallpaper_url,
        topApps = app_usage_json.toAppUsageEntries(),
        lastSeen = last_seen
    )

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

    private suspend fun publishOwnStatus(api: SupabaseRestApi) {
        runCatching { UsageStatsCollector.collectAndUpload(getApplication(), api, preferences) }
    }

    private fun emit(message: String) {
        _messages.tryEmit(message)
    }

    override fun onCleared() {
        pollJob?.cancel()
        pairingJob?.cancel()
        lockoutJob?.cancel()
        super.onCleared()
    }

    private companion object {
        const val SETUP_DONE = "done"
        const val LOCK_SUPPRESS_WINDOW_MS = 15_000L
    }
}
