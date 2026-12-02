package com.localvault.domain.security

object PinPolicy {
    const val MIN_LENGTH = 6
    const val MAX_LENGTH = 64

    fun isNumeric(pin: CharArray): Boolean =
        pin.size in MIN_LENGTH..MAX_LENGTH && pin.all { it in '0'..'9' }

    fun isAcceptable(pin: CharArray): Boolean {
        if (!isNumeric(pin)) return false
        // Reject repeated periods such as 11111111, 12121212 and 12341234.
        if ((1..pin.size / 2).any { period ->
                pin.size % period == 0 && pin.indices.all { pin[it] == pin[it % period] }
            }) return false
        val ascending = (1 until pin.size).all {
            (pin[it - 1].digitToInt() + 1) % 10 == pin[it].digitToInt()
        }
        val descending = (1 until pin.size).all {
            (pin[it - 1].digitToInt() + 9) % 10 == pin[it].digitToInt()
        }
        return !ascending && !descending
    }
}
