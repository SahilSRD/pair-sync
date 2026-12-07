package com.pairsync.app.ui.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.pairsync.app.data.model.ActivityFilter
import com.pairsync.app.data.model.AppUsageEntry
import com.pairsync.app.data.model.DeviceSnapshot
import com.pairsync.app.data.model.ViewMode
import com.pairsync.app.data.remote.ChatMessageRow
import com.pairsync.app.service.ActivityHistorySyncer
import com.pairsync.app.ui.HomeUiState
import com.pairsync.app.ui.components.ActivityFeedRow
import com.pairsync.app.ui.components.SegmentedToggle
import com.pairsync.app.ui.components.StatusDot
import com.pairsync.app.ui.components.UpdateBanner
import com.pairsync.app.ui.theme.PetalBlush
import com.pairsync.app.ui.theme.PetalCall
import com.pairsync.app.ui.theme.PetalCardBottom
import com.pairsync.app.ui.theme.PetalCardTop
import com.pairsync.app.ui.theme.PetalEmerald
import com.pairsync.app.ui.theme.PetalHairline
import com.pairsync.app.ui.theme.PetalNotification
import com.pairsync.app.ui.theme.PetalOffline
import com.pairsync.app.ui.theme.PetalOnline
import com.pairsync.app.ui.theme.PetalOnPrimary
import com.pairsync.app.ui.theme.PetalOnSurfaceVariant
import com.pairsync.app.ui.theme.PetalOutline
import com.pairsync.app.ui.theme.PetalOutlineVariant
import com.pairsync.app.ui.theme.PetalPrimary
import com.pairsync.app.ui.theme.PetalRoseDeep
import com.pairsync.app.ui.theme.PetalSecondary
import com.pairsync.app.ui.theme.PetalSky
import com.pairsync.app.ui.theme.PetalSms
import com.pairsync.app.ui.theme.PetalSurface
import com.pairsync.app.ui.theme.PetalSurfaceVariant
import com.pairsync.app.util.PairCode
import com.pairsync.app.util.TimeUtils

/** Bottom navigation destinations of the Petallock dashboard. */
enum class DashboardTab(val label: String, val icon: ImageVector) {
    Overview("Overview", Icons.Rounded.Home),
    Chat("Chat", Icons.Rounded.ChatBubble),
    Activity("Activity", Icons.Rounded.Notifications)
}

/**
 * Petallock dashboard: a romantic dark rose-velvet overview of both phones, a private 1-on-1
 * chat and the shared activity feed.
 */
