package com.localvault.data.security

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream

/** Stored only inside the device-key authenticated envelope. */
internal class CredentialRecord(
    var version: Int,
    val iterations: Int,
    val verificationSalt: ByteArray,
    val verifier: ByteArray,
    val wrappingSalt: ByteArray,
    val wrappedKeys: ByteArray,
    var failures: Int = 0,
    var failedAt: Long = 0,
    var databaseReady: Boolean = false,
) : Closeable {
    fun encode(): ByteArray = ByteArrayOutputStream().use { buffer ->
        DataOutputStream(buffer).use {
            it.writeInt(version)
            it.writeInt(iterations)
            it.write(verificationSalt)
            it.write(verifier)
            it.write(wrappingSalt)
            it.writeInt(wrappedKeys.size)
            it.write(wrappedKeys)
            it.writeInt(failures)
            it.writeLong(failedAt)
            it.writeBoolean(databaseReady)
        }
        buffer.toByteArray()
    }

    override fun close() {
        verificationSalt.fill(0)
        verifier.fill(0)
        wrappingSalt.fill(0)
        wrappedKeys.fill(0)
    }
    override fun toString() = "CredentialRecord(REDACTED)"

    companion object {
        fun decode(bytes: ByteArray): CredentialRecord = DataInputStream(ByteArrayInputStream(bytes)).use {
            val version = it.readInt().also { value -> require(value in 1..2) }
            val cost = it.readInt().also { value -> require(value in PinKdf.ITERATIONS..PinKdf.MAX_ITERATIONS) }
            val verificationSalt = ByteArray(16).also(it::readFully)
            val verifier = ByteArray(32).also(it::readFully)
            val wrappingSalt = ByteArray(16).also(it::readFully)
            val size = it.readInt().also { value -> require(value == 93) } // 64 + GCM framing
            val wrappedKeys = ByteArray(size).also(it::readFully)
            val failures = it.readInt().also { value -> require(value in 0..1000) }
            val failedAt = it.readLong().also { value -> require(value >= 0) }
            val databaseReady = it.readBoolean()
            require(it.available() == 0) { "Trailing credential data" }
            CredentialRecord(version, cost, verificationSalt, verifier, wrappingSalt, wrappedKeys, failures, failedAt, databaseReady)
        }
    }
}
