package moneyman.data

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue

class LedgerRepositoryTest {
    @Test
    fun transferSurvivesReopenAndInvalidForeignKeyRollsBack() = runBlocking {
        val directory = Files.createTempDirectory("moneyman-room-").toFile()
        val path = directory.resolve("ledger.db").absolutePath
        try {
            withDatabase(path) { database ->
                val repository = LedgerRepository(database)
                repository.saveAccount(AccountRow("cash", "Cash", "CASH"))
                repository.saveAccount(AccountRow("card", "Card", "CREDIT_CARD"))
                repository.saveEntry(entry("transfer", "TRANSFER", destination = "card"))
                assertFails { repository.saveEntry(entry("invalid", "TRANSFER", destination = "missing")) }
            }
            withDatabase(path) { database ->
                val entries = LedgerRepository(database).entries.first()
                assertEquals(listOf("transfer"), entries.map { it.id })
                assertEquals("card", entries.single().destination)
            }
        } finally {
            directory.deleteRecursively()
        }
        Unit
    }

    @Test
    fun concurrentPurchaseCompletionAndReopeningKeepOneExpense() = runBlocking {
        val directory = Files.createTempDirectory("moneyman-room-").toFile()
        try {
            withDatabase(directory.resolve("ledger.db").absolutePath) { database ->
                val repository = LedgerRepository(database)
                repository.saveAccount(AccountRow("cash", "Cash", "CASH"))
                repository.saveSpace(SpaceRow("trip", "Trip", "", "", null, null, 1_000, "ADDITIONAL", "ACTIVE"))
                val item = SpaceItemRow("hotel", "trip", "Hotel", 100, false)
                repository.saveItem(item)
                assertFails { repository.completePurchase(item.id, null, null) }
                assertTrue(repository.entries.first().isEmpty())
                val first = async(Dispatchers.Default) { repository.completePurchase(item.id, entry("a", "EXPENSE"), null) }
                val second = async(Dispatchers.Default) { repository.completePurchase(item.id, entry("b", "EXPENSE"), null) }
                val id = first.await()
                assertEquals(id, second.await())
                repository.saveItem(item.copy(completed = false))
                assertEquals(id, repository.completePurchase(item.id, entry("c", "EXPENSE"), null))
                assertEquals(listOf(id), repository.entries.first().map { it.id })
            }
        } finally {
            directory.deleteRecursively()
        }
        Unit
    }

    private suspend fun withDatabase(path: String, action: suspend (LedgerDatabase) -> Unit) {
        val database = Room.databaseBuilder<LedgerDatabase>(path).setDriver(BundledSQLiteDriver()).build()
        try {
            action(database)
        } finally {
            database.close()
        }
    }

    private fun entry(id: String, type: String, destination: String? = null) =
        EntryRow(id, type, 100, "cash", 1, destination, null, null, null, id, null, 1, 1)
}
