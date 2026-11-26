package moneyman.data

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import moneyman.data.security.SnapshotTable
import moneyman.data.security.exportSnapshot
import moneyman.data.security.restoreSnapshotIntoEmpty
import moneyman.domain.Allocation
import moneyman.domain.BudgetMode
import moneyman.domain.accountBalance
import moneyman.domain.insights.AnalyticsFilter
import moneyman.domain.insights.DayRange
import moneyman.domain.insights.analyze
import moneyman.domain.monthlyBudget
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SnapshotRestoreTest {
    @Test
    fun restoredLedgerReopensWithAllTablesAndKeepsStatementReplaysIdempotent() = runBlocking {
        for (mode in BudgetMode.entries) withPaths { sourcePath, stagingPath ->
            val candidate = statement()
            val snapshot = open(sourcePath).closing { source ->
                seed(LedgerRepository(source), mode, candidate)
                source.exportSnapshot()
            }

            open(stagingPath).closing { staging ->
                stage(staging, snapshot)
                assertEquals(snapshot, staging.exportSnapshot())
            }

            open(stagingPath).closing { staging ->
                val repository = LedgerRepository(staging)
                val entries = repository.entries.first().map(EntryRow::toDomain)
                val analysis = analyze(entries, AnalyticsFilter(DayRange(0, 30)))
                val budget = monthlyBudget(150_000, listOf(Allocation("trip", 80_000, mode)), entries)

                assertEquals(0L, analysis.income)
                assertEquals(83_500L, analysis.expenses)
                assertEquals(32_000L, analysis.spaceExpenses)
                assertEquals(if (mode == BudgetMode.ADDITIONAL) 230_000L else 150_000L, budget.combinedBudget)
                assertEquals(if (mode == BudgetMode.ADDITIONAL) 146_500L else 66_500L, budget.combinedRemaining)
                assertEquals(-133_500L, accountBalance("checking", entries))
                assertEquals(50_000L, accountBalance("savings", entries))
                assertEquals(1, repository.statementHistory.first().single().confirmedCount)
                assertEquals("shops", repository.merchantRules.first().single().category)
                assertEquals("checking", repository.accountMappings.first().single().account)
                assertTrue(repository.items.first().single().completed)
                assertEquals(0, repository.ingestStatement(listOf(candidate)))
                assertEquals(0, repository.approveStatementBulk(listOf(candidate.id)))
                assertEquals(snapshot, staging.exportSnapshot())
            }

            open(sourcePath).closing { assertEquals(snapshot, it.exportSnapshot()) }
        }
    }

    @Test
    fun populatedDestinationIsNeverModified() = runBlocking {
        withPaths { sourcePath, stagingPath ->
            val snapshot = open(sourcePath).closing { source ->
                LedgerRepository(source).saveAccount(AccountRow("source", "Source", "CHECKING"))
                source.exportSnapshot()
            }
            open(stagingPath).closing { staging ->
                // Put a row in a later table to prove the preflight covers tables without source rows.
                LedgerRepository(staging).saveBudget(BudgetRow("MONTH", 0, 50_000))
                val before = staging.exportSnapshot()
                assertFailsWith<IllegalArgumentException> { stage(staging, snapshot) }
                assertEquals(before, staging.exportSnapshot())
            }
        }
    }

    @Test
    fun invalidRelationshipAndInterruptedValidationRollBackEveryRow() = runBlocking {
        withPaths { sourcePath, stagingPath ->
            val snapshot = open(sourcePath).closing { source ->
                val repository = LedgerRepository(source)
                seed(repository, BudgetMode.ALLOCATED, statement())
                repository.saveSettings(SettingsRow(0, "USD", "SYSTEM", 1, "UTC"))
                source.exportSnapshot()
            }
            open(stagingPath).closing { staging ->
                val empty = staging.exportSnapshot()
                val orphaned = snapshot.map { table ->
                    if (table.name != "ledger") table else table.copy(rows = table.rows.map { row ->
                        row.toMutableList().also { it[table.columns.indexOf("account")] = "missing" }
                    })
                }
                assertFails { stage(staging, orphaned) }
                assertEquals(empty, staging.exportSnapshot())
                assertFailsWith<CancellationException> {
                    staging.restoreSnapshotIntoEmpty(snapshot) { _, _ -> throw CancellationException("Interrupted validation") }
                }
                assertEquals(empty, staging.exportSnapshot())
                stage(staging, snapshot)
                assertEquals(snapshot, staging.exportSnapshot())
            }
        }
    }

    private fun open(path: String): LedgerDatabase = Room.databaseBuilder<LedgerDatabase>(path)
        .setDriver(BundledSQLiteDriver()).addMigrations(AUTOMATION_MIGRATION_1_2).build()

    private suspend inline fun <T> LedgerDatabase.closing(block: (LedgerDatabase) -> T): T =
        try {
            block(this)
        } finally {
            close()
        }

    private suspend fun stage(database: LedgerDatabase, tables: List<SnapshotTable>) {
        database.restoreSnapshotIntoEmpty(tables) { currency, zone ->
            java.util.Currency.getInstance(currency)
            java.time.ZoneId.of(zone)
        }
    }

    private suspend fun withPaths(block: suspend (String, String) -> Unit) {
        val folder = Files.createTempDirectory("moneyman-staging-test").toFile()
        try {
            block(folder.resolve("source.db").absolutePath, folder.resolve("staging.db").absolutePath)
        } finally {
            folder.deleteRecursively()
        }
    }

    private suspend fun seed(repository: LedgerRepository, mode: BudgetMode, candidate: CandidateRow) {
        repository.saveAccount(AccountRow("checking", "Checking", "CHECKING"))
        repository.saveAccount(AccountRow("savings", "Savings", "SAVINGS"))
        repository.saveCategory(CategoryRow("shops", "Shopping", "EXPENSE"))
        repository.saveBudget(BudgetRow("MONTH", 0, 150_000))
        repository.saveSpace(SpaceRow("trip", "Trip", "", "", null, null, 80_000, mode.name, "ACTIVE"))
        repository.saveAllocation(AllocationRow("trip", 0, 80_000))
        repository.saveItem(SpaceItemRow("lodging", "trip", "Lodging", 32_000, false))
        repository.saveEntry(entry("regular", "EXPENSE", 47_500))
        repository.completePurchase("lodging", entry("space", "EXPENSE", 32_000), null)
        repository.saveEntry(entry("transfer", "TRANSFER", 50_000, "savings"))
        repository.saveAccountMapping(AccountMappingRow("fixture:chase", "checking", "1234"))
        assertEquals(1, repository.ingestStatement(listOf(candidate)))
        repository.approveCandidate(candidate.id, CandidateApproval("Bookshop", "checking", "shops", rememberRule = true))
    }

    private fun entry(id: String, type: String, amount: Long, destination: String? = null) =
        EntryRow(id, type, amount, "checking", 5, destination, null, null, null, id, null, 1, 1)

    private fun statement() = CandidateRow(
        "statement-test", "a".repeat(64), STATEMENT_SOURCE, "Bookshop", "bookshop", "USD", 4_000,
        "EXPENSE", 432_000_000, 5, accountHint = "checking", categoryHint = "shops",
        confidence = "Statement record", parser = "csv-v1:" + "b".repeat(64),
    )
}
