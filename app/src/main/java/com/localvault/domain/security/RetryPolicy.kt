package com.localvault.domain.security

object RetryPolicy {
    fun delayMillis(failures: Int): Long = when {
        failures < 5 -> 0L
        else -> minOf(30_000L * (1L shl minOf(failures - 5, 7)), 3_600_000L)
    }

    fun remainingMillis(failures: Int, failedAt: Long, now: Long): Long {
        val delay = delayMillis(failures)
        // A backwards wall-clock adjustment must not erase the persisted wait.
        return (delay - (now - failedAt).coerceAtLeast(0)).coerceAtLeast(0)
    }
}
