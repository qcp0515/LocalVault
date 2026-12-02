package com.localvault.domain.security

enum class PasswordStrength(val label: String) {
    WEAK("弱"), FAIR("一般"), STRONG("较强"), VERY_STRONG("强"),
}

/** Local heuristic, not a cracking-time guarantee or a breached-password lookup. */
object StrengthEvaluator {
    fun evaluate(password: CharSequence): PasswordStrength {
        if (password.length < 8) return PasswordStrength.WEAK
        val lower = password.toString().lowercase()
        val common = listOf("password", "qwerty", "123456", "letmein", "admin", "welcome", "iloveyou")
        if (common.any(lower::contains) || password.toSet().size <= 3) return PasswordStrength.WEAK
        if ((1..password.length / 2).any { p ->
                password.length % p == 0 && password.indices.all { password[it] == password[it % p] }
            }) return PasswordStrength.WEAK
        val sequences = listOf("01234567890123456789", "98765432109876543210",
            "abcdefghijklmnopqrstuvwxyz", "zyxwvutsrqponmlkjihgfedcba")
        if (sequences.any { it.contains(lower) }) return PasswordStrength.WEAK
        val classes = listOf(password.any(Char::isUpperCase), password.any(Char::isLowerCase),
            password.any(Char::isDigit), password.any { !it.isLetterOrDigit() }).count { it }
        return when {
            password.length >= 20 && classes >= 3 -> PasswordStrength.VERY_STRONG
            password.length >= 14 && classes >= 3 -> PasswordStrength.STRONG
            password.length >= 12 && classes >= 2 -> PasswordStrength.FAIR
            else -> PasswordStrength.WEAK
        }
    }
}
