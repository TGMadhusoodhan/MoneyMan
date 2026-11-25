package moneyman.domain

import kotlin.test.Test
import kotlin.test.assertEquals

class MonthlyBudgetAcceptanceTest {
    @Test
    fun additionalModeAddsSpaceBudgetToRegularBudget() {
        val report = monthlyBudget(150_000, listOf(Allocation("trip", 80_000, BudgetMode.ADDITIONAL)), expenses)

        assertEquals(230_000L, report.combinedBudget)
        assertEquals(77_000L, report.totalExpenses)
        assertEquals(105_000L, report.remainingRegular)
        assertEquals(mapOf("trip" to 48_000L), report.remainingSpaces)
        assertEquals(153_000L, report.combinedRemaining)
    }

    @Test
    fun allocatedModeReservesSpaceBudgetFromRegularBudget() {
        val report = monthlyBudget(150_000, listOf(Allocation("trip", 80_000, BudgetMode.ALLOCATED)), expenses)

        assertEquals(150_000L, report.combinedBudget)
        assertEquals(77_000L, report.totalExpenses)
        assertEquals(25_000L, report.remainingRegular)
        assertEquals(mapOf("trip" to 48_000L), report.remainingSpaces)
        assertEquals(73_000L, report.combinedRemaining)
    }

    @Test
    fun unallocatedSpaceSpendingStillCountsAndTransfersDoNot() {
        val activity = expenses + Entry(
            "repayment", EntryType.TRANSFER, 20_000, "checking", 15, destination = "card"
        )
        val report = monthlyBudget(50_000, emptyList(), activity)

        assertEquals(77_000L, report.totalExpenses)
        assertEquals(-27_000L, report.combinedRemaining)
    }

    private val expenses = listOf(
        Entry("groceries", EntryType.EXPENSE, 45_000, "checking", 15, category = "food"),
        Entry("lodging", EntryType.EXPENSE, 32_000, "checking", 15, category = "travel", space = "trip"),
    )
}
