package moneyman.data

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import moneyman.domain.EntryType
import moneyman.domain.BudgetMode
import moneyman.domain.SpaceStatus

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
