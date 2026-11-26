package moneyman.data

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import moneyman.domain.*
import moneyman.domain.automation.*
import moneyman.domain.insights.AnalyticsFilter
import moneyman.domain.insights.DayRange
import moneyman.domain.insights.analyze
import kotlin.test.*

class AutomationRepositoryTest {
    @Test
    fun syntheticPurchasePostsOnceForAdditionalAndAllocatedBudgets() = runBlocking {
        for (mode in BudgetMode.entries) withRepository { repo, _ ->
            seed(repo, mode)
            repo.saveAccountMapping(AccountMappingRow(SYNTHETIC_CHASE, "checking", "1234"))
            val chase = notification(repo, SYNTHETIC_CHASE, "chase-alert",
                "Completed card purchase: USD 25.00 at WALMART #1234 | card ending 1234")
            val wallet = notification(repo, SYNTHETIC_WALLET, "wallet-alert",
                "Payment completed: \$25.00 to Walmart")
            assertEquals(2, repo.candidates.first().size)
            assertEquals(listOf(chase.id), repo.duplicateMatches(wallet.id).candidateIds)
            assertEquals("Walmart", chase.merchant)
            assertEquals("groceries", chase.categoryHint)
            assertEquals("checking", chase.accountHint)
            assertFails { repo.approveCandidate(chase.id, CandidateApproval("Walmart", "checking")) }
            val update = CandidateApproval("Walmart", "checking", "groceries", rememberRule = true, reviewedPendingMatches = true)
            val first = async(Dispatchers.Default) { repo.approveCandidate(chase.id, update) }
            val second = async(Dispatchers.Default) { repo.approveCandidate(chase.id, update) }
            val ledgerId = first.await()
            assertEquals(ledgerId, second.await())
            assertFails { repo.approveCandidate(wallet.id, update) }
            assertEquals(ledgerId, repo.linkCandidate(wallet.id, ledgerId))
            assertEquals(chase.id, repo.ingest(chase))
            assertTrue(repo.candidates.first().isEmpty())
            assertEquals("groceries", repo.merchantRules.first().single().category)

            val entries = repo.entries.first().map(EntryRow::toDomain)
            val overview = monthlyBudget(150_000, listOf(Allocation("trip", 80_000, mode)), entries)
            assertEquals(79_500L, overview.totalExpenses)
            assertEquals(if (mode == BudgetMode.ADDITIONAL) 230_000L else 150_000L, overview.combinedBudget)
            assertEquals(if (mode == BudgetMode.ADDITIONAL) 150_500L else 70_500L, overview.combinedRemaining)
            assertEquals(-79_500L, accountBalance("checking", entries))
            val insights = analyze(entries, AnalyticsFilter(DayRange(0, 30)))
            assertEquals(79_500L, insights.expenses)
            assertEquals(2_500L, insights.categories.single { it.category == "groceries" }.amount)
            assertEquals(3, entries.size)
        }
    }

    @Test
    fun rejectionCurrencyMismatchAndDeletionCannotRepost() = runBlocking {
        withRepository { repo, _ ->
            seed(repo, BudgetMode.ADDITIONAL)
            val rejected = fixture("reject")
            repo.ingest(rejected)
            repo.rejectCandidate(rejected.id)
            assertEquals(rejected.id, repo.ingest(rejected))
            assertFails { repo.approveCandidate(rejected.id, CandidateApproval("Walmart", "checking")) }
            assertEquals(77_000L, repo.entries.first().sumOf { it.amount })
            val mismatch = fixture("mismatch", 'b').copy(currency = "EUR")
            repo.ingest(mismatch)
            assertFails { repo.approveCandidate(mismatch.id, CandidateApproval("Walmart", "checking")) }
            repo.rejectCandidate(mismatch.id)

            val approved = fixture("approved", 'c')
            repo.ingest(approved)
            val entry = repo.approveCandidate(approved.id, CandidateApproval("Walmart", "checking"))
            repo.deleteEntry(entry)
            assertFails { repo.approveCandidate(approved.id, CandidateApproval("Walmart", "checking")) }
            assertEquals(77_000L, repo.entries.first().sumOf { it.amount })
        }
    }

