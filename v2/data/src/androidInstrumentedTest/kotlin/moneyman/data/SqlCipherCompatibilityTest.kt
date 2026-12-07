package moneyman.data

import android.database.sqlite.SQLiteDatabase as FrameworkSQLite
import android.database.sqlite.SQLiteException as FrameworkSQLiteException
import android.os.Build
import android.system.Os
import android.system.OsConstants
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.security.SecureRandom
import java.util.UUID
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import moneyman.data.security.exportSnapshot
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test

/** Path A probe. Only UUID-named disposable files beneath the test target's cache are opened. */
class SqlCipherCompatibilityTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test
    fun actualRoomLedgerEncryptsWalReopensAndRejectsWrongKeyAndPlaintextReaders() = runBlocking {
        withDisposableDatabase { file, key ->
            val marker = "moneyman-cipher-probe-${UUID.randomUUID()}"
            val expense = syntheticEntry(marker)
            val expected = openLedger(file, key).use { database ->
                val repo = LedgerRepository(database)
                repo.saveAccount(AccountRow("checking", "Synthetic checking", "CHECKING"))

                val reactive = async(start = CoroutineStart.UNDISPATCHED) {
                    withTimeout(15_000) { repo.entries.first { rows -> rows.any { it.id == expense.id } } }
                }
                repo.saveEntry(expense)
                assertEquals(listOf(expense), reactive.await())

                // This is the Android compatibility path for the repository's KMP writer transaction.
                try {
                    repo.saveEntry(expense.copy(id = "invalid-fk", account = "missing"))
                    fail("Expected foreign-key rollback")
                } catch (expected: FrameworkSQLiteException) {
                    // The synthetic parent account does not exist.
                }
                assertEquals(listOf(expense), repo.entries.first())
                val beforeRollback = database.exportSnapshot()
                try {
                    database.useWriterConnection { writer ->
                        writer.immediateTransaction {
                            usePrepared("UPDATE ledger SET title = 'changed-but-not-committed'") { it.step() }
                            throw ProbeRollback()
                        }
                    }
                } catch (expected: ProbeRollback) {
                    // The explicit failure must roll back the update.
                }
                assertEquals(beforeRollback, database.exportSnapshot())
                assertEquals("wal", database.openHelper.writableDatabase.query("PRAGMA journal_mode").use {
                    assertTrue(it.moveToFirst())
                    it.getString(0).lowercase()
                })
                val wal = File(file.path + "-wal")
                assertTrue("No nonempty WAL was available for inspection", wal.isFile && wal.length() > 0)
                assertEncryptedFiles(file, marker)
                database.exportSnapshot()
            }

            openLedger(file, key).use { database ->
                assertEquals(listOf(expense), LedgerRepository(database).entries.first())
                assertEquals(expected, database.exportSnapshot())
                assertEquals(2, database.openHelper.writableDatabase.version)
                assertEquals("ok", database.openHelper.writableDatabase.query("PRAGMA integrity_check").use {
                    assertTrue(it.moveToFirst())
                    it.getString(0)
                })
            }

            val incorrect = key.copyOf().apply { this[0] = (this[0].toInt() xor 1).toByte() }
            try {
                val wrongKeyCopy = file.copyTo(File(file.parentFile, "wrong-key-probe.db"))
                val originalBytes = wrongKeyCopy.readBytes()
                try {
                    openLedger(wrongKeyCopy, incorrect).use { LedgerRepository(it).entries.first() }
                    fail("Room accepted the incorrect key")
                } catch (expected: FrameworkSQLiteException) {
                    // SQLCipher could not decrypt the schema with this key.
                }
                assertArrayEquals("Wrong-key open modified or removed the disposable copy",
                    originalBytes, wrongKeyCopy.readBytes())
            } finally {
                incorrect.fill(0)
            }

            try {
                FrameworkSQLite.openDatabase(file.path, null,
                    FrameworkSQLite.OPEN_READONLY or FrameworkSQLite.NO_LOCALIZED_COLLATORS, { }).use { plain ->
                    plain.rawQuery("SELECT id FROM ledger", null).use { it.moveToFirst() }
                }
                fail("Plain SQLite could read the encrypted schema")
            } catch (expected: FrameworkSQLiteException) {
                // Android's standard SQLite could not open the encrypted schema.
            }
            openLedger(file, key).use { assertEquals(expected, it.exportSnapshot()) }
            assertEncryptedFiles(file, marker)
        }
    }

    @Test
    fun currentRoomMigratesEncryptedVersionOneAndReopensWithoutLosingLedgerRows() = runBlocking {
        withDisposableDatabase { file, key ->
            val marker = "moneyman-cipher-migration-${UUID.randomUUID()}"
            val v1Schema = instrumentation.context.assets.open("automation-migration-v1.sql")
                .bufferedReader().use { it.readText() }
            val callback = object : SupportSQLiteOpenHelper.Callback(1) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    v1Schema.split(';').map(String::trim).filter(String::isNotEmpty).forEach(db::execSQL)
                    db.execSQL("INSERT INTO accounts(id,name,kind) VALUES('checking','Synthetic checking','CHECKING')")
                    db.execSQL(
                        "INSERT INTO ledger(id,type,amount,account,day,title,createdAt,modifiedAt) VALUES(?,?,?,?,?,?,?,?)",
                        arrayOf<Any>("probe-expense", "EXPENSE", 83500L, "checking", 5, marker, 1L, 1L),
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) =
                    error("Fixture creation must stay at version one")
            }
            SupportOpenHelperFactory(key).create(
                SupportSQLiteOpenHelper.Configuration.builder(context)
                    .name(file.absolutePath)
                    .callback(callback)
                    .build()
            ).use { helper -> assertEquals(1, helper.writableDatabase.version) }

            val migrated = openLedger(file, key).use { room ->
                assertEquals(listOf(syntheticEntry(marker)), LedgerRepository(room).entries.first())
                assertEquals(2, room.openHelper.writableDatabase.version)
                assertTrue(room.openHelper.writableDatabase.query("PRAGMA foreign_key_check").use { !it.moveToFirst() })
                val snapshot = room.exportSnapshot()
                assertTrue(snapshot.any { it.name == "automation_candidates" })
                snapshot
            }
            openLedger(file, key).use { assertEquals(migrated, it.exportSnapshot()) }
            assertEncryptedFiles(file, marker)
        }
    }

    @Test
    fun reportsRuntimePageSizeAndCipherVersion() {
        withDisposableDatabase { file, key ->
            openLedger(file, key).use { room ->
                val physicalPageSize = Os.sysconf(OsConstants._SC_PAGESIZE)
                assertTrue(physicalPageSize == 4_096L || physicalPageSize == 16_384L)
                val cipherVersion = room.openHelper.writableDatabase.query("PRAGMA cipher_version").use {
                    assertTrue("Cipher library did not return a version", it.moveToFirst())
                    it.getString(0)
                }
                val expected = InstrumentationRegistry.getArguments().getString("probeCipherVersion") ?: "4.17.0"
                assertTrue("Unexpected native SQLCipher version", cipherVersion.startsWith(expected))
                android.util.Log.i("MoneyManCipherProbe",
                    "synthetic probe: sdk=${Build.VERSION.SDK_INT}, abi=${Build.SUPPORTED_ABIS.first()}, pageSize=$physicalPageSize, cipher=$cipherVersion")
            }
        }
    }

    @Test
    fun vendorDriverCanOpenAndReopenRoom2LedgerWhenExplicitlySelected() = runBlocking {
        assumeTrue("Path B is a separate experiment",
            InstrumentationRegistry.getArguments().getString("probeDriver") == "true")
        withDisposableDatabase { file, key ->
            // Reflection allows Path A to compile against vendor releases predating this driver.
            val driverType = Class.forName("net.zetetic.database.sqlcipher.driver.SQLCipherDriver")
                .asSubclass(androidx.sqlite.SQLiteDriver::class.java)
            val creator = driverType.getConstructor(
                ByteArray::class.java,
                Class.forName("net.zetetic.database.sqlcipher.SQLiteDatabaseHook"),
                Class.forName("net.zetetic.database.DatabaseErrorHandler"),
            )
            fun open() = Room.databaseBuilder<LedgerDatabase>(context, file.absolutePath)
                .setDriver(creator.newInstance(key, null, null))
                .addMigrations(AUTOMATION_MIGRATION_1_2)
                .build()
            val marker = "moneyman-driver-probe-${UUID.randomUUID()}"
            val expense = syntheticEntry(marker)
            val snapshot = open().use { database ->
                val repository = LedgerRepository(database)
                repository.saveAccount(AccountRow("checking", "Synthetic checking", "CHECKING"))
                repository.saveEntry(expense)
                database.exportSnapshot()
            }
            open().use {
                assertEquals(snapshot, it.exportSnapshot())
                assertEquals(listOf(expense), LedgerRepository(it).entries.first())
            }
            assertEncryptedFiles(file, marker)
        }
    }

    private fun openLedger(file: File, key: ByteArray): LedgerDatabase =
        Room.databaseBuilder<LedgerDatabase>(context, file.absolutePath)
            .openHelperFactory(SupportOpenHelperFactory(key))
            .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
            .addMigrations(AUTOMATION_MIGRATION_1_2)
            .build()

    private inline fun <T> LedgerDatabase.use(block: (LedgerDatabase) -> T): T =
        try {
            block(this)
        } finally {
            close()
        }

    private fun syntheticEntry(marker: String) = EntryRow(
        "probe-expense", "EXPENSE", 83_500L, "checking", 5, null, null,
        null, null, marker, null, 1L, 1L,
    )

    private fun assertEncryptedFiles(file: File, marker: String) {
        val plaintextHeader = "SQLite format 3\u0000"
        val database = file.readBytes()
        assertTrue(database.size >= 16)
        assertNotEquals(plaintextHeader, database.copyOfRange(0, 16).decodeToString())
        for (candidate in file.parentFile!!.listFiles().orEmpty().filter(File::isFile)) {
            val bytes = candidate.readBytes().toString(Charsets.ISO_8859_1)
            assertFalse("Synthetic marker appears in ${candidate.name}", bytes.contains(marker))
        }
    }

    private inline fun withDisposableDatabase(block: (File, ByteArray) -> Unit) {
        val directory = File(context.cacheDir, "money-cipher-probe-${UUID.randomUUID()}")
        check(directory.mkdir())
        val key = ByteArray(32).also(SecureRandom()::nextBytes)
        try {
            block(File(directory, "probe.db"), key)
        } finally {
            key.fill(0)
            directory.deleteRecursively()
        }
    }

    private class ProbeRollback : RuntimeException()

    companion object {
        @JvmStatic
        @BeforeClass
        fun loadCipher() {
            System.loadLibrary("sqlcipher")
        }
    }
}
