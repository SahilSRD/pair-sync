package com.pairsync.app.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pairsync.app.data.remote.ChatMessageRow
import com.pairsync.app.ui.theme.PetalEmerald
import com.pairsync.app.ui.theme.PetalOffline
import com.pairsync.app.ui.theme.PetalOnPrimary
import com.pairsync.app.ui.theme.PetalSecondary
import com.pairsync.app.util.TimeUtils
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val VelvetBar = Color(0xFF140D17)
private val BarcodeBorder = Color(0xFF472944)
private val RoseLight = Color(0xFFFB7185)
private val RosePrimary = Color(0xFFF43F5E)
private val RoseDeep = Color(0xFFBE123C)
private val ReceivedBubble = Color(0xFF231629)
private val ReceivedText = Color(0xFFFDF2F8)
private val MutedRose = Color(0xFF9E7F92)
private val ComposerSurface = Color(0xFF1E1323)

/**
 * Private 1-on-1 chat backed by Supabase `chat_messages`.
 *
 * Boutique Petallock messaging: frosted velvet header with presence, date separators, grouped
 * bubbles with adaptive tails, long-press copy, romantic empty state with starter chips and a
 * floating glass composer that rides directly above the keyboard.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatScreen(
    messages: List<ChatMessageRow>,
    myUserId: String,
    pairCode: String?,
    partnerName: String,
    partnerOnline: Boolean,
    partnerLastSeen: String? = null,
    errorMessage: String?,
    onDismissError: () -> Unit,
    onSendMessage: (String) -> Unit,
    onComposerFocusChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var draft by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current
    val clipboard = LocalClipboardManager.current
    val haptics = LocalHapticFeedback.current
    val context = LocalContext.current

    val isAtBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            info.totalItemsCount > 0 && lastVisible >= info.totalItemsCount - 1
        }
    }

    // Open directly on the newest message; later arrivals only follow when already at the bottom.
    var jumpedToLatest by remember { mutableStateOf(false) }
    LaunchedEffect(messages.size) {
        if (messages.isEmpty()) return@LaunchedEffect
        if (!jumpedToLatest) {
            listState.scrollToItem(messages.lastIndex)
            jumpedToLatest = true
        } else if (isAtBottom) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    DisposableEffect(Unit) {
        onDispose { onComposerFocusChanged(false) }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            Column(modifier = Modifier.fillMaxSize()) {
                ChatHeader(
                    partnerName = partnerName,
                    online = partnerOnline,
                    lastSeen = partnerLastSeen
                )

                if (!errorMessage.isNullOrBlank()) {
                    ChatErrorBanner(message = errorMessage, onDismiss = onDismissError)
                }

                Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    if (messages.isEmpty()) {
                        EmptyChat(
                            pairCode = pairCode,
                            onStarter = { text ->
                                if (!pairCode.isNullOrBlank()) {
                                    onSendMessage(text)
                                    keyboardController?.hide()
                                }
                            }
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                            state = listState,
                            verticalArrangement = Arrangement.Top,
                            contentPadding = PaddingValues(top = 6.dp, bottom = 14.dp)
                        ) {
                            itemsIndexed(
                                items = messages,
                                key = { _, message ->
                                    message.id ?: message.created_at ?: message.message
                                }
                            ) { index, message ->
                                val previous = messages.getOrNull(index - 1)
                                val next = messages.getOrNull(index + 1)
                                val mine = message.sender_id == myUserId
                                if (showsDateSeparator(previous?.created_at, message.created_at)) {
                                    DateSeparator(formatDay(message.created_at))
                                }
                                ChatBubble(
                                    message = message,
                                    mine = mine,
                                    firstInGroup = !sameGroup(previous, message),
                                    lastInGroup = !sameGroup(message, next),
                                    onLongPress = {
                                        clipboard.setText(AnnotatedString(message.message))
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                                    }
                                )
                            }
                        }
                    }

                    if (messages.isNotEmpty() && !isAtBottom) {
                        LatestPill(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 18.dp, bottom = 10.dp),
                            onClick = {
                                scope.launch {
                                    val distance = messages.lastIndex - listState.firstVisibleItemIndex
                                    if (distance > 25) {
                                        listState.scrollToItem(messages.lastIndex)
                                    } else {
                                        listState.animateScrollToItem(messages.lastIndex)
                                    }
                                }
                            }
                        )
                    }
                }

                ChatComposer(
                    draft = draft,
                    onDraftChange = { draft = it },
                    enabled = !pairCode.isNullOrBlank(),
                    onFocusChanged = onComposerFocusChanged,
                    onSend = {
                        if (draft.isNotBlank() && !pairCode.isNullOrBlank()) {
                            onSendMessage(draft.trim())
                            draft = ""
                            keyboardController?.hide()
                        }
                    },
                    onHeart = {
                        if (!pairCode.isNullOrBlank()) {
                            onSendMessage("❤️")
                            keyboardController?.hide()
                        }
                    }
                )
            }
        }
    }
}

/* ------------------------------------------------------------------ header */

