package com.pairsync.app.ui.screens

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
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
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
import coil.compose.AsyncImage
import com.pairsync.app.data.model.ActivityFilter
import com.pairsync.app.data.model.AppUsageEntry
import com.pairsync.app.data.model.DeviceSnapshot
import com.pairsync.app.data.model.ViewMode
import com.pairsync.app.data.remote.ChatMessageRow
import com.pairsync.app.service.InitialActivitySync
import com.pairsync.app.ui.HomeUiState
import com.pairsync.app.ui.components.ActivityFeedRow
import com.pairsync.app.ui.components.SegmentedToggle
import com.pairsync.app.ui.components.StatusDot
import com.pairsync.app.ui.theme.PetalCall
import com.pairsync.app.ui.theme.PetalNotification
import com.pairsync.app.ui.theme.PetalOffline
import com.pairsync.app.ui.theme.PetalOnline
import com.pairsync.app.ui.theme.PetalOnPrimary
import com.pairsync.app.ui.theme.PetalOnSurfaceVariant
import com.pairsync.app.ui.theme.PetalOutline
import com.pairsync.app.ui.theme.PetalOutlineVariant
import com.pairsync.app.ui.theme.PetalPrimary
import com.pairsync.app.ui.theme.PetalSecondary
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

    // Push recent calls/texts on first open so the partner sees existing history immediately.
    LaunchedEffect(state.pairCode) {
        if (!state.pairCode.isNullOrBlank()) {
            InitialActivitySync.sync(context.applicationContext)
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
                    errorMessage = chatError,
                    onDismissError = onDismissChatError,
                    onSendMessage = onSendMessage
                )

                DashboardTab.Activity -> ActivityTab(
                    state = state,
                    onFilterChange = onFilterChange,
                    onRefresh = onRefresh
                )
            }
        }

        PetalBottomBar(
            selected = tab,
            unreadChatCount = unreadChatCount,
            onSelect = onTabChange
        )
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
                .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp)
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
            .background(PetalSurface)
            .border(
                width = 1.dp,
                color = PetalOutline,
                shape = RoundedCornerShape(topStart = 0.dp, topEnd = 0.dp, bottomStart = 0.dp, bottomEnd = 0.dp)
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
        contentPadding = PaddingValues(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!state.configured) {
            item(key = "config") {
                PetalCard(modifier = Modifier.padding(horizontal = 16.dp)) {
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

        item(key = "switcher") {
            Box(modifier = Modifier.padding(horizontal = 16.dp)) {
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
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }

        item(key = "apps") {
            PetalTopAppsCard(
                apps = shownDevice?.topApps.orEmpty(),
                owner = shownDevice?.displayName?.takeIf { it.isNotBlank() }
                    ?: if (viewMode == ViewMode.PARTNER) "Partner" else "My phone",
                modifier = Modifier.padding(horizontal = 16.dp)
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

    PetalCard(modifier = modifier) {
        Row(
            modifier = Modifier
                .padding(16.dp)
                .height(210.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(9f / 14f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(PetalSurfaceVariant)
                    .border(1.dp, PetalOutline, RoundedCornerShape(16.dp))
            ) {
                if (!device?.wallpaperUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = device?.wallpaperUrl,
                        contentDescription = "$label wallpaper",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(46.dp)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                            )
                        )
                )
                Text(
                    text = "Current Wallpaper",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 10.dp, bottom = 8.dp)
                )
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(6.dp))
                PetalMetaRow("Battery", "${device?.batteryLevel ?: 0}%")
                PetalMetaRow(
                    "Charging",
                    if (device?.isCharging == true) "Yes" else "No"
                )
                PetalMetaRow(
                    "Last synced",
                    device?.lastSeen?.let { TimeUtils.relativeTime(it) }?.takeIf { it.isNotBlank() }
                        ?: "never"
                )

                Spacer(modifier = Modifier.weight(1f, fill = true))

                Button(
                    onClick = onChangeWallpaper,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PetalPrimary,
                        contentColor = PetalOnPrimary
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(38.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Wallpaper,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (viewMode == ViewMode.PARTNER) {
                            "Change Wallpaper"
                        } else {
                            "Set My Wallpaper"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onDownloadWallpaper,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(38.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CloudDownload,
                        contentDescription = null,
                        tint = PetalSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Save to Gallery",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                }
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
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Top Apps",
                    style = MaterialTheme.typography.titleSmall,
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
            Spacer(modifier = Modifier.height(10.dp))

            if (visible.isEmpty()) {
                Text(
                    text = "No usage data yet",
                    style = MaterialTheme.typography.bodySmall,
                    color = PetalOnSurfaceVariant
                )
            } else {
                visible.forEachIndexed { index, app ->
                    if (index > 0) Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = app.appName,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = formatDuration(app.minutes),
                            style = MaterialTheme.typography.labelSmall,
                            color = PetalOnSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(5.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(PetalOutlineVariant)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(app.minutes.toFloat() / maxMinutes.toFloat())
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(50))
                                .background(PetalSecondary)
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

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        item(key = "activity-header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Activity",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${filtered.size} items shared with you",
                        style = MaterialTheme.typography.labelSmall,
                        color = PetalOnSurfaceVariant
                    )
                }
                IconButton(onClick = onRefresh, modifier = Modifier.size(36.dp)) {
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
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ActivityFilter.entries.forEach { filter ->
                    PetalChip(
                        text = filter.label,
                        selected = state.filter == filter,
                        accent = filter.petalAccent(),
                        onClick = { onFilterChange(filter) }
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item(key = "empty") {
                Text(
                    text = "Nothing shared yet",
                    style = MaterialTheme.typography.bodySmall,
                    color = PetalOnSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp)
                )
            }
        } else {
            items(
                items = filtered,
                key = { "${it.id}-${it.timestamp}-${it.title}" }
            ) { item ->
                Box(modifier = Modifier.padding(horizontal = 12.dp)) {
                    ActivityFeedRow(item)
                }
            }
        }
    }
}

@Composable
private fun PetalChip(
    text: String,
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
                color = if (selected) Color.Transparent else PetalOutline,
                shape = RoundedCornerShape(50)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = foreground,
            maxLines = 1
        )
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
            .clip(RoundedCornerShape(16.dp))
            .background(PetalSurface)
            .border(1.dp, PetalOutline, RoundedCornerShape(16.dp))
    ) {
        content()
    }
}
