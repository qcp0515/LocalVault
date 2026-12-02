package com.localvault.domain.security

import java.security.SecureRandom
import javax.inject.Inject

data class GeneratorOptions(
    val length: Int = 20,
    val uppercase: Boolean = true,
    val lowercase: Boolean = true,
    val digits: Boolean = true,
    val symbols: Boolean = true,
)

class PasswordGenerator @Inject constructor() {
    private val random = SecureRandom()
    fun generate(options: GeneratorOptions): CharArray {
        require(options.length in 8..64)
        val groups = buildList {
            if (options.uppercase) add("ABCDEFGHIJKLMNOPQRSTUVWXYZ")
            if (options.lowercase) add("abcdefghijklmnopqrstuvwxyz")
            if (options.digits) add("0123456789")
            if (options.symbols) add("!@#\$%^&*()-_=+[]{};:,.?")
        }
        require(groups.isNotEmpty()) { "Select at least one character type" }
        val alphabet = groups.joinToString("")
        // Rejection sampling is uniform over strings containing every selected group.
        while (true) {
            val candidate = CharArray(options.length) { alphabet[random.nextInt(alphabet.length)] }
            if (groups.all { group -> candidate.any { it in group } }) return candidate
            candidate.fill('\u0000')
        }
    }
}