@Composable
private fun ChatHeader(partnerName: String, online: Boolean, lastSeen: String?) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(VelvetBar.copy(alpha = 0.92f))
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(38.dp), contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(RosePrimary, RoseLight)))
            )
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(VelvetBar),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = partnerName.firstOrNull()?.uppercaseChar()?.toString() ?: "P",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = RoseLight
                )
            }
            PresenceDot(
                online = online,
                modifier = Modifier.align(Alignment.BottomEnd)
            )
        }

        Spacer(modifier = Modifier.width(10.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = partnerName,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = Color(0xFFFDF2F8),
                maxLines = 1
            )
            Text(
                text = if (online) {
                    "Online now"
                } else {
                    TimeUtils.lastSeenLabel(lastSeen).replaceFirstChar { it.uppercase() }
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (online) PetalEmerald else MutedRose,
                maxLines = 1
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(RosePrimary.copy(alpha = 0.12f))
                .border(1.dp, RosePrimary.copy(alpha = 0.28f), RoundedCornerShape(50))
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = null,
                tint = RoseLight,
                modifier = Modifier.size(11.dp)
            )
            Spacer(modifier = Modifier.width(3.dp))
            Text(
                text = "End-to-End Private",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = RoseLight
            )
        }
    }
}

@Composable
private fun PresenceDot(online: Boolean, modifier: Modifier = Modifier) {
    val color = if (online) PetalEmerald else PetalOffline
    val transition = rememberInfiniteTransition(label = "chatPresence")
    val pulse by transition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1300),
            repeatMode = RepeatMode.Reverse
        ),
        label = "chatPulse"
    )
    Box(modifier = modifier.size(12.dp), contentAlignment = Alignment.Center) {
        if (online) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(color.copy(alpha = 0.25f * pulse))
            )
        }
        Box(
            modifier = Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(color)
                .border(1.5.dp, VelvetBar, CircleShape)
        )
    }
}

/* -------------------------------------------------------------- separators */

@Composable
private fun DateSeparator(label: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(VelvetBar.copy(alpha = 0.75f))
                .border(1.dp, BarcodeBorder.copy(alpha = 0.5f), RoundedCornerShape(50))
                .padding(horizontal = 12.dp, vertical = 4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MutedRose
            )
        }
    }
}

/* ----------------------------------------------------------------- bubbles */

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatBubble(
    message: ChatMessageRow,
    mine: Boolean,
    firstInGroup: Boolean,
    lastInGroup: Boolean,
    onLongPress: () -> Unit
) {
    val shape = RoundedCornerShape(
        topStart = 20.dp,
        topEnd = 20.dp,
        bottomStart = if (lastInGroup) (if (mine) 20.dp else 5.dp) else 5.dp,
        bottomEnd = if (lastInGroup) (if (mine) 5.dp else 20.dp) else 5.dp
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = if (firstInGroup) 12.dp else 3.dp),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 300.dp)
                .clip(shape)
                .background(
                    if (mine) {
                        Brush.linearGradient(listOf(RosePrimary, RoseDeep))
                    } else {
                        Brush.verticalGradient(
                            listOf(ReceivedBubble, Color(0xFF1B1220))
                        )
                    }
                )
                .then(
                    if (mine) {
                        Modifier
                    } else {
                        Modifier.border(1.dp, BarcodeBorder.copy(alpha = 0.75f), shape)
                    }
                )
                .combinedClickable(onClick = {}, onLongClick = onLongPress)
        ) {
            Box {
                Column(modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp)) {
                    Text(
                        text = message.message,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 15.5.sp,
                            lineHeight = 21.sp
                        ),
                        color = if (mine) Color.White else ReceivedText
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Row(
                        modifier = Modifier.align(Alignment.End),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = TimeUtils.clock(message.created_at),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.5.sp,
                                fontFeatureSettings = "tnum"
                            ),
                            color = if (mine) {
                                Color.White.copy(alpha = 0.62f)
                            } else {
                                MutedRose
                            }
                        )
                        if (mine) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "✓✓",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = Color.White.copy(alpha = 0.78f)
                            )
                        }
                    }
                }
                if (mine) {
                    // Subtle inner highlight along the top edge of the sent bubble.
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.White.copy(alpha = 0.09f), Color.Transparent)
                                )
                            )
                    )
                }
            }
        }
    }
}

/* ---------------------------------------------------------------- composer */