    @Test
    fun checkedItemLinksAtomicallyAndManualDuplicateIsDiscoverable() = runBlocking {
        withRepository { repo, _ ->
            seed(repo, BudgetMode.ADDITIONAL)
            repo.saveItem(SpaceItemRow("purchase", "trip", "Planned groceries", 2_500, false))
            val alert = fixture("space")
            repo.ingest(alert)
            val entryId = repo.approveCandidate(alert.id, CandidateApproval("Walmart", "checking", "groceries", "trip", "purchase"))
            assertTrue(repo.items.first().single().completed)
            assertEquals("purchase", repo.entries.first().single { it.id == entryId }.item)
            val sameAmount = fixture("manual-link", 'd').copy(timestamp = 2_000_000)
            repo.ingest(sameAmount)
            assertEquals(listOf(entryId), repo.duplicateMatches(sameAmount.id).entries.map { it.id })
            repo.linkCandidate(sameAmount.id, entryId)
            assertEquals(3, repo.entries.first().size)
            val distinct = fixture("different purchase", 'e').copy(timestamp = 4_000_000)
            repo.ingest(distinct)
            repo.approveCandidate(distinct.id, CandidateApproval("Walmart", "checking", resolveDuplicate = true))
            assertEquals(4, repo.entries.first().size)
        }
    }

    @Test
    fun migrationPreservesLedgerAndInboxSurvivesRestart() = runBlocking {
        val folder = Files.createTempDirectory("moneyman-migrate-").toFile()
        val path = folder.resolve("ledger.db").absolutePath
        try {
            BundledSQLiteDriver().open(path).use { sqlite ->
                val sql = requireNotNull(javaClass.getResourceAsStream("/automation-migration-v1.sql")).bufferedReader().use { it.readText() }
                sql.split(';').filter { it.isNotBlank() }.forEach(sqlite::execSQL)
                sqlite.execSQL("INSERT INTO accounts VALUES ('checking','Checking','CHECKING')")
                sqlite.execSQL("""
                    INSERT INTO ledger (id,type,amount,account,day,title,createdAt,modifiedAt)
                    VALUES ('old','EXPENSE',45000,'checking',5,'Old expense',10,10)
                """.trimIndent())
            }
            open(path).let { db ->
                try {
                    val repo = LedgerRepository(db)
                    assertEquals(45_000L, repo.entries.first().single().amount)
                    repo.ingest(fixture("restart"))
                } finally {
                    db.close()
                }
            }
            open(path).let { db ->
                try {
                    val repo = LedgerRepository(db)
                    assertEquals("restart", repo.candidates.first().single().id)
                    assertEquals("old", repo.entries.first().single().id)
                } finally {
                    db.close()
                }
            }
        } finally {
            folder.deleteRecursively()
        }
        Unit
    }

    @Test
    fun statementReconcilesAlertsAndManualEntriesWithoutPostingTwice() = runBlocking {
        for (mode in BudgetMode.entries) withRepository { repo, _ ->
            seed(repo, mode)
            val chase = notification(repo, SYNTHETIC_CHASE, "bank-alert",
                "Completed card purchase: USD 25.00 at WALMART #1234")
            val wallet = notification(repo, SYNTHETIC_WALLET, "wallet-alert",
                "Payment completed: \$25.00 to Walmart")
            val csv = previewCsv(
                parseCsv("date,merchant,amount\n5,Walmart,25.00\n5,regular,450.00"),
                CsvMapping(0, 1, amountColumn = 2, positiveIsExpense = true),
                "USD", 2, String::toInt,
            )
            assertTrue(csv.errors.isEmpty())
            val (grocery, manual) = csv.records.mapIndexed { index, item ->
                val merchant = normalizeMerchant(item.merchant)
                statement("statement-$index", if (index == 0) 'c' else 'd').copy(
                    merchant = merchant.label, merchantKey = merchant.key,
                    amount = item.amount, day = item.day,
                )
            }
            assertEquals(2, repo.ingestStatement(listOf(grocery, manual)))
            assertEquals(setOf(chase.id, wallet.id), repo.duplicateMatches(grocery.id).candidateIds.toSet())
            assertEquals(listOf("regular"), repo.duplicateMatches(manual.id).entries.map { it.id })
            assertFails { repo.approveStatementBulk(listOf(grocery.id, manual.id)) }
            assertEquals(77_000L, repo.entries.first().sumOf { it.amount })

            repo.linkCandidate(manual.id, "regular")
            val posted = repo.approveCandidate(grocery.id,
                CandidateApproval("Corrected grocery title", "checking", "groceries", reviewedPendingMatches = true))
            for (alert in listOf(chase, wallet)) {
                assertTrue(repo.duplicateMatches(alert.id).entries.any { it.id == posted })
                assertFails { repo.approveCandidate(alert.id, CandidateApproval("Walmart", "checking", reviewedPendingMatches = true)) }
                assertEquals(posted, repo.linkCandidate(alert.id, posted))
                assertEquals(alert.id, repo.ingest(alert))
            }
            assertEquals(0, repo.ingestStatement(listOf(grocery, manual)))
            assertEquals(posted, repo.approveCandidate(grocery.id, CandidateApproval("Walmart", "checking")))
            assertTrue(repo.candidates.first().isEmpty())
            val history = repo.statementHistory.first().single()
            assertEquals(2, history.stagedCount)
            assertEquals(2, history.confirmedCount)
            assertEquals(0, history.pendingCount)

            val entries = repo.entries.first().map(EntryRow::toDomain)
            val budget = monthlyBudget(150_000, listOf(Allocation("trip", 80_000, mode)), entries)
            assertEquals(79_500L, budget.totalExpenses)
            assertEquals(if (mode == BudgetMode.ADDITIONAL) 230_000L else 150_000L, budget.combinedBudget)
            assertEquals(if (mode == BudgetMode.ADDITIONAL) 150_500L else 70_500L, budget.combinedRemaining)
            assertEquals(-79_500L, accountBalance("checking", entries))
            assertEquals(2_500L, analyze(entries, AnalyticsFilter(DayRange(0, 30))).categories.single {
                it.category == "groceries"
            }.amount)
        }
    }

