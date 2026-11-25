package moneyman.domain.automation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import moneyman.domain.EntryType

class NotificationParserTest {
    @Test
    fun completedSyntheticPurchaseRetainsOnlyFinancialFields() {
        val result = assertIs<ExtractionResult.Parsed>(
            parse("Completed card purchase: USD 25.00 at WALMART #1234 | card ending 1234 | ref ABC123", SYNTHETIC_CHASE),
        )
        assertEquals("WALMART #1234", result.merchant)
        assertEquals(2_500L, result.amount)
        assertEquals("USD", result.currency)
        assertEquals(EntryType.EXPENSE, result.type)
        assertEquals("1234", result.maskedAccount)
        assertEquals("ABC123", result.reference)
        assertEquals(12345L, result.postedAtMillis)
    }

    @Test
    fun syntheticWalletParsesSameAmount() {
        val result = assertIs<ExtractionResult.Parsed>(parse("Payment completed: $25.00 to Walmart", SYNTHETIC_WALLET))
        assertEquals(2_500L, result.amount)
    }

    @Test
    fun genericRefundAndDecimalCommaAreExplicit() {
        val refund = assertIs<ExtractionResult.Parsed>(parse("Refund received: INR 25.00 from Merchant", currency = "INR"))
        assertEquals(2_500L, refund.amount)
        assertEquals(EntryType.INCOME, refund.type)
        val comma = assertIs<ExtractionResult.Parsed>(
            parse("Purchase completed (decimal comma): EUR 1.025,50 at Merchant", currency = "EUR"),
        )
        assertEquals(102_550L, comma.amount)
    }

    @Test
    fun invalidMoneyIsNotClippedOrReinterpreted() {
        listOf("-1.00", "1.001", "0.00", "25,00", "9999999999999999999999999.99").forEach {
            assertRejection(RejectionReason.INVALID_AMOUNT, "Purchase completed: USD $it at Merchant")
        }
        assertRejection(RejectionReason.AMBIGUOUS_CURRENCY, "Purchase completed: $25 at Merchant")
        assertRejection(RejectionReason.CURRENCY_MISMATCH, "Purchase completed: INR 25 at Merchant")
    }

    @Test
    fun statusMessagesCannotBecomeExpenseCandidates() {
        listOf(
            "Payment declined: USD 25.00",
            "Payment failed: USD 25.00",
            "Payment reversed: USD 25.00",
            "Your OTP is 123456 for a purchase of USD 25.00",
            "Purchase completed: USD 25.00 at Merchant (security alert)",
        ).forEach { assertRejection(RejectionReason.NON_TRANSACTION, it) }
        assertRejection(RejectionReason.PENDING, "Pending authorization: USD 25.00 at Merchant")
        assertRejection(RejectionReason.UNSUPPORTED_FORMAT, "Balance USD 25.00")
        assertRejection(RejectionReason.UNSUPPORTED_FORMAT, "Purchase completed: USD 25.00 at Merchant 4196789012345678")
    }

    @Test
    fun sourceValidationPrecedesReadingMessageAndNoLiveParserIsRegistered() {
        val unknown = NotificationEvent("com.example.unverified", "event", "Purchase completed: USD 25 at Merchant", 0)
        assertEquals(ExtractionResult.Rejected(RejectionReason.SOURCE_NOT_ALLOWED), parseNotification(unknown, emptySet(), "USD"))
        assertEquals(ExtractionResult.Rejected(RejectionReason.UNSUPPORTED_SOURCE), parseNotification(unknown, setOf(unknown.source), "USD"))
    }

    private fun assertRejection(reason: RejectionReason, text: String) {
        assertEquals(ExtractionResult.Rejected(reason), parse(text))
    }

    private fun parse(text: String, source: String = SYNTHETIC_GENERIC, currency: String = "USD"): ExtractionResult =
        parseNotification(NotificationEvent(source, "event", text, 12345L), setOf(source), currency)
}
