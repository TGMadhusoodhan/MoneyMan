package moneyman.data

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import moneyman.domain.EntryType
import moneyman.domain.BudgetMode
import moneyman.domain.SpaceStatus
import moneyman.domain.automation.normalizeMerchant

class LedgerRepository(private val database: LedgerDatabase) {
    private val dao = database.dao()
    val accounts = dao.accounts()
    val categories = dao.categories()
    val entries = dao.entries()
    val spaces = dao.spaces()
    val items = dao.items()
    val budgets = dao.budgets()
    val allocations = dao.allocations()
    val settings = dao.settings()
    val candidates = dao.candidates()
    val merchantRules = dao.merchantRules()
    val accountMappings = dao.accountMappings()
    val statementHistory = dao.statementHistory()

    suspend fun ingest(row: CandidateRow): String = write {
        require(row.source != STATEMENT_SOURCE) { "Stage statements through the statement importer" }
        insertCandidate(row).first
    }

    suspend fun ingestStatement(rows: List<CandidateRow>): Int = write {
        require(rows.size <= 10_000) { "A statement may contain at most 10,000 candidates" }
        if (rows.isEmpty()) return@write 0
        val batch = rows.first().parser
        require(batch.matches(Regex("csv-v1:[a-f0-9]{64}"))) { "Invalid CSV batch marker" }
        val currency = dao.currentSettings()?.currency ?: "USD"
        require(rows.all { it.source == STATEMENT_SOURCE && it.parser == batch && it.currency == currency }) {
            "Statement rows must use one batch and the ledger currency"
        }
        rows.count { insertCandidate(it).second }
    }

    private suspend fun insertCandidate(row: CandidateRow): Pair<String, Boolean> {
        require(row.entryId == null && row.status == "NEEDS_REVIEW")
        require(row.id.length in 1..128 && row.fingerprint.matches(Regex("[a-f0-9]{64}")))
        require(row.referenceHash == null || row.referenceHash.matches(Regex("[a-f0-9]{64}")))
        require(row.source.length in 1..128 && row.parser.length in 1..128 && row.confidence.length in 1..32)
        require(row.merchant.length in 1..120 && row.merchantKey.length in 1..120)
        require(row.currency.matches(Regex("[A-Z]{3}")) && row.amount > 0)
        require(row.type == "EXPENSE" || row.type == "INCOME")
        require(row.timestamp in 0..Long.MAX_VALUE - DuplicateWindowMillis)
        dao.candidateByFingerprint(row.fingerprint)?.let { return it.id to false }
        val possible = candidateDuplicates(row).isNotEmpty() || ledgerDuplicates(row).isNotEmpty()
        dao.insertCandidate(row.copy(status = if (possible) "POSSIBLE_DUPLICATE" else "NEEDS_REVIEW"))
        return row.id to true
    }

    suspend fun duplicateMatches(candidateId: String): DuplicateMatches = write {
        val row = requireNotNull(dao.candidate(candidateId))
        val candidates = candidateDuplicates(row)
        val linked = candidates.mapNotNull { candidate ->
            candidate.entryId?.let { dao.entry(it) }?.takeIf { it.amount == row.amount && it.type == row.type }
        }
        val entries = (linked + ledgerDuplicates(row)).distinctBy { it.id }.filter {
            row.source != STATEMENT_SOURCE || it.account == row.accountHint
        }
        val referenceConflict = row.source == STATEMENT_SOURCE && row.referenceHash != null &&
            candidates.any { it.referenceHash == row.referenceHash && it.accountHint == row.accountHint &&
                (it.amount != row.amount || it.type != row.type || it.day != row.day) }
        DuplicateMatches(candidates.map { it.id }, entries, referenceConflict)
    }

    suspend fun approveCandidate(id: String, update: CandidateApproval): String = write {
        postCandidate(requireNotNull(dao.candidate(id)), update)
    }

    suspend fun approveStatementBulk(ids: List<String>): Int = write {
        require(ids.size in 1..100 && ids.distinct().size == ids.size) {
            "Select up to 100 different statement candidates"
        }
        var posted = 0
        for (id in ids) {
            val candidate = requireNotNull(dao.candidate(id))
            require(candidate.source == STATEMENT_SOURCE) { "Bulk review is only available for CSV statements" }
            if (candidate.status == "CONFIRMED" && candidate.entryId != null) continue
            requireReviewable(candidate)
            val account = requireNotNull(candidate.accountHint) { "Select an account for each candidate first" }
            postCandidate(candidate, CandidateApproval(candidate.merchant, account, candidate.categoryHint))
            posted++
        }
        posted
    }