@Composable
fun DashboardScreen(
    state: HomeUiState,
    tab: DashboardTab,
    chatMessages: List<ChatMessageRow>,
    unreadChatCount: Int,
    chatError: String?,
    myUserId: String,
    onTabChange: (DashboardTab) -> Unit,
    onViewModeChange: (ViewMode) -> Unit,
    onChangeWallpaper: () -> Unit,
    onDownloadWallpaper: () -> Unit,
    onOpenControls: () -> Unit,
    onCreatePairCode: () -> Unit,
    onJoinPairCode: (String) -> Unit,
    onSendMessage: (String) -> Unit,
    onDismissChatError: () -> Unit,
    onFilterChange: (ActivityFilter) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val partner = state.partner
    val viewMode = state.viewMode
    val shownDevice = if (viewMode == ViewMode.PARTNER) partner else state.me
    val partnerOnline = partner?.isOnline == true
    val context = LocalContext.current
    var chatComposerFocused by remember { mutableStateOf(false) }

    // Reconcile calls/SMS by provider row id, so nothing that happened while the app was
    // closed is lost.
    LaunchedEffect(state.pairCode) {
        if (!state.pairCode.isNullOrBlank()) {
            ActivityHistorySyncer.sync(context.applicationContext)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        PetalTopBar(
            partner = partner,
            shownDevice = shownDevice,
            online = partnerOnline,
            configured = state.configured,
            hasPairCode = state.pairCode != null,
            onOpenControls = onOpenControls,
            onRefresh = onRefresh
        )

        UpdateBanner(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
        )

        Box(modifier = Modifier.weight(1f)) {
            when (tab) {
                DashboardTab.Overview -> OverviewTab(
                    state = state,
                    partner = partner,
                    me = state.me,
                    viewMode = viewMode,
                    shownDevice = shownDevice,
                    onViewModeChange = onViewModeChange,
                    onChangeWallpaper = onChangeWallpaper,
                    onDownloadWallpaper = onDownloadWallpaper,
                    onCreatePairCode = onCreatePairCode,
                    onJoinPairCode = onJoinPairCode,
                    onRefresh = onRefresh
                )

                DashboardTab.Chat -> ChatScreen(
                    messages = chatMessages,
                    myUserId = myUserId,
                    pairCode = state.pairCode,
                    partnerName = partner?.displayName?.takeIf { it.isNotBlank() } ?: "Your partner",
                    partnerOnline = partnerOnline,
                    partnerLastSeen = partner?.lastSeen,
                    errorMessage = chatError,
                    onDismissError = onDismissChatError,
                    onSendMessage = onSendMessage,
                    onComposerFocusChanged = { chatComposerFocused = it }
                )

                DashboardTab.Activity -> ActivityTab(
                    state = state,
                    onFilterChange = onFilterChange,
                    onRefresh = onRefresh
                )
            }
        }

        // The bottom bar slides out of the way while the chat composer is focused so the
        // keyboard and the glass input pill share a seamless surface.
        if (!(tab == DashboardTab.Chat && chatComposerFocused)) {
            PetalBottomBar(
                selected = tab,
                unreadChatCount = unreadChatCount,
                onSelect = onTabChange
            )
        }
    }
}

/* ------------------------------------------------------------------- top bar */

@Composable
private fun PetalTopBar(
    partner: DeviceSnapshot?,
    shownDevice: DeviceSnapshot?,
    online: Boolean,
    configured: Boolean,
    hasPairCode: Boolean,
    onOpenControls: () -> Unit,
    onRefresh: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        PetalPrimary.copy(alpha = 0.18f),
                        PetalPrimary.copy(alpha = 0.05f),
                        Color.Transparent
                    ),
                    radius = 620f
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 6.dp, top = 12.dp, bottom = 10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(
                    color = if (online) PetalOnline else PetalOffline,
                    size = 10
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = partner?.displayName?.takeIf { it.isNotBlank() }
                        ?: "Partner",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                BatteryPill(device = shownDevice)
                IconButton(onClick = onRefresh, modifier = Modifier.size(40.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh",
                        tint = PetalOnSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = onOpenControls, modifier = Modifier.size(40.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = "Controls",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = when {
                    !configured -> "Supabase is not configured"
                    !hasPairCode -> "Not paired yet"
                    partner == null -> "Waiting for your partner"
                    online -> "Online now"
                    else -> TimeUtils.lastSeenLabel(partner.lastSeen)
                        .replaceFirstChar { it.uppercase() }
                },
                style = MaterialTheme.typography.labelMedium,
                color = PetalOnSurfaceVariant,
                modifier = Modifier.padding(start = 18.dp)
            )
        }
    }
}

@Composable
private fun BatteryPill(device: DeviceSnapshot?) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(PetalPrimary.copy(alpha = 0.16f))
            .border(1.dp, PetalPrimary.copy(alpha = 0.35f), RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Icon(
            imageVector = if (device?.isCharging == true) {
                Icons.Rounded.BatteryChargingFull
            } else {
                Icons.Rounded.BatteryStd
            },
            contentDescription = "Battery",
            tint = PetalPrimary,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = "⚡ ${device?.batteryLevel ?: 0}%",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = PetalSecondary,
            modifier = Modifier.padding(start = 3.dp)
        )
    }
}

/* ---------------------------------------------------------------- bottom bar */

