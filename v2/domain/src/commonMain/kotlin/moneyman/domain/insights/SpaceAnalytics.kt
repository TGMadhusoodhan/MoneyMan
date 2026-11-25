package moneyman.domain.insights

import moneyman.domain.BudgetMode
import moneyman.domain.Entry
import moneyman.domain.EntryType
import moneyman.domain.checkedAdd
import moneyman.domain.requireUniqueIds

data class SpaceCommitment(
    val space: String,
    val estimate: Long,
    val completed: Boolean,
    val recorded: Long?,
)

data class SpaceProfile(
    val id: String,
    val budget: Long,
    val allocation: Long?,
    val mode: BudgetMode,
    val archived: Boolean,
)

data class SpaceMetrics(
    val profile: SpaceProfile,
    val actual: Long,
    val monthActual: Long,
    val pending: Long,
    val postedEstimates: Long,
    val postedActual: Long,
    val categories: Map<String?, Long>,
) {
    val remaining get() = profile.budget - actual
    val projected get() = checkedAdd(actual, pending)
    val combinedContribution get() = if (profile.mode == BudgetMode.ADDITIONAL) profile.allocation ?: 0L else 0L
}

fun spaceMetrics(
    profiles: List<SpaceProfile>,
    entries: List<Entry>,
    commitments: List<SpaceCommitment>,
    monthStart: Int,
    monthEnd: Int,
): List<SpaceMetrics> {
    entries.requireUniqueIds()
    val expenseGroups = entries.asSequence().filter { it.type == EntryType.EXPENSE && it.space != null }.groupBy { it.space }
    val commitmentGroups = commitments.groupBy { it.space }
    return profiles.map { profile ->
        val expenses = expenseGroups[profile.id].orEmpty()
        val items = commitmentGroups[profile.id].orEmpty()
        val categories = mutableMapOf<String?, Long>()
        var actual = 0L
        var monthActual = 0L
        for (entry in expenses) {
            categories[entry.category] = checkedAdd(categories[entry.category] ?: 0L, entry.amount)
            actual = checkedAdd(actual, entry.amount)
            if (entry.day in monthStart until monthEnd) monthActual = checkedAdd(monthActual, entry.amount)
        }
        var pending = 0L
        var postedEstimates = 0L
        var postedActual = 0L
        for (item in items) {
            val recorded = item.recorded
            if (recorded != null) {
                postedEstimates = checkedAdd(postedEstimates, item.estimate)
                postedActual = checkedAdd(postedActual, recorded)
            } else if (!item.completed && !profile.archived) {
                pending = checkedAdd(pending, item.estimate)
            }
        }
        SpaceMetrics(profile, actual, monthActual, pending, postedEstimates, postedActual, categories)
    }
}
