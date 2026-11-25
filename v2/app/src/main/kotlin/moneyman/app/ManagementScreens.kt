package moneyman.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import moneyman.data.*
import moneyman.domain.BudgetMode

@Composable
internal fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier = modifier.fillMaxWidth(), shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface, border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
private fun Editor(title: String, close: () -> Unit, save: () -> Unit, fields: @Composable ColumnScope.() -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp), content = fields) },
        confirmButton = { TextButton(onClick = save) { Text("Save") } },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
    )
}

@Composable
private fun Field(label: String, value: String, update: (String) -> Unit) {
    OutlinedTextField(value, update, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true)
}

@Composable
internal fun AccountsPanel(
    screen: LedgerScreen,
    model: LedgerViewModel,
    selected: String?,
    select: (String) -> Unit,
) {
    var edit by remember { mutableStateOf<AccountRow?>(null) }
    var open by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val accountDetail = screen.accounts.firstOrNull { it.id == selected }
        if (accountDetail == null) {
            Button(onClick = { edit = null; open = true }) { Text("Add account") }
            if (screen.accounts.isEmpty()) Text("Add a cash, bank, or credit card account.")
        }
        for (account in accountDetail?.let(::listOf) ?: screen.accounts) {
            val modifier = if (accountDetail == null) Modifier.clickable { select(account.id) } else Modifier
            Panel(modifier) {
                Text(account.name, style = MaterialTheme.typography.titleLarge)
                Text("${account.kind.displayLabel()} · ${screen.settings.currency}")
                val balance = screen.balances.first { it.id == account.id }.balance
                Text(formatMoney(balance, screen.settings.currency), style = MaterialTheme.typography.headlineSmall)
                if (accountDetail == null) {
                    TextButton(onClick = { select(account.id) }) { Text("View transactions") }
                } else {
                    TextButton(onClick = { edit = account; open = true }) { Text("Edit account") }
                }
            }
        }
        if (accountDetail != null) Text("Transactions", style = MaterialTheme.typography.titleLarge)
    }
    if (open) {
        var name by remember(edit) { mutableStateOf(edit?.name.orEmpty()) }
        var kind by remember(edit) { mutableStateOf(edit?.kind ?: "CHECKING") }
        Editor(if (edit == null) "Add account" else "Edit account", { open = false }, {
            model.account(name, kind, edit?.id) { open = false }
        }) {
            Field("Name", name) { name = it }
            Choice("Type", kind, listOf("CASH", "CHECKING", "SAVINGS", "CREDIT_CARD").map { it to it.displayLabel() }) { kind = it }
            Text("Set an opening balance from Add transaction.")
        }
    }
}

@Composable
internal fun CategoriesPanel(categories: List<CategoryRow>, model: LedgerViewModel) {
    var edit by remember { mutableStateOf<CategoryRow?>(null) }
    var open by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(onClick = { edit = null; open = true }) { Text("Add category") }
        if (categories.isEmpty()) Text("Add categories to group income and expenses.")
        for (category in categories) {
            Panel {
                Text(category.name, style = MaterialTheme.typography.titleMedium)
                Text(category.type.displayLabel())
                TextButton(onClick = { edit = category; open = true }) { Text("Rename") }
            }
        }
    }
    if (open) {
        var name by remember(edit) { mutableStateOf(edit?.name.orEmpty()) }
        var type by remember(edit) { mutableStateOf(edit?.type ?: "EXPENSE") }
        Editor(if (edit == null) "Add category" else "Rename category", { open = false }, {
            model.category(CategoryRow(edit?.id ?: newId(), name, type)) { open = false }
        }) {
            Field("Name", name) { name = it }
            if (edit == null) Choice("Type", type, listOf("EXPENSE" to "Expense", "INCOME" to "Income")) { type = it }
        }
    }
}

@Composable
internal fun SettingsPanel(settings: SettingsRow, model: LedgerViewModel) {
    var currency by remember(settings) { mutableStateOf(settings.currency) }
    var theme by remember(settings) { mutableStateOf(settings.theme) }
    var weekStart by remember(settings) { mutableIntStateOf(settings.weekStart) }
    var zone by remember(settings) { mutableStateOf(settings.reportingZone) }
    Panel {
        CurrencyPicker(currency) { currency = it }
        Text("All accounts use this currency. Choose it before adding transactions, budgets, or Spaces.")
        Choice("Theme", theme, listOf("SYSTEM" to "System", "LIGHT" to "Light", "DARK" to "Dark")) { theme = it }
        Choice("Week starts", weekStart.toString(), DayOfWeek.entries.map { it.value.toString() to it.name.displayLabel() }) {
            weekStart = it.toInt()
        }
        Field("Reporting timezone (e.g. America/Chicago)", zone) { zone = it }
        Button(onClick = { model.settings(settings.copy(currency = currency.trim().uppercase(), theme = theme,
            weekStart = weekStart, reportingZone = zone.trim())) {} }) { Text("Save settings") }
    }
}

