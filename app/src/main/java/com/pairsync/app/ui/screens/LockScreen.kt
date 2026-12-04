package com.pairsync.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pairsync.app.ui.components.NumericKeypad
import com.pairsync.app.ui.components.PinDots

/**
 * Lock screen shown on cold start and whenever the app returns from the background.
 */
@Composable
fun LockScreen(
    onUnlock: (String) -> Boolean,
    onForgotPin: () -> Unit,
    modifier: Modifier = Modifier
) {
    var pin by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }

    LaunchedEffect(failed) {
        if (failed) {
            kotlinx.coroutines.delay(650L)
            pin = ""
            failed = false
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(56.dp))
        Text(
            text = "PairSync",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = "Enter your 4 digit PIN",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(18.dp))
        PinDots(filled = pin.length, error = failed)
        if (failed) {
            Text(
                text = "Wrong PIN, try again",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
        Spacer(modifier = Modifier.height(18.dp))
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
            onBackspace = { pin = pin.dropLast(1) }
        )
        Spacer(modifier = Modifier.height(10.dp))
        TextButton(onClick = onForgotPin) {
            Text(
                text = "Forgot PIN?",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
    }
}
