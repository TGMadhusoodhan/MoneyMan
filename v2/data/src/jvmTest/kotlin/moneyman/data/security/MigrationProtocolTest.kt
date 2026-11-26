package moneyman.data.security

import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.TRUNCATE_EXISTING
import java.nio.file.StandardOpenOption.WRITE
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MigrationProtocolTest {
    @Test
    fun restartResumesAfterEveryDurableTransition() = runBlocking {
        for (phase in MigrationPhase.entries.filter { it !in setOf(MigrationPhase.NOT_STARTED, MigrationPhase.RECOVERY_REQUIRED) }) {
            val disk = Fixture().apply { stopAfter = phase }
            assertFailsWith<SimulatedStop> { MigrationProtocol(disk).run() }
            assertEquals(phase, disk.marker.phase)
            val copies = disk.copies
            assertEquals(MigrationPhase.VERIFIED, MigrationProtocol(disk).run())
            assertEquals(disk.original, disk.staged)
            assertEquals(if (phase <= MigrationPhase.COPYING) copies + 1 else copies, disk.copies)
            assertEquals(1, disk.selectedOpenings)
        }
    }

    @Test
    fun interruptedCopyRetriesAgainstFrozenSource() = runBlocking {
        val disk = Fixture().apply { interruptCopy = true }
        assertFailsWith<SimulatedStop> { MigrationProtocol(disk).run() }
        assertEquals(MigrationPhase.COPYING, disk.marker.phase)
        assertNull(disk.staged)
        assertEquals(MigrationPhase.VERIFIED, MigrationProtocol(disk).run())
        assertEquals(2, disk.copies)
        assertEquals(disk.original, disk.staged)
    }

    @Test
    fun tamperedStageAfterValidationNeverSwitches() = runBlocking {
        val disk = Fixture().apply { stopAfter = MigrationPhase.READY_TO_SWITCH }
        assertFailsWith<SimulatedStop> { MigrationProtocol(disk).run() }
        disk.staged = LedgerEvidence(2, "b".repeat(64))
        assertEquals(MigrationPhase.RECOVERY_REQUIRED, MigrationProtocol(disk).run())
        assertEquals(0, disk.selectedOpenings)
        assertEquals(MigrationPhase.RECOVERY_REQUIRED, MigrationProtocol(disk).run())
        assertEquals(1, disk.copies)
    }

    @Test
    fun lostKeyBeforeVerificationNeverSelectsPlaintextOrRecopies() = runBlocking {
        val disk = Fixture().apply { stopAfter = MigrationPhase.SWITCHED }
        assertFailsWith<SimulatedStop> { MigrationProtocol(disk).run() }
        disk.correctKey = false
        assertEquals(MigrationPhase.RECOVERY_REQUIRED, MigrationProtocol(disk).run())
        assertEquals(1, disk.selectedOpenings)
        assertEquals(1, disk.copies)
        assertEquals(disk.original, disk.staged)
    }

    @Test
    fun unreadableMarkerPreventsAnyPreparationOrCopy() = runBlocking {
        val disk = Fixture().apply { unreadableMarker = true }
        assertFailsWith<IllegalStateException> { MigrationProtocol(disk).run() }
        assertEquals(0, disk.copies)
        assertEquals(0, disk.selectedOpenings)
        assertNull(disk.staged)
    }

    @Test
    fun fileBackedMarkerResumesWithANewWorkspaceAndPreservesSource() = runBlocking {
        val root = Files.createTempDirectory("moneyman-protocol-")
        val original = byteArrayOf(1, 2, 3, 4)
        try {
            Files.write(root.resolve("source.fixture"), original)
            assertFailsWith<SimulatedStop> { MigrationProtocol(FileFixture(root, true)).run() }
            assertTrue(Files.readString(root.resolve("marker")).startsWith("SWITCHED\n"))
            assertEquals(MigrationPhase.VERIFIED, MigrationProtocol(FileFixture(root, false)).run())
            assertTrue(Files.readString(root.resolve("marker")).startsWith("VERIFIED\n"))
            assertTrue(Files.readAllBytes(root.resolve("source.fixture")).contentEquals(original))
        } finally {
            root.toFile().deleteRecursively()
        }
        Unit
    }

    /** Persistence fixture only. These four synthetic bytes do not represent a real database. */
    private class FileFixture(private val root: Path, private val interruptAtSwitch: Boolean) : MigrationWorkspace {
        private val source = root.resolve("source.fixture")
        private val staged = root.resolve("stage.fixture")
        private val marker = root.resolve("marker")

        override suspend fun <T> exclusive(run: suspend () -> T): T =
            FileChannel.open(root.resolve("lock"), CREATE, WRITE).use { channel ->
                channel.lock().use { run() }
            }

        override suspend fun readMarker(): MigrationMarker {
            if (!Files.exists(marker)) {
                check(!Files.exists(staged))
                return MigrationMarker(MigrationPhase.NOT_STARTED)
            }
            val fields = Files.readString(marker).split('\n')
            require(fields.size == 3)
            val evidence = if (fields[1].isEmpty()) null else LedgerEvidence(fields[1].toInt(), fields[2])
            return MigrationMarker(MigrationPhase.valueOf(fields[0]), evidence)
        }

        override suspend fun saveMarker(marker: MigrationMarker) {
            val temporary = root.resolve("marker.next")
            val serialized = "${marker.phase}\n${marker.source?.schemaVersion ?: ""}\n${marker.source?.logicalDigest.orEmpty()}"
            FileChannel.open(temporary, CREATE, WRITE, TRUNCATE_EXISTING).use { channel ->
                val bytes = ByteBuffer.wrap(serialized.toByteArray())
                while (bytes.hasRemaining()) channel.write(bytes)
                channel.force(true)
            }
            Files.move(temporary, this.marker, ATOMIC_MOVE, REPLACE_EXISTING)
            FileChannel.open(root, READ).use { it.force(true) }
            if (interruptAtSwitch && marker.phase == MigrationPhase.SWITCHED) throw SimulatedStop()
        }

        override suspend fun prepareSource() = evidence(source)
        override suspend fun copyToStaging(expected: LedgerEvidence) {
            check(evidence(source) == expected)
            Files.copy(source, staged, REPLACE_EXISTING)
        }

        override suspend fun verifyStaging(expected: LedgerEvidence) = evidence(staged) == expected
        override suspend fun verifySelected(expected: LedgerEvidence) = evidence(staged) == expected

        private fun evidence(path: Path): LedgerEvidence {
            val digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))
            return LedgerEvidence(2, digest.joinToString("") { "%02x".format(it) })
        }
    }

    private class SimulatedStop : RuntimeException()

    private class Fixture : MigrationWorkspace {
        private val lock = Mutex()
        val original = LedgerEvidence(2, "a".repeat(64))
        var staged: LedgerEvidence? = null
        var marker = MigrationMarker(MigrationPhase.NOT_STARTED)
        var stopAfter: MigrationPhase? = null
        var correctKey = true
        var unreadableMarker = false
        var interruptCopy = false
        var copies = 0
        var selectedOpenings = 0

        override suspend fun <T> exclusive(run: suspend () -> T): T = lock.withLock { run() }
        override suspend fun readMarker(): MigrationMarker {
            check(!unreadableMarker)
            return marker
        }

        override suspend fun saveMarker(marker: MigrationMarker) {
            this.marker = marker
            if (marker.phase == stopAfter) {
                stopAfter = null
                throw SimulatedStop()
            }
        }

        override suspend fun prepareSource(): LedgerEvidence = original
        override suspend fun copyToStaging(expected: LedgerEvidence) {
            assertEquals(MigrationPhase.COPYING, marker.phase)
            assertEquals(original, expected)
            copies++
            if (interruptCopy) {
                interruptCopy = false
                throw SimulatedStop()
            }
            staged = expected
        }

        override suspend fun verifyStaging(expected: LedgerEvidence): Boolean {
            assertTrue(marker.phase in setOf(MigrationPhase.VALIDATING, MigrationPhase.READY_TO_SWITCH))
            return correctKey && staged == expected
        }

        override suspend fun verifySelected(expected: LedgerEvidence): Boolean {
            assertEquals(MigrationPhase.SWITCHED, marker.phase)
            selectedOpenings++
            return correctKey && staged == expected
        }
    }
}
