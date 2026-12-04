package com.pairsync.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.pairsync.app.data.model.DeviceSnapshot
import com.pairsync.app.data.model.ViewMode

/**
 * Compact wallpaper card showing the partner and the own wallpaper side by side together with
 * the change and save actions.
 */
@Composable
fun WallpaperCard(
    partner: DeviceSnapshot?,
    me: DeviceSnapshot?,
    viewMode: ViewMode,
    onChangeWallpaper: () -> Unit,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier
) {
    val primary = if (viewMode == ViewMode.PARTNER) partner else me
    val secondary = if (viewMode == ViewMode.PARTNER) me else partner
    val primaryLabel = if (viewMode == ViewMode.PARTNER) {
        partner?.displayName?.takeIf { it.isNotBlank() } ?: "Partner"
    } else {
        me?.displayName?.takeIf { it.isNotBlank() } ?: "My phone"
    }
    val secondaryLabel = if (viewMode == ViewMode.PARTNER) {
        me?.displayName?.takeIf { it.isNotBlank() } ?: "My phone"
    } else {
        partner?.displayName?.takeIf { it.isNotBlank() } ?: "Partner"
    }

    CompactCard(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                WallpaperThumbnail(
                    url = primary?.wallpaperUrl,
                    label = primaryLabel,
                    battery = primary?.batteryLevel ?: 0,
                    modifier = Modifier.size(width = 112.dp, height = 74.dp)
                )
                HSpace(8)
                WallpaperThumbnail(
                    url = secondary?.wallpaperUrl,
                    label = secondaryLabel,
                    battery = secondary?.batteryLevel ?: 0,
                    modifier = Modifier.size(width = 76.dp, height = 52.dp)
                )
                HSpace(8)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = primaryLabel,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (primary?.wallpaperUrl.isNullOrBlank()) {
                            "No wallpaper yet"
                        } else {
                            "Wallpaper synced"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                    Text(
                        text = "$secondaryLabel · ${secondary?.batteryLevel ?: 0}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Button(
                    onClick = onChangeWallpaper,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    modifier = Modifier.weight(1f).height(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Wallpaper,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp)
                    )
                    HSpace(5)
                    Text(
                        text = if (viewMode == ViewMode.PARTNER) {
                            "Set Partner's Wallpaper"
                        } else {
                            "Change My Wallpaper"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onDownload,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CloudDownload,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp)
                    )
                    HSpace(5)
                    Text(text = "Save", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun WallpaperThumbnail(
    url: String?,
    label: String,
    battery: Int,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            if (!url.isNullOrBlank()) {
                AsyncImage(
                    model = url,
                    contentDescription = "$label wallpaper",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp)
        )
        Text(
            text = "$battery%",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}