    private suspend fun postCandidate(candidate: CandidateRow, update: CandidateApproval): String {
        candidate.entryId?.let { return it }
        val id = candidate.id
        requireReviewable(candidate)
        requireLedgerCurrency(candidate)
        val matches = candidateDuplicates(candidate)
        require(candidate.source != STATEMENT_SOURCE || candidate.referenceHash == null || matches.none {
            it.accountHint == candidate.accountHint && it.referenceHash == candidate.referenceHash &&
                (it.amount != candidate.amount || it.type != candidate.type || it.day != candidate.day)
        }) { "Statement reference has conflicting details" }
        if (!update.resolveDuplicate) {
            require(matches.none { it.entryId != null } && ledgerDuplicates(candidate).isEmpty()) {
                "Link the matching recorded transaction or explicitly confirm a different purchase"
            }
            require(matches.isEmpty() || update.reviewedPendingMatches) { "Review the matching alerts before approval" }
        }
        val item = update.item?.let { itemId ->
            requireNotNull(dao.item(itemId)).also {
                require(it.estimated != null && dao.linkedEntry(it.id) == null) { "Purchase is already linked or has no estimate" }
                require(candidate.type == "EXPENSE" && (update.space == null || update.space == it.spaceId))
            }
        }
        val entry = EntryRow(
            id = "automation:$id", type = candidate.type, amount = candidate.amount,
            account = update.account, day = candidate.day, destination = null,
            category = update.category, space = item?.spaceId ?: update.space, item = item?.id,
            title = update.title.trim(), description = null, createdAt = candidate.timestamp, modifiedAt = candidate.timestamp,
        )
        require(dao.entry(entry.id) == null && entry.title.length in 1..120)
        validateEntry(entry)
        dao.saveEntry(entry)
        if (item != null) dao.saveItem(item.copy(completed = true))
        if (update.rememberRule) {
            val category = requireNotNull(update.category) { "Choose a category before saving a rule" }
            dao.saveMerchantRule(MerchantRuleRow(candidate.merchantKey, candidate.type, category, entry.title))
        }
        dao.updateCandidate(candidate.copy(status = "CONFIRMED", entryId = entry.id))
        return entry.id
    }

    suspend fun linkCandidate(id: String, entryId: String): String = write {
        val candidate = requireNotNull(dao.candidate(id))
        candidate.entryId?.let {
            require(it == entryId)
            return@write it
        }
        requireReviewable(candidate)
        requireLedgerCurrency(candidate)
        val entry = requireNotNull(dao.entry(entryId))
        require(entry.amount == candidate.amount && entry.type == candidate.type) {
            "The linked transaction must match the detected amount and type"
        }
        require(candidate.source != STATEMENT_SOURCE || candidate.accountHint == entry.account) {
            "A statement row must link to a transaction on the selected statement account"
        }
        dao.updateCandidate(candidate.copy(status = "LINKED", entryId = entry.id))
        entry.id
    }

    suspend fun rejectCandidate(id: String) = write {
        val candidate = requireNotNull(dao.candidate(id))
        if (candidate.status == "REJECTED") return@write
        requireReviewable(candidate)
        dao.updateCandidate(candidate.copy(
            status = "REJECTED", merchant = "", merchantKey = "", amount = 0,
            accountHint = null, categoryHint = null, referenceHash = null,
        ))
    }

    suspend fun expireCandidatesBefore(cutoffTimestamp: Long) = write { dao.expireCandidates(cutoffTimestamp) }

    suspend fun approvedHistory(merchantKey: String, type: String): List<EntryRow> = dao.approvedHistory(merchantKey, type)

    suspend fun saveMerchantRule(row: MerchantRuleRow) = write {
        require(row.merchantKey.length in 1..120)
        require(row.type == "EXPENSE" || row.type == "INCOME")
        require(dao.category(row.category)?.type == row.type)
        require(row.merchantName == null || row.merchantName.length in 1..120)
        dao.saveMerchantRule(row)
    }

    suspend fun deleteMerchantRule(merchantKey: String, type: String) = dao.deleteMerchantRule(merchantKey, type)

    suspend fun saveAccountMapping(row: AccountMappingRow) {
        require(row.source.length in 1..128 && (row.maskedSuffix.isEmpty() || row.maskedSuffix.matches(Regex("[0-9]{4}"))))
        dao.saveAccountMapping(row)
    }

