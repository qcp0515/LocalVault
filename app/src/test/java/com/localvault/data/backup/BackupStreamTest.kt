package com.localvault.data.backup

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.EOFException
import javax.crypto.AEADBadTagException

class BackupStreamTest {
    private fun phrase() = "sample offline archive".toCharArray()
    private fun archive(): ByteArray {
        val bytes = ByteArrayOutputStream()
        val phrase = phrase()
        BackupStream.Writer(bytes, phrase).use {
            assertTrue(phrase.all { char -> char == '\u0000' })
            val record = byteArrayOf(1, 2, 3)
            it.frame(record)
            assertArrayEquals(ByteArray(3), record)
            it.frame(byteArrayOf(4, 5, 6))
            it.frame(byteArrayOf(0))
        }
        return bytes.toByteArray()
    }

    private fun checkRecords(archive: ByteArray) {
        val phrase = phrase()
        BackupStream.Reader(archive.inputStream(), phrase).use {
            assertTrue(phrase.all { char -> char == '\u0000' })
            assertArrayEquals(byteArrayOf(1, 2, 3), it.frame())
            assertArrayEquals(byteArrayOf(4, 5, 6), it.frame())
            assertArrayEquals(byteArrayOf(0), it.frame())
            it.requireEof()
        }
    }

    @Test fun frameRoundTrip() = checkRecords(archive())

    @Test fun rejectMissingOrTrailingBytes() {
        val bytes = archive()
        assertThrows(EOFException::class.java) { checkRecords(bytes.copyOf(bytes.size - 1)) }
        assertThrows(IllegalArgumentException::class.java) { checkRecords(bytes + byteArrayOf(8)) }
    }

    @Test fun rejectReorderedOrDamagedRecords() {
        val bytes = archive()
        val start = BackupStream.header.size + 16
        val firstLength = 4 + 29 + 3
        val reordered = bytes.clone()
        bytes.copyInto(reordered, start, start + firstLength, start + 2 * firstLength)
        assertThrows(AEADBadTagException::class.java) { checkRecords(reordered) }
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        assertThrows(AEADBadTagException::class.java) { checkRecords(bytes) }
    }
}
