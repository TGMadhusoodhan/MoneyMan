package moneyman.domain.automation

import moneyman.domain.EntryType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CsvStatementTest {
    @Test
    fun pendingTransfersAndReversalsStayOutOfStatementCandidates() {
        val document = parseCsv("day,name,amount,status\n1,Grocery,-25,posted\n1,Clothes,-20,pending\n" +
            "2,Internal transfer,-40,posted\n2,Credit card repayment,-40,settled\n3,Transaction reversal,25,cleared")
        val preview = previewCsv(document, CsvMapping(0, 1, amountColumn = 2, statusColumn = 3), "USD", 2, String::toInt)
        assertEquals(listOf("Grocery"), preview.records.map { it.merchant })
        assertEquals(4, preview.errors.size)
    }

    @Test
    fun handlesBomCrLfQuotedCommasEscapedQuotesAndMultilineFields() {
        val text = "\uFEFFDate,Description,Amount\r\n" +
            "1,\"Cafe, \"\"Downtown\"\"\",25.00\r\n" +
            "2,\"Line one\r\nLine two\",40.00\r\n"
        val document = parseCsv(text)
        assertEquals(listOf("Date", "Description", "Amount"), document.headers)
        assertEquals(listOf(
            listOf("1", "Cafe, \"Downtown\"", "25.00"),
            listOf("2", "Line one\r\nLine two", "40.00"),
        ), document.rows)
    }

    @Test
    fun signedAmountsMapToExactMinorUnitsAndRetainRepeatedPurchases() {
        val document = parseCsv("day,name,value,ref\n1,Walmart,-25.00,a\n1,Walmart,-25.00,b\n2,Refund,+2.99,c")
        val preview = previewCsv(document, CsvMapping(0, 1, amountColumn = 2, referenceColumn = 3), "USD", 2, String::toInt)
        assertTrue(preview.errors.isEmpty())
        assertEquals(listOf(2500L, 2500L, 299L), preview.records.map { it.amount })
        assertEquals(listOf(EntryType.EXPENSE, EntryType.EXPENSE, EntryType.INCOME), preview.records.map { it.type })
        assertEquals(listOf("a", "b", "c"), preview.records.map { it.reference })
        assertEquals(listOf(2, 3, 4), preview.records.map { it.row })
        val reversed = previewCsv(document, CsvMapping(0, 1, amountColumn = 2, positiveIsExpense = true), "USD", 2, String::toInt)
        assertEquals(EntryType.INCOME, reversed.records.first().type)
    }

    @Test
    fun splitColumnsSupportDecimalCommaAndRejectConflictingValuesOrCurrency() {
        val document = parseCsv("day;name;debit;credit;currency\n" +
            "1;Market;-25,00;;USD\n2;Refund;;4,25;USD\n3;Conflict;-1,00;1,00;USD\n4;Wrong;;1,00;EUR", ';')
        val preview = previewCsv(document, CsvMapping(
            0, 1, debitColumn = 2, creditColumn = 3, currencyColumn = 4, decimalSeparator = ',', negativeDebit = true,
        ), "USD", 2, String::toInt)
        assertEquals(listOf(2500L, 425L), preview.records.map { it.amount })
        assertEquals(listOf(4, 5), preview.errors.map { it.row })
    }

    @Test
    fun blocksMalformedFileBeforePreview() {
        for (text in listOf("a,b\n1,\"unclosed", "a,b\n1,\"closed\"oops", "a,b\n1,un\"quoted", "a,\n1,2", "a,b\n1,\u0000")) {
            assertFailsWith<IllegalArgumentException> { parseCsv(text) }
        }
        assertFailsWith<IllegalArgumentException> { parseCsv("x".repeat(MAX_CSV_CHARACTERS + 1)) }
        assertFailsWith<IllegalArgumentException> { parseCsv("x\n" + "1\n".repeat(MAX_CSV_ROWS + 1)) }
        assertFailsWith<IllegalArgumentException> { parseCsv(List(65) { "field" }.joinToString(",")) }
    }

    @Test
    fun rejectsInvalidRowsWithoutEchoingPrivateFields() {
        val document = parseCsv("day,name,value\nsecret,Private,-25\n1,Private,1.002\n2,Private,+-2\n3,Private,-92233720368547758.08\n4,Missing")
        val preview = previewCsv(document, CsvMapping(0, 1, amountColumn = 2), "USD", 2) { text ->
            text.toIntOrNull() ?: throw IllegalStateException("Failed to read private date")
        }
        assertTrue(preview.records.isEmpty())
        assertEquals((2..6).toList(), preview.errors.map { it.row })
        assertTrue(preview.errors.none { it.reason.contains("private", ignoreCase = true) })
        assertFailsWith<IllegalArgumentException> {
            previewCsv(document, CsvMapping(0, 0, amountColumn = 2), "USD", 2, String::toInt)
        }
    }
}
