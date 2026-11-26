package moneyman.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import moneyman.app.automation.AutomationNotificationAccess
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import moneyman.data.*
import moneyman.domain.automation.*

internal suspend fun LedgerRepository.loadAutomationExample(screen: LedgerScreen, categories: List<CategoryRow>,
    mappings: List<AccountMappingRow>, rules: List<MerchantRuleRow>, history: List<CandidateRow>) {
    require(screen.settings.currency == "USD") { "The sample uses USD." }
    val now = System.currentTimeMillis()
    val day = epochDay(Instant.ofEpochMilli(now).atZone(ZoneId.of(screen.settings.reportingZone)).toLocalDate())
    val fixtures = listOf(
        NotificationEvent(SYNTHETIC_CHASE, "chase-grocery-v1", "Completed card purchase: USD 25.00 at WALMART #1234 | card ending 1234", now),
        NotificationEvent(SYNTHETIC_WALLET, "wallet-grocery-v1", "Payment completed: \$25.00 to Walmart", now),
    )
    for (event in fixtures) {
        val parsed = parseNotification(event, setOf(SYNTHETIC_CHASE, SYNTHETIC_WALLET), "USD")
        require(parsed is ExtractionResult.Parsed)
        val merchant = normalizeMerchant(parsed.merchant)
        val approved = approvedHistory(merchant.key, parsed.type.name).distinctBy { it.id }
        val rule = rules.firstOrNull { it.merchantKey == merchant.key && it.type == parsed.type.name }
        val category = suggestCategory(merchant, parsed.type, rule?.category, approved.mapNotNull { it.category },
            categories.filter { it.type == parsed.type.name }.associate { it.name.lowercase() to it.id })
        val account = suggestAccount(parsed.source, parsed.maskedAccount, mappings.map {
            AccountEvidence(it.source, it.account, it.maskedSuffix)
        }, history.filter { it.source == parsed.source }.mapNotNull { candidate ->
            screen.entries.firstOrNull { it.id == candidate.entryId }?.account
        })
        val identity = "${parsed.source}:${parsed.eventId}"
        val fingerprint = java.security.MessageDigest.getInstance("SHA-256").digest(identity.toByteArray())
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        ingest(CandidateRow(fingerprint, fingerprint, parsed.source, rule?.merchantName ?: merchant.label, merchant.key, parsed.currency,
            parsed.amount, parsed.type.name, parsed.postedAtMillis, day, accountHint = account,
            categoryHint = category?.category, confidence = "Synthetic example", parser = parsed.parserId))
    }
}

internal val CandidateRow.pending: Boolean get() = status == "NEEDS_REVIEW" || status == "POSSIBLE_DUPLICATE"

