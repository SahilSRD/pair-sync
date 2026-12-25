package com.pairsync.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pairsync.app.data.model.ViewMode
import com.pairsync.app.ui.AppState
import com.pairsync.app.ui.PairSyncViewModel
import com.pairsync.app.ui.components.rememberUpdateController
import com.pairsync.app.ui.screens.DashboardScreen
import com.pairsync.app.ui.screens.DashboardTab
import com.pairsync.app.ui.screens.DiagnosticsPassphraseDialog
import com.pairsync.app.ui.screens.PinLockScreen
import com.pairsync.app.ui.screens.SecretLetterComposerScreen
import com.pairsync.app.ui.screens.SecretLetterRevealOverlay
import com.pairsync.app.ui.screens.SettingsScreen
import com.pairsync.app.ui.screens.SetupScreen
import com.pairsync.app.ui.theme.PairSyncTheme

class MainActivity : ComponentActivity() {

    private val viewModel: PairSyncViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            PairSyncTheme {
                PairSyncRoot(viewModel = viewModel)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.lock()
    }

    override fun onResume() {
        super.onResume()
        viewModel.onAppOpened()
    }
}

@Composable
private fun PairSyncRoot(viewModel: PairSyncViewModel) {
    val appState by viewModel.appState.collectAsStateWithLifecycle()
    val setupStep by viewModel.setupStep.collectAsStateWithLifecycle()
    val homeState by viewModel.homeState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val pinLockoutSeconds by viewModel.pinLockoutSeconds.collectAsStateWithLifecycle()
    val incomingLetter by viewModel.incomingLetter.collectAsStateWithLifecycle()
    val outgoingLetters by viewModel.outgoingLetters.collectAsStateWithLifecycle()
    val composerLoading by viewModel.composerLoading.collectAsStateWithLifecycle()
    val composerError by viewModel.composerError.collectAsStateWithLifecycle()

    var controlsVisible by remember { mutableStateOf(false) }
    var composerVisible by remember { mutableStateOf(false) }
    var showPassphraseDialog by remember { mutableStateOf(false) }
    var dashboardTab by remember { mutableStateOf(DashboardTab.Overview) }
    val snackbarHostState = remember { SnackbarHostState() }

    // Always re-lock hidden composer and clear sensitive state whenever the app leaves Home.
    LaunchedEffect(appState) {
        if (appState != AppState.Home) {
            controlsVisible = false
            composerVisible = false
            showPassphraseDialog = false
            viewModel.clearComposerState()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { message ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message)
        }
    }

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            if (homeState.viewMode == ViewMode.PARTNER) {
                viewModel.pushWallpaperToPartner(uri)
            } else {
                viewModel.changeOwnWallpaper(uri)
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.navigationBarsPadding().padding(bottom = 8.dp)
            )
        }
    ) { _ ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            when (appState) {
                AppState.Loading -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(strokeWidth = 2.dp)
                }

                AppState.Setup -> SetupScreen(
                    step = setupStep,
                    state = homeState,
                    onSaveDisplayName = viewModel::saveDisplayName,
                    onCreatePin = viewModel::createPin,
                    onCreatePairCode = viewModel::createPairCode,
                    onJoinPairCode = viewModel::joinPairCode,
                    onContinueToPin = viewModel::continueToPin,
                    onBackToWelcome = viewModel::backToWelcome,
                    onContinueToPermissions = viewModel::continueToPermissions,
                    onFinishSetup = viewModel::finishSetup
                )

                AppState.Locked -> PinLockScreen(
                    onUnlock = viewModel::unlock,
                    onResetPin = viewModel::resetPin,
                    lockoutSeconds = pinLockoutSeconds,
                    usingFallbackStorage = homeState.pinUsingFallbackStorage
                )

                AppState.Home -> {
                    val updateController = rememberUpdateController(autoCheck = true)

                    when {
                        composerVisible -> SecretLetterComposerScreen(
                            pairCode = homeState.pairCode,
                            pendingLetters = outgoingLetters,
                            loading = composerLoading,
                            error = composerError,
                            onRefresh = viewModel::loadOutgoingLetters,
                            onPublish = viewModel::publishLetter,
                            onUpdate = viewModel::updateLetter,
                            onCancelLetter = viewModel::cancelLetter,
                            onClose = {
                                composerVisible = false
                                viewModel.clearComposerState()
                            }
                        )

                        controlsVisible -> SettingsScreen(
                            settings = settings,
                            state = homeState,
                            updateController = updateController,
                            isSecretFeatureConfigured = viewModel.isSecretFeatureConfigured,
                            onSecretTriggerUnlocked = { showPassphraseDialog = true },
                            onMutedChange = viewModel::setMutedNotifications,
                            onShareNotificationsChange = viewModel::setShareNotifications,
                            onShareCallsChange = viewModel::setShareCalls,
                            onShareSmsChange = viewModel::setShareSms,
                            onShareAppUsageChange = viewModel::setShareAppUsage,
                            onRemoteWallpaperChange = viewModel::setAllowRemoteWallpaperControl,
                            onChangePin = viewModel::changePin,
                            onUnpair = viewModel::unpair,
                            onBack = { controlsVisible = false }
                        )

                        else -> DashboardScreen(
                            state = homeState,
                            tab = dashboardTab,
                            updateController = updateController,
                            onTabChange = { dashboardTab = it },
                            onViewModeChange = viewModel::setViewMode,
                            onChangeWallpaper = {
                                viewModel.suppressNextLock()
                                imagePicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            onDownloadWallpaper = {
                                val shown = if (homeState.viewMode == ViewMode.PARTNER) {
                                    homeState.partner
                                } else {
                                    homeState.me
                                }
                                viewModel.downloadWallpaper(
                                    shown?.wallpaperUrl,
                                    shown?.displayName?.takeIf { it.isNotBlank() } ?: "PairSync"
                                )
                            },
                            onOpenControls = { controlsVisible = true },
                            onCreatePairCode = viewModel::createPairCode,
                            onJoinPairCode = viewModel::joinPairCode,
                            onUnpair = viewModel::unpair,
                            onFilterChange = viewModel::setFilter,
                            onRefresh = { viewModel.refresh() }
                        )
                    }
                }
            }
        }

        if (showPassphraseDialog && appState == AppState.Home) {
            DiagnosticsPassphraseDialog(
                onVerify = viewModel::verifySecretPassphrase,
                onAuthenticated = {
                    showPassphraseDialog = false
                    composerVisible = true
                },
                onDismiss = { showPassphraseDialog = false }
            )
        }

        val letter = incomingLetter
        if (letter != null && appState == AppState.Home && !composerVisible) {
            SecretLetterRevealOverlay(
                letter = letter,
                onConsumeAndDelete = viewModel::consumeAndDeleteIncomingLetter
            )
        }
    }
}