@Composable
internal fun BudgetsPanel(settings: SettingsRow, spaces: List<SpaceRow>, overview: PlanningOverview?, model: LedgerViewModel) {
    var edit by remember { mutableStateOf<String?>(null) }
    val currency = settings.currency
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (overview == null) Text("Budget totals are unavailable.")
        else {
            val summary = overview.summary
            Panel {
                Text(YearMonth.from(overview.month).toString(), style = MaterialTheme.typography.titleMedium)
                Text(formatMoney(summary.combinedRemaining, currency), style = MaterialTheme.typography.headlineMedium,
                    color = if (summary.combinedRemaining < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                Text(if (summary.combinedRemaining < 0) "Over combined budget" else "Combined budget remaining")
                Text("Spent ${formatMoney(summary.totalExpenses, currency)} of ${formatMoney(summary.combinedBudget, currency)}")
                Text("Regular remaining · ${formatMoney(summary.remainingRegular, currency)}")
                for (space in spaces) {
                    summary.remainingSpaces[space.id]?.let { remaining ->
                        Text("${space.name} · ${space.mode.displayLabel()} · ${formatMoney(remaining, currency)} remaining")
                    }
                }
                TextButton(onClick = { edit = "MONTH" }) { Text("Set monthly budget") }
            }
            Panel {
                Text("Week of ${overview.week}", style = MaterialTheme.typography.titleMedium)
                Text("Spent ${formatMoney(overview.weeklyExpenses, currency)}")
                Text(overview.configuredWeekly?.let { "Budget · ${formatMoney(it, currency)}" } ?: "No weekly budget set")
                if (overview.configuredWeekly?.let { overview.weeklyExpenses > it } == true) {
                    Text("Over weekly budget", color = MaterialTheme.colorScheme.error)
                }
                TextButton(onClick = { edit = "WEEK" }) { Text("Set weekly budget") }
            }
        }
    }
    edit?.let { period ->
        val initial = if (period == "MONTH") overview?.configuredMonthly else overview?.configuredWeekly
        var amount by remember(period) { mutableStateOf(initial?.let { decimal(it, currency) }.orEmpty()) }
        var date by remember(period) { mutableStateOf(today(settings).toString()) }
        Editor(if (period == "MONTH") "Monthly budget" else "Weekly budget", { edit = null }, {
            model.budget(period, date, amount, settings) { edit = null }
        }) {
            CalendarField("Date in budget period", date, today(settings)) { date = it }
            Field("Budget in $currency", amount) { amount = it }
        }
    }
}

@Composable
internal fun SpacesPanel(
    screen: LedgerScreen,
    spaces: List<SpaceRow>,
    items: List<SpaceItemRow>,
    allocations: List<AllocationRow>,
    overview: PlanningOverview?,
    model: LedgerViewModel,
    selected: String?,
    select: (String?) -> Unit,
    addExpense: (String) -> Unit,
    editExpense: (EntryRow) -> Unit,
    deleteExpense: (EntryRow) -> Unit,
    addAccount: () -> Unit,
) {

    var editSpace by remember { mutableStateOf(false) }
    var addingSpace by remember { mutableStateOf(false) }
    var addItem by remember { mutableStateOf(false) }
    var allocate by remember { mutableStateOf(false) }
    var purchase by remember { mutableStateOf<SpaceItemRow?>(null) }
    val space = spaces.firstOrNull { it.id == selected }
    val currency = screen.settings.currency
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (space == null) {
            Button(onClick = { addingSpace = true; editSpace = true }) { Text("Create Space") }
            if (spaces.isEmpty()) Text("Create a Space to plan a trip, event, or project.")
            for (row in spaces) {
                Panel {
                    Text(row.name, style = MaterialTheme.typography.titleLarge)
                    Text(row.status.displayLabel())
                    overview?.spaces?.get(row.id)?.let { Text("${formatMoney(it.remaining, currency)} remaining") }
                    TextButton(onClick = { select(row.id) }) { Text("Open Space") }
                }
            }
        } else {
            TextButton(onClick = { select(null) }) { Text("All Spaces") }
            Panel {
                Text(space.name, style = MaterialTheme.typography.headlineSmall)
                Text("${space.status.displayLabel()} · ${space.mode.displayLabel()} budget")
                if (space.description.isNotBlank()) Text(space.description)
                Text("Budget · ${formatMoney(space.totalBudget, currency)}")
                overview?.spaces?.get(space.id)?.let {
                    Text("Actual spending · ${formatMoney(it.actual, currency)}")
                    Text("Remaining · ${formatMoney(it.remaining, currency)}",
                        color = if (it.remaining < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                }
                overview?.summary?.remainingSpaces?.get(space.id)?.let {
                    Text("This month's allocation remaining · ${formatMoney(it, currency)}")
                }
                TextButton(onClick = { addingSpace = false; editSpace = true }) { Text("Edit Space") }
            }
            Text("Transactions", style = MaterialTheme.typography.titleLarge)
            val transactions = screen.entries.filter { it.space == space.id }
            if (transactions.isEmpty()) Text("No transactions in this Space yet.")
            if (space.status != "ARCHIVED") {
                val hasAccount = screen.accounts.isNotEmpty()
                Button(onClick = { if (hasAccount) addExpense(space.id) else addAccount() }) {
                    Text(if (hasAccount) "Add expense" else "Add an account to record expenses")
                }
            }
            for (entry in transactions) {
                key(entry.id) {
                    val date = LocalDate.ofEpochDay(entry.day.toLong())
                        .format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM))
                    LedgerRow(entry.title, date, formatMoney(entry.amount, currency),
                        { editExpense(entry) }, { deleteExpense(entry) })
                }
            }
            Panel {
                Text("Monthly allocations", style = MaterialTheme.typography.titleMedium)
                for (allocation in allocations.filter { it.spaceId == space.id }.sortedBy { it.monthStart }) {
                    val month = YearMonth.from(LocalDate.ofEpochDay(allocation.monthStart.toLong()))
                    Text("$month · ${formatMoney(allocation.amount, currency)}")
                }
                TextButton(onClick = { allocate = true }) { Text("Set monthly allocation") }
            }
            Panel {
                Text("Checklist", style = MaterialTheme.typography.titleMedium)
                for (item in items.filter { it.spaceId == space.id }) {
                    val linked = screen.entries.firstOrNull { it.item == item.id }
                    Text(item.title)
                    item.estimated?.let { Text("Estimate · ${formatMoney(it, currency)}") }
                    linked?.let { Text("Actual · ${formatMoney(it.amount, currency)}") }
                    TextButton(onClick = {
                        if (item.completed || item.estimated == null) {
                            model.item(item.copy(completed = !item.completed), item.estimated?.let { decimal(it, currency) }.orEmpty(), currency) {}
                        } else if (linked != null) {
                            model.purchase(item, null, "", "", currency, linked.id) {}
                        } else purchase = item
                    }) { Text(if (item.completed) "Reopen" else "Complete") }
                }
                TextButton(onClick = { addItem = true }) { Text("Add checklist item") }
            }
        }
    }
    if (editSpace) SpaceEditor(space.takeUnless { addingSpace }, currency, model) { editSpace = false }
    if (allocate && space != null) {
        var month by remember { mutableStateOf(YearMonth.from(today(screen.settings)).toString()) }
        var amount by remember { mutableStateOf("") }
        Editor("Set monthly allocation", { allocate = false }, {
            model.allocation(space.id, month, amount, currency) { allocate = false }
        }) {
            Field("Month (YYYY-MM)", month) { month = it }
            Field("Allocation in $currency", amount) { amount = it }
        }
    }
    if (addItem && space != null) {
        var title by remember { mutableStateOf("") }
        var estimate by remember { mutableStateOf("") }
        Editor("Add checklist item", { addItem = false }, {
            model.item(SpaceItemRow(newId(), space.id, title, null, false), estimate, currency) { addItem = false }
        }) {
            Field("Title", title) { title = it }
            Field("Purchase estimate in $currency (optional)", estimate) { estimate = it }
        }
    }
    purchase?.let { item -> PurchaseEditor(item, screen, model) { purchase = null } }
}

