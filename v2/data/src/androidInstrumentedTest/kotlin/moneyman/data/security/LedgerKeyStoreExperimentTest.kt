package moneyman.data.security

import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.security.KeyStore
import java.util.UUID
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class LedgerKeyStoreExperimentTest {
    @Test
    fun freshWrapperInstanceReopensKeyAndMissingAliasFailsClosed() = useFixture { dir, alias ->
        val ledger = File(dir, "encrypted-fixture.db")
        val store = AndroidLedgerKeyStore(dir, alias)
        val original = store.initializeNew(listOf(ledger))
        try {
            val reopened = AndroidLedgerKeyStore(dir, alias).openExisting()
            try {
                assertArrayEquals(original, reopened)
            } finally {
                reopened.fill(0)
            }
            val wrapped = File(dir, "wrapped-key").readBytes()
            ledger.writeText("synthetic ledger sentinel")
            keystore().deleteEntry(alias)
            assertFailure(LedgerKeyFailure.MISSING_DEVICE_KEY) { store.openExisting() }
            assertFailure(LedgerKeyFailure.EXISTING_KEY_OR_LEDGER) { store.initializeNew(listOf(ledger)) }
            assertArrayEquals(wrapped, File(dir, "wrapped-key").readBytes())
            assertEquals("synthetic ledger sentinel", ledger.readText())
        } finally {
            original.fill(0)
        }
    }

    @Test
    fun ledgerSidecarsPreventKeyInitialization() = useFixture { dir, alias ->
        val ledger = File(dir, "encrypted-fixture.db")
        val wal = File(dir, "encrypted-fixture.db-wal")
        wal.writeText("synthetic WAL sentinel")
        val store = AndroidLedgerKeyStore(dir, alias)
        assertFailure(LedgerKeyFailure.MISSING_WRAPPED_KEY) { store.openExisting() }
        assertFailure(LedgerKeyFailure.EXISTING_KEY_OR_LEDGER) { store.initializeNew(listOf(ledger)) }
        assertEquals("synthetic WAL sentinel", wal.readText())
        assertEquals(false, keystore().containsAlias(alias))
    }

    private fun useFixture(test: (File, String) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().context
        val suffix = UUID.randomUUID().toString()
        val alias = "moneyman-test-$suffix"
        val directory = File(context.noBackupFilesDir, "ledger-test-$suffix")
        check(directory.mkdir())
        try {
            test(directory, alias)
        } finally {
            keystore().deleteEntry(alias)
            directory.deleteRecursively()
        }
    }

    private fun assertFailure(reason: LedgerKeyFailure, action: () -> Unit) {
        val failure = assertThrows(LedgerKeyException::class.java) { action() }
        assertEquals(reason, failure.reason)
    }

    private fun keystore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
}
