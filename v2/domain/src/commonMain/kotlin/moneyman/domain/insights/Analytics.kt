package moneyman.domain.insights

import moneyman.domain.Entry
import moneyman.domain.EntryType
import moneyman.domain.checkedAdd
import moneyman.domain.requireUniqueIds

/** Calendar days encoded as epoch days. The end is exclusive. */
data class DayRange(val start: Int, val endExclusive: Int) {
    init {
        require(start < endExclusive)
    }

    val days: Long get() = endExclusive.toLong() - start

    operator fun contains(day: Int): Boolean = day >= start && day < endExclusive
}

data class AnalyticsFilter(
    val range: DayRange,
    val account: String? = null,
    val category: String? = null,
    val space: String? = null,
)

data class CategorySpending(val category: String?, val amount: Long, val basisPoints: Int)

/** Zero-spending dates are absent from this sparse report. */
data class DailySpending(val day: Int, val amount: Long, val cumulative: Long)

data class AnalyticsReport(
    val range: DayRange,
    val income: Long,
    val expenses: Long,
    val netCashFlow: Long,
    val regularExpenses: Long,
    val spaceExpenses: Long,
    val averageDailySpending: Long,
    val averageTransactionValue: Long,
    val transactionCount: Int,
    val categories: List<CategorySpending>,
    val days: List<DailySpending>,
    val accounts: Map<String, Long>,
    val transactions: List<Entry>,
) {
    val highestSpendingDays: List<DailySpending> get() =
        days.sortedWith(compareByDescending<DailySpending> { it.amount }.thenBy { it.day })

    // Exact rate in transactions per calendar day.
    val transactionFrequency: Ratio get() = Ratio(transactionCount.toLong(), range.days)
}

fun analyze(entries: List<Entry>, filter: AnalyticsFilter): AnalyticsReport {
    entries.requireUniqueIds()
    var income = 0L
    var expenses = 0L
    var regularExpenses = 0L
    val categories = mutableMapOf<String?, Long>()
    val accounts = mutableMapOf<String, Long>()
    val dates = mutableMapOf<Int, Long>()
    val matches = ArrayList<Entry>()
    for (entry in entries) {
        if (entry.type != EntryType.EXPENSE && entry.type != EntryType.INCOME) continue
        if (entry.day !in filter.range ||
            (filter.account != null && entry.account != filter.account) ||
            (filter.category != null && entry.category != filter.category) ||
            (filter.space != null && entry.space != filter.space)
        ) continue
        matches.add(entry)
        if (entry.type == EntryType.INCOME) {
            income = checkedAdd(income, entry.amount)
        } else {
            expenses = checkedAdd(expenses, entry.amount)
            if (entry.space == null) regularExpenses = checkedAdd(regularExpenses, entry.amount)
            categories.add(entry.category, entry.amount)
            accounts.add(entry.account, entry.amount)
            dates.add(entry.day, entry.amount)
        }
    }
    var cumulative = 0L
    val days = dates.entries.sortedBy { it.key }.map { (day, amount) ->
        cumulative = checkedAdd(cumulative, amount)
        DailySpending(day, amount, cumulative)
    }
    return AnalyticsReport(
        range = filter.range,
        income = income,
        expenses = expenses,
        netCashFlow = income - expenses,
        regularExpenses = regularExpenses,
        spaceExpenses = expenses - regularExpenses,
        averageDailySpending = roundedAverage(expenses, filter.range.days),
        averageTransactionValue = averageTransaction(income, expenses, matches.size.toLong()),
        transactionCount = matches.size,
        categories = categories.entries
            .sortedWith(compareByDescending<Map.Entry<String?, Long>> { it.value }.thenBy { it.key })
            .map { (category, amount) ->
                CategorySpending(category, amount, fractionalBasisPoints(amount, expenses))
            },
        days = days,
        accounts = accounts.toMap(),
        transactions = matches.toList(),
    )
}

/** A rational value, such as delta / previous, with no floating-point loss. */
data class Ratio(val numerator: Long, val denominator: Long) {
    init {
        require(denominator > 0)
    }

