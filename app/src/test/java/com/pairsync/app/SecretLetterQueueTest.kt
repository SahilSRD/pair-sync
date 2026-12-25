package com.pairsync.app

import com.pairsync.app.data.model.SecretLetter
import com.pairsync.app.data.model.SecretLetterQueue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SecretLetterQueueTest {

    private fun letter(id: Long, sender: String, createdAt: String, body: String = "note $id") =
        SecretLetter(
            id = id,
            pairCode = "ABC234",
            senderId = sender,
            title = "Title $id",
            body = body,
            signature = "S",
            createdAt = createdAt
        )

    @Test
    fun selectsOldestUnreadPartnerLetterAndSkipsOwnAndConsumed() {
        val letters = listOf(
            letter(3, "partner", "2026-12-25T10:03:00Z"),
            letter(1, "me", "2026-12-25T10:00:00Z"),
            letter(2, "partner", "2026-12-25T10:01:00Z"),
            letter(4, "partner", "2026-12-25T10:02:00Z")
        )

        val first = SecretLetterQueue.nextIncomingLetter(letters, myUserId = "me", consumedIds = emptySet())
        assertEquals(2L, first?.id)

        val afterConsumingFirst = SecretLetterQueue.nextIncomingLetter(letters, myUserId = "me", consumedIds = setOf(2L))
        assertEquals(4L, afterConsumingFirst?.id)

        val afterConsumingAll = SecretLetterQueue.nextIncomingLetter(letters, myUserId = "me", consumedIds = setOf(2L, 3L, 4L))
        assertNull(afterConsumingAll)
    }

    @Test
    fun outgoingPendingLettersReturnsOnlyOwnOrderedOldestFirst() {
        val letters = listOf(
            letter(5, "me", "2026-12-25T12:00:00Z"),
            letter(2, "partner", "2026-12-25T11:00:00Z"),
            letter(1, "me", "2026-12-25T09:00:00Z")
        )

        val pending = SecretLetterQueue.outgoingPendingLetters(letters, myUserId = "me")
        assertEquals(listOf(1L, 5L), pending.map { it.id })
    }
}
