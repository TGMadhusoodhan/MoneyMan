package moneyman.domain.automation

import kotlin.coroutines.cancellation.CancellationException
import moneyman.domain.EntryType
import moneyman.domain.parseMinorUnits

const val MAX_CSV_CHARACTERS = 2_000_000
const val MAX_CSV_ROWS = 10_000

data class CsvDocument(val headers: List<String>, val rows: List<List<String>>) {
    override fun toString() = "CsvDocument(columns=${headers.size}, rowCount=${rows.size})"
}

data class CsvMapping(
    val dateColumn: Int,
    val merchantColumn: Int,
    val amountColumn: Int? = null,
    val debitColumn: Int? = null,
    val creditColumn: Int? = null,
    val currencyColumn: Int? = null,
    val referenceColumn: Int? = null,
    val decimalSeparator: Char = '.',
    val positiveIsExpense: Boolean = false,
    val negativeDebit: Boolean = false,
    val statusColumn: Int? = null,
)

data class CsvRecord(
    val row: Int,
    val day: Int,
    val merchant: String,
    val type: EntryType,
    val amount: Long,
    val reference: String?,
) {
    override fun toString() = "CsvRecord(row=$row, details=redacted)"
}

data class CsvRowError(val row: Int, val reason: String)

data class CsvPreview(val records: List<CsvRecord>, val errors: List<CsvRowError>) {
    override fun toString() = "CsvPreview(accepted=${records.size}, rejected=${errors.size})"
}

private const val MaxColumns = 64
private const val MaxCellCharacters = 8_192
private val CsvDescriptionWhitespace = Regex("[\\t\\r\\n ]+")

private enum class CsvState { Start, Unquoted, Quoted, Closed }

/** Parse a header and quoted CSV records. Limits apply before any financial rows are staged. */
fun parseCsv(text: String, delimiter: Char = ','): CsvDocument {
    require(text.length <= MAX_CSV_CHARACTERS) { "Statement exceeds the character limit" }
    require(delimiter in listOf(',', ';', '\t')) { "Unsupported delimiter" }
    val records = mutableListOf<List<String>>()
    val row = mutableListOf<String>()
    val field = StringBuilder()
    var state = CsvState.Start
    var index = if (text.startsWith('\uFEFF')) 1 else 0

    fun append(character: Char) {
        require(field.length < MaxCellCharacters) { "Statement field exceeds the limit" }
        field.append(character)
    }

    fun finishField() {
        require(row.size < MaxColumns) { "Statement exceeds the column limit" }
        row.add(field.toString())
        field.clear()
        state = CsvState.Start
    }

    fun finishRow() {
        finishField()
        if (row.any { it.isNotBlank() }) {
            require(records.size <= MAX_CSV_ROWS) { "Statement exceeds the row limit" }
            records.add(row.toList())
        }
        row.clear()
    }

    while (index < text.length) {
        val character = text[index++]
        require(character != '\u0000') { "Statement contains an invalid character" }
        when {
            state == CsvState.Quoted -> {
                if (character != '"') append(character)
                else if (text.getOrNull(index) == '"') {
                    index++
                    append('"')
                } else state = CsvState.Closed
            }
            character == delimiter -> finishField()
            character == '\r' || character == '\n' -> {
                if (character == '\r' && text.getOrNull(index) == '\n') index++
                finishRow()
            }
            state == CsvState.Closed -> throw IllegalArgumentException("Unexpected text after quoted field")
            character == '"' -> {
                require(state == CsvState.Start) { "Unexpected quote in unquoted field" }
                state = CsvState.Quoted
            }
            else -> {
                append(character)
                state = CsvState.Unquoted
            }
        }
    }
    require(state != CsvState.Quoted) { "Unclosed quoted field" }
    if (row.isNotEmpty() || state != CsvState.Start) finishRow()
    require(records.isNotEmpty()) { "Statement has no header" }
    val headers = records.first().map { it.trim() }
    require(headers.all { it.isNotEmpty() }) { "Header contains a blank column name" }
    return CsvDocument(headers, records.drop(1))
}

