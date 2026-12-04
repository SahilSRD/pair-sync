package com.pairsync.app

import com.pairsync.app.util.PairCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PairCodeTest {

    @Test
    fun generatedCodesHaveTheExpectedShape() {
        repeat(100) {
            val code = PairCode.generate()
            assertEquals(6, code.length)
            assertTrue(PairCode.isValid(code))
        }
    }

    @Test
    fun normalizeStripsInvalidCharactersAndUpperCases() {
        assertEquals("AB12CD", PairCode.normalize(" ab-12 cd "))
    }

    @Test
    fun normalizeTruncatesToSixCharacters() {
        assertEquals("ABC123", PairCode.normalize("abc123456"))
    }

    @Test
    fun invalidCodesAreRejected() {
        assertTrue(!PairCode.isValid("ABC"))
        assertTrue(!PairCode.isValid("ABC-12"))
    }
}