@Composable
private fun PetalBottomBar(
    selected: DashboardTab,
    unreadChatCount: Int,
    onSelect: (DashboardTab) -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(
                RoundedCornerShape(
                    topStart = 24.dp,
                    topEnd = 24.dp,
                    bottomStart = 0.dp,
                    bottomEnd = 0.dp
                )
            )
            .background(Brush.verticalGradient(listOf(PetalCardTop, PetalCardBottom)))
            .border(
                width = 1.dp,
                color = PetalHairline.copy(alpha = 0.55f),
                shape = RoundedCornerShape(
                    topStart = 24.dp,
                    topEnd = 24.dp,
                    bottomStart = 0.dp,
                    bottomEnd = 0.dp
                )
            )
            .navigationBarsPadding()
    ) {
        NavigationBar(
            containerColor = Color.Transparent,
            tonalElevation = 0.dp
        ) {
            DashboardTab.entries.forEach { destination ->
                val selectedTab = destination == selected
                NavigationBarItem(
                    selected = selectedTab,
                    onClick = { onSelect(destination) },
                    icon = {
                        if (destination == DashboardTab.Chat && unreadChatCount > 0) {
                            BadgedBox(
                                badge = {
                                    Badge(containerColor = PetalPrimary) {
                                        Text(
                                            text = if (unreadChatCount > 9) "9+" else unreadChatCount.toString(),
                                            color = PetalOnPrimary
                                        )
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = destination.icon,
                                    contentDescription = destination.label
                                )
                            }
                        } else {
                            Icon(
                                imageVector = destination.icon,
                                contentDescription = destination.label
                            )
                        }
                    },
                    label = { Text(destination.label) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = PetalSecondary,
                        selectedTextColor = PetalSecondary,
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                        unselectedIconColor = PetalOnSurfaceVariant,
                        unselectedTextColor = PetalOnSurfaceVariant
                    )
                )
            }
        }
    }
}

/* ----------------------------------------------------------------- overview */

@Composable
private fun OverviewTab(
    state: HomeUiState,
    partner: DeviceSnapshot?,
    me: DeviceSnapshot?,
    viewMode: ViewMode,
    shownDevice: DeviceSnapshot?,
    onViewModeChange: (ViewMode) -> Unit,
    onChangeWallpaper: () -> Unit,
    onDownloadWallpaper: () -> Unit,
    onCreatePairCode: () -> Unit,
    onJoinPairCode: (String) -> Unit,
    onRefresh: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (!state.configured) {
            item(key = "config") {
                PetalCard(modifier = Modifier.padding(horizontal = 20.dp)) {
                    Text(
                        text = "Supabase credentials are missing. Rebuild with SUPABASE_URL and SUPABASE_ANON_KEY to enable syncing.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        }

        if (state.pairCode == null) {
            item(key = "pairing") {
                PetalPairingPanel(
                    state = state,
                    onCreatePairCode = onCreatePairCode,
                    onJoinPairCode = onJoinPairCode
                )
            }
            return@LazyColumn
        }

        item(key = "hero") {
            PetalHeroCard(
                partner = partner,
                me = me,
                viewMode = viewMode,
                modifier = Modifier.padding(horizontal = 20.dp)
            )
        }

        item(key = "switcher") {
            Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                SegmentedToggle(
                    options = ViewMode.entries.toList(),
                    selected = viewMode,
                    label = { it.label },
                    onSelect = onViewModeChange
                )
            }
        }

        item(key = "wallpaper") {
            PetalWallpaperCard(
                partner = partner,
                me = me,
                viewMode = viewMode,
                onChangeWallpaper = onChangeWallpaper,
                onDownloadWallpaper = onDownloadWallpaper,
                modifier = Modifier.padding(horizontal = 20.dp)
            )
        }

        item(key = "apps") {
            PetalTopAppsCard(
                apps = shownDevice?.topApps.orEmpty(),
                owner = shownDevice?.displayName?.takeIf { it.isNotBlank() }
                    ?: if (viewMode == ViewMode.PARTNER) "Partner" else "My phone",
                modifier = Modifier.padding(horizontal = 20.dp)
            )
        }

        if (state.lastSyncError != null) {
            item(key = "sync-error") {
                Text(
                    text = state.lastSyncError,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 20.dp)
                )
            }
        }

        if (state.loading) {
            item(key = "loading") {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = PetalPrimary
                    )
                }
            }
        }
    }
}

/* --------------------------------------------------------------- hero card */

