package moneyman.domain.insights

import moneyman.domain.Entry
import moneyman.domain.EntryType
import moneyman.domain.checkedAdd
import moneyman.domain.requireUniqueIds

data class UpcomingPayment(
    val id: String,
    val day: Int,
    val amount: Long,
    val recordedEntryId: String? = null,
    val space: String? = null,
) {
    init {
        require(id.isNotBlank() && amount > 0)
    }
}

data class SpendingForecast(
    val projectedSpending: Long?,
    val estimatedRemaining: Long?,
    val overspending: Boolean?,
    val dailyAllowance: Long?,
    val lowScenario: Long?,
    val highScenario: Long?,
    val explanation: String,
    val observedDays: Int,
    val actualSpending: Long,
    val knownCommitments: Long,
)

private fun Iterable<Long>.moneySum(): Long = fold(0L, ::checkedAdd)

/** Multiplies a nonnegative amount by an integer ratio, rounding down to a minor unit. */
private fun scale(amount: Long, numerator: Int, denominator: Int): Long {
    require(amount >= 0 && numerator >= 0 && denominator > 0)
    val whole = amount / denominator
    if (numerator != 0 && whole > Long.MAX_VALUE / numerator) {
        throw ArithmeticException("Projection exceeds the supported range")
    }
    return checkedAdd(whole * numerator, (amount % denominator) * numerator / denominator)
}

/**
 * The as-of day is inclusive for actuals and excluded from the completed-day rate.
 * [regularBudget] already excludes allocated Space reservations.
 * [pendingSpace] includes only unrecorded estimates due this period, excluding amounts
 * represented by [upcoming]. Callers should identify recorded payments with ledger IDs.
 */
fun forecast(
    entries: List<Entry>,
    start: Int,
    endExclusive: Int,
    today: Int,
    combinedBudget: Long,
    regularBudget: Long,
    pendingSpace: Long = 0,
    upcoming: List<UpcomingPayment> = emptyList(),
): SpendingForecast {
    val periodDays = endExclusive.toLong() - start
    require(periodDays in 1..366 && combinedBudget >= 0 && regularBudget >= 0 && pendingSpace >= 0)
    entries.requireUniqueIds()

    val completeDays = (today.toLong() - start).coerceIn(0, periodDays).toInt()
    val remainingDays = periodDays.toInt() - completeDays
    val regularExpenses = entries.filter { it.type == EntryType.EXPENSE && it.space == null }
    val actualExpenses = entries.filter { it.type == EntryType.EXPENSE && it.day in start until endExclusive && it.day <= today }
    val actual = actualExpenses.map { it.amount }.moneySum()
    val actualRegular = actualExpenses.filter { it.space == null }.map { it.amount }.moneySum()
    val ledgerIds = entries.mapTo(HashSet()) { it.id }
    val scheduledExpenses = entries.filter { it.type == EntryType.EXPENSE && it.day in start until endExclusive && it.day > today }
    val confirmed = upcoming.groupBy { it.id }.values.map { payments ->
        val payment = payments.first()
        require(payments.all { it == payment }) { "Conflicting payment details" }
        payment
    }.filter { it.day in start until endExclusive && it.day >= today && it.recordedEntryId !in ledgerIds }
        .distinctBy { (it.recordedEntryId != null) to (it.recordedEntryId ?: it.id) }
    val regularCommitments = (
        confirmed.filter { it.space == null }.map { it.amount } +
            scheduledExpenses.filter { it.space == null }.map { it.amount }
        ).moneySum()
    val spaceCommitments = if (remainingDays == 0) 0L else checkedAdd(
        pendingSpace,
        (
            confirmed.filter { it.space != null }.map { it.amount } +
                scheduledExpenses.filter { it.space != null }.map { it.amount }
            ).moneySum(),
    )
    val known = checkedAdd(regularCommitments, spaceCommitments)
    val allowance = if (remainingDays == 0) null else
        ((regularBudget - actualRegular).coerceAtLeast(0L) - regularCommitments).coerceAtLeast(0L) / remainingDays

    if (remainingDays == 0) {
        return SpendingForecast(actual, combinedBudget - actual, actual > combinedBudget, null, null, null,
            "This period has ended. The total includes recorded expenses.", completeDays, actual, 0L)
    }

    val current = regularExpenses.filter { it.day >= start && it.day < minOf(today, endExclusive) }
    val priorStart = start.toLong() - 28
    val prior = regularExpenses.filter { it.day.toLong() >= priorStart && it.day < start }
    val currentRate = if (completeDays >= 7 && current.map { it.day }.distinct().size >= 3) {
        scale(current.map { it.amount }.moneySum(), remainingDays, completeDays)
    } else null
    val historicalRate = if (prior.map { it.day }.distinct().size >= 3 &&
        prior.minOf { it.day }.toLong() <= start.toLong() - 14) {
        scale(prior.map { it.amount }.moneySum(), remainingDays, 28)
    } else null
    val method = when {
        currentRate != null && historicalRate != null -> "Current completed-day rate and the preceding 28-day rate"
        currentRate != null -> "Current spending per completed day"
        historicalRate != null -> "Average daily spending over the preceding 28 days"
        else -> null
    }
    if (method == null) {
        return SpendingForecast(null, null, null, allowance, null, null,
            "A forecast needs three distinct spending days and at least seven completed days this period, " +
                "or three distinct spending days in the preceding 28 days with at least two weeks of history.",
            completeDays, actual, known)
    }

    val recordedToday = actualExpenses.filter { it.day == today && it.space == null }.map { it.amount }.moneySum()
    fun withRate(rate: Long): Long {
        val futureRegular = maxOf((rate - recordedToday).coerceAtLeast(0L), regularCommitments)
        return checkedAdd(checkedAdd(actual, futureRegular), spaceCommitments)
    }

    val rates = listOfNotNull(currentRate, historicalRate)
    val low = rates.min()
    val high = rates.max()
    val projection = withRate(low + (high - low) / 2)
    return SpendingForecast(
        projection, combinedBudget - projection, projection > combinedBudget, allowance,
        if (rates.size == 2) withRate(low) else null,
        if (rates.size == 2) withRate(high) else null,
        "$method. Space expenses use actuals and pending commitments. Confirmed regular payments set a " +
            "minimum for future regular spending. The scenarios, when available, show the two rate estimates.",
        completeDays, actual, known,
    )
}

