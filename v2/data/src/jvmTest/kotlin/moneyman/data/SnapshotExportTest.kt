package moneyman.data

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import moneyman.domain.*
import moneyman.domain.insights.*
import moneyman.data.security.SnapshotTable
import moneyman.data.security.exportSnapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class SnapshotExportTest {
    @Test
    fun exportPreservesLedgerRelationsAndARejectedExportLeavesTheDatabaseIntact() = runBlocking {
        val directory = Files.createTempDirectory("moneyman-snapshot-").toFile()
        val database = Room.databaseBuilder<LedgerDatabase>(directory.resolve("ledger.db").absolutePath)
            .setDriver(BundledSQLiteDriver()).build()
        try {
            val repository = LedgerRepository(database)
            repository.saveAccount(AccountRow("checking", "Checking", "CHECKING"))
            repository.saveCategory(CategoryRow("travel", "Travel", "EXPENSE"))
            repository.saveBudget(BudgetRow("MONTH", 0, 150_000))
            repository.saveSpace(SpaceRow("trip", "Trip", "", "", null, null, 80_000, "ALLOCATED", "ACTIVE"))
            repository.saveAllocation(AllocationRow("trip", 0, 80_000))
            repository.saveItem(SpaceItemRow("lodging", "trip", "Hotel", 30_000, false))
            repository.saveEntry(expense("regular", 45_000))
            repository.completePurchase("lodging", expense("space", 32_000).copy(category = "travel"), null)

            val snapshot = database.exportSnapshot()
            assertEquals(11, snapshot.map { it.name }.toSet().size)
            val ledger = snapshot.single { it.name == "ledger" }.records().associateBy { it["id"] }
            assertEquals(setOf("regular", "space"), ledger.keys)
            val regular = ledger.getValue("regular")
            val space = ledger.getValue("space")
            assertEquals("45000", regular["amount"])
            assertNull(regular["space"])
            assertEquals("32000", space["amount"])
            assertEquals("checking", space["account"])
            assertEquals("travel", space["category"])
            assertEquals("trip", space["space"])
            assertEquals("lodging", space["item"])
            assertEquals("150000", snapshot.single { it.name == "budgets" }.records().single()["amount"])
            val allocations = snapshot.single { it.name == "space_allocations" }.records().single()
            assertEquals("80000", allocations["amount"])
            assertEquals("trip", allocations["spaceId"])
            assertEquals("1", snapshot.single { it.name == "space_items" }.records().single()["completed"])

            assertFailsWith<IllegalArgumentException> { database.exportSnapshot(maxRows = 1) }
            assertFailsWith<IllegalArgumentException> { database.exportSnapshot(maxTextBytes = 1) }
            assertEquals(snapshot, database.exportSnapshot())
        } finally {
            database.close()
            directory.deleteRecursively()
        }
        Unit
    }

    @Test
    fun securityAcceptanceFixtureRetainsReportedTotalsAcrossExport() = runBlocking {
        for (mode in BudgetMode.entries) {
            val folder = Files.createTempDirectory("moneyman-security-test-").toFile()
            val database = Room.databaseBuilder<LedgerDatabase>(folder.resolve("ledger.db").absolutePath)
                .setDriver(BundledSQLiteDriver()).build()
            try {
                val repository = LedgerRepository(database)
                repository.saveAccount(AccountRow("checking", "Checking", "CHECKING"))
                repository.saveAccount(AccountRow("savings", "Savings", "SAVINGS"))
                repository.saveBudget(BudgetRow("MONTH", 0, 150_000))
                repository.saveSpace(SpaceRow("trip", "Trip", "", "", null, null, 80_000, mode.name, "ACTIVE"))
                repository.saveAllocation(AllocationRow("trip", 0, 80_000))
                repository.saveItem(SpaceItemRow("lodging", "trip", "Hotel", 30_000, false))
                repository.saveEntry(expense("regular", 47_500))
                repository.completePurchase("lodging", expense("space", 32_000), null)
                repository.saveEntry(expense("transfer", 50_000).copy(type = "TRANSFER", destination = "savings"))
                val before = repository.entries.first()
                val exported = database.exportSnapshot()
                assertEquals(3, exported.single { it.name == "ledger" }.rows.size)
                assertEquals(before, repository.entries.first())
                val entries = before.map(EntryRow::toDomain)
                val spending = analyze(entries, AnalyticsFilter(DayRange(0, 30)))
                val budget = monthlyBudget(150_000, listOf(Allocation("trip", 80_000, mode)), entries)
                assertEquals(0L, spending.income)
                assertEquals(79_500L, spending.expenses)
                assertEquals(32_000L, spending.spaceExpenses)
                assertEquals(-129_500L, accountBalance("checking", entries))
                assertEquals(50_000L, accountBalance("savings", entries))
                assertEquals(if (mode == BudgetMode.ADDITIONAL) 230_000L else 150_000L, budget.combinedBudget)
                assertEquals(if (mode == BudgetMode.ADDITIONAL) 150_500L else 70_500L, budget.combinedRemaining)
            } finally {
                database.close()
                folder.deleteRecursively()
            }
        }
    }

    private fun SnapshotTable.records() = rows.map { row -> columns.zip(row).toMap() }

    private fun expense(id: String, amount: Long) =
        EntryRow(id, "EXPENSE", amount, "checking", 5, null, null, null, null, id, null, 1, 1)
}