/**
 * Flagship presence card: pulsing emerald/rose aura, live battery fill and a connection badge.
 */
@Composable
private fun PetalHeroCard(
    partner: DeviceSnapshot?,
    me: DeviceSnapshot?,
    viewMode: ViewMode,
    modifier: Modifier = Modifier
) {
    val device = if (viewMode == ViewMode.PARTNER) partner else me
    val online = device?.isOnline == true
    val level = (device?.batteryLevel ?: 0).coerceIn(0, 100)
    val animatedLevel by animateFloatAsState(
        targetValue = level / 100f,
        animationSpec = tween(durationMillis = 900),
        label = "batteryFill"
    )
    val name = device?.displayName?.takeIf { it.isNotBlank() }
        ?: if (viewMode == ViewMode.PARTNER) "Your partner" else "My phone"
    val subtitle = when {
        !online -> TimeUtils.lastSeenLabel(device?.lastSeen)
            .replaceFirstChar { it.uppercase() }
        viewMode == ViewMode.PARTNER -> "Connected · live from their phone"
        else -> "This phone · synced in real time"
    }

    PetalCard(modifier = modifier) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PulsingAuraDot(online)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = name,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = PetalOnSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(
                            (if (online) PetalEmerald else PetalOffline).copy(alpha = 0.14f)
                        )
                        .border(
                            1.dp,
                            (if (online) PetalEmerald else PetalOffline).copy(alpha = 0.4f),
                            RoundedCornerShape(50)
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (online) "CONNECTED" else "AWAY",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp
                        ),
                        color = if (online) PetalEmerald else PetalOnSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "$level%",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = if (device?.isCharging == true) {
                        Icons.Rounded.BatteryChargingFull
                    } else {
                        Icons.Rounded.BatteryStd
                    },
                    contentDescription = "Battery",
                    tint = PetalSecondary,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = if (device?.isCharging == true) "Charging" else "Battery",
                    style = MaterialTheme.typography.labelSmall,
                    color = PetalOnSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(50))
                    .background(PetalHairline.copy(alpha = 0.45f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animatedLevel.coerceIn(0f, 1f))
                        .height(8.dp)
                        .clip(RoundedCornerShape(50))
                        .background(
                            Brush.horizontalGradient(
                                listOf(PetalRoseDeep, PetalPrimary, PetalBlush)
                            )
                        )
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val synced = TimeUtils.relativeTime(device?.lastSeen)
                Text(
                    text = when {
                        synced.isBlank() || synced == "now" -> "Synced just now"
                        else -> "Last synced $synced ago"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = PetalOnSurfaceVariant
                )
                Text(
                    text = if (viewMode == ViewMode.PARTNER) "Their phone" else "This phone",
                    style = MaterialTheme.typography.labelSmall,
                    color = PetalSecondary
                )
            }
        }
    }
}

/** Soft breathing aura around the presence dot. */
@Composable
private fun PulsingAuraDot(online: Boolean) {
    val color = if (online) PetalEmerald else PetalOffline
    val transition = rememberInfiniteTransition(label = "presence")
    val pulse by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )

    Box(modifier = Modifier.size(30.dp), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(color.copy(alpha = 0.16f * pulse))
        )
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(color.copy(alpha = 0.12f))
        )
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color)
        )
    }
}

/* -------------------------------------------------------- pairing panel */

