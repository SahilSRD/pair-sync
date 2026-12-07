package com.pairsync.app.ui.screens

import android.widget.Toast
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pairsync.app.data.remote.ChatMessageRow
import com.pairsync.app.ui.theme.PetalCardBottom
import com.pairsync.app.ui.theme.PetalChatMineText
import com.pairsync.app.ui.theme.PetalChatTheirsText
import com.pairsync.app.ui.theme.PetalEmerald
import com.pairsync.app.ui.theme.PetalHairline
import com.pairsync.app.ui.theme.PetalOffline
import com.pairsync.app.ui.theme.PetalOnPrimary
import com.pairsync.app.ui.theme.PetalOnSurfaceVariant
import com.pairsync.app.ui.theme.PetalPrimary
import com.pairsync.app.ui.theme.PetalSecondary
import com.pairsync.app.util.TimeUtils
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Private 1-on-1 chat backed by Supabase `chat_messages`.
 *
 * Flagship Petallock messaging: glass top bar with presence, date separators, sender grouping,
 * rose-gradient sent bubbles with read ticks, long-press copy, quick heart send and a floating
 * glass composer with scroll-to-latest.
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
    modifier: Modifier = Modifier
) {
    var draft by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current
    val clipboard = LocalClipboardManager.current
    val haptics = LocalHapticFeedback.current
    val context = LocalContext.current

    // True only when the final message is actually rendered on screen, so the "Latest" pill
    // disappears the instant the user reaches the bottom.
    val isAtBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            info.totalItemsCount > 0 && lastVisible >= info.totalItemsCount - 1
        }
    }
    val showScrollToBottom by remember {
        derivedStateOf { messages.isNotEmpty() && !isAtBottom }
    }

    // Jump straight to the newest message the first time the conversation is shown. Later
    // arrivals only auto-scroll when the user is already reading the bottom of the thread.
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

    Box(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            ChatTopBar(
                partnerName = partnerName,
                online = partnerOnline,
                lastSeen = partnerLastSeen
            )

            if (!errorMessage.isNullOrBlank()) {
                ChatErrorBanner(message = errorMessage, onDismiss = onDismissError)
            }

            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                if (messages.isEmpty()) {
                    EmptyChat(pairCode = pairCode)
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                        state = listState,
                        verticalArrangement = Arrangement.Top,
                        contentPadding = PaddingValues(top = 6.dp, bottom = 14.dp)
                    ) {
                        itemsIndexed(
                            items = messages,
                            key = { _, message -> message.id ?: message.created_at ?: message.message }
                        ) { index, message ->
                            val previous = messages.getOrNull(index - 1)
                            val next = messages.getOrNull(index + 1)
                            val mine = message.sender_id == myUserId
                            if (showsDateSeparator(previous?.created_at, message.created_at)) {
                                DateSeparator(formatDay(message.created_at))
                            }
                            val firstInGroup = !sameGroup(previous, message)
                            val lastInGroup = !sameGroup(message, next)
                            ChatBubble(
                                message = message,
                                mine = mine,
                                firstInGroup = firstInGroup,
                                lastInGroup = lastInGroup,
                                onLongPress = {
                                    clipboard.setText(AnnotatedString(message.message))
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                                }
                            )
                        }
                    }
                }

                if (showScrollToBottom) {
                    ScrollToBottomPill(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 18.dp, bottom = 10.dp),
                        onClick = {
                            scope.launch {
                                val distance = messages.lastIndex - listState.firstVisibleItemIndex
                                if (distance > 25) {
                                    // Far away: jump, then settle on the very last item so the
                                    // pill disappears immediately.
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

/* ------------------------------------------------------------------ top bar */

@Composable
private fun ChatTopBar(partnerName: String, online: Boolean, lastSeen: String?) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(listOf(PetalPrimary, PetalSecondary))
                    )
            )
            Box(
                modifier = Modifier
                    .size(37.dp)
                    .clip(CircleShape)
                    .background(PetalCardBottom),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = partnerName.firstOrNull()?.uppercaseChar()?.toString() ?: "P",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = PetalSecondary
                )
            }
            PresenceBadge(
                online = online,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 1.dp, bottom = 1.dp)
            )
        }

        Spacer(modifier = Modifier.width(11.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = partnerName,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
            Text(
                text = if (online) {
                    "Online now"
                } else {
                    TimeUtils.lastSeenLabel(lastSeen).replaceFirstChar { it.uppercase() }
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (online) PetalEmerald else PetalOnSurfaceVariant
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(PetalPrimary.copy(alpha = 0.12f))
                .border(1.dp, PetalPrimary.copy(alpha = 0.25f), RoundedCornerShape(50))
                .padding(horizontal = 9.dp, vertical = 4.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = null,
                tint = PetalSecondary,
                modifier = Modifier.size(12.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = "Private Space",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = PetalSecondary
            )
        }
    }
}

@Composable
private fun PresenceBadge(online: Boolean, modifier: Modifier = Modifier) {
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
                .border(1.5.dp, PetalCardBottom, CircleShape)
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
                .background(PetalCardBottom.copy(alpha = 0.75f))
                .border(1.dp, PetalHairline.copy(alpha = 0.5f), RoundedCornerShape(50))
                .padding(horizontal = 12.dp, vertical = 4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = PetalOnSurfaceVariant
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
        bottomStart = if (lastInGroup) (if (mine) 20.dp else 4.dp) else 6.dp,
        bottomEnd = if (lastInGroup) (if (mine) 4.dp else 20.dp) else 6.dp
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
                        Brush.linearGradient(
                            listOf(Color(0xFFF43F5E), Color(0xFFBE123C))
                        )
                    } else {
                        Brush.verticalGradient(
                            listOf(Color(0xFF221627), Color(0xFF1B1220))
                        )
                    }
                )
                .then(
                    if (mine) {
                        Modifier
                    } else {
                        Modifier.border(
                            1.dp,
                            Color(0xFF472944).copy(alpha = 0.7f),
                            shape
                        )
                    }
                )
                .combinedClickable(
                    onClick = {},
                    onLongClick = onLongPress
                )
        ) {
            Box {
                Column(modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp)) {
                    Text(
                        text = message.message,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 15.5.sp,
                            lineHeight = 21.sp
                        ),
                        color = if (mine) PetalChatMineText else PetalChatTheirsText
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Row(
                        modifier = Modifier.align(Alignment.End),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = TimeUtils.clock(message.created_at),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 9.5.sp,
                                fontFeatureSettings = "tnum"
                            ),
                            color = if (mine) {
                                Color.White.copy(alpha = 0.78f)
                            } else {
                                PetalOnSurfaceVariant
                            }
                        )
                        if (mine) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "✓✓",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = Color.White.copy(alpha = 0.82f)
                            )
                        }
                    }
                }
                if (mine) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.White.copy(alpha = 0.08f), Color.Transparent)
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
    onSend: () -> Unit,
    onHeart: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(Color(0xFF1B1120))
            .border(1.dp, Color(0xFF472944), RoundedCornerShape(28.dp))
            .padding(start = 12.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        OutlinedTextField(
            value = draft,
            onValueChange = onDraftChange,
            placeholder = {
                Text(
                    text = "Write something sweet…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PetalOnSurfaceVariant
                )
            },
            singleLine = false,
            maxLines = 4,
            textStyle = MaterialTheme.typography.bodyMedium.copy(
                color = MaterialTheme.colorScheme.onSurface
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
            keyboardActions = KeyboardActions(),
            shape = RoundedCornerShape(24.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Color.Transparent,
                unfocusedBorderColor = Color.Transparent,
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent
            ),
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Crossfade(
            targetState = draft.isNotBlank(),
            animationSpec = tween(durationMillis = 180),
            label = "composerAction"
        ) { typing ->
            val actionModifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
            if (typing) {
                IconButton(
                    onClick = onSend,
                    enabled = enabled,
                    modifier = actionModifier.background(
                        Brush.linearGradient(listOf(PetalPrimary, Color(0xFFBE123C)))
                    )
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "Send message",
                        tint = PetalOnPrimary,
                        modifier = Modifier.size(19.dp)
                    )
                }
            } else {
                IconButton(
                    onClick = onHeart,
                    enabled = enabled,
                    modifier = actionModifier.background(PetalPrimary.copy(alpha = 0.14f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Favorite,
                        contentDescription = "Send a heart",
                        tint = PetalSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ScrollToBottomPill(modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(PetalCardBottom.copy(alpha = 0.94f))
            .border(1.dp, PetalHairline.copy(alpha = 0.7f), RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.KeyboardArrowDown,
            contentDescription = "Scroll to latest",
            tint = PetalSecondary,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = "Latest",
            style = MaterialTheme.typography.labelSmall,
            color = PetalOnSurfaceVariant
        )
    }
}

@Composable
private fun EmptyChat(pairCode: String?) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                PetalPrimary.copy(alpha = 0.20f),
                                Color(0xFFBE123C).copy(alpha = 0.10f)
                            )
                        )
                    )
                    .border(1.dp, PetalPrimary.copy(alpha = 0.3f), RoundedCornerShape(20.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Favorite,
                    contentDescription = null,
                    tint = PetalSecondary,
                    modifier = Modifier.size(27.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "Your private space",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = if (pairCode.isNullOrBlank()) {
                    "Pair with your partner to start chatting."
                } else {
                    "Say something sweet — only the two of you can see this."
                },
                style = MaterialTheme.typography.bodySmall,
                color = PetalOnSurfaceVariant,
                textAlign = TextAlign.Center
            )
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
