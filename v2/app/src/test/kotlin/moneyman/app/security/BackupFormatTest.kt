package moneyman.app.security

import java.nio.ByteBuffer
import moneyman.data.security.SnapshotTable
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupFormatTest {
    private val passphrase = "an offline test passphrase".toCharArray()
    private val tables = List(11) { index ->
        SnapshotTable("table_$index", listOf("name", "data"), listOf(listOf("東京", null), listOf("", "💳")))
    }

    @Test
    fun encryptsAndDecodesNullableUnicodeSnapshot() {
        val snapshot = SnapshotFormat.encode(tables)
        val encrypted = BackupCodec.encrypt(snapshot, passphrase)
        val secondExport = BackupCodec.encrypt(snapshot, passphrase)

        assertFalse(encrypted.contentEquals(secondExport))
        val decoded = BackupCodec.decrypt(encrypted, passphrase)
        assertArrayEquals(snapshot, decoded)
        assertEquals(tables, SnapshotFormat.decode(decoded))
    }

    @Test
    fun rejectsWrongPassphraseAndChangesToNonceOrTag() {
        val encrypted = BackupCodec.encrypt(byteArrayOf(1, 2, 3), passphrase)

        assertThrows(IllegalArgumentException::class.java) {
            BackupCodec.decrypt(encrypted, "different key".toCharArray())
        }
        for (offset in listOf(35, encrypted.lastIndex)) {
            val damaged = encrypted.copyOf()
            damaged[offset] = (damaged[offset].toInt() xor 1).toByte()
            assertThrows(IllegalArgumentException::class.java) { BackupCodec.decrypt(damaged, passphrase) }
        }
    }

    @Test
    fun rejectsInvalidEnvelopeBoundsAndFraming() {
        val encrypted = BackupCodec.encrypt(byteArrayOf(1), passphrase)
        assertThrows(IllegalArgumentException::class.java) { BackupCodec.encrypt(byteArrayOf(), passphrase) }
        assertThrows(IllegalArgumentException::class.java) { BackupCodec.encrypt(byteArrayOf(1), CharArray(1025)) }
        assertThrows(IllegalArgumentException::class.java) { BackupCodec.decrypt(encrypted.copyOf(20), passphrase) }
        val malformed = encrypted.copyOf()
        ByteBuffer.wrap(malformed).putInt(15, Int.MAX_VALUE)
        assertThrows(IllegalArgumentException::class.java) { BackupCodec.decrypt(malformed, passphrase) }
    }

    @Test
    fun rejectsInvalidSnapshotBoundsAndTrailingData() {
        val valid = SnapshotFormat.encode(tables)
        for ((offset, value) in listOf(0 to 99, 4 to 12)) {
            val malformed = valid.copyOf()
            ByteBuffer.wrap(malformed).putInt(offset, value)
            assertThrows(IllegalArgumentException::class.java) { SnapshotFormat.decode(malformed) }
        }
        assertThrows(IllegalArgumentException::class.java) { SnapshotFormat.decode(valid + byteArrayOf(0)) }
        val oversizeCell = tables.first().copy(rows = listOf(listOf("x".repeat(1_048_577), null)))
        assertThrows(IllegalArgumentException::class.java) { SnapshotFormat.encode(listOf(oversizeCell) + tables.drop(1)) }
    }
}
