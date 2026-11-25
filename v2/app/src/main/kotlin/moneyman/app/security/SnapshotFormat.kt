package moneyman.app.security

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import moneyman.data.security.SnapshotTable

/** Logical schema v2. SQL and paths never come from the file. */
internal object SnapshotFormat {
    private const val SchemaVersion = 2
    private const val MaxRows = 250_000
    private const val MaxCell = 1024 * 1024

    fun encode(tables: List<SnapshotTable>): ByteArray {
        val buffer = object : ByteArrayOutputStream() {
            override fun write(bytes: ByteArray, offset: Int, length: Int) {
                require(length <= BackupCodec.MAX_PAYLOAD_BYTES - size())
                super.write(bytes, offset, length)
            }
            override fun write(value: Int) {
                require(size() < BackupCodec.MAX_PAYLOAD_BYTES)
                super.write(value)
            }
            fun clear() = buf.fill(0)
        }
        try {
            DataOutputStream(buffer).use { output ->
                output.writeInt(SchemaVersion)
                output.writeInt(tables.size)
                for (table in tables) {
                    output.writeUTF(table.name)
                    output.writeInt(table.columns.size)
                    table.columns.forEach(output::writeUTF)
                    output.writeInt(table.rows.size)
                    for (row in table.rows) {
                        require(row.size == table.columns.size)
                        for (cell in row) {
                            if (cell == null) {
                                output.writeInt(-1)
                            } else {
                                val bytes = cell.encodeToByteArray()
                                try {
                                    require(bytes.size <= MaxCell)
                                    output.writeInt(bytes.size)
                                    output.write(bytes)
                                } finally {
                                    bytes.fill(0)
                                }
                            }
                        }
                    }
                }
            }
            return buffer.toByteArray()
        } finally {
            buffer.clear()
        }
    }

    fun decode(bytes: ByteArray): List<SnapshotTable> = DataInputStream(ByteArrayInputStream(bytes)).use { input ->
        require(input.readInt() == SchemaVersion)
        val tableCount = input.readInt()
        require(tableCount == 11)
        var remainingRows = MaxRows
        val tables = List(tableCount) {
            val name = input.readUTF()
            val columnCount = input.readInt()
            require(columnCount in 1..24)
            val columns = List(columnCount) { input.readUTF() }
            val rowCount = input.readInt()
            require(rowCount in 0..remainingRows && rowCount <= input.available() / (4 * columnCount))
            remainingRows -= rowCount
            val rows = List(rowCount) {
                List(columnCount) {
                    val length = input.readInt()
                    require(length in -1..minOf(MaxCell, input.available()))
                    if (length == -1) null else {
                        val data = ByteArray(length)
                        try {
                            input.readFully(data)
                            data.decodeToString(throwOnInvalidSequence = true)
                        } finally {
                            data.fill(0)
                        }
                    }
                }
            }
            SnapshotTable(name, columns, rows)
        }
        require(input.read() == -1)
        tables
    }
}
