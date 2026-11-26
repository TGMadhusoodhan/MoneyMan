package moneyman.domain.automation

import moneyman.domain.EntryType
import moneyman.domain.parseMinorUnits

// These identifiers cannot be Android application IDs. They are reserved for local demos.
const val SYNTHETIC_CHASE = "fixture:chase"
const val SYNTHETIC_WALLET = "fixture:wallet"
const val SYNTHETIC_GOOGLE_WALLET = "fixture:google-wallet"
const val SYNTHETIC_SAMSUNG_WALLET = "fixture:samsung-wallet"
const val SYNTHETIC_GENERIC = "fixture:generic"

data class NotificationEvent(
    val source: String,
    val eventId: String,
    val text: String,
    val postedAtMillis: Long,
) {
    override fun toString(): String = "NotificationEvent(redacted)"
}

enum class RejectionReason {
    SOURCE_NOT_ALLOWED,
    UNSUPPORTED_SOURCE,
    INVALID_EVENT,
    NON_TRANSACTION,
    PENDING,
    TRANSFER_REQUIRES_MANUAL_ENTRY,
    UNSUPPORTED_FORMAT,
    INVALID_AMOUNT,
    AMBIGUOUS_CURRENCY,
    CURRENCY_MISMATCH,
}

sealed interface ExtractionResult {
    data class Parsed(
        val source: String,
        val eventId: String,
        val merchant: String,
        val amount: Long,
        val currency: String,
        val type: EntryType,
        val postedAtMillis: Long,
        val parserId: String,
        val maskedAccount: String? = null,
        val reference: String? = null,
    ) : ExtractionResult

    data class Rejected(val reason: RejectionReason) : ExtractionResult
}

private enum class DecimalStyle { DOT, COMMA }

private data class Template(
    val id: String,
    val pattern: Regex,
    val type: EntryType,
    val numberStyle: DecimalStyle = DecimalStyle.DOT,
    val defaultCurrency: String? = null,
)

private val fixtureRegistry = mapOf(
    SYNTHETIC_CHASE to listOf(
        Template("chase-fixture-v1", Regex("""Completed card purchase: ([A-Z]{3}) (\S+) at (.+)"""), EntryType.EXPENSE),
    ),
    SYNTHETIC_WALLET to listOf(
        Template("wallet-fixture-v1", Regex("""Payment completed: (\$)(\S+) to (.+)"""), EntryType.EXPENSE, defaultCurrency = "USD"),
    ),
    SYNTHETIC_GOOGLE_WALLET to listOf(
        Template("google-wallet-purchase-fixture-v1",
            Regex("""Google Wallet fixture · Purchase settled: ([A-Z]{3}) (\S+) at (.+)"""), EntryType.EXPENSE),
        Template("google-wallet-refund-fixture-v1",
            Regex("""Google Wallet fixture · Refund settled: ([A-Z]{3}) (\S+) from (.+)"""), EntryType.INCOME),
    ),
    SYNTHETIC_SAMSUNG_WALLET to listOf(
        Template("samsung-wallet-purchase-fixture-v1",
            Regex("""Samsung Wallet fixture · Card purchase posted: ([A-Z]{3}) (\S+) at (.+)"""), EntryType.EXPENSE),
        Template("samsung-wallet-refund-fixture-v1",
            Regex("""Samsung Wallet fixture · Card refund posted: ([A-Z]{3}) (\S+) from (.+)"""), EntryType.INCOME),
    ),
    SYNTHETIC_GENERIC to listOf(
        Template("generic-purchase-fixture-v1", Regex("""Purchase completed: ([A-Z]{3}|[₹€£¥$]) ?(\S+) at (.+)"""), EntryType.EXPENSE),
        Template("generic-refund-fixture-v1", Regex("""Refund received: ([A-Z]{3}|[₹€£¥$]) ?(\S+) from (.+)"""), EntryType.INCOME),
        Template("generic-deposit-fixture-v1", Regex("""Payment received: ([A-Z]{3}|[₹€£¥$]) ?(\S+) from (.+)"""), EntryType.INCOME),
        Template("generic-fee-fixture-v1", Regex("""Fee posted: ([A-Z]{3}|[₹€£¥$]) ?(\S+) by (.+)"""), EntryType.EXPENSE),
        Template("generic-purchase-comma-fixture-v1", Regex("""Purchase completed \(decimal comma\): ([A-Z]{3}) (\S+) at (.+)"""),
            EntryType.EXPENSE, DecimalStyle.COMMA),
    ),
)