@Composable
private fun SpaceEditor(space: SpaceRow?, currency: String, model: LedgerViewModel, close: () -> Unit) {
    var name by remember { mutableStateOf(space?.name.orEmpty()) }
    var description by remember { mutableStateOf(space?.description.orEmpty()) }
    var icon by remember { mutableStateOf(space?.icon.orEmpty()) }
    var start by remember { mutableStateOf(space?.startDay?.let { LocalDate.ofEpochDay(it.toLong()).toString() }.orEmpty()) }
    var end by remember { mutableStateOf(space?.endDay?.let { LocalDate.ofEpochDay(it.toLong()).toString() }.orEmpty()) }
    var budget by remember { mutableStateOf(decimal(space?.totalBudget ?: 0, currency)) }
    var mode by remember { mutableStateOf(space?.mode ?: BudgetMode.ADDITIONAL.name) }
    var status by remember { mutableStateOf(space?.status ?: "ACTIVE") }
    Editor(if (space == null) "Create Space" else "Edit Space", close, {
        model.space(
            SpaceRow(space?.id ?: newId(), name, description, icon, null, null, 0, mode, status),
            budget, start, end, currency, close,
        )
    }) {
        Field("Name", name) { name = it }
        Field("Description", description) { description = it }
        Field("Icon (optional)", icon) { icon = it }
        CalendarField("Start date", start, LocalDate.now(), optional = true) { start = it }
        CalendarField("End date", end, LocalDate.now(), optional = true) { end = it }
        Field("Total budget in $currency", budget) { budget = it }
        Choice("Budget mode", mode, BudgetMode.entries.map { it.name to it.name.displayLabel() }) { mode = it }
        if (space != null) Choice("Status", status, listOf("ACTIVE", "COMPLETED", "ARCHIVED").map { it to it.displayLabel() }) { status = it }
    }
}

