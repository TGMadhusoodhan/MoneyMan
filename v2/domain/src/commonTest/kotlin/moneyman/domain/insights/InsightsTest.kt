package moneyman.domain.insights

import moneyman.domain.BudgetMode
import moneyman.domain.Entry
import moneyman.domain.EntryType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InsightsTest {
    @Test
    fun analyticsMatchesLedgerAndKeepsSpaceExpensesInTheTotal() {
        val travel = expense("travel", 32_000, 10, "travel", "trip")
        val entries = listOf(expense("food", 45_000, 0), travel, expense("later", 900, 30),
            Entry("pay", EntryType.INCOME, 100_000, "checking", 4),
            Entry("transfer", EntryType.TRANSFER, 75_000, "checking", 4, destination = "savings"))
        val report = analyze(entries, AnalyticsFilter(DayRange(0, 30)))
        assertEquals(100_000L, report.income)
        assertEquals(77_000L, report.expenses)
        assertEquals(23_000L, report.netCashFlow)
        assertEquals(45_000L, report.regularExpenses)
        assertEquals(32_000L, report.spaceExpenses)
        assertEquals(77_000L, report.days.last().cumulative)
        assertEquals(listOf(travel), analyze(entries,
            AnalyticsFilter(DayRange(10, 11), "checking", "travel", "trip")).transactions)
        assertTrue(analyze(entries, AnalyticsFilter(DayRange(10, 11), account = "savings")).transactions.isEmpty())
    }

    @Test
    fun comparisonUsesEqualElapsedDaysAndHandlesZeroBaseline() {
        val (current, previous) = equivalentRanges(DayRange(31, 59), DayRange(0, 31), 37)
        assertEquals(DayRange(31, 38), current)
        assertEquals(DayRange(0, 7), previous)
        val entries = listOf(expense("new", 10_000, 37), expense("old-later", 9_000, 7))
        val change = compare(analyze(entries, AnalyticsFilter(current)), analyze(entries, AnalyticsFilter(previous)))
        assertEquals(10_000L, change.expenses.difference)
        assertNull(change.expenses.relativeChange)
    }

    @Test
    fun forecastCountsRecordedAndRepeatedCommitmentsOnce() {
        val entries = listOf(expense("first", 1_000, 0), expense("second", 1_000, 4),
            expense("third", 1_000, 8), expense("posted", 4_000, 10, space = "trip"),
            expense("scheduled", 5_000, 15, space = "trip"))
        val pending = UpcomingPayment("pending", 15, 2_000, space = "trip")
        val result = forecast(entries, 0, 20, 10, 12_000, 8_000, upcoming = listOf(
            pending, pending, UpcomingPayment("duplicate-posted", 10, 4_000, "posted", "trip"),
            UpcomingPayment("duplicate-scheduled", 15, 5_000, "scheduled", "trip"),
        ))
        assertEquals(7_000L, result.actualSpending)
        assertEquals(7_000L, result.knownCommitments)
        assertEquals(17_000L, result.projectedSpending)
        assertEquals(-5_000L, result.estimatedRemaining)
        assertEquals(true, result.overspending)
    }

    @Test
    fun sameDayTransactionsAreInsufficientForForecast() {
        val result = forecast((1..10).map { expense("entry-$it", 10_000, 3) }, 0, 30, 10, 100_000, 100_000)
        assertNull(result.projectedSpending)
        assertNull(result.overspending)
    }

    @Test
    fun recurringDetectionIgnoresIrregularSeriesAndSpacePurchases() {
        val regular = listOf(0, 30, 60).map { expense("regular-$it", 1_000, it) }
        val irregular = listOf(0, 20, 60).map { expense("irregular-$it", 1_000, it) }
        val travel = listOf(0, 30, 60).map { expense("travel-$it", 1_000, it, space = "trip") }
        val entries = regular + irregular + travel
        val names = entries.associate { it.id to it.id.substringBefore('-') }
        val candidate = recurringCandidates(entries, names).single()
        assertEquals("regular", candidate.merchant)
        assertEquals(90, candidate.nextDay)
        assertEquals(1_000L, candidate.typicalAmount)
    }

    @Test
    fun unusualExpensesUseEarlierComparableDaysAndExcludeAnotherSpace() {
        val earlier = (0..7).map { expense("food-$it", 1_000, it) }
        val entries = earlier + expense("one", 3_000, 10) + expense("two", 4_000, 10) +
            expense("trip-dinner", 8_000, 10, space = "trip")
        val anomalies = unusualSpending(entries)
        assertEquals(listOf("one", "two"), anomalies.map { it.entryId })
        assertEquals(listOf(1_000L, 1_000L), anomalies.map { it.baseline })
    }

    @Test
    fun spaceProjectionIncludesUnrecordedEstimatesOnce() {
        val original = expense("posted", 32_000, 0, "travel", "trip")
        val metrics = spaceMetrics(listOf(SpaceProfile("trip", 80_000, 50_000, BudgetMode.ADDITIONAL, false)),
            listOf(original), listOf(SpaceCommitment("trip", 30_000, true, 32_000),
                SpaceCommitment("trip", 20_000, false, null)), 1, 30).single()
        assertEquals(32_000L, metrics.actual)
        assertEquals(0L, metrics.monthActual)
        assertEquals(52_000L, metrics.projected)
        assertEquals(48_000L, metrics.remaining)
        assertEquals(50_000L, metrics.combinedContribution)
    }

    @Test
    fun largeLedgerConservesDailyAndCategoryTotals() {
        val entries = List(50_000) { index ->
            expense("entry-$index", 100, index % 100, "category-${index % 5}")
        }
        val report = analyze(entries, AnalyticsFilter(DayRange(0, 100)))
        assertEquals(50_000, report.transactionCount)
        assertEquals(5_000_000L, report.expenses)
        assertEquals(5_000_000L, report.days.last().cumulative)
        assertEquals(List(5) { 1_000_000L }, report.categories.map { it.amount })
    }

    private fun expense(id: String, amount: Long, day: Int, category: String = "food", space: String? = null) =
        Entry(id, EntryType.EXPENSE, amount, "checking", day, category = category, space = space)
}
