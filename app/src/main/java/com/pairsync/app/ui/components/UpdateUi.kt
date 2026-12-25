package com.pairsync.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pairsync.app.BuildConfig
import com.pairsync.app.ui.theme.PetalCardBottom
import com.pairsync.app.ui.theme.PetalCardTop
import com.pairsync.app.ui.theme.PetalHairline
import com.pairsync.app.ui.theme.PetalOnPrimary
import com.pairsync.app.ui.theme.PetalOnSurfaceVariant
import com.pairsync.app.ui.theme.PetalPrimary
import com.pairsync.app.ui.theme.PetalSecondary
import com.pairsync.app.update.InAppUpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Compose state holder for the in-app updater, shared by the dashboard and Controls. */
@Stable
class UpdateController internal constructor(
    context: android.content.Context,
    private val scope: CoroutineScope
) {
    private val manager = InAppUpdateManager(context)

    var update by mutableStateOf<InAppUpdateManager.UpdateInfo?>(null)
        private set
    var checking by mutableStateOf(false)
        private set
    var downloading by mutableStateOf(false)
        private set
    var progress by mutableStateOf(0)
        private set
    var status by mutableStateOf<String?>(null)
        private set
    var dismissed by mutableStateOf(false)
        private set
    var expanded by mutableStateOf(false)
        private set

    fun check(silent: Boolean = false) {
        if (checking || downloading) return
        checking = true
        status = null
        scope.launch {
            val result = runCatching { manager.checkForUpdate() }
            checking = false
            result.onSuccess { info ->
                if (info != null) {
                    update = info
                    dismissed = false
                    status = null
                } else {
                    update = null
                    // Surface an explicit confirmation so "nothing happened" is never ambiguous.
                    status = "You're on the latest version (v${BuildConfig.VERSION_NAME})"
                }
            }.onFailure { error ->
                update = null
                status = "Update check failed: ${error.message ?: "network error"}"
                if (!silent) status = "Couldn't reach GitHub. Tap Check to retry."
            }
        }
    }

    fun dismiss() {
        dismissed = true
    }

    fun toggleExpanded() {
        expanded = !expanded
    }

    fun downloadAndInstall() {
        val info = update ?: return
        if (downloading) return
        downloading = true
        progress = if (manager.canInstallPackages()) 0 else progress
        status = null
        scope.launch {
            val file = runCatching {
                manager.downloadUpdate(info) { percent -> progress = percent.coerceAtLeast(0) }
            }.getOrNull()
            downloading = false
            if (file == null) {
                status = "Download failed. Check your connection and try again."
                return@launch
            }
            if (!manager.install(file)) {
                status = "Allow PairSync to install unknown apps, then tap Install again."
            } else {
                status = "Opening the installer…"
            }
        }
    }
}

/** Remembers an [UpdateController]. [autoCheck] runs one silent check when first composed. */
@Composable
fun rememberUpdateController(autoCheck: Boolean = true): UpdateController {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val controller = remember { UpdateController(context.applicationContext, scope) }
    LaunchedEffect(autoCheck) {
        if (autoCheck) controller.check(silent = true)
    }
    return controller
}

/**
 * Rose-accented velvet banner shown above the dashboard when a newer GitHub release exists.
 */
@Composable
fun UpdateBanner(
    controller: UpdateController = rememberUpdateController(autoCheck = true),
    modifier: Modifier = Modifier
) {
    val update = controller.update
    if (update == null || controller.dismissed) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.verticalGradient(listOf(PetalCardTop, PetalCardBottom)))
            .border(1.dp, PetalPrimary.copy(alpha = 0.45f), RoundedCornerShape(22.dp))
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(PetalPrimary.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.SystemUpdateAlt,
                    contentDescription = null,
                    tint = PetalSecondary,
                    modifier = Modifier.size(19.dp)
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Update Available (v${update.version})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "A fresh PairSync build is ready",
                    style = MaterialTheme.typography.labelSmall,
                    color = PetalOnSurfaceVariant
                )
            }
            IconButton(onClick = controller::dismiss, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Dismiss update",
                    tint = PetalOnSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (update.notes.isNotBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = update.notes,
                style = MaterialTheme.typography.bodySmall,
                color = PetalOnSurfaceVariant,
                maxLines = if (controller.expanded) 20 else 3,
                overflow = TextOverflow.Ellipsis
            )
            TextButton(
                onClick = controller::toggleExpanded,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
            ) {
                Text(
                    text = if (controller.expanded) "Show less" else "Release notes",
                    style = MaterialTheme.typography.labelSmall,
                    color = PetalSecondary
                )
            }
        }

        if (controller.downloading) {
            Spacer(modifier = Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { controller.progress / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(50)),
                color = PetalPrimary,
                trackColor = PetalHairline.copy(alpha = 0.5f)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Downloading ${controller.progress}%",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFeatureSettings = "tnum"
                ),
                color = PetalSecondary
            )
        }

        if (controller.status != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = controller.status.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = PetalSecondary
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = controller::downloadAndInstall,
                enabled = !controller.downloading,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = PetalPrimary,
                    contentColor = PetalOnPrimary
                ),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (controller.downloading) "Downloading…" else "Download & Install",
                    style = MaterialTheme.typography.labelMedium
                )
            }
            OutlinedButton(
                onClick = controller::dismiss,
                shape = RoundedCornerShape(14.dp),
                enabled = !controller.downloading
            ) {
                Text("Later", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/**
 * Compact "Check for Updates" control for the Controls screen.
 */
@Composable
fun UpdateSettingsRow(
    controller: UpdateController = rememberUpdateController(autoCheck = true),
    onVersionTap: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "In-app updates",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                val versionModifier = if (onVersionTap != null) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onVersionTap
                    )
                } else {
                    Modifier
                }
                Text(
                    text = controller.update?.let { "v${it.version} is available" }
                        ?: controller.status
                        ?: "Installed v${BuildConfig.VERSION_NAME} · checked against signed GitHub releases",
                    style = MaterialTheme.typography.labelSmall,
                    color = PetalOnSurfaceVariant,
                    modifier = versionModifier
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            OutlinedButton(
                onClick = { controller.check(silent = false) },
                enabled = !controller.checking && !controller.downloading,
                shape = RoundedCornerShape(14.dp)
            ) {
                if (controller.checking) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = PetalSecondary
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp)
                    )
                }
                Spacer(modifier = Modifier.width(5.dp))
                Text("Check", style = MaterialTheme.typography.labelSmall)
            }
        }

        val update = controller.update
        if (update != null) {
            Spacer(modifier = Modifier.height(8.dp))
            if (controller.downloading) {
                LinearProgressIndicator(
                    progress = { controller.progress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(50)),
                    color = PetalPrimary,
                    trackColor = PetalHairline.copy(alpha = 0.5f)
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Downloading ${controller.progress}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = PetalSecondary
                )
            } else {
                Button(
                    onClick = controller::downloadAndInstall,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PetalPrimary,
                        contentColor = PetalOnPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Download & Install v${update.version}",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
            if (controller.status != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = controller.status.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = PetalSecondary
                )
            }
        }
    }
}
