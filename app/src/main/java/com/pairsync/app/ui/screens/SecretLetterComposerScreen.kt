package com.pairsync.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MailOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pairsync.app.data.model.SecretLetter
import com.pairsync.app.ui.components.CompactCard
import com.pairsync.app.ui.components.SectionTitle
import com.pairsync.app.ui.theme.PetalEmerald
import com.pairsync.app.ui.theme.PetalHairline
import com.pairsync.app.ui.theme.PetalOnPrimary
import com.pairsync.app.ui.theme.PetalOnSurfaceVariant
import com.pairsync.app.ui.theme.PetalPrimary
import com.pairsync.app.ui.theme.PetalSecondary
import com.pairsync.app.util.TimeUtils

/**
 * Intentionally inconspicuous passphrase dialog opened by 7 quick taps on the version subtitle.
 * Wrong entries close silently with no hint about what the dialog unlocks.
 */
@Composable
fun DiagnosticsPassphraseDialog(
    onVerify: (String) -> Boolean,
    onAuthenticated: () -> Unit,
    onDismiss: () -> Unit
) {
    var passphrase by remember { mutableStateOf("") }

    fun submit() {
        val candidate = passphrase
        passphrase = ""
        if (onVerify(candidate)) {
            onAuthenticated()
        } else {
            onDismiss()
        }
    }

    AlertDialog(
        onDismissRequest = {
            passphrase = ""
            onDismiss()
        },
        title = {
            Text("Diagnostics", style = MaterialTheme.typography.titleMedium)
        },
        text = {
            OutlinedTextField(
                value = passphrase,
                onValueChange = { passphrase = it },
                label = { Text("Access key") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(onClick = ::submit) {
                Text("Continue", style = MaterialTheme.typography.labelLarge)
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    passphrase = ""
                    onDismiss()
                }
            ) {
                Text("Cancel", style = MaterialTheme.typography.labelLarge)
            }
        }
    )
}

/**
 * Hidden composer screen for writing, queueing, editing, and canceling one-time silent letters.
 * Automatically closes on Back or app lock and clears local state on exit.
 */
@Composable
fun SecretLetterComposerScreen(
    pairCode: String?,
    pendingLetters: List<SecretLetter>,
    loading: Boolean,
    error: String?,
    onRefresh: () -> Unit,
    onPublish: (title: String, body: String, signature: String, onSuccess: () -> Unit) -> Unit,
    onUpdate: (id: Long, title: String, body: String, signature: String, onSuccess: () -> Unit) -> Unit,
    onCancelLetter: (id: Long) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var signature by remember { mutableStateOf("") }
    var editingId by remember { mutableStateOf<Long?>(null) }
    var localNotice by remember { mutableStateOf<String?>(null) }
    var confirmDeleteId by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(Unit) {
        onRefresh()
    }

    BackHandler { onClose() }

    fun resetDraft() {
        title = ""
        body = ""
        signature = ""
        editingId = null
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(bottom = 28.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.Rounded.ArrowBack,
                    contentDescription = "Close",
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Sealed Notes",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Silent one-time delivery",
                    style = MaterialTheme.typography.labelSmall,
                    color = PetalOnSurfaceVariant
                )
            }
            IconButton(
                onClick = onRefresh,
                enabled = !loading,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Refresh queue",
                    tint = PetalOnSurfaceVariant
                )
            }
        }

        if (pairCode.isNullOrBlank()) {
            CompactCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Text(
                    text = "Pair your device first before publishing a note.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(16.dp)
                )
            }
            return
        }

        SectionTitle(text = if (editingId != null) "Edit queued note" else "Write a note")
        CompactCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(80) },
                    label = { Text("Title (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it.take(MAX_LETTER_BODY_CHARS) },
                    label = { Text("Letter") },
                    placeholder = { Text("Write something they'll see once…") },
                    minLines = 6,
                    maxLines = 14,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "${body.length}/$MAX_LETTER_BODY_CHARS",
                    style = MaterialTheme.typography.labelSmall,
                    color = PetalOnSurfaceVariant,
                    modifier = Modifier.align(Alignment.End)
                )
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedTextField(
                    value = signature,
                    onValueChange = { signature = it.take(50) },
                    label = { Text("Signature (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Delivered silently on their next app open, one note per open, then deleted after they confirm closing it.",
                    style = MaterialTheme.typography.labelSmall,
                    color = PetalOnSurfaceVariant
                )

                if (error != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = error,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (localNotice != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = localNotice.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = PetalEmerald
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (editingId != null) {
                        OutlinedButton(
                            onClick = {
                                resetDraft()
                                localNotice = null
                            },
                            enabled = !loading,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text("Cancel edit", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    Button(
                        onClick = {
                            localNotice = null
                            val activeEdit = editingId
                            if (activeEdit != null) {
                                onUpdate(activeEdit, title, body, signature) {
                                    resetDraft()
                                    localNotice = "Queued note updated."
                                }
                            } else {
                                onPublish(title, body, signature) {
                                    resetDraft()
                                    localNotice = "Queued silently for their next open."
                                }
                            }
                        },
                        enabled = !loading && body.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = PetalPrimary,
                            contentColor = PetalOnPrimary
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        if (loading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = PetalOnPrimary
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Send,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (editingId != null) "Save changes" else "Publish silently",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))
        SectionTitle(
            text = "Unread queue",
            trailing = "${pendingLetters.size} pending"
        )
        if (pendingLetters.isEmpty()) {
            CompactCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
            ) {
                Row(
                    modifier = Modifier.padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MailOutline,
                        contentDescription = null,
                        tint = PetalSecondary.copy(alpha = 0.7f),
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "No notes waiting in the queue.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = PetalOnSurfaceVariant
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                pendingLetters.forEachIndexed { index, letter ->
                    PendingLetterCard(
                        order = index + 1,
                        letter = letter,
                        onEdit = {
                            editingId = letter.id
                            title = letter.title
                            body = letter.body
                            signature = letter.signature
                            localNotice = null
                        },
                        onDelete = { confirmDeleteId = letter.id }
                    )
                }
            }
        }
    }

    val deleteTarget = confirmDeleteId
    if (deleteTarget != null) {
        AlertDialog(
            onDismissRequest = { confirmDeleteId = null },
            title = { Text("Remove queued note?", style = MaterialTheme.typography.titleMedium) },
            text = {
                Text(
                    text = "This note has not been opened yet. Deleting it removes it permanently.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDeleteId = null
                        if (editingId == deleteTarget) resetDraft()
                        onCancelLetter(deleteTarget)
                    }
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteId = null }) {
                    Text("Keep")
                }
            }
        )
    }
}

@Composable
private fun PendingLetterCard(
    order: Int,
    letter: SecretLetter,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    CompactCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(PetalPrimary.copy(alpha = 0.16f))
                        .border(1.dp, PetalPrimary.copy(alpha = 0.35f), RoundedCornerShape(50))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "#$order",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = PetalSecondary
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = letter.title.ifBlank { "Untitled note" },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onEdit, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = "Edit queued note",
                        tint = PetalSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = "Delete queued note",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Text(
                text = letter.body,
                style = MaterialTheme.typography.bodySmall,
                color = PetalOnSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (letter.signature.isNotBlank()) "— ${letter.signature}" else "No signature",
                    style = MaterialTheme.typography.labelSmall,
                    color = PetalOnSurfaceVariant
                )
                Text(
                    text = TimeUtils.full(letter.createdAt).ifBlank { "Pending" },
                    style = MaterialTheme.typography.labelSmall,
                    color = PetalOnSurfaceVariant
                )
            }
        }
    }
}

private const val MAX_LETTER_BODY_CHARS = 4_000