@Composable
private fun ChatComposer(
    draft: String,
    onDraftChange: (String) -> Unit,
    enabled: Boolean,
    onFocusChanged: (Boolean) -> Unit,
    onSend: () -> Unit,
    onHeart: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(ComposerSurface)
            .border(1.dp, BarcodeBorder, RoundedCornerShape(28.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        BasicTextField(
            value = draft,
            onValueChange = onDraftChange,
            modifier = Modifier
                .weight(1f)
                .onFocusChanged { onFocusChanged(it.isFocused) },
            textStyle = TextStyle(
                color = ReceivedText,
                fontSize = 15.sp,
                lineHeight = 20.sp
            ),
            cursorBrush = SolidColor(RosePrimary),
            maxLines = 4,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
            keyboardActions = KeyboardActions(),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (draft.isEmpty()) {
                        Text(
                            text = "Write a message…",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 15.sp,
                                color = MutedRose
                            )
                        )
                    }
                    inner()
                }
            }
        )

        Spacer(modifier = Modifier.width(8.dp))

        AnimatedContent(
            targetState = draft.isNotBlank(),
            transitionSpec = {
                (fadeIn(tween(160)) + scaleIn(tween(160), initialScale = 0.7f))
                    .togetherWith(fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.7f))
                    .using(SizeTransform(clip = false))
            },
            label = "composerAction"
        ) { typing ->
            if (typing) {
                IconButton(
                    onClick = onSend,
                    enabled = enabled,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(RosePrimary)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "Send message",
                        tint = PetalOnPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            } else {
                IconButton(
                    onClick = onHeart,
                    enabled = enabled,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(RosePrimary.copy(alpha = 0.14f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Favorite,
                        contentDescription = "Send a heart",
                        tint = RoseLight,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}

/* ------------------------------------------------------------- misc pieces */

@Composable
private fun LatestPill(modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(VelvetBar.copy(alpha = 0.94f))
            .border(1.dp, BarcodeBorder.copy(alpha = 0.7f), RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Latest ↓",
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.SemiBold
            ),
            color = RoseLight
        )
    }
}

@Composable
private fun EmptyChat(pairCode: String?, onStarter: (String) -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(modifier = Modifier.size(96.dp), contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .size(96.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                listOf(
                                    RosePrimary.copy(alpha = 0.28f),
                                    RoseDeep.copy(alpha = 0.10f),
                                    Color.Transparent
                                )
                            )
                        )
                )
                Box(
                    modifier = Modifier
                        .size(62.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                listOf(RosePrimary.copy(alpha = 0.22f), RoseDeep.copy(alpha = 0.12f))
                            )
                        )
                        .border(1.dp, RosePrimary.copy(alpha = 0.35f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Favorite,
                        contentDescription = null,
                        tint = RoseLight,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "Your Private Space",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold
                ),
                color = ReceivedText
            )
            Spacer(modifier = Modifier.height(5.dp))
            Text(
                text = if (pairCode.isNullOrBlank()) {
                    "Pair with your partner to start your conversation"
                } else {
                    "Say something sweet to start your conversation"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MutedRose,
                textAlign = TextAlign.Center
            )

            if (!pairCode.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(18.dp))
                listOf(
                    "Miss you ❤️",
                    "What are you up to?",
                    "Check your wallpaper ✨"
                ).forEach { starter ->
                    Box(
                        modifier = Modifier
                            .padding(vertical = 4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(RosePrimary.copy(alpha = 0.10f))
                            .border(1.dp, RosePrimary.copy(alpha = 0.22f), RoundedCornerShape(50))
                            .clickable { onStarter(starter) }
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = starter,
                            style = MaterialTheme.typography.labelMedium,
                            color = RoseLight
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatErrorBanner(message: String, onDismiss: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.errorContainer)
            .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.weight(1f)
        )
        IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Dismiss",
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

/* ------------------------------------------------------------------- dates */

private val dayFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault())

private fun dayOf(timestamp: String?): LocalDate? =
    TimeUtils.parseIso(timestamp)?.atZone(ZoneId.systemDefault())?.toLocalDate()

private fun showsDateSeparator(previous: String?, current: String?): Boolean {
    val now = dayOf(current) ?: return false
    val before = dayOf(previous) ?: return true
    return before != now
}

private fun formatDay(timestamp: String?): String {
    val date = dayOf(timestamp) ?: return ""
    val today = LocalDate.now()
    return when (date) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> dayFormatter.format(date)
    }
}

/** True when [next] continues the same sender's burst (within three minutes, same day). */
private fun sameGroup(current: ChatMessageRow?, next: ChatMessageRow?): Boolean {
    if (current == null || next == null) return false
    if (current.sender_id != next.sender_id) return false
    if (dayOf(current.created_at) != dayOf(next.created_at)) return false
    val a = TimeUtils.parseIso(current.created_at) ?: return false
    val b = TimeUtils.parseIso(next.created_at) ?: return false
    return Duration.between(a, b).toMinutes() in 0..2
}
