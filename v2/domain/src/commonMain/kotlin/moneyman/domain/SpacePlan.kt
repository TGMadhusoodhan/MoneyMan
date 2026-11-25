package moneyman.domain

enum class SpaceStatus { ACTIVE, COMPLETED, ARCHIVED }

data class MonthlyAllocation(val year: Int, val month: Int, val amount: Long) {
    init {
        require(month in 1..12 && amount >= 0)
    }
}

data class SpacePlan(
    val id: String,
    val name: String,
    val totalBudget: Long,
    val mode: BudgetMode = BudgetMode.ADDITIONAL,
    val status: SpaceStatus = SpaceStatus.ACTIVE,
    val startDay: Int? = null,
    val endDay: Int? = null,
    val allocations: List<MonthlyAllocation> = emptyList(),
) {
    init {
        require(id.isNotBlank() && name.isNotBlank() && totalBudget >= 0)
        require(startDay == null || endDay == null || startDay <= endDay)
        val months = mutableSetOf<Pair<Int, Int>>()
        var committed = 0L
        for (allocation in allocations) {
            require(months.add(allocation.year to allocation.month)) { "Duplicate allocation month" }
            committed = checkedAdd(committed, allocation.amount)
        }
        require(committed <= totalBudget) { "Monthly allocations exceed the Space total budget" }
    }
}

data class SpaceSpending(val actual: Long, val remaining: Long)

fun spaceSpending(plan: SpacePlan, entries: List<Entry>): SpaceSpending {
    entries.requireUniqueIds()
    var actual = 0L
    for (entry in entries) {
        if (entry.type == EntryType.EXPENSE && entry.space == plan.id) {
            actual = checkedAdd(actual, entry.amount)
        }
    }
    return SpaceSpending(actual, plan.totalBudget - actual)
}