@Composable
internal fun AutomationInbox(
    repository: LedgerRepository,
    screen: LedgerScreen,
    categories: List<CategoryRow>,
    spaces: List<SpaceRow>,
    candidates: List<CandidateRow>?,
    settings: Boolean,
    openSettings: () -> Unit,
    openStatements: () -> Unit,
    run: (suspend () -> Unit) -> Unit,
) {
    val mappings by repository.accountMappings.collectAsStateWithLifecycle(emptyList())
    val rules by repository.merchantRules.collectAsStateWithLifecycle(emptyList())
    var bulkConfirmation by remember { mutableStateOf(false) }
    var bulkSelection by remember { mutableStateOf(setOf<String>()) }
    var visibleLimit by remember { mutableIntStateOf(30) }
    var clearPending by remember { mutableStateOf(false) }
    var reviewing by remember { mutableStateOf<CandidateRow?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Automation inbox", style = MaterialTheme.typography.titleLarge)
        OutlinedButton(onClick = openStatements) { Text("Import statement") }
        TextButton(onClick = openSettings) { Text(if (settings) "Pending transactions" else "Automation settings") }
        if (settings) {
            Panel {
                Text("Live notification capture is disabled", style = MaterialTheme.typography.titleMedium)
                Text(AutomationNotificationAccess.disclosure)
                Text("Chase and Wallet examples are synthetic. No live financial app has been validated.")
            }
            SampleSetup(mappings, rules, screen.accounts, categories, repository, run)
        } else {
            val active = candidates?.filter { it.pending }
            if (active == null) {
                CircularProgressIndicator()
            } else {
                if (active.isEmpty()) Text("No transactions waiting for review.")
                if (screen.settings.currency == "USD" && candidates.none { it.source == SYNTHETIC_CHASE || it.source == SYNTHETIC_WALLET }) {
                    TextButton(onClick = { run { repository.loadAutomationExample(screen, categories, mappings, rules, candidates) } }) {
                        Text("Load two synthetic grocery alerts")
                    }
                }
                if (active.size > 1) TextButton(onClick = { clearPending = true }) { Text("Reject all pending") }
                if (active.isEmpty() && screen.settings.currency == "USD") {
                    Text("Previously reviewed examples stay closed if loaded again.", style = MaterialTheme.typography.bodySmall)
                }
                if (bulkSelection.isNotEmpty()) Button(onClick = { bulkConfirmation = true }) {
                    Text("Review ${bulkSelection.size} selected")
                }
                for (candidate in active.take(visibleLimit)) {
                    key(candidate.id) {
                        Panel {
                            Text(candidate.merchant, style = MaterialTheme.typography.titleMedium)
                            Text(formatMoney(candidate.amount, candidate.currency), style = MaterialTheme.typography.headlineSmall)
                            val date = java.time.LocalDate.ofEpochDay(candidate.day.toLong())
                            Text("${if (candidate.source == STATEMENT_SOURCE) "CSV statement" else candidate.source.displayLabel()} · ${date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))}")
                            Text(listOfNotNull(
                                screen.accounts.firstOrNull { it.id == candidate.accountHint }?.name,
                                categories.firstOrNull { it.id == candidate.categoryHint }?.name,
                            ).joinToString(" · ").ifBlank { "Choose account and category in review" })
                            Text(candidate.confidence, style = MaterialTheme.typography.labelSmall)
                            if (candidate.status == "POSSIBLE_DUPLICATE") Text("Possible duplicate", color = MaterialTheme.colorScheme.error)
                            Button(onClick = { reviewing = candidate }) { Text("Review") }
                            if (candidate.source == STATEMENT_SOURCE && candidate.status == "NEEDS_REVIEW" && candidate.accountHint != null) {
                                val selected = candidate.id in bulkSelection
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Checkbox(selected, { checked ->
                                        bulkSelection = if (checked) bulkSelection + candidate.id else bulkSelection - candidate.id
                                    }, enabled = selected || bulkSelection.size < 100)
                                    Text("Select for bulk approval")
                                }
                            }
                        }
                    }
                }
                if (visibleLimit < active.size) TextButton(onClick = { visibleLimit += 30 }) { Text("Show more") }
            }
        }
    }
    if (bulkConfirmation) AlertDialog(
        onDismissRequest = { bulkConfirmation = false },
        title = { Text("Approve selected statement rows?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val selected = candidates.orEmpty().filter { it.id in bulkSelection }
                Text("${selected.size} rows will be checked again before posting. Review possible transfers, reversals and duplicates individually.")
                for (row in selected) {
                    val account = screen.accounts.firstOrNull { it.id == row.accountHint }?.name ?: "Account required"
                    Text("${row.merchant} · ${row.type.displayLabel()} · ${formatMoney(row.amount, row.currency)} · $account")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { run {
                repository.approveStatementBulk(bulkSelection.toList())
                bulkSelection = emptySet()
                bulkConfirmation = false
            } }) { Text("Approve selected") }
        },
        dismissButton = { TextButton(onClick = { bulkConfirmation = false }) { Text("Cancel") } },
    )
    if (clearPending) AlertDialog(
        onDismissRequest = { clearPending = false },
        title = { Text("Reject all pending transactions?") },
        text = { Text("This clears the pending alerts. Your recorded transactions stay in the ledger.") },
        confirmButton = {
            val ids = candidates.orEmpty().filter { it.pending }.map { it.id }
            TextButton(onClick = { run { ids.forEach { repository.rejectCandidate(it) }; clearPending = false } }) {
                Text("Reject all")
            }
        },
        dismissButton = { TextButton(onClick = { clearPending = false }) { Text("Cancel") } },
    )
    reviewing?.let { candidate ->
        CandidateReview(candidate, repository, screen, categories, spaces, { reviewing = null }, run)
    }
}

