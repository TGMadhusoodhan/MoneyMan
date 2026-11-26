package moneyman.app

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import java.security.MessageDigest
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Currency
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moneyman.data.*
import moneyman.domain.automation.*

internal class StatementImport(private val activity: ComponentActivity) {
    val file = MutableStateFlow<String?>(null)
    val issue = MutableStateFlow<String?>(null)
    val loading = MutableStateFlow(false)
    private val preferences = activity.getSharedPreferences("statement-column-maps", Context.MODE_PRIVATE)
    private var loadGeneration = 0L
    private val picker = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) activity.lifecycleScope.launch {
            val generation = ++loadGeneration
            loading.value = true
            issue.value = null
            file.value = null
            try {
                val loaded = withContext(Dispatchers.IO) {
                    requireNotNull(activity.contentResolver.openInputStream(uri)).use { input ->
                        val payload = input.readNBytesCompat(2_000_001)
                        try {
                            require(payload.size <= 2_000_000)
                            payload.decodeToString(throwOnInvalidSequence = true)
                        } finally {
                            payload.fill(0)
                        }
                    }
                }
                if (generation == loadGeneration) file.value = loaded
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (generation == loadGeneration) issue.value = "Could not read this file. Choose a UTF-8 CSV or TSV under 2 MB."
            } finally {
                if (generation == loadGeneration) loading.value = false
            }
        }
    }

    fun choose() = picker.launch(arrayOf("text/*", "application/csv", "application/octet-stream"))
    fun clear() {
        loadGeneration++
        loading.value = false
        file.value = null
        issue.value = null
    }

    fun remembered(key: String): String? = preferences.getString(key, null)
    fun remember(key: String, metadata: String) { preferences.edit().putString(key, metadata).apply() }
}

private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (output.size() < max) {
        val count = read(buffer, 0, minOf(buffer.size, max - output.size()))
        if (count < 0) break
        if (count == 0) {
            val byte = read()
            if (byte < 0) break
            output.write(byte)
        } else output.write(buffer, 0, count)
    }
    return output.toByteArray()
}

private fun statementDigest(vararg fields: String): String = MessageDigest.getInstance("SHA-256").let { digest ->
    for (field in fields) {
        val bytes = field.encodeToByteArray()
        digest.update(java.nio.ByteBuffer.allocate(4).putInt(bytes.size).array())
        digest.update(bytes)
    }
    digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
}

private fun statementCandidates(
    records: List<CsvRecord>, currency: String, account: String, categories: List<CategoryRow>, fileIdentity: String, merchantRules: List<MerchantRuleRow>,
): List<CandidateRow> {
    val identities = records.map { row ->
        val origin = row.reference?.let { statementDigest("reference", it) }
            ?: statementDigest("file-row", fileIdentity, row.row.toString())
        statementDigest(account, currency, row.day.toString(), row.type.name, row.amount.toString(), origin)
    }
    val batch = statementDigest(account, currency, fileIdentity)
    val occurrences = mutableMapOf<String, Int>()
    val now = System.currentTimeMillis()
    val rules = merchantRules.associateBy { it.merchantKey to it.type }
    val labels = categories.groupBy { it.type }.mapValues { (_, rows) ->
        rows.associate { it.name.lowercase() to it.id }
    }
    return records.zip(identities).map { (row, identity) ->
        val ordinal = (occurrences[identity] ?: 0) + 1
        occurrences[identity] = ordinal
        val fingerprint = statementDigest("statement-v1", identity, ordinal.toString())
        val merchant = normalizeMerchant(row.merchant)
        val rule = rules[merchant.key to row.type.name]
        val category = suggestCategory(merchant, row.type, rule?.category, emptyList(),
            labels[row.type.name].orEmpty())
        CandidateRow(fingerprint, fingerprint, STATEMENT_SOURCE, rule?.merchantName ?: merchant.label, merchant.key, currency,
            row.amount, row.type.name, now, row.day, accountHint = account, categoryHint = category?.category,
            referenceHash = row.reference?.let { statementDigest(account, it) },
            confidence = "Statement record", parser = "csv-v1:$batch")
    }
}