@Composable
private fun PetalPairingPanel(
    state: HomeUiState,
    onCreatePairCode: () -> Unit,
    onJoinPairCode: (String) -> Unit
) {
    var joinCode by remember { mutableStateOf("") }

    PetalCard(modifier = Modifier.padding(horizontal = 16.dp)) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Pair your phones",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Create a code for your partner or enter theirs.",
                style = MaterialTheme.typography.labelMedium,
                color = PetalOnSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = onCreatePairCode,
                enabled = !state.loading,
                colors = ButtonDefaults.buttonColors(
                    containerColor = PetalPrimary,
                    contentColor = PetalOnPrimary
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Create pair code", style = MaterialTheme.typography.labelLarge)
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = joinCode,
                    onValueChange = { input -> joinCode = PairCode.normalize(input) },
                    singleLine = true,
                    label = { Text("Pair code") },
                    textStyle = MaterialTheme.typography.bodyMedium,
                    keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Ascii),
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                OutlinedButton(
                    onClick = { onJoinPairCode(joinCode) },
                    enabled = joinCode.length == 6 && !state.loading,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Join", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

/* ------------------------------------------------------ wallpaper card */

@Composable
private fun PetalWallpaperCard(
    partner: DeviceSnapshot?,
    me: DeviceSnapshot?,
    viewMode: ViewMode,
    onChangeWallpaper: () -> Unit,
    onDownloadWallpaper: () -> Unit,
    modifier: Modifier = Modifier
) {
    val device = if (viewMode == ViewMode.PARTNER) partner else me
    val label = device?.displayName?.takeIf { it.isNotBlank() }
        ?: if (viewMode == ViewMode.PARTNER) "Partner" else "My phone"
    val wallpaperUrl = device?.wallpaperUrl
    val caption = if (viewMode == ViewMode.PARTNER) "Partner's Live Screen" else "My Live Screen"
    var preview by remember { mutableStateOf(false) }
    // Wallpapers can be private, so the preview stays hidden until the user explicitly asks.
    var isWallpaperVisible by rememberSaveable { mutableStateOf(false) }

    PetalCard(modifier = modifier) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Live Wallpaper",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = PetalOnSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(PetalPrimary.copy(alpha = 0.14f))
                        .border(1.dp, PetalPrimary.copy(alpha = 0.32f), RoundedCornerShape(50))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (device?.isOnline == true) "LIVE" else "PAUSED",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        ),
                        color = if (device?.isOnline == true) PetalEmerald else PetalOnSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (isWallpaperVisible) {
                WallpaperPreview(
                    wallpaperUrl = wallpaperUrl,
                    label = label,
                    caption = caption,
                    device = device,
                    onClick = { if (!wallpaperUrl.isNullOrBlank()) preview = true }
                )

                Spacer(modifier = Modifier.height(14.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onChangeWallpaper,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = PetalPrimary,
                            contentColor = PetalOnPrimary
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Wallpaper,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = wallpaperActionLabel(viewMode),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = { isWallpaperVisible = false },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.height(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VisibilityOff,
                            contentDescription = null,
                            tint = PetalSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Hide",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1
                        )
                    }
                    OutlinedButton(
                        onClick = onDownloadWallpaper,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.height(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudDownload,
                            contentDescription = null,
                            tint = PetalSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Save",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1
                        )
                    }
                }
            } else {
                WallpaperHidden(
                    onShow = { isWallpaperVisible = true }
                )

                Spacer(modifier = Modifier.height(14.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onChangeWallpaper,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = PetalPrimary,
                            contentColor = PetalOnPrimary
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Wallpaper,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = wallpaperActionLabel(viewMode),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Button(
                        onClick = { isWallpaperVisible = true },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = PetalPrimary.copy(alpha = 0.18f),
                            contentColor = PetalSecondary
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.height(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Visibility,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Show Wallpaper",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }

    if (preview && !wallpaperUrl.isNullOrBlank()) {
        Dialog(
            onDismissRequest = { preview = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.94f))
                    .clickable { preview = false },
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = wallpaperUrl,
                    contentDescription = "$label wallpaper preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp)
                )
                IconButton(
                    onClick = { preview = false },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(18.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close preview",
                        tint = Color.White
                    )
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 28.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.45f))
                        .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = caption,
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White
                    )
                }
            }
        }
    }
}

private fun wallpaperActionLabel(viewMode: ViewMode): String =
    if (viewMode == ViewMode.PARTNER) "Push Wallpaper" else "Set My Wallpaper"

