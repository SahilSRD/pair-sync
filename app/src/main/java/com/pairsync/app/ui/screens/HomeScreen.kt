package com.pairsync.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.pairsync.app.data.model.ActivityFilter
import com.pairsync.app.data.model.ViewMode
import com.pairsync.app.ui.HomeUiState
import com.pairsync.app.ui.components.ActivityFeedRow
import com.pairsync.app.ui.components.CompactCard
import com.pairsync.app.ui.components.CompactChip
import com.pairsync.app.ui.components.CompactTopBar
import com.pairsync.app.ui.components.SectionTitle
import com.pairsync.app.ui.components.SegmentedToggle
import com.pairsync.app.ui.components.ThinDivider
import com.pairsync.app.ui.components.TopAppsStrip
import com.pairsync.app.ui.components.WallpaperCard
import com.pairsync.app.ui.theme.CallGreen
import com.pairsync.app.ui.theme.NotificationBlue
import com.pairsync.app.ui.theme.SmsViolet
import com.pairsync.app.util.PairCode
import com.pairsync.app.util.TimeUtils

/**
 * Main dashboard. It renders the partner and the own device side by side with the shared
 * activity feed.
 */
@Composable
fun HomeScreen(
    state: HomeUiState,
    onViewModeChange: (ViewMode) -> Unit,
    onFilterChange: (ActivityFilter) -> Unit,
    onChangeWallpaper: () -> Unit,
    onDownloadWallpaper: () -> Unit,
    onOpenControls: () -> Unit,
    onCreatePairCode: () -> Unit,
    onJoinPairCode: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val partner = state.partner
    val viewMode = state.viewMode
    val shownDevice = if (viewMode == ViewMode.PARTNER) partner else state.me
    val filteredActivity = state.activity.filter { state.filter.matches(it.type) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        item(key = "topbar") {
            CompactTopBar(
                title = shownDevice?.displayName?.takeIf { it.isNotBlank() }
                    ?: if (viewMode == ViewMode.PARTNER) "Partner" else "My phone",
                subtitle = when {
                    !state.configured -> "Supabase is not configured"
                    partner == null -> "Not paired yet"
                    partner.isOnline -> TimeUtils.lastSeenLabel(partner.lastSeen)
                    else -> TimeUtils.lastSeenLabel(partner.lastSeen)
                },
                batteryLevel = shownDevice?.batteryLevel ?: 0,
                isCharging = shownDevice?.isCharging ?: false,
                isOnline = partner?.isOnline == true,
                onControlsClick = onOpenControls
            )
        }

        if (!state.configured) {
            item(key = "config-warning") {
                CompactCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
                    Text(
                        text = "Supabase credentials are missing. Rebuild with SUPABASE_URL and SUPABASE_ANON_KEY to enable syncing.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }

        if (state.pairCode == null) {
            item(key = "pairing") {
                PairingPanel(
                    state = state,
                    onCreatePairCode = onCreatePairCode,
                    onJoinPairCode = onJoinPairCode
                )
            }
            return@LazyColumn
        }

        item(key = "switcher") {
            SegmentedToggle(
                options = ViewMode.entries.toList(),
                selected = viewMode,
                label = { it.label },
                onSelect = onViewModeChange
            )
        }

        item(key = "wallpaper") {
            WallpaperCard(
                partner = partner,
                me = state.me,
                viewMode = viewMode,
                onChangeWallpaper = onChangeWallpaper,
                onDownload = onDownloadWallpaper,
                modifier = Modifier.padding(horizontal = 10.dp)
            )
        }

        item(key = "apps-title") {
            SectionTitle(
                text = "Top apps today",
                trailing = if (viewMode == ViewMode.PARTNER) partner?.displayName else state.me?.displayName
            )
        }

        item(key = "apps") {
            TopAppsStrip(apps = shownDevice?.topApps.orEmpty())
        }

        item(key = "feed-title") {
            SectionTitle(
                text = "Activity",
                trailing = "${filteredActivity.size} items"
            )
        }

        item(key = "filters") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ActivityFilter.entries.forEach { filter ->
                    CompactChip(
                        text = filter.label,
                        selected = state.filter == filter,
                        accent = filter.accent(),
                        onClick = { onFilterChange(filter) }
                    )
                }
            }
        }

        if (filteredActivity.isEmpty()) {
            item(key = "empty") {
                Text(
                    text = "Nothing shared yet",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 14.dp)
                )
            }
        } else {
            items(
                items = filteredActivity,
                key = { "${it.id}-${it.timestamp}-${it.title}" }
            ) { item ->
                ActivityFeedRow(item)
            }
        }
    }
}

@Composable
private fun PairingPanel(
    state: HomeUiState,
    onCreatePairCode: () -> Unit,
    onJoinPairCode: (String) -> Unit
) {
    var joinCode by remember { mutableStateOf("") }

    CompactCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(text = "Pair your phones", style = MaterialTheme.typography.titleSmall)
            Text(
                text = "Create a code for your partner or enter theirs.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = onCreatePairCode,
                enabled = !state.loading,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Create pair code", style = MaterialTheme.typography.labelLarge)
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = joinCode,
                    onValueChange = { input -> joinCode = PairCode.normalize(input) },
                    singleLine = true,
                    label = { Text("Pair code") },
                    textStyle = MaterialTheme.typography.bodyMedium,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                OutlinedButton(
                    onClick = { onJoinPairCode(joinCode) },
                    enabled = joinCode.length == 6 && !state.loading
                ) {
                    Text("Join", style = MaterialTheme.typography.labelMedium)
                }
            }
            if (state.loading) {
                Spacer(modifier = Modifier.height(8.dp))
                CircularProgressIndicator(
                    modifier = Modifier.height(18.dp).width(18.dp),
                    strokeWidth = 2.dp
                )
            }
            if (state.lastSyncError != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = state.lastSyncError,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            ThinDivider(modifier = Modifier.padding(top = 10.dp))
            Text(
                text = "Pair code: ${state.pairCode ?: "-"}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}

private fun ActivityFilter.accent() = when (this) {
    ActivityFilter.ALL -> null
    ActivityFilter.NOTIFICATIONS -> NotificationBlue
    ActivityFilter.CALLS -> CallGreen
    ActivityFilter.SMS -> SmsViolet
}
