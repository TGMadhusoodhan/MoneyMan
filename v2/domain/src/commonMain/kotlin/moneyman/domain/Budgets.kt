package moneyman.domain

enum class BudgetMode { ADDITIONAL, ALLOCATED }

data class Allocation(val space: String, val amount: Long, val mode: BudgetMode)

data class BudgetSummary(
    val combinedBudget: Long,
    val totalExpenses: Long,
    val remainingRegular: Long,
    val remainingSpaces: Map<String, Long>,
    val combinedRemaining: Long,
)

/** Entries and allocations belong to the same calendar month. */
fun monthlyBudget(regular: Long, allocations: List<Allocation>, entries: List<Entry>): BudgetSummary {
    require(regular >= 0)
    entries.requireUniqueIds()
    val remaining = mutableMapOf<String, Long>()
    var reserved = 0L
    var combined = regular
    for (allocation in allocations) {
        require(allocation.space.isNotBlank() && allocation.amount >= 0)
        require(remaining.put(allocation.space, allocation.amount) == null) { "Duplicate Space allocation" }
        when (allocation.mode) {
            BudgetMode.ADDITIONAL -> combined = checkedAdd(combined, allocation.amount)
            BudgetMode.ALLOCATED -> reserved = checkedAdd(reserved, allocation.amount)
        }
    }
    require(reserved <= regular) { "Allocated Space budgets exceed the regular budget" }
    var totalExpenses = 0L
    var remainingRegular = regular - reserved
    for (entry in entries) {
        if (entry.type != EntryType.EXPENSE) continue
        totalExpenses = checkedAdd(totalExpenses, entry.amount)
        if (entry.space == null) {
            remainingRegular -= entry.amount
        } else {
            remaining[entry.space] = (remaining[entry.space] ?: 0L) - entry.amount
        }
    }
    return BudgetSummary(combined, totalExpenses, remainingRegular, remaining.toMap(), combined - totalExpenses)
}
