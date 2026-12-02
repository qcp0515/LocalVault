package com.localvault.domain.security

import org.junit.Assert.*
import org.junit.Test

class SessionGateTest {
    @Test fun coldStartIsLocked() {
        val gate = SessionGate()
        assertEquals(VaultState.Locked, gate.state.value)
        assertThrows(VaultLockedException::class.java) { gate.requireActive(gate.ticket()) }
    }

    @Test fun backgroundLockRevokesAnUnlockStillInProgress() {
        val gate = SessionGate()
        val attempt = gate.ticket()
        gate.revoke()
        assertFalse(gate.activate(attempt))
        assertEquals(VaultState.Locked, gate.state.value)
    }

    @Test fun oldOperationCannotPublishIntoNewSession() {
        val gate = SessionGate()
        val old = gate.ticket()
        assertTrue(gate.activate(old))
        gate.revoke()
        val fresh = gate.ticket()
        assertTrue(gate.activate(fresh))
        assertThrows(VaultLockedException::class.java) { gate.requireActive(old) }
        gate.requireActive(fresh)
    }

    @Test fun repeatedLocksRemainEffective() {
        val gate = SessionGate()
        val old = gate.ticket()
        repeat(5) { gate.revoke() }
        assertFalse(gate.activate(old))
    }
}