    /** Returns percentage in hundredths, truncated toward zero, or null if out of range. */
    fun basisPoints(): Long? {
        val whole = numerator / denominator
        if (whole !in Long.MIN_VALUE / BASIS_POINTS..Long.MAX_VALUE / BASIS_POINTS) return null
        val remainder = numerator % denominator
        val fractional = fractionalBasisPoints(if (remainder < 0) -remainder else remainder, denominator)
        val wholeBasisPoints = whole * BASIS_POINTS
        return if (numerator < 0) {
            if (wholeBasisPoints < Long.MIN_VALUE + fractional) null else wholeBasisPoints - fractional
        } else {
            if (wholeBasisPoints > Long.MAX_VALUE - fractional) null else wholeBasisPoints + fractional
        }
    }
}

data class SpendingChange(val current: Long, val previous: Long) {
    init {
        require(current >= 0 && previous >= 0)
    }

    val difference: Long get() = current - previous
    val relativeChange: Ratio? get() = if (previous == 0L) null else Ratio(difference, previous)
}

data class AnalyticsComparison(
    val current: DayRange,
    val previous: DayRange,
    val income: SpendingChange,
    val expenses: SpendingChange,
    val regularExpenses: SpendingChange,
    val spaceExpenses: SpendingChange,
    val categories: Map<String?, SpendingChange>,
)

/** Trims both periods to the same number of elapsed dates, including today. */
fun equivalentRanges(current: DayRange, previous: DayRange, today: Int): Pair<DayRange, DayRange> {
    require(today >= current.start)
    val elapsed = today.toLong() - current.start + 1
    val count = minOf(elapsed, current.days, previous.days)
    return DayRange(current.start, (current.start + count).toInt()) to
        DayRange(previous.start, (previous.start + count).toInt())
}

fun compare(current: AnalyticsReport, previous: AnalyticsReport): AnalyticsComparison {
    require(current.range.days == previous.range.days)
    val currentCategories = current.categories.associate { it.category to it.amount }
    val previousCategories = previous.categories.associate { it.category to it.amount }
    return AnalyticsComparison(
        current.range,
        previous.range,
        SpendingChange(current.income, previous.income),
        SpendingChange(current.expenses, previous.expenses),
        SpendingChange(current.regularExpenses, previous.regularExpenses),
        SpendingChange(current.spaceExpenses, previous.spaceExpenses),
        (currentCategories.keys + previousCategories.keys).associateWith { key ->
            SpendingChange(currentCategories[key] ?: 0, previousCategories[key] ?: 0)
        },
    )
}

/** Sums daily totals into disjoint calendar windows supplied by the reporting calendar. */
fun spendingPatterns(report: AnalyticsReport, windows: List<DayRange>): Map<DayRange, Long> {
    val sorted = windows.sortedBy { it.start }
    require(sorted.zipWithNext().all { (first, second) -> first.endExclusive <= second.start })
    val result = LinkedHashMap<DayRange, Long>()
    var index = 0
    for (window in sorted) {
        while (index < report.days.size && report.days[index].day < window.start) index++
        var spending = 0L
        while (index < report.days.size && report.days[index].day in window) {
            spending = checkedAdd(spending, report.days[index].amount)
            index++
        }
        result[window] = spending
    }
    return result
}

private fun <K> MutableMap<K, Long>.add(key: K, amount: Long) {
    this[key] = checkedAdd(this[key] ?: 0, amount)
}

/** Rounds nonnegative monetary averages to the nearest minor unit, half up. */
private fun roundedAverage(total: Long, count: Long): Long {
    val increment = if (total % count >= count / 2 + count % 2) 1 else 0
    return total / count + increment
}

private fun averageTransaction(income: Long, expenses: Long, count: Long): Long {
    if (count == 0L) return 0
    // Divide both sides before adding so gross turnover need not fit in Long.
    val whole = checkedAdd(income / count, expenses / count)
    return checkedAdd(whole, roundedAverage(income % count + expenses % count, count))
}

private const val BASIS_POINTS = 10_000

/** Computes floor(amount * 10_000 / denominator) without overflowing Long. */
private fun fractionalBasisPoints(amount: Long, denominator: Long): Int {
    require(amount in 0..denominator && denominator > 0)
    var low = 0
    var high = BASIS_POINTS
    while (low < high) {
        val candidate = (low + high + 1) / 2
        val quotient = denominator / BASIS_POINTS
        val remainder = denominator % BASIS_POINTS
        val threshold = quotient * candidate + (remainder * candidate + BASIS_POINTS - 1) / BASIS_POINTS
        if (threshold <= amount) low = candidate else high = candidate - 1
    }
    return low
}
