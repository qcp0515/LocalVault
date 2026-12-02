package com.localvault.domain.security

import org.junit.Assert.*
import org.junit.Test

class PinPolicyTest {
    @Test fun rejectsShortNonNumericRepeatedAndSequentialPins() {
        for (bad in listOf("83297", "123456", "111111", "321321", "abcd1234", "11111111", "12121212", "12341234",
            "12345678", "98765432", "78901234", "21098765")) {
            assertFalse(PinPolicy.isAcceptable(bad.toCharArray()))
        }
        assertTrue(PinPolicy.isAcceptable("97531864".toCharArray()))
        assertTrue(PinPolicy.isAcceptable("713862".toCharArray()))
    }

    @Test fun retryDelayIsBoundedAndClockRollbackDoesNotBypassIt() {
        assertEquals(0L, RetryPolicy.delayMillis(4))
        assertEquals(30_000L, RetryPolicy.delayMillis(5))
        assertEquals(60_000L, RetryPolicy.delayMillis(6))
        assertEquals(3_600_000L, RetryPolicy.delayMillis(1000))
        assertEquals(30_000L, RetryPolicy.remainingMillis(5, 100_000, 90_000))
        assertEquals(0L, RetryPolicy.remainingMillis(5, 100_000, 130_000))
    }
}
