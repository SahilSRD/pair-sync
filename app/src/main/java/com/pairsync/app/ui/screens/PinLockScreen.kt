package com.pairsync.app.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.pairsync.app.ui.components.NumericKeypad
import com.pairsync.app.ui.components.PinDots
import com.pairsync.app.ui.theme.PetalOnPrimaryContainer
import com.pairsync.app.ui.theme.PetalPrimary
import com.pairsync.app.ui.theme.PetalPrimaryContainer
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * PIN lock screen with horizontal shake on wrong entry, attempt lockout countdown, haptic keypad
 * feedback, and a clean non-overlapping heart-lock emblem.
 */
@Composable
fun PinLockScreen(
    onUnlock: (String) -> Boolean,
    onResetPin: () -> Unit,
    lockoutSeconds: Int = 0,
    usingFallbackStorage: Boolean = false,
    modifier: Modifier = Modifier
) {
    var pin by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }
    val shakeOffset = remember { Animatable(0f) }
    val haptics = LocalHapticFeedback.current

    LaunchedEffect(failed) {
        if (failed) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            shakeOffset.animateTo(
                targetValue = 0f,
                animationSpec = keyframes {
                    durationMillis = 420
                    -18f at 60
                    18f at 130
                    -12f at 200
                    12f at 270
                    -6f at 340
                    0f at 420
                }
            )
            delay(250L)
            pin = ""
            failed = false
        }
    }

    val keypadEnabled = lockoutSeconds <= 0 && !failed

    Column(
        modifier = modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(modifier = Modifier.weight(0.18f))

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            RoseGlowBadge()
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "PairSync",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = if (lockoutSeconds > 0) {
                    "Too many attempts · try again in ${lockoutSeconds}s"
                } else {
                    "Enter your 4-digit PIN"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (lockoutSeconds > 0) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(18.dp))
            Box(
                modifier = Modifier.offset { IntOffset(shakeOffset.value.roundToInt(), 0) }
            ) {
                PinDots(filled = pin.length, error = failed)
            }
            Box(
                modifier = Modifier.height(26.dp),
                contentAlignment = Alignment.Center
            ) {
                if (failed && lockoutSeconds <= 0) {
                    Text(
                        text = "Wrong PIN, try again",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                } else if (usingFallbackStorage) {
                    Text(
                        text = "Hardware keystore unavailable on this device",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            NumericKeypad(
                onDigit = { digit ->
                    if (keypadEnabled && pin.length < 4) {
                        val next = pin + digit
                        pin = next
                        if (next.length == 4 && !onUnlock(next)) {
                            failed = true
                        }
                    }
                },
                onBackspace = {
                    if (keypadEnabled) pin = pin.dropLast(1)
                },
                enabled = keypadEnabled
            )
            Spacer(modifier = Modifier.height(10.dp))
            TextButton(onClick = { showResetDialog = true }) {
                Text(
                    text = "Reset PIN",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Box(modifier = Modifier.weight(0.18f))
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("Reset PIN?", style = MaterialTheme.typography.titleSmall) },
            text = {
                Text(
                    text = "Resetting the PIN wipes the local pairing and all stored data. " +
                        "You will need to re-pair your phones. Continue?",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showResetDialog = false
                    onResetPin()
                }) {
                    Text(
                        "Wipe & reset",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text("Cancel", style = MaterialTheme.typography.labelMedium)
                }
            }
        )
    }
}

/** Glowing rose heart badge with a clean corner lock chip (no icon overlap). */
@Composable
private fun RoseGlowBadge() {
    Box(
        modifier = Modifier
            .size(96.dp)
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        PetalPrimary.copy(alpha = 0.45f),
                        PetalPrimary.copy(alpha = 0.12f),
                        Color.Transparent
                    )
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(modifier = Modifier.size(68.dp)) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .align(Alignment.Center)
                    .clip(CircleShape)
                    .background(PetalPrimaryContainer)
                    .border(1.dp, PetalPrimary.copy(alpha = 0.65f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Favorite,
                    contentDescription = "Locked",
                    tint = PetalPrimary,
                    modifier = Modifier.size(30.dp)
                )
            }
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .align(Alignment.BottomEnd)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.background)
                    .border(1.dp, PetalPrimary.copy(alpha = 0.7f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = PetalOnPrimaryContainer,
                    modifier = Modifier.size(12.dp)
                )
            }
        }
    }
}
