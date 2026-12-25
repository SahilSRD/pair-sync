package com.pairsync.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pairsync.app.data.model.SecretLetter
import com.pairsync.app.ui.theme.PetalBlush
import com.pairsync.app.ui.theme.PetalOnPrimary
import com.pairsync.app.ui.theme.PetalPrimary
import com.pairsync.app.ui.theme.PetalRoseDeep
import com.pairsync.app.util.TimeUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val PaperTop = Color(0xFFFCF6EC)
private val PaperBottom = Color(0xFFF1E4D1)
private val PaperBorder = Color(0xFFE0C5B4)
private val EnvelopeBody = Color(0xFFF3E7D7)
private val EnvelopeFoldDark = Color(0xFFE3D0BB)
private val EnvelopeFlap = Color(0xFFF8EFE2)
private val EnvelopeStroke = Color(0xFFCFA998)
private val InkPrimary = Color(0xFF2D1A22)
private val InkMuted = Color(0xFF7E5F67)
private val GoldHairline = Color(0xFFD4A383)

/**
 * Full-screen one-time letter experience shown silently when the recipient opens the app.
 *
 * Stage 1 renders a gently floating sealed envelope with a wax seal. Tapping the seal animates the
 * flap open and unfolds into a warm parchment letter card. Dismissing requires explicit
 * confirmation (`"This letter will vanish forever"`) before deleting it permanently.
 */
@Composable
fun SecretLetterRevealOverlay(
    letter: SecretLetter,
    onConsumeAndDelete: (SecretLetter) -> Unit,
    modifier: Modifier = Modifier
) {
    var opening by remember(letter.id) { mutableStateOf(false) }
    var opened by remember(letter.id) { mutableStateOf(false) }
    var showConfirmDelete by remember(letter.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // Prevent accidental Back presses from silently losing the letter.
    BackHandler {
        if (opened) showConfirmDelete = true
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF2B1320),
                        Color(0xFF140A12),
                        Color(0xFF0A060A)
                    ),
                    radius = 1200f
                )
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { /* absorb background taps */ }
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = opened,
            transitionSpec = {
                (fadeIn(tween(520)) + scaleIn(tween(520, easing = FastOutSlowInEasing), initialScale = 0.9f))
                    .togetherWith(fadeOut(tween(260)))
            },
            label = "letterReveal"
        ) { isOpened ->
            if (!isOpened) {
                SealedEnvelopeStage(
                    opening = opening,
                    onTapSeal = {
                        if (!opening) {
                            opening = true
                            scope.launch {
                                delay(650L)
                                opened = true
                            }
                        }
                    }
                )
            } else {
                OpenedLetterStage(
                    letter = letter,
                    onRequestClose = { showConfirmDelete = true }
                )
            }
        }
    }

    if (showConfirmDelete) {
        AlertDialog(
            onDismissRequest = { showConfirmDelete = false },
            containerColor = Color(0xFF1F1423),
            title = {
                Text(
                    text = "Close this letter?",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color(0xFFFDF2F8)
                )
            },
            text = {
                Text(
                    text = "This letter will vanish forever once you close it.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color(0xFFC4A7B8)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirmDelete = false
                        onConsumeAndDelete(letter)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PetalPrimary,
                        contentColor = PetalOnPrimary
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Close & delete", style = MaterialTheme.typography.labelLarge)
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmDelete = false }) {
                    Text("Keep reading", style = MaterialTheme.typography.labelLarge, color = PetalBlush)
                }
            }
        )
    }
}