    @Test
    fun statementBulkRollsBackIfAnySelectedCandidateIsUnsafe() = runBlocking {
        withRepository { repo, _ ->
            seed(repo, BudgetMode.ADDITIONAL)
            val clean = statement("clean", 'c').copy(amount = 2_700)
            val otherDay = statement("other-day", 'e').copy(amount = 2_700, day = 15)
            val unsafe = statement("unsafe", 'd').copy(amount = 2_800, accountHint = null)
            assertEquals(3, repo.ingestStatement(listOf(clean, unsafe, otherDay)))
            assertTrue(repo.duplicateMatches(clean.id).candidateIds.isEmpty())
            assertFails { repo.approveStatementBulk(listOf(clean.id, unsafe.id)) }
            assertEquals(77_000L, repo.entries.first().sumOf { it.amount })
            assertEquals(3, repo.statementHistory.first().single().pendingCount)
            assertEquals(1, repo.approveStatementBulk(listOf(clean.id)))
            assertEquals(0, repo.approveStatementBulk(listOf(clean.id)))
            assertEquals(79_700L, repo.entries.first().sumOf { it.amount })
        }
    }

    @Test
    fun conflictingReferenceAndWrongAccountRemainUnposted() = runBlocking {
        withRepository { repo, _ ->
            seed(repo, BudgetMode.ADDITIONAL)
            repo.saveAccount(AccountRow("other", "Other", "CHECKING"))
            val first = statement("ref-original", '1').copy(referenceHash = "f".repeat(64))
            assertEquals(1, repo.ingestStatement(listOf(first)))
            val ledgerId = repo.approveStatementBulk(listOf(first.id))
            assertEquals(1, ledgerId)
            val revised = statement("ref-revised", '2').copy(referenceHash = first.referenceHash,
                amount = first.amount + 100, day = first.day + 10)
            assertEquals(1, repo.ingestStatement(listOf(revised)))
            assertTrue(repo.duplicateMatches(revised.id).referenceConflict)
            assertFails { repo.approveCandidate(revised.id, CandidateApproval("Merchant", "checking", resolveDuplicate = true)) }
            val wrongAccount = statement("ref-cross-account", '3')
            repo.saveEntry(expense("unrelated-account", wrongAccount.amount).copy(account = "other"))
            assertEquals(1, repo.ingestStatement(listOf(wrongAccount)))
            assertFails { repo.linkCandidate(wrongAccount.id, "unrelated-account") }
        }
    }