data class BacktestWindow(val start: Int, val endExclusive: Int, val cutoffDay: Int)

data class ForecastBacktest(val samples: Int, val meanAbsoluteError: Long?, val maximumAbsoluteError: Long?)

/** Scores usable forecasts against actual totals without exposing later expenses to the forecast. */
fun backtestForecast(entries: List<Entry>, windows: List<BacktestWindow>): ForecastBacktest {
    entries.requireUniqueIds()
    val errors = windows.mapNotNull { (start, end, cutoff) ->
        require(cutoff in start until end)
        val projected = forecast(entries.filter { it.day <= cutoff }, start, end, cutoff, 0L, 0L)
            .projectedSpending ?: return@mapNotNull null
        val actual = entries.filter { it.type == EntryType.EXPENSE && it.day in start until end }
            .map { it.amount }.moneySum()
        if (actual >= projected) actual - projected else projected - actual
    }
    return ForecastBacktest(
        errors.size,
        if (errors.isEmpty()) null else checkedAdd(
            errors.map { it / errors.size }.moneySum(),
            errors.map { it % errors.size }.moneySum() / errors.size,
        ),
        errors.maxOrNull(),
    )
}

data class RecurringCandidate(
    val id: String,
    val merchant: String,
    val account: String,
    val typicalAmount: Long,
    val intervalDays: Int,
    val nextDay: Int,
    val occurrences: Int,
    val explanation: String,
)

private data class RecurringSchedule(val days: Int, val tolerance: Int, val label: String) {
    fun matches(gap: Long): Boolean = gap in (days - tolerance).toLong()..(days + tolerance)
}

private val recurringSchedules = listOf(
    RecurringSchedule(7, 1, "weekly"),
    RecurringSchedule(14, 2, "every two weeks"),
    RecurringSchedule(30, 3, "monthly"),
    RecurringSchedule(91, 7, "quarterly"),
)

fun normalizedMerchant(value: String): String =
    value.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.joinToString(" ")

fun recurringCandidates(entries: List<Entry>, merchants: Map<String, String>): List<RecurringCandidate> {
    entries.requireUniqueIds()
    val groups = entries.asSequence().filter { it.type == EntryType.EXPENSE && it.space == null }
        .mapNotNull { entry ->
            val merchant = merchants[entry.id]?.let(::normalizedMerchant).orEmpty()
            if (merchant.isBlank()) null else (entry.account to merchant) to entry
        }.groupBy({ it.first }, { it.second })

    return groups.mapNotNull { (identity, history) ->
        val (account, merchant) = identity
        val ordered = history.sortedBy { it.day }
        if (ordered.size < 3) return@mapNotNull null
        val last = ordered.last()
        val schedule = recurringSchedules.firstOrNull { interval ->
            ordered.takeLast(3).zipWithNext().all { (previous, next) ->
                interval.matches(next.day.toLong() - previous.day)
            }
        } ?: return@mapNotNull null
        var occurrences = 1
        for (index in ordered.lastIndex downTo 1) {
            val previous = ordered[index - 1]
            val next = ordered[index]
            val difference = if (last.amount > previous.amount) last.amount - previous.amount else previous.amount - last.amount
            if (!schedule.matches(next.day.toLong() - previous.day) || difference > last.amount / 10L) break
            occurrences++
        }
        if (occurrences < 3) return@mapNotNull null
        val typical = median(ordered.takeLast(occurrences).map { it.amount })
        val nextDay = last.day.toLong() + schedule.days
        if (nextDay > Int.MAX_VALUE) return@mapNotNull null
        RecurringCandidate(
            "${account.length}:$account${merchant.length}:$merchant:${schedule.days}",
            merchants[last.id]?.trim().orEmpty(), account, typical, schedule.days, nextDay.toInt(), occurrences,
            "Possible ${schedule.label} payment. $occurrences recent expenses on this account repeat with similar timing " +
                "and amounts within 10% of the latest charge.",
        )
    }.sortedWith(compareBy<RecurringCandidate> { it.nextDay }.thenBy { it.id })
}