/** Frosted placeholder shown while the wallpaper preview is hidden. */
@Composable
private fun WallpaperHidden(onShow: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(178.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.verticalGradient(listOf(PetalCardTop, PetalCardBottom)))
            .border(1.dp, PetalHairline.copy(alpha = 0.7f), RoundedCornerShape(22.dp))
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(PetalPrimary.copy(alpha = 0.14f))
                    .border(1.dp, PetalPrimary.copy(alpha = 0.28f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.VisibilityOff,
                    contentDescription = null,
                    tint = PetalSecondary,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Wallpaper hidden for privacy",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.SemiBold
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = "Only you decide when it appears",
                style = MaterialTheme.typography.labelSmall,
                color = PetalOnSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = onShow,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = PetalPrimary.copy(alpha = 0.18f),
                    contentColor = PetalSecondary
                ),
                shape = RoundedCornerShape(50),
                modifier = Modifier.height(38.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Visibility,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Show Wallpaper",
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1
                )
            }
        }
    }
}

/** 9:15 portrait wallpaper with a frosted caption pill and tap-to-expand preview. */
@Composable
private fun WallpaperPreview(
    wallpaperUrl: String?,
    label: String,
    caption: String,
    device: DeviceSnapshot?,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(9f / 15f)
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.verticalGradient(listOf(PetalCardTop, PetalCardBottom)))
            .border(1.dp, PetalHairline.copy(alpha = 0.7f), RoundedCornerShape(22.dp))
            .clickable(enabled = !wallpaperUrl.isNullOrBlank(), onClick = onClick)
    ) {
        if (!wallpaperUrl.isNullOrBlank()) {
            AsyncImage(
                model = wallpaperUrl,
                contentDescription = "$label wallpaper",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Wallpaper,
                    contentDescription = null,
                    tint = PetalSecondary.copy(alpha = 0.7f),
                    modifier = Modifier.size(34.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "No wallpaper shared yet",
                    style = MaterialTheme.typography.labelSmall,
                    color = PetalOnSurfaceVariant
                )
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 14.dp)
                .clip(RoundedCornerShape(50))
                .background(Color.Black.copy(alpha = 0.38f))
                .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
                .padding(horizontal = 14.dp, vertical = 7.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(
                    color = if (device?.isOnline == true) PetalEmerald else PetalOnSurfaceVariant,
                    size = 7
                )
                Spacer(modifier = Modifier.width(7.dp))
                Text(
                    text = caption,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = Color.White
                )
            }
        }

        if (device != null) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.34f))
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${device.batteryLevel}%",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = Color.White
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = TimeUtils.relativeTime(device.lastSeen).ifBlank { "now" },
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.75f)
                )
            }
        }
    }
}

@Composable
private fun PetalMetaRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = PetalOnSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/* ------------------------------------------------------- top apps card */