@Composable
private fun PurchaseEditor(item: SpaceItemRow, screen: LedgerScreen, model: LedgerViewModel, close: () -> Unit) {
    var mode by remember { mutableStateOf("Record expense") }
    var account by remember { mutableStateOf(screen.accounts.firstOrNull()?.id) }
    var amount by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(today(screen.settings).toString()) }
    var existing by remember { mutableStateOf<String?>(null) }
    Editor("Complete ${item.title}", close, {
        if (mode == "Record expense") model.purchase(item, account, amount, date, screen.settings.currency, null, close)
        else model.purchase(item, null, "", "", screen.settings.currency, existing, close)
    }) {
        Choice("Expense", mode, listOf("Record expense", "Link existing").map { it to it }) { mode = it }
        if (mode == "Record expense") {
            Choice("Account", account, screen.accounts.map { it.id to it.name }) { account = it }
            Field("Actual amount in ${screen.settings.currency}", amount) { amount = it }
            CalendarField("Purchase date", date, today(screen.settings)) { date = it }
        } else {
            val available = screen.entries.filter { it.type == "EXPENSE" && it.item == null }
            if (available.isEmpty()) Text("No unlinked expenses are available.")
            Choice("Existing expense", existing, available.map {
                it.id to "${it.title} · ${formatMoney(it.amount, screen.settings.currency)}"
            }) { existing = it }
        }
    }
}

@Composable
internal fun CalendarField(label: String, value: String, default: LocalDate, optional: Boolean = false, change: (String) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val date = value.takeIf { it.isNotBlank() }?.let(LocalDate::parse)
    val initial = date ?: default
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        OutlinedButton(onClick = {
            android.app.DatePickerDialog(context, { _, year, month, day ->
                change(LocalDate.of(year, month + 1, day).toString())
            }, initial.year, initial.monthValue - 1, initial.dayOfMonth).show()
        }, modifier = Modifier.weight(1f), shape = MaterialTheme.shapes.medium) {
            Column(Modifier.fillMaxWidth()) {
                Text(label, style = MaterialTheme.typography.labelSmall)
                Text(date?.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM))
                    ?: "Choose date", style = MaterialTheme.typography.bodyLarge)
            }
        }
        if (optional && date != null) TextButton(onClick = { change("") }) { Text("Clear") }
    }
}


@Composable
private fun CurrencyPicker(selected: String, choose: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium) {
        Column(Modifier.fillMaxWidth()) {
            Text("Account currency", style = MaterialTheme.typography.labelSmall)
            Text("$selected · ${java.util.Currency.getInstance(selected).displayName}")
        }
    }
    if (open) {
        var query by remember { mutableStateOf("") }
        val currencies = remember {
            java.util.Currency.getAvailableCurrencies()
                .filter { it.defaultFractionDigits in 0..4 }
                .sortedBy { it.currencyCode }
        }
        AlertDialog(onDismissRequest = { open = false }, title = { Text("Choose currency") }, text = {
            Column {
                Field("Search by code or name", query) { query = it }
                val matches = currencies.filter {
                    it.currencyCode.contains(query.trim(), ignoreCase = true) ||
                        it.displayName.contains(query.trim(), ignoreCase = true)
                }
                if (matches.isEmpty()) Text("No matching currencies.")
                androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(matches.size) { index ->
                        val currency = matches[index]
                        TextButton(onClick = { choose(currency.currencyCode); open = false },
                            modifier = Modifier.fillMaxWidth()) {
                            Text("${currency.currencyCode} · ${currency.displayName}", Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { open = false }) { Text("Cancel") } })
    }
}