    suspend fun deleteAccountMapping(source: String, account: String, maskedSuffix: String = "") =
        dao.deleteAccountMapping(source, account, maskedSuffix)

    private fun requireReviewable(row: CandidateRow) {
        require(row.status == "NEEDS_REVIEW" || row.status == "POSSIBLE_DUPLICATE") {
            "This candidate is closed"
        }
    }

    private suspend fun requireLedgerCurrency(row: CandidateRow) {
        require((dao.currentSettings()?.currency ?: "USD") == row.currency) { "Candidate currency differs from ledger currency" }
    }

    private suspend fun candidateDuplicates(row: CandidateRow): List<CandidateRow> {
        val fromStatement = row.source == STATEMENT_SOURCE
        val nearTime = if (fromStatement) emptyList() else dao.candidatesMatching(
            row.id, row.currency, row.amount, row.type, row.merchantKey,
            row.timestamp - DuplicateWindowMillis, row.timestamp + DuplicateWindowMillis,
        )
        val nearDate = dao.statementDateMatches(row.id, row.currency, row.amount, row.type, row.merchantKey,
            previousDay(row.day), followingDay(row.day), fromStatement)
        val reference = row.referenceHash
        val account = row.accountHint
        val byReference = if (fromStatement && reference != null && account != null) {
            dao.statementReferenceMatches(row.id, row.currency, account, reference)
        } else emptyList()
        return (nearTime + nearDate + byReference).distinctBy { it.id }
    }

    private suspend fun ledgerDuplicates(row: CandidateRow): List<EntryRow> {
        if ((dao.currentSettings()?.currency ?: "USD") != row.currency) return emptyList()
        return dao.entriesMatching(row.amount, row.type, previousDay(row.day), followingDay(row.day)).filter {
            normalizeMerchant(it.title).key == row.merchantKey &&
                (row.source != STATEMENT_SOURCE || it.account == row.accountHint)
        }
    }

    private fun previousDay(day: Int): Int = if (day == Int.MIN_VALUE) day else day - 1
    private fun followingDay(day: Int): Int = if (day == Int.MAX_VALUE) day else day + 1

    private companion object {
        const val DuplicateWindowMillis = 15L * 60 * 1000
    }


    suspend fun saveAccount(row: AccountRow) {
        require(row.id.isNotBlank() && row.name.isNotBlank())
        require(row.kind in setOf("CASH", "CHECKING", "SAVINGS", "CREDIT_CARD"))
        dao.saveAccount(row.copy(name = row.name.trim()))
    }

    suspend fun ensureStarterCategories() {
        val expenses = listOf(
            "Food & Dining", "Groceries", "Travel", "Transport", "Fuel", "Housing",
            "Utilities", "Shopping", "Entertainment", "Health", "Insurance",
            "Education", "Subscriptions", "Personal Care", "Gifts & Donations",
            "Pets", "Taxes", "Other Expense",
        )
        val income = listOf("Salary", "Freelance", "Business", "Interest", "Dividends", "Gifts", "Other Income")
        dao.insertCategories(
            expenses.mapIndexed { index, name -> CategoryRow("starter-expense-$index", name, "EXPENSE") } +
                income.mapIndexed { index, name -> CategoryRow("starter-income-$index", name, "INCOME") },
        )
    }

    suspend fun saveCategory(row: CategoryRow) = write {
        require(row.id.isNotBlank() && row.name.isNotBlank())
        require(row.type == "INCOME" || row.type == "EXPENSE")
        val previous = dao.category(row.id)
        require(previous == null || previous.type == row.type)
        dao.saveCategory(row.copy(name = row.name.trim()))
    }

    suspend fun saveEntry(row: EntryRow) = write {
        val previous = dao.entry(row.id)
        require(row.item == previous?.item) { "Use purchase completion to link an item" }
        if (previous?.item != null) {
            require(row.space == previous.space && row.type == "EXPENSE")
        }
        validateEntry(row)
        dao.saveEntry(row.copy(createdAt = previous?.createdAt ?: row.createdAt))
    }

    suspend fun deleteEntry(id: String) = write {
        val item = dao.entry(id)?.item?.let { dao.item(it) }
        dao.deleteEntry(id)
        if (item != null) dao.saveItem(item.copy(completed = false))
    }

