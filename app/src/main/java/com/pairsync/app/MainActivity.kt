package com.pairsync.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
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
import com.pairsync.app.ui.screens.DashboardScreen
import com.pairsync.app.ui.screens.DashboardTab
import com.pairsync.app.ui.screens.PinLockScreen
import com.pairsync.app.ui.screens.SettingsScreen
import com.pairsync.app.ui.screens.SetupScreen
import com.pairsync.app.ui.theme.PairSyncTheme

class MainActivity : ComponentActivity() {

    private val viewModel: PairSyncViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Edge-to-edge with a dark system-bar style keeps the status-bar clock, LTE and battery
        // icons crisp white on a transparent background.
        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = androidx.activity.SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            PairSyncTheme {
                PairSyncRoot(viewModel = viewModel)
            }
        }
    }

    /**
     * The app locks itself every time it becomes visible again, exactly as requested by the
     * privacy model of PairSync.
     */
    override fun onStart() {
        super.onStart()
        viewModel.lock()
    }

    /**
     * Every time the activity becomes interactive again, rescan the call log and SMS providers so
     * a call that completed while the app was backgrounded appears immediately.
     */
    override fun onResume() {
        super.onResume()
        viewModel.onAppOpened()
    }

    override fun onStop() {
        super.onStop()
        viewModel.setChatVisible(false)
    }
}

@Composable
private fun PairSyncRoot(viewModel: PairSyncViewModel) {
    val appState by viewModel.appState.collectAsStateWithLifecycle()
    val setupStep by viewModel.setupStep.collectAsStateWithLifecycle()
    val homeState by viewModel.homeState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    var controlsVisible by remember { mutableStateOf(false) }
    var dashboardTab by remember { mutableStateOf(DashboardTab.Overview) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(dashboardTab, controlsVisible, appState) {
        viewModel.setChatVisible(
            appState == AppState.Home && !controlsVisible && dashboardTab == DashboardTab.Chat
        )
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
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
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
                    onContinueToPermissions = viewModel::continueToPermissions,
                    onFinishSetup = viewModel::finishSetup
                )

                AppState.Locked -> PinLockScreen(
                    onUnlock = viewModel::unlock,
                    onResetPin = viewModel::resetPin
                )

                AppState.Home -> if (controlsVisible) {
                    SettingsScreen(
                        settings = settings,
                        state = homeState,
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
                } else {
                    DashboardScreen(
                        state = homeState,
                        tab = dashboardTab,
                        chatMessages = homeState.chatMessages,
                        unreadChatCount = homeState.unreadChatCount,
                        chatError = homeState.chatError,
                        myUserId = viewModel.myUserId,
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
                        onSendMessage = { text ->
                            viewModel.sendChatMessage(text)
                        },
                        onDismissChatError = viewModel::clearChatError,
                        onFilterChange = viewModel::setFilter,
                        onRefresh = { viewModel.refresh() }
                    )
                }
            }
        }
    }
}
