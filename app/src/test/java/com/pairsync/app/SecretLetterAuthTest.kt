package com.pairsync.app

import com.pairsync.app.util.SecretLetterAuth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretLetterAuthTest {

    @Test
    fun unconfiguredBuildNeverAuthenticates() {
        assertFalse(SecretLetterAuth.isConfigured("", ""))
        assertFalse(SecretLetterAuth.isConfigured("salt", "not-a-sha256"))
        assertFalse(SecretLetterAuth.verify("anything", "", ""))
    }

    @Test
    fun verifiesSaltedSha256AndTrimsWhitespace() {
        val salt = "test-salt-123"
        val hash = SecretLetterAuth.hash(salt, "moonlight-rose")
        assertEquals(64, hash.length)
        assertTrue(SecretLetterAuth.isConfigured(salt, hash))
        assertTrue(SecretLetterAuth.verify("moonlight-rose", salt, hash))
        assertTrue(SecretLetterAuth.verify("  moonlight-rose  ", salt, hash.uppercase()))
        assertFalse(SecretLetterAuth.verify("wrong-passphrase", salt, hash))
        assertFalse(SecretLetterAuth.verify("", salt, hash))
    }

    @Test
    fun differentSaltProducesDifferentHash() {
        assertFalse(
            SecretLetterAuth.hash("salt-a", "same") == SecretLetterAuth.hash("salt-b", "same")
        )
    }
}