@Composable
private fun CandidateReview(
    candidate: CandidateRow,
    repository: LedgerRepository,
    screen: LedgerScreen,
    categories: List<CategoryRow>,
    spaces: List<SpaceRow>,
    close: () -> Unit,
    run: (suspend () -> Unit) -> Unit,
) {
    var title by remember(candidate.id) { mutableStateOf(candidate.merchant) }
    var account by remember(candidate.id) { mutableStateOf(candidate.accountHint) }
    var category by remember(candidate.id) { mutableStateOf(candidate.categoryHint) }
    var space by remember(candidate.id) { mutableStateOf<String?>(null) }
    var item by remember(candidate.id) { mutableStateOf<String?>(null) }
    var always by remember(candidate.id) { mutableStateOf(false) }
    var reviewed by remember(candidate.id) { mutableStateOf(false) }
    var separate by remember(candidate.id) { mutableStateOf(false) }
    var existing by remember(candidate.id) { mutableStateOf<String?>(null) }
    var lookupFailed by remember(candidate.id) { mutableStateOf(false) }
    var duplicate by remember(candidate.id) { mutableStateOf<DuplicateMatches?>(null) }
    val items by repository.items.collectAsStateWithLifecycle(emptyList())
    LaunchedEffect(candidate.id, screen.entries) {
        lookupFailed = false
        try {
            duplicate = repository.duplicateMatches(candidate.id)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            duplicate = null
            lookupFailed = true
        }
    }
    val matches = duplicate
    val flagged = matches != null && (matches.candidateIds.isNotEmpty() || matches.entries.isNotEmpty())
    val selectedAccount = account
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Review ${formatMoney(candidate.amount, candidate.currency)}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (candidate.source == STATEMENT_SOURCE) "Statement row. Confirming adds an entry to your ledger." else "Synthetic alert. Confirming adds a transaction to your ledger.")
                if (candidate.currency != screen.settings.currency) Text("Ledger currency differs. This alert cannot be approved.")
                OutlinedTextField(title, { title = it }, label = { Text("Merchant or title") }, singleLine = true)
                Choice("Account", account, screen.accounts.map { it.id to it.name }) { account = it }
                CategoryPicker(category, categories.filter { it.type == candidate.type }.map { it.id to it.name },
                    "No category") { category = it }
                if (category != null) Row {
                    Checkbox(always, { always = it })
                    Text("Remember this merchant category", Modifier.padding(top = 12.dp))
                }
                if (candidate.type == "EXPENSE") {
                    Choice("Space", space.orEmpty(), listOf("" to "No Space") + spaces.filter { it.status != "ARCHIVED" }
                        .map { it.id to it.name }) { space = it.ifBlank { null }; item = null }
                    if (space != null) {
                        val recorded = screen.entries.mapNotNull { it.item }.toSet()
                        Choice("Planned purchase", item.orEmpty(), listOf("" to "None") +
                            items.filter { it.spaceId == space && it.estimated != null && it.id !in recorded }
                                .map { it.id to it.title }) { item = it.ifBlank { null } }
                    }
                }
                if (matches == null) Text(if (lookupFailed) "Could not check for matches. Close and reopen this review." else "Checking for matching transactions…")
                if (flagged) {
                    Text("This may match another alert or transaction.", color = MaterialTheme.colorScheme.error)
                    if (matches != null && matches.entries.isNotEmpty()) {
                        Choice("Matching ledger entry", existing, matches.entries.map {
                            val date = java.time.LocalDate.ofEpochDay(it.day.toLong())
                            val name = screen.accounts.firstOrNull { account -> account.id == it.account }?.name ?: "Account"
                            it.id to "${it.title} · ${formatMoney(it.amount, screen.settings.currency)} · $name · $date"
                        }) { existing = it }
                        existing?.let { id ->
                            OutlinedButton(onClick = { run { repository.linkCandidate(candidate.id, id); close() } }) {
                                Text("Link existing transaction")
                            }
                        }
                    }
                    if (matches?.referenceConflict == true) {
                        Text("The same statement reference has different transaction details. Compare with the bank before recording another entry.",
                            color = MaterialTheme.colorScheme.error)
                    }
                    if (matches?.entries?.isNotEmpty() == true) Row {
                        Checkbox(separate, { separate = it })
                        Text("This is a different purchase", Modifier.padding(top = 12.dp))
                    } else Row {
                        Checkbox(reviewed, { reviewed = it })
                        Text("I reviewed the matching alerts", Modifier.padding(top = 12.dp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = matches != null && !matches.referenceConflict && (if (matches.entries.isNotEmpty()) separate else !flagged || reviewed) &&
                selectedAccount != null && title.isNotBlank() && candidate.currency == screen.settings.currency,
                onClick = {
                    val target = selectedAccount ?: return@TextButton
                    val selectedCategory = category
                    run {
                        repository.approveCandidate(candidate.id, CandidateApproval(
                            title, target, selectedCategory, space, item, resolveDuplicate = separate,
                            rememberRule = always && selectedCategory != null, reviewedPendingMatches = reviewed,
                        ))
                        close()
                    }
                }) { Text("Confirm") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { run { repository.rejectCandidate(candidate.id); close() } }) { Text("Reject") }
                TextButton(onClick = close) { Text("Cancel") }
            }
        },
    )
}

