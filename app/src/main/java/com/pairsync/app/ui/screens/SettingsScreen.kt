package com.pairsync.app.ui.screens

import android.Manifest
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.pairsync.app.data.local.SharingSettings
import com.pairsync.app.ui.HomeUiState
import com.pairsync.app.ui.components.CompactCard
import com.pairsync.app.ui.components.PermissionChecklist
import com.pairsync.app.ui.components.PermissionEntry
import com.pairsync.app.ui.components.SectionTitle
import com.pairsync.app.ui.components.ThinDivider
import com.pairsync.app.ui.components.UpdateController
import com.pairsync.app.ui.components.UpdateSettingsRow
import com.pairsync.app.util.PermissionUtils

/**
 * Controls screen: pair code copy/share, notification preferences, sharing switches, PIN
 * management, unpairing, shared update controller (with stealth 7-tap version trigger), and the
 * Android permission checklist.
 */
@Composable
fun SettingsScreen(
    settings: SharingSettings,
    state: HomeUiState,
    updateController: UpdateController,
    isSecretFeatureConfigured: Boolean,
    onSecretTriggerUnlocked: () -> Unit,
    onMutedChange: (Boolean) -> Unit,
    onShareNotificationsChange: (Boolean) -> Unit,
    onShareCallsChange: (Boolean) -> Unit,
    onShareSmsChange: (Boolean) -> Unit,
    onShareAppUsageChange: (Boolean) -> Unit,
    onRemoteWallpaperChange: (Boolean) -> Unit,
    onChangePin: (String, String) -> Boolean,
    onUnpair: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showPinDialog by remember { mutableStateOf(false) }
    var showUnpairDialog by remember { mutableStateOf(false) }
    var refreshToken by remember { mutableIntStateOf(0) }

    // Stealth 7-quick-tap detector on the version subtitle (no visual hint or ripple).
    var tapCount by remember { mutableIntStateOf(0) }
    var lastTapMs by remember { mutableLongStateOf(0L) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { refreshToken++ }

    val singlePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refreshToken++ }

    LifecycleResumeEffect(Unit) {
        refreshToken++
        onPauseOrDispose { }
    }

    BackHandler(onBack = onBack)

    Column(
        modifier = modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(start = 6.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.Rounded.ArrowBack,
                    contentDescription = "Back",
                    modifier = Modifier.size(22.dp)
                )
            }
            Text(text = "Controls", style = MaterialTheme.typography.titleMedium)
        }

        SectionTitle(text = "Pair")
        CompactCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = "Pair code", style = MaterialTheme.typography.labelLarge)
                        Text(
                            text = state.pairCode ?: "Not paired",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (!state.pairCode.isNullOrBlank()) {
                        IconButton(
                            onClick = {
                                copyPairCode(context, state.pairCode)
                                Toast.makeText(context, "Pair code copied", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "Copy pair code",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = { sharePairCode(context, state.pairCode) },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = "Share pair code",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
                ThinDivider(modifier = Modifier.padding(vertical = 4.dp))
                SettingRow(
                    title = "Partner",
                    description = state.partner?.displayName ?: "Waiting for a partner",
                    trailing = null
                )
            }
        }

        SectionTitle(text = "Notifications")
        CompactCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                ToggleRow(
                    title = "Silence PairSync alerts",
                    description = "Uses the minimal status channel and silences wallpaper update toasts",
                    checked = settings.mutedNotifications,
                    onCheckedChange = onMutedChange
                )
            }
        }

        SectionTitle(text = "Sharing")
        CompactCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                ToggleRow(
                    title = "Notifications",
                    description = "Share notifications from your apps",
                    checked = settings.shareNotifications,
                    onCheckedChange = onShareNotificationsChange
                )
                ToggleRow(
                    title = "Calls",
                    description = "Share incoming, outgoing and missed calls",
                    checked = settings.shareCalls,
                    onCheckedChange = onShareCallsChange
                )
                ToggleRow(
                    title = "SMS",
                    description = "Share incoming and sent text messages",
                    checked = settings.shareSms,
                    onCheckedChange = onShareSmsChange
                )
                ToggleRow(
                    title = "App usage",
                    description = "Share your daily screen time overview",
                    checked = settings.shareAppUsage,
                    onCheckedChange = onShareAppUsageChange
                )
                ToggleRow(
                    title = "Remote wallpaper control",
                    description = "Allow your partner to change your wallpaper",
                    checked = settings.allowRemoteWallpaperControl,
                    onCheckedChange = onRemoteWallpaperChange
                )
            }
        }

        SectionTitle(text = "Security")
        CompactCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Column(modifier = Modifier.padding(16.dp)) {
                if (state.pinUsingFallbackStorage) {
                    Text(
                        text = "Android Keystore is unavailable on this device; PIN hash is stored in private app storage.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(bottom = 10.dp)
                    )
                }
                OutlinedButton(
                    onClick = { showPinDialog = true },
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Text("Change PIN", style = MaterialTheme.typography.labelLarge)
                }
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = { showUnpairDialog = true },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    ),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Text("Unpair device", style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        SectionTitle(text = "App updates")
        CompactCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Column(modifier = Modifier.padding(16.dp)) {
                UpdateSettingsRow(
                    controller = updateController,
                    onVersionTap = {
                        if (!isSecretFeatureConfigured) return@UpdateSettingsRow
                        val now = System.currentTimeMillis()
                        if (now - lastTapMs > SECRET_TAP_RESET_MS) {
                            tapCount = 1
                        } else {
                            tapCount += 1
                        }
                        lastTapMs = now
                        if (tapCount >= SECRET_TAP_TARGET) {
                            tapCount = 0
                            lastTapMs = 0L
                            onSecretTriggerUnlocked()
                        }
                    }
                )
            }
        }

        SectionTitle(text = "Permissions")
        CompactCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            PermissionChecklist(
                entries = remember(refreshToken) {
                    listOf(
                        PermissionEntry(
                            title = "Notification access",
                            description = "Share notifications from other apps",
                            granted = PermissionUtils.hasNotificationAccess(context),
                            onAction = {
                                runCatching { context.startActivity(PermissionUtils.notificationAccessIntent()) }
                            }
                        ),
                        PermissionEntry(
                            title = "App usage access",
                            description = "Daily screen time overview",
                            granted = PermissionUtils.hasUsageAccess(context),
                            onAction = {
                                runCatching { context.startActivity(PermissionUtils.usageAccessIntent()) }
                            }
                        ),
                        PermissionEntry(
                            title = "Call logs & SMS",
                            description = "Runtime permissions for calls and messages",
                            granted = PermissionUtils.hasCallLogAccess(context) && PermissionUtils.hasSmsAccess(context),
                            actionLabel = "Grant",
                            onAction = { permissionLauncher.launch(PermissionUtils.ACTIVITY_RUNTIME_PERMISSIONS) }
                        ),
                        PermissionEntry(
                            title = "Contacts (optional)",
                            description = "Shows real contact names for calls and SMS",
                            granted = PermissionUtils.hasContactsAccess(context),
                            actionLabel = "Grant",
                            onAction = { singlePermissionLauncher.launch(Manifest.permission.READ_CONTACTS) }
                        ),
                        PermissionEntry(
                            title = "Photos & storage",
                            description = "Lets PairSync read and publish your live wallpaper",
                            granted = PermissionUtils.hasMediaImagesAccess(context),
                            actionLabel = "Grant",
                            onAction = { permissionLauncher.launch(PermissionUtils.mediaImagesPermissions()) }
                        ),
                        PermissionEntry(
                            title = "All Files Access (Wallpaper Sync)",
                            description = "Required on Android 11+ to read the live wallpaper",
                            granted = PermissionUtils.hasAllFilesAccess(),
                            onAction = {
                                runCatching { context.startActivity(PermissionUtils.allFilesAccessIntent(context)) }
                            }
                        ),
                        PermissionEntry(
                            title = "Ignore battery optimisations",
                            description = "Keeps the sync service alive",
                            granted = PermissionUtils.isIgnoringBatteryOptimizations(context),
                            onAction = {
                                runCatching { context.startActivity(PermissionUtils.ignoreBatteryOptimizationsIntent(context)) }
                            }
                        ),
                        PermissionEntry(
                            title = "Show PairSync alerts",
                            description = "Allows the sync status notification on Android 13+",
                            granted = PermissionUtils.hasPostNotifications(context),
                            actionLabel = "Grant",
                            onAction = {
                                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                                    singlePermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            }
                        )
                    )
                },
                tip = "If Notification or Usage access is greyed out on Android 13+, open App Info → 3-dot menu → Allow restricted settings."
            )
        }

        Spacer(modifier = Modifier.height(24.dp))
    }

    if (showPinDialog) {
        ChangePinDialog(
            onDismiss = { showPinDialog = false },
            onConfirm = { current, new ->
                val changed = onChangePin(current, new)
                if (changed) showPinDialog = false
                changed
            }
        )
    }

    if (showUnpairDialog) {
        AlertDialog(
            onDismissRequest = { showUnpairDialog = false },
            title = { Text("Unpair this device?", style = MaterialTheme.typography.titleSmall) },
            text = {
                Text(
                    text = "The pairing code stops working and all sharing between both phones is disabled.",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showUnpairDialog = false
                    onUnpair()
                }) {
                    Text("Unpair", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showUnpairDialog = false }) {
                    Text("Cancel", style = MaterialTheme.typography.labelMedium)
                }
            }
        )
    }
}

