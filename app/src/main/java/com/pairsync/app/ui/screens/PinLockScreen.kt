package com.pairsync.app.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.rounded.Backspace
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import com.pairsync.app.ui.components.NumericKeypad
import com.pairsync.app.ui.components.PinDots
import com.pairsync.app.ui.theme.PetalOnPrimaryContainer
import com.pairsync.app.ui.theme.PetalPrimary
import com.pairsync.app.ui.theme.PetalPrimaryContainer

/**
 * Upgraded PIN lock screen.
 *
 * Layout is vertically balanced with [Arrangement.SpaceBetween] so the title, keypad and the
 * "Reset PIN" action are evenly spaced across the full screen height. PIN dots shake when a wrong
 * code is entered, keypad buttons are large 72 dp circles with subtle borders, and every tap
 * triggers haptic feedback. Choosing "Reset PIN" requires an explicit confirmation because a
 * reset wipes the local pairing data — an unauthorized user cannot bypass the PIN without losing
 * the existing pairing.
 */
@Composable
fun PinLockScreen(
    onUnlock: (String) -> Boolean,
    onResetPin: () -> Unit,
    modifier: Modifier = Modifier
) {
    var pin by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }

    // Shake animation driven by a value that jumps on wrong PIN entry.
    val shake by animateFloatAsState(
        targetValue = if (failed) 1f else 0f,
        label = "pin-lock-shake"
    )

    if (failed) {
        // Shake once, then clear the wrong PIN after the animation settles.
        androidx.compose.runtime.LaunchedEffect(failed) {
            delay(650L)
            pin = ""
            failed = false
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top spacer balances the layout vertically.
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
                text = "Enter your 4-digit PIN",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(16.dp))
            Box(
                modifier = Modifier
                    .scale(1f + shake * 0.05f)
                    .clip(CircleShape)
            ) {
                PinDots(filled = pin.length, error = failed)
            }
            if (failed) {
                Text(
                    text = "Wrong PIN, try again",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            Spacer(modifier = Modifier.height(20.dp))
            NumericKeypad(
                onDigit = { digit ->
                    if (pin.length < 4) {
                        val next = pin + digit
                        pin = next
                        if (next.length == 4 && !onUnlock(next)) {
                            failed = true
                        }
                    }
                },
                onBackspace = {
                    pin = pin.dropLast(1)
                },
                enabled = true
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

        // Bottom spacer balances the layout vertically.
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
                    Text("Wipe & reset", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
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

/** Inline spacer helper used for vertical balancing. */
@Composable
private fun Spacer(modifier: Modifier) = Box(modifier = modifier)

/** Glowing rose lock/heart badge shown above the PIN entry. */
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
        Box(
            modifier = Modifier
                .size(64.dp)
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
            Icon(
                imageVector = Icons.Default.Lock,
                contentDescription = null,
                tint = PetalOnPrimaryContainer,
                modifier = Modifier
                    .size(13.dp)
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp)
            )
        }
    }
}
