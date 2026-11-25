package moneyman.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SpacePlanTest {
    @Test
    fun consecutiveYearsHaveDistinctAllocationMonths() {
        val plan = SpacePlan(
            "trip", "Trip", 80_000,
            allocations = listOf(MonthlyAllocation(2026, 1, 50_000), MonthlyAllocation(2027, 1, 30_000)),
        )

        assertEquals(listOf(2026, 2027), plan.allocations.map { it.year })
    }

    @Test
    fun repeatedAllocationMonthIsRejected() {
        assertFailsWith<IllegalArgumentException> {
            SpacePlan(
                "trip", "Trip", 80_000,
                allocations = listOf(MonthlyAllocation(2026, 1, 20_000), MonthlyAllocation(2026, 1, 30_000)),
            )
        }
    }

    @Test
    fun monthlyAllocationsCannotExceedSpaceBudget() {
        assertFailsWith<IllegalArgumentException> {
            SpacePlan(
                "trip", "Trip", 80_000, mode = BudgetMode.ALLOCATED,
                allocations = listOf(MonthlyAllocation(2026, 1, 50_000), MonthlyAllocation(2026, 2, 30_001)),
            )
        }
    }

    @Test
    fun archivedSpaceIncludesExpensesOutsideItsSchedule() {
        val plan = SpacePlan(
            "trip", "Trip", 80_000, status = SpaceStatus.ARCHIVED, startDay = 10, endDay = 20,
        )
        val ledger = listOf(
            Entry("deposit", EntryType.EXPENSE, 20_000, "checking", 5, space = "trip"),
            Entry("lodging", EntryType.EXPENSE, 65_000, "checking", 15, space = "trip"),
            Entry("food", EntryType.EXPENSE, 8_000, "checking", 15),
            Entry("gear", EntryType.EXPENSE, 12_000, "checking", 15, space = "project"),
        )

        assertEquals(SpaceSpending(actual = 85_000, remaining = -5_000), spaceSpending(plan, ledger))
    }

    @Test
    fun duplicateLedgerIdCannotDoubleCountSpaceExpense() {
        val payment = Entry("lodging", EntryType.EXPENSE, 32_000, "checking", 15, space = "trip")

        assertFailsWith<IllegalArgumentException> {
            spaceSpending(SpacePlan("trip", "Trip", 80_000), listOf(payment, payment.copy()))
        }
    }
}