    @Test
    fun stated032AcceptanceTotalsSurviveThreeSourceReplay() = runBlocking {
        for (mode in BudgetMode.entries) withRepository { repo, _ ->
            seed(repo, mode)
            repo.saveEntry(expense("recorded-grocery", 2_500).copy(title = "Walmart", category = "groceries"))
            val bank = notification(repo, SYNTHETIC_CHASE, "bank-032",
                "Completed card purchase: USD 25.00 at WALMART #1234")
            val wallet = notification(repo, SYNTHETIC_WALLET, "wallet-032",
                "Payment completed: \$25.00 to Walmart")
            val csv = previewCsv(parseCsv("date,merchant,amount\n5,Walmart,-25.00\n6,Bookshop,-40.00"),
                CsvMapping(0, 1, amountColumn = 2), "USD", 2, String::toInt)
            assertTrue(csv.errors.isEmpty())
            val (duplicate, fresh) = csv.records.mapIndexed { index, record ->
                val merchant = normalizeMerchant(record.merchant)
                statement("csv-032-$index", if (index == 0) '4' else '5').copy(
                    merchant = merchant.label, merchantKey = merchant.key, amount = record.amount, day = record.day,
                )
            }
            assertEquals(2, repo.ingestStatement(listOf(duplicate, fresh)))
            for (row in listOf(bank, wallet, duplicate)) {
                assertEquals("recorded-grocery", repo.linkCandidate(row.id, "recorded-grocery"))
            }
            assertEquals(79_500L, repo.entries.first().sumOf { it.amount })
            assertEquals(1, repo.approveStatementBulk(listOf(fresh.id)))
            assertEquals(0, repo.ingestStatement(listOf(duplicate, fresh)))
            assertEquals(0, repo.approveStatementBulk(listOf(fresh.id)))
            val entries = repo.entries.first().map(EntryRow::toDomain)
            assertEquals(4, entries.size)
            val budget = monthlyBudget(150_000, listOf(Allocation("trip", 80_000, mode)), entries)
            assertEquals(83_500L, budget.totalExpenses)
            assertEquals(if (mode == BudgetMode.ADDITIONAL) 230_000L else 150_000L, budget.combinedBudget)
            assertEquals(if (mode == BudgetMode.ADDITIONAL) 146_500L else 66_500L, budget.combinedRemaining)
        }
    }

    private fun statement(id: String, hash: Char) = fixture(id, hash).copy(
        source = STATEMENT_SOURCE, parser = "csv-v1:" + "e".repeat(64),
        timestamp = 432_000_000, accountHint = "checking", categoryHint = "groceries",
    )

    private suspend fun withRepository(block: suspend (LedgerRepository, String) -> Unit) {
        val folder = Files.createTempDirectory("moneyman-automation-").toFile()
        val path = folder.resolve("ledger.db").absolutePath
        val database = open(path)
        try {
            block(LedgerRepository(database), path)
        } finally {
            database.close()
            folder.deleteRecursively()
        }
    }

    private fun open(path: String) = Room.databaseBuilder<LedgerDatabase>(path).setDriver(BundledSQLiteDriver())
        .addMigrations(AUTOMATION_MIGRATION_1_2).build()

    private suspend fun seed(repo: LedgerRepository, mode: BudgetMode) {
        repo.saveAccount(AccountRow("checking", "Checking", "CHECKING"))
        repo.saveCategory(CategoryRow("groceries", "Groceries", "EXPENSE"))
        repo.saveSpace(SpaceRow("trip", "Trip", "", "", null, null, 80_000, mode.name, "ACTIVE"))
        repo.saveBudget(BudgetRow("MONTH", 0, 150_000))
        repo.saveAllocation(AllocationRow("trip", 0, 80_000))
        repo.saveEntry(expense("regular", 45_000))
        repo.saveEntry(expense("space", 32_000).copy(space = "trip"))
    }

    private fun expense(id: String, amount: Long) =
        EntryRow(id, "EXPENSE", amount, "checking", 5, null, null, null, null, id, null, 1, 1)

    private fun fixture(id: String, hash: Char = 'a') = CandidateRow(
        id, hash.toString().repeat(64), SYNTHETIC_CHASE, "Walmart", "walmart",
        "USD", 2_500, "EXPENSE", 1_000, 5, confidence = "EXPLICIT", parser = "fixture",
    )

    private suspend fun notification(repo: LedgerRepository, source: String, id: String, body: String): CandidateRow {
        val parsed = assertIs<ExtractionResult.Parsed>(parseNotification(
            NotificationEvent(source, id, body, 1_000), setOf(SYNTHETIC_CHASE, SYNTHETIC_WALLET), "USD",
        ))
        val merchant = normalizeMerchant(parsed.merchant)
        val category = suggestCategory(merchant, parsed.type, null, emptyList(), mapOf("groceries" to "groceries"))
        val mappings = repo.accountMappings.first().map { AccountEvidence(it.source, it.account, it.maskedSuffix) }
        val account = suggestAccount(source, parsed.maskedAccount, mappings, emptyList())
        return fixture(id, if (source == SYNTHETIC_CHASE) 'a' else 'b').copy(
            source = source, merchant = merchant.label, merchantKey = merchant.key, amount = parsed.amount,
            categoryHint = category?.category, accountHint = account,
        ).also { repo.ingest(it) }
    }
}
