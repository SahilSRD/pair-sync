package com.pairsync.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.pairsync.app.ui.HomeUiState
import com.pairsync.app.ui.SetupStep
import com.pairsync.app.ui.components.CompactCard
import com.pairsync.app.ui.components.NumericKeypad
import com.pairsync.app.ui.components.PermissionChecklist
import com.pairsync.app.ui.components.PermissionEntry
import com.pairsync.app.ui.components.PinDots
import com.pairsync.app.util.PairCode
import com.pairsync.app.util.PermissionUtils

private const val RESTRICTED_SETTINGS_TIP =
    "If Notification or Usage access is greyed out on Android 13+, open App Info → 3-dot menu → Allow restricted settings."

/**
 * First launch wizard: display name, PIN creation, pairing and the one time permission setup.
 */
@Composable
fun SetupScreen(
    step: SetupStep,
    state: HomeUiState,
    onSaveDisplayName: (String) -> Unit,
    onCreatePin: (String) -> Boolean,
    onCreatePairCode: () -> Unit,
    onJoinPairCode: (String) -> Unit,
    onContinueToPin: () -> Unit,
    onContinueToPermissions: () -> Unit,
    onFinishSetup: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(28.dp))
        Text(
            text = "PairSync",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = "Private sharing for two",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(14.dp))

        when (step) {
            SetupStep.Welcome -> WelcomeStep(
                initialName = state.displayName,
                onSaveDisplayName = onSaveDisplayName,
                onContinue = onContinueToPin
            )

            SetupStep.CreatePin -> PinStep(onCreatePin = onCreatePin)

            SetupStep.Pair -> PairStep(
                state = state,
                onCreatePairCode = onCreatePairCode,
                onJoinPairCode = onJoinPairCode,
                onContinue = onContinueToPermissions
            )

            SetupStep.Permissions -> PermissionsStep(onFinish = onFinishSetup)
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun WelcomeStep(
    initialName: String,
    onSaveDisplayName: (String) -> Unit,
    onContinue: () -> Unit
) {
    var name by remember { mutableStateOf(initialName) }

    CompactCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = "What should your partner call you?",
                style = MaterialTheme.typography.titleSmall
            )
            Text(
                text = "This name is shown on your partner's device.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(24) },
                singleLine = true,
                label = { Text("Display name") },
                textStyle = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = {
                    onSaveDisplayName(name)
                    onContinue()
                },
                enabled = name.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Continue", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun PinStep(onCreatePin: (String) -> Boolean) {
    var firstEntry by remember { mutableStateOf("") }
    var secondEntry by remember { mutableStateOf("") }
    var confirming by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }

    LaunchedEffect(error) {
        if (error) {
            kotlinx.coroutines.delay(700L)
            firstEntry = ""
            secondEntry = ""
            confirming = false
            error = false
        }
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = if (confirming) "Confirm your PIN" else "Create a 4 digit PIN",
            style = MaterialTheme.typography.titleSmall
        )
        Text(
            text = "PairSync locks itself every time it returns from the background.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(12.dp))
        PinDots(filled = if (confirming) secondEntry.length else firstEntry.length, error = error)
        if (error) {
            Text(
                text = "The PINs did not match",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
        Spacer(modifier = Modifier.height(14.dp))
        NumericKeypad(
            onDigit = { digit ->
                if (confirming) {
                    if (secondEntry.length < 4) {
                        val next = secondEntry + digit
                        secondEntry = next
                        if (next.length == 4) {
                            if (next == firstEntry) {
                                onCreatePin(next)
                            } else {
                                error = true
                            }
                        }
                    }
                } else {
                    if (firstEntry.length < 4) {
                        val next = firstEntry + digit
                        firstEntry = next
                        if (next.length == 4) confirming = true
                    }
                }
            },
            onBackspace = {
                if (confirming) secondEntry = secondEntry.dropLast(1) else firstEntry = firstEntry.dropLast(1)
            }
        )
    }
}

@Composable
private fun PairStep(
    state: HomeUiState,
    onCreatePairCode: () -> Unit,
    onJoinPairCode: (String) -> Unit,
    onContinue: () -> Unit
) {
    var joinCode by remember { mutableStateOf("") }

    CompactCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(text = "Pair your phones", style = MaterialTheme.typography.titleSmall)
            Text(
                text = "PairSync only shares data between the two devices that are linked here.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))

            if (state.pairCode != null) {
                Text(
                    text = "Your pair code",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = state.pairCode,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = if (state.waitingForPartner) {
                        "Waiting for your partner to join with this code..."
                    } else {
                        "Paired successfully"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                Button(onClick = onContinue, modifier = Modifier.fillMaxWidth()) {
                    Text("Continue", style = MaterialTheme.typography.labelLarge)
                }
            } else {
                Button(
                    onClick = onCreatePairCode,
                    enabled = !state.loading,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Create pair code", style = MaterialTheme.typography.labelLarge)
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "or join with your partner's code",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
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
                if (state.lastSyncError != null) {
                    Text(
                        text = state.lastSyncError,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                TextButton(
                    onClick = onContinue,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Text(
                        text = "Skip for now",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionsStep(onFinish: () -> Unit) {
    val context = LocalContext.current
    var refreshToken by remember { mutableStateOf(0) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { refreshToken++ }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refreshToken++ }

    LifecycleResumeEffect(Unit) {
        refreshToken++
        onPauseOrDispose { }
    }

    val entries = remember(refreshToken) {
        listOf(
            PermissionEntry(
                title = "Notification access",
                description = "Required to share notifications from other apps",
                granted = PermissionUtils.hasNotificationAccess(context),
                actionLabel = "Open",
                onAction = {
                    runCatching { context.startActivity(PermissionUtils.notificationAccessIntent()) }
                }
            ),
            PermissionEntry(
                title = "App usage access",
                description = "Required for the daily screen time overview",
                granted = PermissionUtils.hasUsageAccess(context),
                actionLabel = "Open",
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
                title = "Ignore battery optimisations",
                description = "Keeps the sync service alive in the background",
                granted = PermissionUtils.isIgnoringBatteryOptimizations(context),
                actionLabel = "Open",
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
                        notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            )
        )
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(text = "One time setup", style = MaterialTheme.typography.titleSmall)
        Text(
            text = "PairSync needs these permissions to share activity. You can change them any time in the settings.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))
        CompactCard(modifier = Modifier.fillMaxWidth()) {
            PermissionChecklist(
                entries = entries,
                tip = RESTRICTED_SETTINGS_TIP
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        Button(onClick = onFinish, modifier = Modifier.fillMaxWidth()) {
            Text("Start sharing", style = MaterialTheme.typography.labelLarge)
        }
    }
}
