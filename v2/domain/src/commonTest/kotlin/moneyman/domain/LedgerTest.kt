package moneyman.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LedgerTest {
    @Test
    fun transferPaysDownCardWithoutCreatingSpending() {
        val entries = listOf(
            Entry("opening", EntryType.OPENING, 10_000, "cash", 0),
            Entry("purchase", EntryType.EXPENSE, 1_500, "card", 1, category = "food", space = "trip"),
            Entry("payment", EntryType.TRANSFER, 1_000, "cash", 2, destination = "card"),
            Entry("salary", EntryType.INCOME, 500, "cash", 3),
        )
        assertEquals(9_500L, accountBalance("cash", entries))
        assertEquals(-500L, accountBalance("card", entries))
        val spending = report(entries, 1, 3)
        assertEquals(0L, spending.income)
        assertEquals(1_500L, spending.expenses)
        assertEquals(1_500L, spending.expensesByCategory["food"])
        assertEquals(1_500L, spending.expensesBySpace["trip"])
    }

    @Test
    fun invalidTransfersDuplicateIdsAndOverflowAreRejected() {
        assertFailsWith<IllegalArgumentException> {
            Entry("same", EntryType.TRANSFER, 1, "cash", 0, destination = "cash")
        }
        val opening = Entry("opening", EntryType.OPENING, Long.MAX_VALUE, "cash", 0)
        assertFailsWith<IllegalArgumentException> { accountBalance("cash", listOf(opening, opening)) }
        assertFailsWith<ArithmeticException> {
            accountBalance("cash", listOf(opening, Entry("income", EntryType.INCOME, 1, "cash", 1)))
        }
    }

    @Test
    fun decimalConversionPreservesPrecisionAndChecksRange() {
        assertEquals(123L, parseMinorUnits("123", 0))
        assertEquals(123L, parseMinorUnits("1.23", 2))
        assertEquals(1_234L, parseMinorUnits("1.234", 3))
        assertEquals(Long.MIN_VALUE, parseMinorUnits("-92233720368547758.08", 2))
        assertFailsWith<IllegalArgumentException> { parseMinorUnits("1.001", 2) }
        assertFailsWith<ArithmeticException> { parseMinorUnits("92233720368547758.08", 2) }
    }
}
