package com.localvault.domain.security

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface VaultState {
    data object Locked : VaultState
    data class Unlocked(val generation: Long) : VaultState
}

class VaultLockedException : IllegalStateException("Vault is locked")

/** Revokes access synchronously, including an unlock that is still deriving/opening keys. */
class SessionGate {
    private var generation = 0L
    private val mutableState = MutableStateFlow<VaultState>(VaultState.Locked)
    val state: StateFlow<VaultState> = mutableState.asStateFlow()

    @Synchronized fun ticket(): Long = generation

    @Synchronized fun activate(ticket: Long): Boolean {
        if (ticket != generation) return false
        mutableState.value = VaultState.Unlocked(ticket)
        return true
    }

    @Synchronized fun revoke() {
        generation++
        mutableState.value = VaultState.Locked
    }

    @Synchronized fun isActive(ticket: Long): Boolean =
        generation == ticket && mutableState.value == VaultState.Unlocked(ticket)

    fun requireActive(ticket: Long) {
        if (!isActive(ticket)) throw VaultLockedException()
    }
}