@Composable
private fun PetalTopAppsCard(
    apps: List<AppUsageEntry>,
    owner: String,
    modifier: Modifier = Modifier
) {
    val visible = apps.sortedByDescending { it.minutes }.take(5)
    val maxMinutes = visible.firstOrNull()?.minutes?.coerceAtLeast(1) ?: 1

    PetalCard(modifier = modifier) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Top Apps",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = owner,
                        style = MaterialTheme.typography.labelSmall,
                        color = PetalOnSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "TODAY",
                    style = MaterialTheme.typography.labelSmall.copy(
                        letterSpacing = 1.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = PetalSecondary
                )
            }
            Spacer(modifier = Modifier.height(14.dp))

            if (visible.isEmpty()) {
                Text(
                    text = "No usage data yet",
                    style = MaterialTheme.typography.bodySmall,
                    color = PetalOnSurfaceVariant
                )
            } else {
                visible.forEachIndexed { index, app ->
                    if (index > 0) Spacer(modifier = Modifier.height(14.dp))
                    val fraction by animateFloatAsState(
                        targetValue = (app.minutes.toFloat() / maxMinutes.toFloat())
                            .coerceIn(0f, 1f),
                        animationSpec = tween(durationMillis = 650 + index * 90),
                        label = "appBar$index"
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .background(
                                    Brush.verticalGradient(
                                        listOf(
                                            PetalPrimary.copy(alpha = 0.30f),
                                            PetalRoseDeep.copy(alpha = 0.16f)
                                        )
                                    )
                                )
                                .border(
                                    1.dp,
                                    PetalPrimary.copy(alpha = 0.28f),
                                    RoundedCornerShape(13.dp)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = app.appName.firstOrNull()?.uppercaseChar()?.toString() ?: "A",
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = FontWeight.Bold
                                ),
                                color = PetalSecondary
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = app.appName,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(5.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(PetalHairline.copy(alpha = 0.4f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(fraction)
                                        .height(5.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(
                                            Brush.horizontalGradient(
                                                listOf(PetalRoseDeep, PetalPrimary, PetalBlush)
                                            )
                                        )
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Text(
                            text = formatDuration(app.minutes),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum"
                            ),
                            color = PetalOnSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

private fun formatDuration(minutes: Int): String {
    val hours = minutes / 60
    val mins = minutes % 60
    return when {
        hours > 0 && mins > 0 -> "${hours}h ${mins}m"
        hours > 0 -> "${hours}h"
        else -> "${mins}m"
    }
}

/* -------------------------------------------------------------- activity */

@Composable
private fun ActivityTab(
    state: HomeUiState,
    onFilterChange: (ActivityFilter) -> Unit,
    onRefresh: () -> Unit
) {
    val filtered = state.activity.filter { state.filter.matches(it.type) }
    val counts = remember(state.activity) {
        ActivityFilter.entries.associateWith { filter ->
            state.activity.count { filter.matches(it.type) }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "activity-header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Activity",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${filtered.size} moments shared with you",
                        style = MaterialTheme.typography.labelSmall,
                        color = PetalOnSurfaceVariant
                    )
                }
                IconButton(onClick = onRefresh, modifier = Modifier.size(38.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh activity",
                        tint = PetalOnSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        item(key = "filters") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ActivityFilter.entries.forEach { filter ->
                    PetalChip(
                        text = filter.label,
                        count = counts[filter] ?: 0,
                        selected = state.filter == filter,
                        accent = filter.petalAccent(),
                        onClick = { onFilterChange(filter) }
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item(key = "empty") {
                PetalCard(modifier = Modifier.padding(horizontal = 20.dp)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Notifications,
                            contentDescription = null,
                            tint = PetalSecondary.copy(alpha = 0.6f),
                            modifier = Modifier.size(26.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Nothing shared yet",
                            style = MaterialTheme.typography.bodySmall,
                            color = PetalOnSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(
                items = filtered,
                key = { "${it.id}-${it.timestamp}-${it.title}" }
            ) { item ->
                Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                    ActivityFeedRow(item)
                }
            }
        }
    }
}

@Composable
private fun PetalChip(
    text: String,
    count: Int,
    selected: Boolean,
    accent: Color?,
    onClick: () -> Unit
) {
    val background = if (selected) (accent ?: PetalPrimary) else PetalSurfaceVariant
    val foreground = if (selected) PetalOnPrimary else PetalOnSurfaceVariant

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(background)
            .border(
                width = 1.dp,
                color = if (selected) Color.Transparent else PetalHairline.copy(alpha = 0.55f),
                shape = RoundedCornerShape(50)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = foreground,
                maxLines = 1
            )
            if (count > 0) {
                Spacer(modifier = Modifier.width(5.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (selected) Color.White.copy(alpha = 0.22f)
                            else (accent ?: PetalPrimary).copy(alpha = 0.16f)
                        )
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = if (count > 99) "99+" else count.toString(),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFeatureSettings = "tnum",
                            fontWeight = FontWeight.Bold
                        ),
                        color = if (selected) Color.White else (accent ?: PetalPrimary)
                    )
                }
            }
        }
    }
}

private fun ActivityFilter.petalAccent(): Color? = when (this) {
    ActivityFilter.ALL -> null
    ActivityFilter.NOTIFICATIONS -> PetalNotification
    ActivityFilter.CALLS -> PetalCall
    ActivityFilter.SMS -> PetalSms
}

/* ------------------------------------------------------------ primitives */

@Composable
private fun PetalCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.verticalGradient(listOf(PetalCardTop, PetalCardBottom)))
            .border(1.dp, PetalHairline.copy(alpha = 0.65f), RoundedCornerShape(22.dp))
    ) {
        content()
    }
}
