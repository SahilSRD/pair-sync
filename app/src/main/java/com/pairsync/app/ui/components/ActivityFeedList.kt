package com.pairsync.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pairsync.app.data.model.ActivityItem
import com.pairsync.app.data.model.ActivityType
import com.pairsync.app.ui.theme.CallGreen
import com.pairsync.app.ui.theme.NotificationBlue
import com.pairsync.app.ui.theme.SmsViolet
import com.pairsync.app.util.TimeUtils

/** Dense activity feed rows with a coloured type badge. */
@Composable
fun ActivityFeedList(
    items: List<ActivityItem>,
    modifier: Modifier = Modifier,
    emptyLabel: String = "Nothing shared yet"
) {
    if (items.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .padding(vertical = 18.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = emptyLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        items(items, key = { it.id }) { item ->
            ActivityFeedRow(item)
        }
    }
}

/** A single feed row; reused by the dashboard which renders the feed inside its own list. */
@Composable
fun ActivityFeedRow(item: ActivityItem) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(badgeColor(item.type).copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = badgeIcon(item.type),
                contentDescription = item.type.label,
                tint = badgeColor(item.type),
                modifier = Modifier.size(13.dp)
            )
        }
        Column(modifier = Modifier.padding(start = 8.dp).weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                HSpace(6)
                Text(
                    text = TimeUtils.relativeTime(item.timestamp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (item.body.isNotBlank()) {
                Text(
                    text = item.body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = item.ownerName,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                maxLines = 1
            )
        }
    }
}

private fun badgeColor(type: ActivityType): Color = when (type) {
    ActivityType.NOTIFICATION -> NotificationBlue
    ActivityType.CALL -> CallGreen
    ActivityType.SMS -> SmsViolet
}

private fun badgeIcon(type: ActivityType): ImageVector = when (type) {
    ActivityType.NOTIFICATION -> Icons.Rounded.Notifications
    ActivityType.CALL -> Icons.Rounded.Call
    ActivityType.SMS -> Icons.Rounded.Chat
}
