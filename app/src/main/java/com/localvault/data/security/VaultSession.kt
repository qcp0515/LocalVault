package com.localvault.data.security

import com.localvault.data.local.VaultDatabase
import com.localvault.data.local.VaultDatabaseFactory
import com.localvault.di.ApplicationScope
import com.localvault.domain.security.SessionGate
import com.localvault.domain.security.VaultLockedException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Only this owner may hold open DB connections or plaintext data keys. */
@Singleton
class VaultSession @Inject constructor(
    private val credentials: VaultCredentials,
    private val factory: VaultDatabaseFactory,
    @param:ApplicationScope private val scope: CoroutineScope,
) {
    private val gate = SessionGate()
    private val mutex = Mutex()
    val state = gate.state
    private var active: Active? = null

    private class Active(
        val generation: Long,
        val keys: KeyBundle,
        val opened: VaultDatabaseFactory.OpenDatabase,
    ) : AutoCloseable {
        override fun close() {
            try { opened.close() } finally { keys.close() }
        }
    }

    suspend fun isInitialized(): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            check(credentials.isInitialized() || !factory.exists()) {
                "Database exists but credentials are missing"
            }
            credentials.isInitialized()
        }
    }

    suspend fun unlock(pin: CharArray, create: Boolean = false) {
        val ticket = gate.ticket()
        try {
            withContext(Dispatchers.IO) {
                mutex.withLock {
                    if (gate.ticket() != ticket) throw VaultLockedException()
                    check(active?.let { gate.isActive(it.generation) } != true) { "Already unlocked" }
                    closeActive()
                    if (create) check(!factory.exists()) { "Refusing to replace an existing database" }
                    val ready = !create && credentials.isDatabaseReady()
                    if (ready) {
                        check(factory.exists()) { "Database missing; restore an encrypted backup" }
                    }
                    val keys = if (create) credentials.create(pin) else credentials.unlock(pin)
                    var candidate: Active? = null
                    try {
                        candidate = Active(ticket, keys, factory.open(keys.databaseKey))
                        if (!ready) credentials.markDatabaseReady()
                        if (!gate.activate(ticket)) throw VaultLockedException()
                        active = candidate
                        candidate = null
                    } finally {
                        candidate?.close()
                        if (active?.keys !== keys) keys.close()
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            lock()
            throw cancelled
        } finally { pin.fill('\u0000') }
    }

    /** Synchronous access revocation; serialized close waits only for the current DB operation. */
    fun lock() {
        gate.revoke()
        scope.launch(Dispatchers.IO) {
            mutex.withLock {
                if (active?.let { !gate.isActive(it.generation) } == true) closeActive()
            }
        }
    }

    suspend fun <T> withVault(
        discard: (T) -> Unit = {},
        action: suspend (VaultDatabase, ByteArray) -> T,
    ): T {
        val ticket = gate.ticket()
        gate.requireActive(ticket)
        var produced = false
        var result: T? = null
        try {
            return withContext(Dispatchers.IO) {
                mutex.withLock {
                    val current = active ?: throw VaultLockedException()
                    if (current.generation != ticket) throw VaultLockedException()
                    gate.requireActive(current.generation)
                    val value = action(current.opened.database, current.keys.fieldKey)
                    result = value
                    produced = true
                    gate.requireActive(current.generation)
                    value
                }
            }
        } catch (failure: Throwable) {
            // Also runs for prompt cancellation while dispatching a successful IO result.
            @Suppress("UNCHECKED_CAST")
            if (produced) discard(result as T)
            throw failure
        }
    }

    fun requireGeneration(generation: Long) = gate.requireActive(generation)

    internal fun unlockTicket(): Long = gate.ticket()

    internal suspend fun useKeyBundle(action: (ByteArray) -> Unit) {
        val ticket = gate.ticket()
        gate.requireActive(ticket)
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val current = active ?: throw VaultLockedException()
                if (current.generation != ticket) throw VaultLockedException()
                gate.requireActive(current.generation)
                val bytes = current.keys.encode()
                try {
                    action(bytes)
                    gate.requireActive(current.generation)
                } finally { bytes.fill(0) }
            }
        }
    }

    internal suspend fun unlockBiometric(keys: KeyBundle, ticket: Long) {
        try {
            withContext(Dispatchers.IO) {
                mutex.withLock {
                    if (gate.ticket() != ticket) throw VaultLockedException()
                    check(credentials.isInitialized() && credentials.isDatabaseReady() && factory.exists())
                    closeActive()
                    var candidate: Active? = null
                    try {
                        candidate = Active(ticket, keys, factory.open(keys.databaseKey))
                        if (!gate.activate(ticket)) throw VaultLockedException()
                        active = candidate
                        candidate = null
                    } finally {
                        candidate?.close()
                        if (active?.keys !== keys) keys.close()
                    }
                }
            }
        } catch (failure: Throwable) {
            keys.close()
            lock()
            throw failure
        }
    }

    suspend fun changePin(oldPin: CharArray, newPin: CharArray) {
        try {
            withVault { _, _ -> credentials.changePin(oldPin, newPin) }
        } finally {
            oldPin.fill('\u0000')
            newPin.fill('\u0000')
        }
    }

    private fun closeActive() {
        val old = active
        active = null
        old?.close()
    }
}