@Composable
private fun SealedEnvelopeStage(
    opening: Boolean,
    onTapSeal: () -> Unit
) {
    val floatTransition = rememberInfiniteTransition(label = "envelopeFloat")
    val floatOffset by floatTransition.animateFloat(
        initialValue = -6f,
        targetValue = 6f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "floatY"
    )
    val sealPulse by floatTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.09f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "sealPulse"
    )
    val flapAngle by animateFloatAsState(
        targetValue = if (opening) 175f else 0f,
        animationSpec = tween(durationMillis = 560, easing = FastOutSlowInEasing),
        label = "flapOpen"
    )
    val letterPeek by animateFloatAsState(
        targetValue = if (opening) -38f else 0f,
        animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
        label = "letterPeek"
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = "For you",
            style = MaterialTheme.typography.titleLarge.copy(
                fontFamily = FontFamily.Serif,
                fontSize = 28.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.6.sp
            ),
            color = PaperTop
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "A private note waiting to be opened",
            style = MaterialTheme.typography.bodyMedium,
            color = PetalBlush.copy(alpha = 0.8f),
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(38.dp))

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .offset(y = if (opening) 0.dp else floatOffset.dp)
                .fillMaxWidth()
                .height(230.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onTapSeal
                )
        ) {
            // Soft outer glow behind the envelope.
            Box(
                modifier = Modifier
                    .size(260.dp)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                PetalPrimary.copy(alpha = 0.24f),
                                Color.Transparent
                            )
                        )
                    )
            )

            // Envelope back + peeking paper + front folds.
            Box(
                modifier = Modifier
                    .width(292.dp)
                    .height(190.dp)
                    .shadow(18.dp, RoundedCornerShape(16.dp), ambientColor = PetalRoseDeep)
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height

                    // Base rectangle
                    drawRoundRect(
                        color = EnvelopeBody,
                        cornerRadius = CornerRadius(18f, 18f)
                    )

                    // Subtle side/bottom fold shadows
                    val leftFold = Path().apply {
                        moveTo(0f, 0f)
                        lineTo(w * 0.5f, h * 0.56f)
                        lineTo(0f, h)
                        close()
                    }
                    val rightFold = Path().apply {
                        moveTo(w, 0f)
                        lineTo(w * 0.5f, h * 0.56f)
                        lineTo(w, h)
                        close()
                    }
                    val bottomFold = Path().apply {
                        moveTo(0f, h)
                        lineTo(w * 0.5f, h * 0.46f)
                        lineTo(w, h)
                        close()
                    }
                    drawPath(leftFold, EnvelopeFoldDark.copy(alpha = 0.45f))
                    drawPath(rightFold, EnvelopeFoldDark.copy(alpha = 0.45f))
                    drawPath(bottomFold, EnvelopeBody)
                    drawPath(bottomFold, EnvelopeStroke.copy(alpha = 0.65f), style = Stroke(width = 1.6f))
                    drawRoundRect(
                        color = EnvelopeStroke.copy(alpha = 0.7f),
                        size = Size(w, h),
                        cornerRadius = CornerRadius(18f, 18f),
                        style = Stroke(width = 2f)
                    )
                }

                // Letter peeking out as flap lifts.
                if (opening) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .offset(y = letterPeek.dp)
                            .padding(horizontal = 24.dp, vertical = 18.dp)
                            .fillMaxWidth()
                            .height(110.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Brush.verticalGradient(listOf(PaperTop, PaperBottom)))
                            .border(1.dp, PaperBorder, RoundedCornerShape(8.dp))
                    )
                }

                // Top flap that rotates open around its top edge.
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(116.dp)
                        .graphicsLayer {
                            rotationX = flapAngle
                            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
                            cameraDistance = 12f * density
                        }
                ) {
                    val w = size.width
                    val h = size.height
                    val flap = Path().apply {
                        moveTo(0f, 0f)
                        lineTo(w, 0f)
                        lineTo(w * 0.5f, h * 0.92f)
                        close()
                    }
                    drawPath(flap, color = EnvelopeFlap)
                    drawPath(
                        flap,
                        color = EnvelopeStroke.copy(alpha = 0.78f),
                        style = Stroke(width = 1.8f, cap = StrokeCap.Round)
                    )
                }

                // Rose wax seal in center (fades slightly while flap swings open).
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .offset(y = 8.dp)
                        .scale(if (opening) 0.72f else sealPulse)
                        .graphicsLayer { alpha = if (opening) (1f - flapAngle / 140f).coerceIn(0f, 1f) else 1f }
                        .size(58.dp)
                        .shadow(10.dp, CircleShape, ambientColor = PetalRoseDeep)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(Color(0xFFFB4D6D), PetalRoseDeep, Color(0xFF9F1239))
                            )
                        )
                        .border(1.5.dp, Color(0xFFFFB4C2).copy(alpha = 0.65f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .border(1.dp, Color(0xFFFFE4E6).copy(alpha = 0.3f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Favorite,
                            contentDescription = "Open letter",
                            tint = Color(0xFFFFE4E6),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(28.dp))
        Text(
            text = if (opening) "Opening…" else "Tap the seal to open",
            style = MaterialTheme.typography.labelLarge.copy(
                letterSpacing = 0.8.sp
            ),
            color = PaperTop.copy(alpha = 0.78f)
        )
    }
}

@Composable
private fun OpenedLetterStage(
    letter: SecretLetter,
    onRequestClose: () -> Unit
) {
    val dateText = remember(letter.createdAt) { formatLetterDate(letter.createdAt) }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(6.dp))

        Box(
            modifier = Modifier
                .weight(1f, fill = false)
                .fillMaxWidth()
                .heightIn(max = 580.dp)
                .shadow(22.dp, RoundedCornerShape(24.dp), ambientColor = PetalRoseDeep)
                .clip(RoundedCornerShape(24.dp))
                .background(Brush.verticalGradient(listOf(PaperTop, PaperBottom)))
                .border(1.dp, PaperBorder, RoundedCornerShape(24.dp))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 26.dp, vertical = 28.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (dateText.isNotBlank()) {
                        Text(
                            text = dateText,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = FontFamily.Serif,
                                letterSpacing = 0.4.sp
                            ),
                            color = InkMuted
                        )
                    } else {
                        Spacer(modifier = Modifier.width(1.dp))
                    }
                    Icon(
                        imageVector = Icons.Rounded.Favorite,
                        contentDescription = null,
                        tint = PetalRoseDeep.copy(alpha = 0.7f),
                        modifier = Modifier.size(16.dp)
                    )
                }

                if (letter.title.isNotBlank()) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = letter.title,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = FontFamily.Serif,
                            fontSize = 23.sp,
                            lineHeight = 30.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = InkPrimary
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))
                // Delicate ornamental divider
                Canvas(modifier = Modifier.fillMaxWidth().height(1.dp)) {
                    drawLine(
                        color = GoldHairline.copy(alpha = 0.65f),
                        start = Offset(0f, 0f),
                        end = Offset(size.width, 0f),
                        strokeWidth = 1.5f
                    )
                }
                Spacer(modifier = Modifier.height(18.dp))

                Text(
                    text = letter.body,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontFamily = FontFamily.Serif,
                        fontSize = 16.sp,
                        lineHeight = 27.sp
                    ),
                    color = InkPrimary
                )

                if (letter.signature.isNotBlank()) {
                    Spacer(modifier = Modifier.height(26.dp))
                    Text(
                        text = "— ${letter.signature}",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = FontFamily.Serif,
                            fontStyle = FontStyle.Italic,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        color = InkPrimary,
                        textAlign = TextAlign.End,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 18.dp)
        ) {
            Text(
                text = "This letter can only be read once",
                style = MaterialTheme.typography.labelMedium,
                color = PetalBlush.copy(alpha = 0.72f)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = onRequestClose,
                colors = ButtonDefaults.buttonColors(
                    containerColor = PetalPrimary,
                    contentColor = PetalOnPrimary
                ),
                shape = RoundedCornerShape(50),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                Text(
                    text = "Close letter",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.SemiBold
                    )
                )
            }
        }
    }
}

private fun formatLetterDate(iso: String?): String {
    val instant = TimeUtils.parseIso(iso) ?: return ""
    return runCatching {
        DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.getDefault())
            .format(instant.atZone(ZoneId.systemDefault()))
    }.getOrDefault("")
}
