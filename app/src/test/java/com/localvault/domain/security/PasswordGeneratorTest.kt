package com.localvault.domain.security

import org.junit.Assert.*
import org.junit.Test

class PasswordGeneratorTest {
    private val generator = PasswordGenerator()

    @Test fun respectsAllSelectedGroupsAndLengthBounds() {
        for (length in listOf(8, 20, 64)) repeat(100) {
            val value = generator.generate(GeneratorOptions(length))
            assertEquals(length, value.size)
            assertTrue(value.any { it in 'A'..'Z' })
            assertTrue(value.any { it in 'a'..'z' })
            assertTrue(value.any { it in '0'..'9' })
            assertTrue(value.any { !it.isLetterOrDigit() })
        }
    }
    @Test fun singleGroupAndInvalidOptions() {
        val digits = generator.generate(GeneratorOptions(64, uppercase = false, lowercase = false, symbols = false))
        assertTrue(digits.all { it in '0'..'9' })
        assertThrows(IllegalArgumentException::class.java) { generator.generate(GeneratorOptions(7)) }
        assertThrows(IllegalArgumentException::class.java) {
            generator.generate(GeneratorOptions(20, false, false, false, false))
        }
    }
    @Test fun commonAndRepeatedPasswordsAreNotRatedStrong() {
        for (value in listOf("Password123456!", "abcabcabcabcabcabc", "12345678", "aaaaaaaaaaaaaaaaaaa")) {
            assertEquals(PasswordStrength.WEAK, StrengthEvaluator.evaluate(value))
        }
        assertEquals(PasswordStrength.VERY_STRONG, StrengthEvaluator.evaluate("6r&Jm#9ZpT5!kL2@vB8x"))
    }
}
