package moneyman.domain

enum class EntryType { INCOME, EXPENSE, TRANSFER, OPENING }

data class Entry(
    val id: String,
    val type: EntryType,
    val amount: Long,
    val account: String,
    val day: Int,
    val destination: String? = null,
    val category: String? = null,
    val space: String? = null,
) {
    init {
        require(id.isNotBlank() && account.isNotBlank())
        require(if (type == EntryType.OPENING) amount != 0L else amount > 0L)
        require(if (type == EntryType.TRANSFER) {
            !destination.isNullOrBlank() && destination != account
        } else destination == null)
        require(type == EntryType.EXPENSE || space == null)
        require(type == EntryType.INCOME || type == EntryType.EXPENSE || category == null)
    }
}

internal fun checkedAdd(left: Long, right: Long): Long {
    val result = left + right
    if (((left xor result) and (right xor result)) < 0) {
        throw ArithmeticException("Amount exceeds the supported range")
    }
    return result
}

internal fun List<Entry>.requireUniqueIds() {
    val ids = mutableSetOf<String>()
    require(all { ids.add(it.id) }) { "Duplicate ledger entry" }
}

/** A negative credit-card balance represents a liability. */
fun accountBalance(account: String, entries: List<Entry>): Long {
    entries.requireUniqueIds()
    return entries.fold(0L) { balance, entry ->
        val change = when {
            entry.destination == account -> entry.amount
            entry.account != account -> 0L
            entry.type == EntryType.EXPENSE || entry.type == EntryType.TRANSFER -> -entry.amount
            else -> entry.amount
        }
        checkedAdd(balance, change)
    }
}

data class SpendingReport(
    val income: Long,
    val expenses: Long,
    val expensesByCategory: Map<String?, Long>,
    val expensesBySpace: Map<String?, Long>,
)

fun report(entries: List<Entry>, startDay: Int, endDayExclusive: Int): SpendingReport {
    require(startDay < endDayExclusive)
    entries.requireUniqueIds()
    var income = 0L
    var expenses = 0L
    val categories = mutableMapOf<String?, Long>()
    val spaces = mutableMapOf<String?, Long>()
    for (entry in entries) {
        if (entry.day < startDay || entry.day >= endDayExclusive) continue
        when (entry.type) {
            EntryType.INCOME -> income = checkedAdd(income, entry.amount)
            EntryType.EXPENSE -> {
                expenses = checkedAdd(expenses, entry.amount)
                categories[entry.category] = checkedAdd(categories[entry.category] ?: 0, entry.amount)
                spaces[entry.space] = checkedAdd(spaces[entry.space] ?: 0, entry.amount)
            }
            EntryType.OPENING, EntryType.TRANSFER -> Unit
        }
    }
    return SpendingReport(income, expenses, categories.toMap(), spaces.toMap())
}
