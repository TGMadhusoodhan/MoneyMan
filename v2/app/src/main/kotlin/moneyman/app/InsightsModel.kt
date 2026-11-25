package moneyman.app

import android.content.SharedPreferences
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import moneyman.data.*
import moneyman.domain.*
import moneyman.domain.insights.*

internal data class InsightsSnapshot(
    val display: InsightsUiModel,
    val dayEntries: Map<Int, List<EntryRow>>,
    val categoryEntries: Map<String?, List<EntryRow>>,
)

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
internal class InsightsModel(viewModel: LedgerViewModel, private val preferences: SharedPreferences) {
    val controls = MutableStateFlow(InsightsControls())
    private val decisions = MutableStateFlow(preferences.all.mapNotNull { (id, value) ->
        (value as? String)?.let { id to it }
    }.toMap())
    private val planningInputs = combine(viewModel.spaces, viewModel.items, viewModel.budgets, viewModel.allocations, viewModel.categories) {
        spaces, items, budgets, allocations, categories -> InsightInputs(spaces, items, budgets, allocations, categories)
    }
    private val reportingDay = viewModel.screen.map { it?.settings }
        .distinctUntilChanged()
        .transformLatest { settings ->
            if (settings == null) return@transformLatest
            var last: LocalDate? = null
            while (true) {
                val day = today(settings)
                if (day != last) emit(day)
                last = day
                delay(30_000)
            }
        }

    val results = combine(viewModel.screen, controls, planningInputs, decisions, reportingDay) {
        screen, selection, input, reviews, day ->
        screen?.let { runCatching { calculateInsights(it, selection, input, reviews, ::review, day) } }
    }.catch { emit(Result.failure(it)) }.flowOn(Dispatchers.Default)

    private fun review(id: String, decision: String) {
        preferences.edit().putString(decisionKey(id), decision).apply()
        decisions.update { it + (decisionKey(id) to decision) }
    }
}

private fun decisionKey(id: String): String = java.security.MessageDigest.getInstance("SHA-256")
    .digest(id.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 0xff) }

private data class InsightInputs(
    val spaces: List<SpaceRow>,
    val items: List<SpaceItemRow>,
    val budgets: List<BudgetRow>,
    val allocations: List<AllocationRow>,
    val categories: List<CategoryRow>,
)

private fun range(selection: InsightsControls, today: LocalDate, weekStart: Int): Pair<LocalDate, LocalDate> {
    val month = today.withDayOfMonth(1)
    val week = today.minusDays(((today.dayOfWeek.value - weekStart + 7) % 7).toLong())
    val tomorrow = today.plusDays(1)
    return when (selection.period) {
        InsightPeriod.TODAY -> today to tomorrow
        InsightPeriod.CURRENT_WEEK -> week to tomorrow
        InsightPeriod.CURRENT_MONTH -> month to tomorrow
        InsightPeriod.PREVIOUS_MONTH -> month.minusMonths(1) to month
        InsightPeriod.LAST_THREE_MONTHS -> month.minusMonths(2) to tomorrow
        InsightPeriod.LAST_SIX_MONTHS -> month.minusMonths(5) to tomorrow
        InsightPeriod.CURRENT_YEAR -> today.withDayOfYear(1) to tomorrow
        InsightPeriod.CUSTOM -> (selection.start ?: month) to (selection.end ?: today).plusDays(1)
    }
}