@Composable
internal fun StatementPanel(
    controller: StatementImport, repository: LedgerRepository, screen: LedgerScreen,
    categories: List<CategoryRow>, run: (suspend () -> Unit) -> Unit,
) {
    val file by controller.file.collectAsStateWithLifecycle()
    val issue by controller.issue.collectAsStateWithLifecycle()
    val loading by controller.loading.collectAsStateWithLifecycle()
    val history by repository.statementHistory.collectAsStateWithLifecycle(emptyList())
    var delimiter by remember { mutableStateOf(',') }
    var detail by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var document by remember(file, delimiter) { mutableStateOf<Result<CsvDocument>?>(null) }

    LaunchedEffect(file, delimiter) {
        document = file?.let { text -> withContext(Dispatchers.Default) { runCatching { parseCsv(text, delimiter) } } }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel {
            Text("Import a bank statement", style = MaterialTheme.typography.titleLarge)
            Text("Select a UTF-8 CSV or TSV. Previewed rows go to the inbox for review before posting.")
            Button(enabled = !loading && screen.accounts.isNotEmpty(), onClick = controller::choose) { Text("Choose statement") }
            if (screen.accounts.isEmpty()) Text("Add an account before importing.")
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            issue?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            result?.let { Text(it) }
        }
        if (file != null) {
            Panel {
                Choice("File delimiter", delimiter.toString(), listOf("," to "Comma", ";" to "Semicolon", "\t" to "Tab")) {
                    delimiter = it.single()
                }
                TextButton(onClick = controller::clear) { Text("Close file") }
            }
            val parsed = document
            if (parsed?.isFailure == true) Text("Could not parse the statement. Check its delimiter and CSV structure.")
            parsed?.getOrNull()?.let { csv ->
                val key = statementDigest("columns-v1", delimiter.toString(), *csv.headers.toTypedArray())
                key(key, file) {
                    StatementMapping(csv, requireNotNull(file), controller, key, repository, screen, categories, run) {
                        result = it
                        controller.clear()
                    }
                }
            }
        }
        Panel {
            TextButton(onClick = { detail = !detail }) { Text(if (detail) "Hide import history" else "Import history") }
            if (detail && history.isEmpty()) Text("No staged batches.")
            if (detail) for (batch in history.take(20)) {
                Text("${LocalDate.ofEpochDay(batch.firstDay.toLong())} – ${LocalDate.ofEpochDay(batch.lastDay.toLong())}")
                Text("${batch.stagedCount} staged · ${batch.pendingCount} pending · ${batch.confirmedCount} reviewed · ${batch.closedCount} closed")
            }
        }
    }
}