data class UnusualSpending(
    val entryId: String,
    val category: String?,
    val account: String,
    val space: String?,
    val day: Int,
    val amount: Long,
    val baseline: Long,
    val explanation: String,
)

private fun median(values: List<Long>): Long {
    val sorted = values.sorted()
    val upper = sorted.size / 2
    if (sorted.size % 2 == 1) return sorted[upper]
    val lowerValue = sorted[upper - 1]
    return lowerValue + (sorted[upper] - lowerValue) / 2
}

/** Per-category and per-Space rolling baseline. Same-day expenses cannot influence each other. */
fun unusualSpending(entries: List<Entry>): List<UnusualSpending> {
    entries.requireUniqueIds()
    return buildList {
        for (history in entries.filter { it.type == EntryType.EXPENSE }.groupBy { it.category to it.space }.values) {
            val previous = ArrayDeque<Entry>()
            for ((day, batch) in history.sortedBy { it.day }.groupBy { it.day }) {
                while (previous.isNotEmpty() && day.toLong() - previous.first().day > 120) previous.removeFirst()
                if (previous.size >= 8) {
                    val center = median(previous.map { it.amount })
                    val deviations = previous.map { if (it.amount >= center) it.amount - center else center - it.amount }
                    val deviation = median(deviations)
                    for (entry in batch) {
                        val increase = entry.amount - center
                        if (increase > center / 2 && increase > 0 && (increase - 1) / 4 >= deviation) {
                            add(UnusualSpending(entry.id, entry.category, entry.account, entry.space, day, entry.amount, center,
                                "This expense is more than 50% above the median and exceeds four median absolute " +
                                    "deviations from ${previous.size} comparable recent expenses. " +
                                    "Space purchases are compared only within the same Space."))
                        }
                    }
                }
                for (entry in batch.sortedBy { it.id }) {
                    previous.addLast(entry)
                    if (previous.size > 24) previous.removeFirst()
                }
            }
        }
    }.sortedWith(compareByDescending<UnusualSpending> { it.day }.thenBy { it.entryId })
}

data class LocalInsight(
    val id: String,
    val type: String,
    val priority: String,
    val title: String,
    val explanation: String,
    val values: Map<String, Long>,
    val start: Int,
    val endExclusive: Int,
    val category: String? = null,
    val account: String? = null,
    val space: String? = null,
    val action: String? = null,
)

fun forecastInsights(forecast: SpendingForecast, start: Int, endExclusive: Int): List<LocalInsight> {
    val remaining = forecast.estimatedRemaining ?: return emptyList()
    val projected = forecast.projectedSpending ?: return emptyList()
    if (remaining >= 0) return emptyList()
    return listOf(LocalInsight(
        "budget-risk:$start:$endExclusive", "BUDGET_FORECAST", "HIGH", "Projected spending above budget",
        forecast.explanation, mapOf("Projected spending" to projected, "Projected overage" to -remaining),
        start, endExclusive, action = "Review the transactions and upcoming commitments included in this forecast.",
    ))
}

/** Emits the largest material category increase with an equivalent-period baseline. */
fun categoryInsight(comparison: AnalyticsComparison, categoryNames: Map<String, String>): LocalInsight? {
    val (category, change) = comparison.categories.entries.asSequence()
        .filter { (_, change) -> change.previous > 0 && change.difference > change.previous / 5 }
        .sortedWith(compareByDescending<Map.Entry<String?, SpendingChange>> { it.value.difference }
            .thenBy { it.key.orEmpty() })
        .firstOrNull() ?: return null
    val window = comparison.current
    val name = category?.let { categoryNames[it] } ?: "Uncategorized"
    return LocalInsight(
        "category-increase:${category ?: ""}:${window.start}", "CATEGORY_INCREASE", "MEDIUM",
        "$name spending increased",
        "This category has the largest monetary increase among categories that rose by more than 20% " +
            "against the equivalent previous reporting period.",
        mapOf("Current spending" to change.current, "Previous spending" to change.previous, "Increase" to change.difference),
        window.start, window.endExclusive, category = category,
        action = "Open the category breakdown to review the transactions.",
    )
}

fun spaceInsights(spaces: List<SpaceMetrics>, period: DayRange, spaceNames: Map<String, String>): List<LocalInsight> =
    spaces.asSequence()
        .filter { !it.profile.archived && it.pending > 0 && it.projected > it.profile.budget }
        .sortedByDescending { it.projected - it.profile.budget }
        .map { space ->
            val id = space.profile.id
            LocalInsight(
                "space-projection:$id", "SPACE_FORECAST", "HIGH",
                "${spaceNames[id] ?: "Space"} may exceed its budget",
                "Recorded expenses plus pending purchase estimates exceed this Space's total budget.",
                mapOf("Actual spending" to space.actual, "Pending estimates" to space.pending, "Budget" to space.profile.budget),
                period.start, period.endExclusive, space = id,
                action = "Review pending purchases or adjust the planned budget.",
            )
        }.toList()