private fun calculateInsights(
    screen: LedgerScreen,
    selection: InsightsControls,
    input: InsightInputs,
    decisions: Map<String, String>,
    review: (String, String) -> Unit,
    today: LocalDate,
): InsightsSnapshot {
    val (first, end) = range(selection, today, screen.settings.weekStart)
    require(first < end && ChronoUnit.DAYS.between(first, end) <= 3660) {
        "Choose a date range of ten years or less."
    }
    val currency = screen.settings.currency
    fun money(value: Long) = formatMoney(value, currency)
    fun usage(spent: Long, limit: Long): String? = limit.takeIf { it > 0 }?.let {
        Ratio(spent, it).basisPoints()?.let { points ->
            java.math.BigDecimal.valueOf(points, 2).stripTrailingZeros().toPlainString() + "% used"
        }
    }
    val entries = screen.entries.map(EntryRow::toDomain)
    val bounds = DayRange(epochDay(first), epochDay(end))
    val filter = AnalyticsFilter(bounds, selection.account, selection.category, selection.space)
    val result = analyze(entries, filter)
    val resultIds = result.transactions.mapTo(HashSet()) { it.id }
    val rows = screen.entries.filter { it.id in resultIds }
    val names = input.categories.associate { it.id to it.name }
    val daily = result.days.associateBy { it.day }
    var running = 0L
    val days = (bounds.start until bounds.endExclusive).map { day ->
        val spending = daily[day]
        if (spending != null) running = spending.cumulative
        val amount = spending?.amount ?: 0
        InsightDay(LocalDate.ofEpochDay(day.toLong()), amount, running, money(amount))
    }
    val categoryRows = result.categories.map {
        InsightCategory(it.category, names[it.category] ?: "Uncategorized", money(it.amount),
            "${it.basisPoints / 100}.${(it.basisPoints % 100).toString().padStart(2, '0')}%", it.basisPoints / 10000f)
    }
    val sections = mutableListOf<InsightSection>()
    val recommendations = mutableListOf<LocalInsight>()
    fun decision(id: String): String? = decisions[decisionKey(id)]
    val month = today.withDayOfMonth(1)
    val week = today.minusDays(((today.dayOfWeek.value - screen.settings.weekStart + 7) % 7).toLong())
    fun comparison(label: String, start: LocalDate, previous: LocalDate, previousEnd: LocalDate) {
        val elapsed = ChronoUnit.DAYS.between(start, today.plusDays(1))
        val matched = minOf(elapsed, ChronoUnit.DAYS.between(previous, previousEnd))
        val currentRange = DayRange(epochDay(start), epochDay(start.plusDays(matched)))
        val previousRange = DayRange(epochDay(previous), epochDay(previous.plusDays(matched)))
        val change = compare(analyze(entries, filter.copy(range = currentRange)),
            analyze(entries, filter.copy(range = previousRange)))
        if (start == today.withDayOfMonth(1) && label == "Month over month") {
            categoryInsight(change, names)?.let(recommendations::add)
        }
        fun difference(title: String, delta: SpendingChange): InsightRow {
            val percentage = delta.relativeChange?.basisPoints()?.let {
                java.math.BigDecimal.valueOf(it, 2).toPlainString() + "%"
            } ?: "No comparable percentage"
            return InsightRow(title, "${money(delta.difference)} · $percentage",
                "${money(delta.current)} compared with ${money(delta.previous)}")
        }
        sections += InsightSection(label, listOf(
            InsightRow("Matched periods", description = "$start and $previous · $matched days each"),
            difference("Income change", change.income), difference("Expense change", change.expenses),
            difference("Regular spending change", change.regularExpenses), difference("Space spending change", change.spaceExpenses),
        ) + change.categories.entries.sortedByDescending { it.value.current }.take(5).map {
            difference(names[it.key] ?: "Uncategorized", it.value)
        })
    }
    comparison("Week over week", week, week.minusWeeks(1), week)
    comparison("Month over month", month, month.minusMonths(1), month)
    fun pattern(label: String, start: LocalDate, step: (LocalDate) -> LocalDate) {
        if (start >= end) return
        val windows = generateSequence(start, step).takeWhile { it < end }.map {
            DayRange(epochDay(maxOf(it, first)), epochDay(minOf(step(it), end)))
        }.toList()
        sections += InsightSection(label, spendingPatterns(result, windows).entries.toList().takeLast(6).map {
            InsightRow("From ${LocalDate.ofEpochDay(it.key.start.toLong())}", money(it.value))
        })
    }
    pattern("Spending by week", first.minusDays(((first.dayOfWeek.value - screen.settings.weekStart + 7) % 7).toLong())) { it.plusWeeks(1) }
    pattern("Spending by month", first.withDayOfMonth(1)) { it.plusMonths(1) }
    val peak = result.days.sortedByDescending { it.amount }.take(5)
    sections += InsightSection("Highest spending days", peak.map {
        InsightRow(LocalDate.ofEpochDay(it.day.toLong()).toString(), money(it.amount))
    }, "No expenses in this period.")
    val monthStart = epochDay(month)
    val monthEnd = epochDay(month.plusMonths(1))
    val allocations = input.allocations.filter { it.monthStart == monthStart }.associate { it.spaceId to it.amount }
    val posted = screen.entries.mapNotNull { row -> row.item?.let { it to row.amount } }.toMap()
    val metrics = spaceMetrics(input.spaces.map {
        SpaceProfile(it.id, it.totalBudget, allocations[it.id], BudgetMode.valueOf(it.mode), it.status == "ARCHIVED")
    }, entries, input.items.mapNotNull {
        it.estimated?.let { estimate -> SpaceCommitment(it.spaceId, estimate, it.completed, posted[it.id]) }
    }, monthStart, monthEnd)
    val monthBudget = input.budgets.firstOrNull { it.period == "MONTH" && it.startDay == monthStart }?.amount
    val budget = monthlyBudget(monthBudget ?: 0, metrics.mapNotNull { metric ->
        metric.profile.allocation?.let { Allocation(metric.profile.id, it, metric.profile.mode) }
    }, entries.filter { it.day in monthStart until monthEnd })
    val hasBudget = monthBudget != null || budget.combinedBudget > 0
    val regularBudget = metrics.filter { it.profile.mode == BudgetMode.ALLOCATED }
        .fold(monthBudget ?: 0) { total, metric -> Math.subtractExact(total, metric.profile.allocation ?: 0) }
    val spacesById = input.spaces.associateBy { it.id }
    val pendingSpace = metrics.filter { metric ->
        val space = spacesById.getValue(metric.profile.id)
        val endDay = space.endDay
        !metric.profile.archived && endDay != null && endDay in epochDay(today) until monthEnd
    }.fold(0L) { total, metric -> Math.addExact(total, metric.pending) }
    val candidates = recurringCandidates(entries.filter { it.day <= epochDay(today) }, screen.entries.associate { it.id to it.title })
    fun interval(candidate: RecurringCandidate): Int =
        decision(candidate.id)?.substringAfter("confirmed:", "")?.toIntOrNull() ?: candidate.intervalDays
    val future = screen.entries.filter { it.type == "EXPENSE" && it.space == null && it.day > epochDay(today) }
        .groupBy { Triple(it.account, it.day, normalizedMerchant(it.title)) }
    val todayDay = epochDay(today)
    val matchedEntries = mutableSetOf<String>()
    val upcoming = candidates.filter { decision(it.id)?.startsWith("confirmed") == true }.flatMap { candidate ->
        val cadence = interval(candidate)
        val firstDue = candidate.nextDay.toLong() - candidate.intervalDays + cadence
        if (firstDue < todayDay) return@flatMap emptyList()
        val projectedDates = generateSequence(firstDue) { it + cadence }
            .takeWhile { it < monthEnd }
        projectedDates.map { due ->
            val postedEntry = future[Triple(candidate.account, due.toInt(), normalizedMerchant(candidate.merchant))]
                ?.firstOrNull { row ->
                    val difference = maxOf(row.amount, candidate.typicalAmount) - minOf(row.amount, candidate.typicalAmount)
                    difference <= candidate.typicalAmount / 10 && matchedEntries.add(row.id)
                }
            UpcomingPayment("${candidate.id}:$due", due.toInt(), candidate.typicalAmount, recordedEntryId = postedEntry?.id)
        }.toList()
    }
    val prediction = forecast(entries, monthStart, monthEnd, epochDay(today), budget.combinedBudget, regularBudget, pendingSpace, upcoming)
    sections += InsightSection("Current month forecast · whole ledger", listOf(
        InsightRow("Projected spending", prediction.projectedSpending?.let(::money) ?: "Insufficient data", prediction.explanation + " Pending purchases enter this projection when the Space has an end date in the remaining month."),
        InsightRow("Scenario range", if (prediction.lowScenario != null && prediction.highScenario != null)
            "${money(requireNotNull(prediction.lowScenario))} to ${money(requireNotNull(prediction.highScenario))}" else null),
        InsightRow("Estimated budget remaining", prediction.estimatedRemaining?.takeIf { hasBudget }?.let(::money)
            ?: if (hasBudget) "Insufficient data" else "Set a monthly budget"),
        InsightRow("Budget-based daily allowance", prediction.dailyAllowance?.takeIf { monthBudget != null }?.let(::money)
            ?: "Set a regular monthly budget", "Based on budget and remaining days. Account balances are separate."),
    ))
    val spaceNames = input.spaces.associate { it.id to it.name }
    sections += InsightSection("Space performance · lifetime", metrics.filter { selection.space == null || it.profile.id == selection.space }.map { metric ->
        val allocation = metric.profile.allocation?.let { limit ->
            val share = usage(metric.monthActual, limit)?.let { " ($it)" }.orEmpty()
            "${money(metric.monthActual)} of ${money(limit)} allocated this month$share."
        }
        val categorySummary = metric.categories.entries.sortedByDescending { it.value }.take(3)
            .joinToString { "${names[it.key] ?: "Uncategorized"} ${money(it.value)}" }
        val estimateComparison = if (metric.postedEstimates != 0L || metric.postedActual != 0L) {
            "Linked purchases cost ${money(metric.postedActual)} against ${money(metric.postedEstimates)} estimated."
        } else null
        val detail = listOfNotNull(
            "Spent ${money(metric.actual)} of ${money(metric.profile.budget)}. Remaining ${money(metric.remaining)}.",
            usage(metric.actual, metric.profile.budget)?.let { "Lifetime budget $it." },
            "Pending estimates ${money(metric.pending)}.",
            estimateComparison,
            allocation,
            "Adds ${money(metric.combinedContribution)} to this month's combined budget.",
            categorySummary.takeIf { it.isNotEmpty() },
            "Archived".takeIf { metric.profile.archived },
        ).joinToString(" ")
        InsightRow(spaceNames[metric.profile.id] ?: metric.profile.id, "${money(metric.projected)} projected", detail)
    }, "No Spaces yet.")
    sections += InsightSection("Recurring payments · whole ledger", candidates.filter { decision(it.id) != "dismissed" }.map { candidate ->
        val confirmed = decision(candidate.id)?.startsWith("confirmed") == true
        val corrections = listOf(7 to "Weekly", 14 to "Every two weeks", 30 to "Monthly", 91 to "Quarterly")
            .filter { it.first != interval(candidate) }.map { (days, caption) ->
                InsightAction("Use $caption") { review(candidate.id, "confirmed:$days") }
            }
        InsightRow(candidate.merchant, "${money(candidate.typicalAmount)} · ${if (confirmed) "Confirmed" else "Possible"}",
            "${candidate.explanation} Current interval is ${interval(candidate)} days." +
                if (confirmed && candidate.nextDay.toLong() - candidate.intervalDays + interval(candidate) < todayDay)
                    " The next expected payment is overdue or missing. It is excluded from the forecast." else "", listOf(
                InsightAction(if (confirmed) "Mark as possible" else "Confirm") {
                    review(candidate.id, if (confirmed) "possible" else "confirmed")
                },
                InsightAction("Dismiss") { review(candidate.id, "dismissed") },
            ) + corrections)
    }, "No recurring patterns with enough history.")
    sections += InsightSection("Unusual spending", unusualSpending(entries).filter {
        it.entryId in resultIds && decision("unusual:${it.entryId}") != "dismissed"
    }.map { observation ->
        InsightRow(names[observation.category] ?: "Unusual expense", money(observation.amount), observation.explanation,
            listOf(InsightAction("Dismiss") { review("unusual:${observation.entryId}", "dismissed") }))
    }, "No observations in this period.")
    if (hasBudget && prediction.overspending == true) {
        recommendations += forecastInsights(prediction, monthStart, monthEnd)
    }
    recommendations += spaceInsights(metrics, DayRange(monthStart, monthEnd), spaceNames)
    val recommended = recommendations.distinctBy { it.id }.filter { decision(it.id) != "dismissed" }
    if (recommended.isNotEmpty()) {
        sections += InsightSection("Recommended next steps", recommended.map {
            InsightRow(it.title, description = listOfNotNull(it.explanation, it.action).joinToString(" "),
                actions = listOf(InsightAction("Dismiss") { review(it.id, "dismissed") }))
        })
    }
    val accountNames = screen.accounts.associate { it.id to it.name }
    sections += InsightSection("Spending by account", result.accounts.entries.sortedByDescending { it.value }.map {
        InsightRow(accountNames[it.key] ?: it.key, money(it.value))
    }, "No expenses in this period.")
    val frequency = java.math.BigDecimal.valueOf(result.transactionCount.toLong()).divide(
        java.math.BigDecimal.valueOf(bounds.days), 2, java.math.RoundingMode.HALF_UP,
    ).toPlainString()
    val summary = listOf("Income" to money(result.income), "Expenses" to money(result.expenses),
        "Net cash flow" to money(result.netCashFlow), "Daily average" to money(result.averageDailySpending),
        "Average transaction" to money(result.averageTransactionValue), "Transactions" to result.transactionCount.toString(), "Transactions per day" to frequency,
        "Regular expenses" to money(result.regularExpenses), "Space expenses" to money(result.spaceExpenses),
        "Current combined budget" to if (hasBudget) money(budget.combinedBudget) else "Not set",
        "Current combined remaining" to if (hasBudget) money(budget.combinedRemaining) else "Not set")
    return InsightsSnapshot(
        InsightsUiModel("$first – ${end.minusDays(1)}", summary, days, categoryRows, sections,
            result.transactions.isNotEmpty(), screen.settings.weekStart),
        rows.groupBy { it.day }, rows.filter { it.type == "EXPENSE" }.groupBy { it.category },
    )
}