    suspend fun saveItem(row: SpaceItemRow) = write {
        require(row.id.isNotBlank() && row.title.isNotBlank())
        require(row.estimated == null || row.estimated >= 0)
        val existing = dao.item(row.id)
        require(existing == null || existing.spaceId == row.spaceId)
        if (dao.linkedEntry(row.id) != null) require(row.estimated != null)
        require(row.estimated == null || !row.completed || dao.linkedEntry(row.id) != null)
        dao.saveItem(row)
    }

    suspend fun completePurchase(itemId: String, purchase: EntryRow?, existingId: String?): String = write {
        require(purchase == null || existingId == null)
        val item = requireNotNull(dao.item(itemId))
        require(item.estimated != null)
        val linked = dao.linkedEntry(itemId)
        if (linked != null) {
            require(existingId == null || existingId == linked.id)
            dao.saveItem(item.copy(completed = true))
            return@write linked.id
        }
        val entry = if (existingId != null) {
            requireNotNull(dao.entry(existingId))
        } else {
            requireNotNull(purchase).also { require(dao.entry(it.id) == null) }
        }
        require(entry.item == null && entry.type == "EXPENSE")
        val updated = entry.copy(space = item.spaceId, item = itemId)
        validateEntry(updated)
        dao.saveEntry(updated)
        dao.saveItem(item.copy(completed = true))
        updated.id
    }

    suspend fun saveSpace(row: SpaceRow) = write {
        require(row.id.isNotBlank() && row.name.isNotBlank() && row.totalBudget >= 0)
        require(row.startDay == null || row.endDay == null || row.startDay <= row.endDay)
        SpaceStatus.valueOf(row.status)
        val mode = BudgetMode.valueOf(row.mode)
        val allocations = dao.spaceAllocations(row.id)
        requireWithin(row.totalBudget, allocations)
        if (mode == BudgetMode.ALLOCATED) {
            for (allocation in allocations) {
                val available = dao.monthBudget(allocation.monthStart)?.amount ?: 0
                requireWithin(available, reserved(allocation.monthStart, row.id) + allocation)
            }
        }
        dao.saveSpace(row)
    }

    suspend fun saveBudget(row: BudgetRow) = write {
        require(row.period in setOf("MONTH", "WEEK") && row.amount >= 0)
        if (row.period == "MONTH") requireWithin(row.amount, reserved(row.startDay))
        dao.saveBudget(row)
    }

    suspend fun saveAllocation(row: AllocationRow) = write {
        require(row.amount >= 0)
        val space = requireNotNull(dao.space(row.spaceId))
        val otherMonths = dao.spaceAllocations(row.spaceId).filter { it.monthStart != row.monthStart }
        requireWithin(space.totalBudget, otherMonths + row)
        if (space.mode == BudgetMode.ALLOCATED.name) {
            val available = dao.monthBudget(row.monthStart)?.amount ?: 0
            requireWithin(available, reserved(row.monthStart, row.spaceId) + row)
        }
        dao.saveAllocation(row)
    }

    private suspend fun reserved(day: Int, excluding: String? = null): List<AllocationRow> =
        dao.monthAllocations(day).filter { row ->
            row.spaceId != excluding && dao.space(row.spaceId)?.mode == BudgetMode.ALLOCATED.name
        }

    private fun requireWithin(limit: Long, rows: List<AllocationRow>) {
        var remaining = limit
        for (row in rows) {
            require(row.amount <= remaining) { "Allocations exceed the available budget" }
            remaining -= row.amount
        }
    }

    suspend fun saveSettings(row: SettingsRow) = write {
        require(row.id == 0 && row.currency.matches(Regex("[A-Z]{3}")) && row.weekStart in 1..7)
        require(row.theme in setOf("SYSTEM", "LIGHT", "DARK") && row.reportingZone.isNotBlank())
        val previous = dao.currentSettings() ?: SettingsRow()
        if (previous.currency != row.currency) {
            require(!dao.hasEntries() && dao.budgetCount() == 0 && dao.spaceCount() == 0)
        }
        dao.saveSettings(row)
    }

    private suspend fun validateEntry(row: EntryRow) {
        val entry = row.toDomain()
        require(row.title.isNotBlank() && row.modifiedAt >= row.createdAt)
        entry.category?.let { categoryId -> require(dao.category(categoryId)?.type == row.type) }
        if (entry.type == EntryType.OPENING) {
            val opening = dao.opening(entry.account)
            require(opening == null || opening.id == entry.id)
        }
    }

    private suspend fun <T> write(block: suspend () -> T): T =
        database.useWriterConnection { connection ->
            connection.immediateTransaction { block() }
        }.also { database.invalidationTracker.refreshAsync() }
}