private val pendingTerms = Regex("""\b(pending|authorization|authorisation|processing)\b""", RegexOption.IGNORE_CASE)
private val nonTransactionTerms = Regex(
    """\b(?:otp|passcode|password|declined|failed|reversal|reversed|verification code|security alert|balance alert|payment request)\b""",
    RegexOption.IGNORE_CASE,
)
private val transferHeading = Regex(
    """^(?:(?:Google Wallet|Samsung Wallet) fixture · )?(?:(?:Internal |Account |Bank )?transfer (?:completed|settled|posted)|(?:Credit card|Card) (?:repayment|payment) (?:completed|settled|posted)):""",
    RegexOption.IGNORE_CASE,
)
private val repaymentDescription = Regex(
    """\b(?:internal transfer|account transfer|credit card repayment|credit card payment)\b""",
    RegexOption.IGNORE_CASE,
)
private val merchantFormat = Regex("""[\p{L}\p{N}][\p{L}\p{M}\p{N} .&#*'’_()/+\-]{0,79}""")
private val privateIdentifier = Regex("""[0-9](?:[ -]*[0-9]){5,}""")
private val suffixFormat = Regex("""(.+?)(?: \| card ending ([0-9]{4}))?(?: \| ref ([A-Za-z0-9_-]{1,24}))?""")
private val fractionDigits = mapOf(
    "USD" to 2, "EUR" to 2, "GBP" to 2, "INR" to 2, "CAD" to 2, "AUD" to 2,
    "JPY" to 0, "KRW" to 0, "KWD" to 3,
)

fun parseNotification(
    event: NotificationEvent,
    allowedSources: Set<String>,
    ledgerCurrency: String,
): ExtractionResult {
    if (event.source !in allowedSources) return reject(RejectionReason.SOURCE_NOT_ALLOWED)
    val templates = fixtureRegistry[event.source] ?: return reject(RejectionReason.UNSUPPORTED_SOURCE)
    if (event.eventId.isBlank() || event.eventId.length > 120 || event.postedAtMillis < 0) {
        return reject(RejectionReason.INVALID_EVENT)
    }

    if (event.text.length > 320 || event.text.any { it.isISOControl() }) return reject(RejectionReason.UNSUPPORTED_FORMAT)
    val text = event.text.trim()
    if (nonTransactionTerms.containsMatchIn(text)) return reject(RejectionReason.NON_TRANSACTION)
    if (pendingTerms.containsMatchIn(text)) return reject(RejectionReason.PENDING)
    if (transferHeading.containsMatchIn(text)) return reject(RejectionReason.TRANSFER_REQUIRES_MANUAL_ENTRY)

    for (template in templates) {
        val match = template.pattern.matchEntire(text) ?: continue
        val (token, number, details) = match.destructured
        val currency = when (token) {
            "₹" -> "INR"
            "€" -> "EUR"
            "£" -> "GBP"
            "$", "¥" -> template.defaultCurrency ?: return reject(RejectionReason.AMBIGUOUS_CURRENCY)
            else -> token
        }
        val precision = fractionDigits[currency] ?: return reject(RejectionReason.AMBIGUOUS_CURRENCY)
        if (currency != ledgerCurrency) return reject(RejectionReason.CURRENCY_MISMATCH)
        val amount = parseAmount(number, template.numberStyle, precision) ?: return reject(RejectionReason.INVALID_AMOUNT)
        val suffix = suffixFormat.matchEntire(details) ?: return reject(RejectionReason.UNSUPPORTED_FORMAT)
        val (merchant, maskedAccount, reference) = suffix.destructured
        if (repaymentDescription.containsMatchIn(merchant)) return reject(RejectionReason.TRANSFER_REQUIRES_MANUAL_ENTRY)
        if (!merchantFormat.matches(merchant) || privateIdentifier.containsMatchIn(merchant) ||
            privateIdentifier.containsMatchIn(reference)) {
            return reject(RejectionReason.UNSUPPORTED_FORMAT)
        }

        return ExtractionResult.Parsed(
            event.source, event.eventId, merchant, amount, currency, template.type,
            event.postedAtMillis, template.id, maskedAccount.ifEmpty { null }, reference.ifEmpty { null },
        )
    }
    return reject(RejectionReason.UNSUPPORTED_FORMAT)
}

private fun reject(reason: RejectionReason) = ExtractionResult.Rejected(reason)

private val dotAmount = Regex("""(?:[0-9]+|[0-9]{1,3}(?:,[0-9]{3})+)(?:\.[0-9]+)?""")
private val commaAmount = Regex("""(?:[0-9]+|[0-9]{1,3}(?:\.[0-9]{3})+)(?:,[0-9]+)?""")

private fun parseAmount(value: String, style: DecimalStyle, precision: Int): Long? {
    val canonical = when (style) {
        DecimalStyle.DOT -> if (dotAmount.matches(value)) value.replace(",", "") else return null
        DecimalStyle.COMMA -> if (commaAmount.matches(value)) value.replace(".", "").replace(',', '.') else return null
    }
    return runCatching { parseMinorUnits(canonical, precision) }.getOrNull()?.takeIf { it > 0 }
}
