package com.pairsync.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pairsync.app.data.remote.ChatMessageRow
import com.pairsync.app.ui.theme.PetalBlush
import com.pairsync.app.ui.theme.PetalCardBottom
import com.pairsync.app.ui.theme.PetalCardTop
import com.pairsync.app.ui.theme.PetalChatMineText
import com.pairsync.app.ui.theme.PetalChatTheirsText
import com.pairsync.app.ui.theme.PetalEmerald
import com.pairsync.app.ui.theme.PetalHairline
import com.pairsync.app.ui.theme.PetalOnPrimary
import com.pairsync.app.ui.theme.PetalOnSurfaceVariant
import com.pairsync.app.ui.theme.PetalOutline
import com.pairsync.app.ui.theme.PetalPlumBubble
import com.pairsync.app.ui.theme.PetalPrimary
import com.pairsync.app.ui.theme.PetalRoseDeep
import com.pairsync.app.ui.theme.PetalSecondary
import com.pairsync.app.util.TimeUtils
import java.time.Duration

/**
 * Private 1-on-1 chat backed by Supabase `chat_messages`.
 *
 * Luxury Petallock chat: rose gradient sent bubbles, soft plum received bubbles, grouped
 * timestamps and a floating glass composer.
 */
@Composable
fun ChatScreen(
    messages: List<ChatMessageRow>,
    myUserId: String,
    pairCode: String?,
    partnerName: String,
    partnerOnline: Boolean,
    errorMessage: String?,
    onDismissError: () -> Unit,
    onSendMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var draft by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
    ) {
        ChatHeader(partnerName = partnerName, online = partnerOnline)

        if (!errorMessage.isNullOrBlank()) {
            ChatErrorBanner(message = errorMessage, onDismiss = onDismissError)
        }

        if (messages.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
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
                                        PetalRoseDeep.copy(alpha = 0.10f)
                                    )
                                )
                            )
                            .border(
                                1.dp,
                                PetalPrimary.copy(alpha = 0.3f),
                                RoundedCornerShape(20.dp)
                            ),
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
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 16.dp),
                state = listState,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 14.dp)
            ) {
                itemsIndexed(
                    items = messages,
                    key = { _, message -> message.id ?: message.created_at ?: message.message }
                ) { index, message ->
                    val previous = messages.getOrNull(index - 1)
                    if (shouldShowTimestamp(previous?.created_at, message.created_at)) {
                        ChatTimestamp(TimeUtils.full(message.created_at).ifBlank {
                            TimeUtils.clock(message.created_at)
                        })
                    }
                    ChatBubble(
                        message = message,
                        mine = message.sender_id == myUserId
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(Brush.verticalGradient(listOf(PetalCardTop, PetalCardBottom)))
                .border(1.dp, PetalHairline.copy(alpha = 0.7f), RoundedCornerShape(28.dp))
                .padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = {
                    Text(
                        text = "Write something sweet…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = PetalOnSurfaceVariant
                    )
                },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(
                    onSend = {
                        if (draft.isNotBlank() && !pairCode.isNullOrBlank()) {
                            onSendMessage(draft.trim())
                            draft = ""
                            keyboardController?.hide()
                        }
                    }
                ),
                shape = RoundedCornerShape(50),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent
                ),
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(6.dp))
            IconButton(
                onClick = {
                    if (draft.isNotBlank() && !pairCode.isNullOrBlank()) {
                        onSendMessage(draft.trim())
                        draft = ""
                        keyboardController?.hide()
                    }
                },
                enabled = draft.isNotBlank() && !pairCode.isNullOrBlank(),
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(
                        if (draft.isNotBlank() && !pairCode.isNullOrBlank()) {
                            Brush.horizontalGradient(listOf(PetalPrimary, PetalRoseDeep))
                        } else {
                            Brush.horizontalGradient(
                                listOf(PetalOutline, PetalOutline)
                            )
                        }
                    )
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Send,
                    contentDescription = "Send message",
                    tint = if (draft.isNotBlank() && !pairCode.isNullOrBlank()) {
                        PetalOnPrimary
                    } else {
                        PetalOnSurfaceVariant
                    },
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}

@Composable
private fun ChatHeader(partnerName: String, online: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(34.dp), contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(
                        (if (online) PetalEmerald else PetalOnSurfaceVariant).copy(alpha = 0.14f)
                    )
            )
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(if (online) PetalEmerald else PetalOnSurfaceVariant)
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = partnerName,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
            Text(
                text = if (online) "Online · typing space is open" else "Away · messages stay private",
                style = MaterialTheme.typography.labelSmall,
                color = if (online) PetalEmerald else PetalOnSurfaceVariant
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(PetalPrimary.copy(alpha = 0.12f))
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
                text = "E2E",
                style = MaterialTheme.typography.labelSmall,
                color = PetalSecondary
            )
        }
    }
}

@Composable
private fun ChatTimestamp(label: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(PetalHairline.copy(alpha = 0.35f))
                .padding(horizontal = 10.dp, vertical = 3.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = PetalOnSurfaceVariant
            )
        }
    }
}

private fun shouldShowTimestamp(previous: String?, current: String?): Boolean {
    val now = TimeUtils.parseIso(current) ?: return false
    val before = TimeUtils.parseIso(previous) ?: return true
    return Duration.between(before, now).toMinutes() >= 5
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

@Composable
private fun ChatBubble(message: ChatMessageRow, mine: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start
    ) {
        Column(
            horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
            modifier = Modifier
                .widthIn(max = 300.dp)
                .clip(
                    RoundedCornerShape(
                        topStart = 20.dp,
                        topEnd = 20.dp,
                        bottomStart = if (mine) 20.dp else 6.dp,
                        bottomEnd = if (mine) 6.dp else 20.dp
                    )
                )
                .background(
                    if (mine) {
                        Brush.horizontalGradient(listOf(PetalRoseDeep, PetalPrimary, PetalBlush))
                    } else {
                        Brush.verticalGradient(listOf(PetalPlumBubble, PetalCardBottom))
                    }
                )
                .then(
                    if (mine) {
                        Modifier
                    } else {
                        Modifier.border(
                            1.dp,
                            PetalHairline.copy(alpha = 0.7f),
                            RoundedCornerShape(
                                topStart = 20.dp,
                                topEnd = 20.dp,
                                bottomStart = 6.dp,
                                bottomEnd = 20.dp
                            )
                        )
                    }
                )
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Text(
                text = message.message,
                style = MaterialTheme.typography.bodyMedium,
                color = if (mine) PetalChatMineText else PetalChatTheirsText
            )
        }
    }
}