@Composable
private fun StatementMapping(
    csv: CsvDocument, fileText: String, controller: StatementImport, key: String, repository: LedgerRepository,
    screen: LedgerScreen, categories: List<CategoryRow>, run: (suspend () -> Unit) -> Unit,
    finish: (String) -> Unit,
) {
    val saved = remember(key) { controller.remembered(key)?.split('|').orEmpty() }
    fun value(index: Int, default: String = "") = saved.getOrNull(index) ?: default
    var date by remember { mutableStateOf(value(0)) }
    var merchant by remember { mutableStateOf(value(1)) }
    var amount by remember { mutableStateOf(value(2)) }
    var debit by remember { mutableStateOf(value(3)) }
    var credit by remember { mutableStateOf(value(4)) }
    var currencyColumn by remember { mutableStateOf(value(5)) }
    var reference by remember { mutableStateOf(value(6)) }
    var dateFormat by remember { mutableStateOf(value(7, "uuuu-MM-dd")) }
    var decimal by remember { mutableStateOf(value(8, ".")) }
    var layout by remember { mutableStateOf(value(9, "SIGNED")) }
    var sign by remember { mutableStateOf(value(10, "CREDIT")) }
    var statusColumn by remember { mutableStateOf(value(11)) }
    var account by remember { mutableStateOf(screen.accounts.singleOrNull()?.id.orEmpty()) }
    var preview by remember { mutableStateOf<Pair<List<String>, CsvPreview>?>(null) }
    var mappingError by remember { mutableStateOf<String?>(null) }
    var confirmed by remember { mutableStateOf(false) }
    val columns = listOf("" to "None") + csv.headers.mapIndexed { index, name -> index.toString() to name }
    val currency = screen.settings.currency
    val columnsSelection = listOf(date, merchant, amount, debit, credit, currencyColumn, reference,
        dateFormat, decimal, layout, sign, statusColumn)
    val binding = columnsSelection + listOf(account, currency)

    Panel {
        Text("Match statement columns", style = MaterialTheme.typography.titleMedium)
        Choice("Account", account, screen.accounts.map { it.id to it.name }) { account = it; preview = null }
        Choice("Date", date, columns) { date = it; preview = null }
        Choice("Merchant or description", merchant, columns) { merchant = it; preview = null }
        Choice("Date format", dateFormat, listOf("uuuu-MM-dd" to "Year-month-day", "M/d/uuuu" to "Month/day/year",
            "d/M/uuuu" to "Day/month/year")) { dateFormat = it; preview = null }
        Choice("Amount layout", layout, listOf("SIGNED" to "One signed column", "SPLIT" to "Debit and credit columns")) {
            layout = it; sign = if (it == "SIGNED") "CREDIT" else "POSITIVE"; preview = null
        }
        if (layout == "SIGNED") {
            Choice("Amount", amount, columns) { amount = it; preview = null }
            Choice("Positive amounts are", sign, listOf("CREDIT" to "Income", "DEBIT" to "Expenses")) { sign = it; preview = null }
        } else {
            Choice("Debit", debit, columns) { debit = it; preview = null }
            Choice("Credit", credit, columns) { credit = it; preview = null }
            Choice("Debit values", sign, listOf("POSITIVE" to "Positive", "NEGATIVE" to "Negative")) { sign = it; preview = null }
        }
        Choice("Decimal separator", decimal, listOf("." to "Period", "," to "Comma")) { decimal = it; preview = null }
        Choice("Currency column", currencyColumn, columns) { currencyColumn = it; preview = null }
        Choice("Reference column", reference, columns) { reference = it; preview = null }
        Choice("Transaction status column", statusColumn, columns) { statusColumn = it; preview = null }
        Text("Review transfers and card repayments manually. The importer cannot infer both accounts.")
        if (currencyColumn.isEmpty()) Text("Rows without a currency column use $currency. Select statements in this currency.")
        Button(enabled = account.isNotEmpty() && date.isNotEmpty() && merchant.isNotEmpty(), onClick = {
            val mapping = CsvMapping(
                date.toInt(), merchant.toInt(), amount.toIntOrNull().takeIf { layout == "SIGNED" },
                debit.toIntOrNull().takeIf { layout == "SPLIT" }, credit.toIntOrNull().takeIf { layout == "SPLIT" },
                currencyColumn.toIntOrNull(), reference.toIntOrNull(), decimal.single(),
                positiveIsExpense = sign == "DEBIT", negativeDebit = sign == "NEGATIVE", statusColumn = statusColumn.toIntOrNull(),
            )
            val formatter = DateTimeFormatter.ofPattern(dateFormat).withResolverStyle(ResolverStyle.STRICT)
            run {
                mappingError = null
                confirmed = false
                try {
                    preview = binding to withContext(Dispatchers.Default) {
                        previewCsv(csv, mapping, currency, Currency.getInstance(currency).defaultFractionDigits) {
                            epochDay(LocalDate.parse(it, formatter))
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    preview = null
                    mappingError = "Choose all required columns and check the mapping."
                }
            }
        }) { Text("Preview rows") }
        mappingError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
    val current = preview?.takeIf { it.first == binding }?.second
    if (current != null) {
        Panel {
            Text("${current.records.size} valid rows · ${current.errors.size} rows with errors", style = MaterialTheme.typography.titleMedium)
            for (row in current.records.take(5)) Text("${LocalDate.ofEpochDay(row.day.toLong())} · ${row.merchant} · ${row.type.name.displayLabel()} · ${formatMoney(row.amount, currency)}")
            if (current.records.size > 5) Text("All staged rows are available in the inbox.")
            for (error in current.errors.take(5)) Text("Line ${error.row} · ${error.reason}", color = MaterialTheme.colorScheme.error)
            if (current.errors.isNotEmpty()) Row {
                Checkbox(confirmed, { confirmed = it })
                Text("Skip rows with errors", Modifier.padding(top = 12.dp))
            }
            Button(enabled = current.records.isNotEmpty() && (current.errors.isEmpty() || confirmed), onClick = {
                val targetAccount = account
                run {
                    val rules = repository.merchantRules.first()
                    val rows = withContext(Dispatchers.Default) {
                        statementCandidates(current.records, currency, targetAccount, categories, statementDigest(fileText), rules)
                    }
                    val count = repository.ingestStatement(rows)
                    controller.remember(key, columnsSelection.joinToString("|"))
                    finish("$count rows staged. ${rows.size - count} were already imported.")
                }
            }) { Text("Stage for review") }
        }
    }
}