@Composable
private fun SettingRow(
    title: String,
    description: String,
    trailing: String?
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.labelLarge)
            Text(
                text = description,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (trailing != null) {
            Text(text = trailing, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(text = title, style = MaterialTheme.typography.labelLarge)
            Text(
                text = description,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
private fun ChangePinDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Boolean
) {
    var current by remember { mutableStateOf("") }
    var next by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Change PIN", style = MaterialTheme.typography.titleSmall) },
        text = {
            Column {
                OutlinedTextField(
                    value = current,
                    onValueChange = { current = it.filter { digit -> digit.isDigit() }.take(4) },
                    label = { Text("Current PIN") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedTextField(
                    value = next,
                    onValueChange = { next = it.filter { digit -> digit.isDigit() }.take(4) },
                    label = { Text("New PIN") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedTextField(
                    value = confirm,
                    onValueChange = { confirm = it.filter { digit -> digit.isDigit() }.take(4) },
                    label = { Text("Repeat new PIN") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
                if (error != null) {
                    Text(
                        text = error.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                when {
                    next.length != 4 -> error = "The new PIN needs 4 digits"
                    next != confirm -> error = "The PINs do not match"
                    !onConfirm(current, next) -> error = "The current PIN is wrong"
                    else -> error = null
                }
            }) {
                Text("Save", style = MaterialTheme.typography.labelMedium)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", style = MaterialTheme.typography.labelMedium)
            }
        }
    )
}

private const val SECRET_TAP_TARGET = 7
private const val SECRET_TAP_RESET_MS = 3_000L
