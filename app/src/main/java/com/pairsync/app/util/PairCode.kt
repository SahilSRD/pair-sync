package com.pairsync.app.util

import java.security.SecureRandom

/** Generates and validates the six character pair codes used to link two devices. */
object PairCode {

    private val random = SecureRandom()

    /** Creates a random alphanumeric pair code without ambiguous characters. */
    fun generate(length: Int = Constants.PAIR_CODE_LENGTH): String {
        require(length > 0) { "length must be positive" }
        val alphabet = Constants.PAIR_CODE_ALPHABET
        return buildString {
            repeat(length) {
                append(alphabet[random.nextInt(alphabet.length)])
            }
        }
    }

    /** Normalises user input: upper case, only letters and digits, trimmed to six characters. */
    fun normalize(input: String): String =
        input.trim().uppercase().filter { it.isLetterOrDigit() }.take(Constants.PAIR_CODE_LENGTH)

    /** True when the value has the expected length and uses the pair code alphabet. */
    fun isValid(code: String): Boolean =
        code.length == Constants.PAIR_CODE_LENGTH && code.all { it in Constants.PAIR_CODE_ALPHABET }
}