fun previewCsv(
    document: CsvDocument,
    mapping: CsvMapping,
    currency: String,
    minorDigits: Int,
    parseDay: (String) -> Int,
): CsvPreview {
    require(currency.matches(Regex("[A-Z]{3}")) && minorDigits in 0..4)
    require(mapping.decimalSeparator == '.' || mapping.decimalSeparator == ',')
    require(if (mapping.amountColumn != null) {
        mapping.debitColumn == null && mapping.creditColumn == null
    } else {
        mapping.debitColumn != null || mapping.creditColumn != null
    }) { "Choose a signed amount or separate debit and credit columns" }
    val columns = listOfNotNull(mapping.dateColumn, mapping.merchantColumn, mapping.amountColumn,
        mapping.debitColumn, mapping.creditColumn, mapping.currencyColumn, mapping.referenceColumn, mapping.statusColumn)
    require(columns.all { it in document.headers.indices } && columns.distinct().size == columns.size) {
        "Select a different statement column for each field"
    }
    val records = mutableListOf<CsvRecord>()
    val errors = mutableListOf<CsvRowError>()
    for ((index, row) in document.rows.withIndex()) {
        val number = index + 2
        try {
            require(row.size == document.headers.size) { "Column count differs from header" }
            fun get(column: Int?) = column?.let { row[it].trim() }.orEmpty()
            val merchant = get(mapping.merchantColumn).replace(CsvDescriptionWhitespace, " ")
            require(merchant.length in 1..120 && merchant.none { it.isISOControl() }) { "Invalid merchant or description" }
            if (mapping.statusColumn != null) {
                require(get(mapping.statusColumn).lowercase() in SettledCsvStatuses) {
                    "Only explicitly settled rows can be imported"
                }
            }
            require(!NonPostingCsvDescription.containsMatchIn(merchant)) {
                "Pending, reversed, transfer or repayment description needs separate review"
            }
            if (mapping.currencyColumn != null) {
                require(get(mapping.currencyColumn).uppercase() == currency) { "Currency differs from ledger currency" }
            }
            val dayText = get(mapping.dateColumn)
            require(dayText.isNotEmpty()) { "Missing date" }
            val day = try {
                parseDay(dayText)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: RuntimeException) {
                throw IllegalArgumentException("Date does not match the selected format")
            }
            val (type, amount) = mappedAmount(mapping, minorDigits, ::get)
            val reference = get(mapping.referenceColumn)
            require(reference.length <= 160 && reference.none { it.isISOControl() }) { "Invalid transaction reference" }
            records.add(CsvRecord(number, day, merchant, type, amount, reference.ifEmpty { null }))
        } catch (failure: IllegalArgumentException) {
            errors.add(CsvRowError(number, failure.message ?: "Invalid row"))
        } catch (_: ArithmeticException) {
            errors.add(CsvRowError(number, "Amount or date is outside the supported range"))
        }
    }
    return CsvPreview(records, errors)
}

private val SettledCsvStatuses = setOf("settled", "posted", "completed", "cleared", "booked")
private val NonPostingCsvDescription = Regex(
    "\\b(pending authorization|payment declined|transaction reversed|reversal|internal transfer|account transfer|credit card (repayment|payment))\\b",
    RegexOption.IGNORE_CASE,
)

private fun mappedAmount(mapping: CsvMapping, minorDigits: Int, get: (Int?) -> String): Pair<EntryType, Long> {
    fun money(column: Int?) = get(column).takeIf { it.isNotEmpty() }?.let { text ->
        val other = if (mapping.decimalSeparator == '.') ',' else '.'
        require(other !in text) { "Grouping separators and mixed decimal separators are unsupported" }
        require(!text.startsWith("+") || text.getOrNull(1) in '0'..'9') { "Invalid amount sign" }
        try {
            parseMinorUnits(text.removePrefix("+").replace(mapping.decimalSeparator, '.'), minorDigits)
        } catch (_: IllegalArgumentException) {
            throw IllegalArgumentException("Invalid amount or precision")
        }
    } ?: 0L
    if (mapping.amountColumn != null) {
        val signed = money(mapping.amountColumn)
        require(signed != 0L && signed != Long.MIN_VALUE) { "Expected a nonzero signed amount" }
        val expense = (signed > 0L) == mapping.positiveIsExpense
        return (if (expense) EntryType.EXPENSE else EntryType.INCOME) to if (signed < 0) -signed else signed
    }
    val debit = money(mapping.debitColumn)
    val credit = money(mapping.creditColumn)
    require(credit >= 0 && debit != Long.MIN_VALUE && (if (mapping.negativeDebit) debit <= 0 else debit >= 0)) {
        "Debit or credit sign does not match the mapping"
    }
    require((debit != 0L) xor (credit != 0L)) { "Expected exactly one nonzero debit or credit" }
    return if (debit != 0L) EntryType.EXPENSE to (if (debit < 0) -debit else debit) else EntryType.INCOME to credit
}