@Composable
private fun SampleSetup(
    mappings: List<AccountMappingRow>,
    rules: List<MerchantRuleRow>,
    accounts: List<AccountRow>,
    categories: List<CategoryRow>,
    repository: LedgerRepository,
    run: (suspend () -> Unit) -> Unit,
) {
    Panel {
        Text("Synthetic source mappings", style = MaterialTheme.typography.titleMedium)
        for ((source, caption) in listOf(SYNTHETIC_CHASE to "Chase sample", SYNTHETIC_WALLET to "Wallet sample")) {
            val mapping = mappings.firstOrNull { it.source == source && it.maskedSuffix.isEmpty() }
            Choice(caption, mapping?.account.orEmpty(), listOf("" to "Choose during review") +
                accounts.map { it.id to it.name }) { selected ->
                run {
                    if (selected.isNotEmpty() && selected != mapping?.account) {
                        repository.saveAccountMapping(AccountMappingRow(source, selected))
                    }
                    if (mapping != null && selected != mapping.account) {
                        repository.deleteAccountMapping(mapping.source, mapping.account)
                    }
                }
            }
        }
    }
    Panel {
        Text("Remembered categories", style = MaterialTheme.typography.titleMedium)
        if (rules.isEmpty()) Text("No merchant rules yet.")
        for (rule in rules) {
            Text(rule.merchantName ?: rule.merchantKey)
            CategoryPicker(rule.category, categories.filter { it.type == rule.type }.map { it.id to it.name }, "Remove rule") {
                run {
                    if (it == null) repository.deleteMerchantRule(rule.merchantKey, rule.type)
                    else repository.saveMerchantRule(rule.copy(category = it))
                }
            }
        }
    }
}
