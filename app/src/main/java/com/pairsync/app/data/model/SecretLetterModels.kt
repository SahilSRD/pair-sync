package com.pairsync.app.data.model

import com.pairsync.app.data.remote.SecretLetterRow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Insert payload for the dedicated `secret_letters` Supabase table. */
@Serializable
data class SecretLetterInsertRow(
    @SerialName("pair_code") val pair_code: String,
    @SerialName("sender_id") val sender_id: String,
    @SerialName("title") val title: String? = null,
    @SerialName("body") val body: String,
    @SerialName("signature") val signature: String? = null
)

/** UI model representing a single secret one-time letter. */
data class SecretLetter(
    val id: Long,
    val pairCode: String,
    val senderId: String,
    val title: String,
    val body: String,
    val signature: String,
    val createdAt: String?
)

/** Converts a wire row to the UI model. */
fun SecretLetterRow.toDomain(): SecretLetter = SecretLetter(
    id = id,
    pairCode = pair_code.orEmpty(),
    senderId = sender_id,
    title = title.orEmpty().trim(),
    body = body.orEmpty(),
    signature = signature.orEmpty().trim(),
    createdAt = created_at
)

/**
 * Pure-Kotlin queue selection logic for one-time letters:
 * - Outgoing letters are those written by this device, oldest first.
 * - Incoming letters are those written by the partner (`senderId != myUserId`), excluding any ID
 *   already consumed locally, ordered oldest first.
 */
object SecretLetterQueue {

    fun nextIncomingLetter(
        letters: List<SecretLetter>,
        myUserId: String,
        consumedIds: Set<Long>
    ): SecretLetter? = letters
        .asSequence()
        .filter { it.senderId.isNotBlank() && it.senderId != myUserId }
        .filter { it.id !in consumedIds }
        .filter { it.body.isNotBlank() }
        .sortedWith(compareBy<SecretLetter>({ it.createdAt.orEmpty() }, { it.id }))
        .firstOrNull()

    fun outgoingPendingLetters(
        letters: List<SecretLetter>,
        myUserId: String
    ): List<SecretLetter> = letters
        .filter { it.senderId == myUserId }
        .sortedWith(compareBy<SecretLetter>({ it.createdAt.orEmpty() }, { it.id }))
}
