package moneyman.app

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneId
import java.util.Currency
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import moneyman.data.*
import moneyman.domain.*
import moneyman.app.security.*
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.dsl.module

class MoneyManApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@MoneyManApplication)
            modules(module {
                single { openLedger(get()) }
                single { LedgerRepository(get()) }
            })
        }
    }
}

class MainActivity : ComponentActivity() {
    private val privacy by lazy { getSharedPreferences("privacy-policy", MODE_PRIVATE) }
    private val blockScreenshots = MutableStateFlow(true)
    private val hidden = MutableStateFlow(false)
    private lateinit var appLock: AppLock
    private var foreground = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        blockScreenshots.value = privacy.getBoolean("block-screenshots", true)
        hidden.value = privacy.getBoolean("hide-ledger", false)
        if (android.os.Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        val lock = AppLock(this)
        appLock = lock
        val backup = BackupController(this) { get<LedgerDatabase>() }
        val statements = StatementImport(this)
        val model by lazy {
            ViewModelProvider(this, object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = LedgerViewModel(get()) as T
            })[LedgerViewModel::class.java]
        }
        val insights by lazy { InsightsModel(model, getSharedPreferences("local-insight-decisions", MODE_PRIVATE)) }
        setContent {
            val navigation = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
            val isLocked by lock.locked.collectAsStateWithLifecycle()
            val isHidden by hidden.collectAsStateWithLifecycle()
            val secure by blockScreenshots.collectAsStateWithLifecycle()
            SideEffect { updateWindowProtection(secure || isLocked || isHidden) }
            if (isLocked || isHidden) {
                MaterialTheme(colorScheme = if (isSystemInDarkTheme()) LedgerDark else LedgerLight, typography = LedgerType) {
                    PrivacyCover(isLocked, lock) { setHidden(false) }
                }
            } else {
                navigation.SaveableStateProvider("ledger-navigation") {
                MoneyMan(model, insights, lock, backup, statements, secure, { value ->
                    val change = {
                        privacy.edit().putBoolean("block-screenshots", value).apply()
                        blockScreenshots.value = value
                    }
                    if (!value && lock.settings.value.enabled) lock.authorize(change) else change()
                }, { setHidden(true) })
                }
            }
        }
    }

    override fun onPause() {
        foreground = false
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        super.onPause()
    }

    override fun onPostResume() {
        super.onPostResume()
        foreground = true
        updateWindowProtection(blockScreenshots.value || hidden.value || appLock.locked.value)
    }

    private fun setHidden(value: Boolean) {
        privacy.edit().putBoolean("hide-ledger", value).apply()
        hidden.value = value
    }

    private fun updateWindowProtection(secure: Boolean) {
        val flag = android.view.WindowManager.LayoutParams.FLAG_SECURE
        if (secure) window.addFlags(flag)
        else if (foreground) window.clearFlags(flag)
    }
}

internal data class AccountDisplay(val id: String, val name: String, val balance: Long)

internal data class LedgerScreen(
    val accounts: List<AccountRow>,
    val entries: List<EntryRow>,
    val settings: SettingsRow,
    val balances: List<AccountDisplay>,
    val spending: SpendingReport,
)

internal class LedgerViewModel(internal val repository: LedgerRepository) : ViewModel() {
    val error = MutableStateFlow<String?>(null)
    val screen = combine(repository.accounts, repository.entries, repository.settings) { accounts, rows, stored ->
        val settings = stored ?: SettingsRow()
        val entries = rows.map(EntryRow::toDomain)
        val month = LocalDate.now(ZoneId.of(settings.reportingZone)).withDayOfMonth(1)
        LedgerScreen(
            accounts, rows, settings,
            accounts.map { AccountDisplay(it.id, it.name, accountBalance(it.id, entries)) },
            report(entries, month.toEpochDay().toInt(), month.plusMonths(1).toEpochDay().toInt()),
        )
    }.catch { error.value = "Unable to read ledger totals." }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val categories = repository.categories
    val spaces = repository.spaces
    val items = repository.items
    val budgets = repository.budgets
    val allocations = repository.allocations
    val planning = combine(screen, spaces, budgets, allocations) { snapshot, plans, limits, reservations ->
        snapshot?.let { planningOverview(it, plans, limits, reservations) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private var saving = false

    init {
        viewModelScope.launch {
            try {
                repository.ensureStarterCategories()
                repository.expireCandidatesBefore(System.currentTimeMillis() - java.time.Duration.ofDays(30).toMillis())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error.value = "Could not load starter categories."
            }
        }
    }

    fun account(name: String, kind: String, id: String? = null, done: () -> Unit) = save(done) {
        repository.saveAccount(AccountRow(id ?: newId(), name, kind))
    }

    fun entry(
        previous: EntryRow?,
        title: String,
        amount: String,
        date: String,
        type: EntryType,
        account: String,
        destination: String?,
        currency: String,
        category: String?,
        space: String?,
        done: () -> Unit,
    ) = save(done) {
        val now = System.currentTimeMillis()
        repository.saveEntry(EntryRow(
            previous?.id ?: UUID.randomUUID().toString(), type.name,
            parseMinorUnits(amount, Currency.getInstance(currency).defaultFractionDigits),
            account, Math.toIntExact(LocalDate.parse(date).toEpochDay()),
            destination, category, space, previous?.item,
            title.trim(), previous?.description, previous?.createdAt ?: now,
            maxOf(now, previous?.modifiedAt ?: now),
        ))
    }

    fun delete(id: String) = save({}) { repository.deleteEntry(id) }

    fun category(row: CategoryRow, done: () -> Unit) = save(done) { repository.saveCategory(row) }
    fun settings(row: SettingsRow, done: () -> Unit) = save(done) {
        require(Currency.getInstance(row.currency).defaultFractionDigits in 0..4)
        ZoneId.of(row.reportingZone)
        repository.saveSettings(row)
    }
    fun space(row: SpaceRow, budget: String, start: String, end: String, currency: String, done: () -> Unit) = save(done) {
        repository.saveSpace(row.copy(
            totalBudget = minor(budget, currency),
            startDay = start.trim().takeIf(String::isNotEmpty)?.let { epochDay(LocalDate.parse(it)) },
            endDay = end.trim().takeIf(String::isNotEmpty)?.let { epochDay(LocalDate.parse(it)) },
        ))
    }
    fun budget(period: String, date: String, amount: String, settings: SettingsRow, done: () -> Unit) = save(done) {
        val day = LocalDate.parse(date)
        val start = if (period == "MONTH") day.withDayOfMonth(1) else
            day.minusDays(((day.dayOfWeek.value - settings.weekStart + 7) % 7).toLong())
        repository.saveBudget(BudgetRow(period, epochDay(start), minor(amount, settings.currency)))
    }
    fun allocation(spaceId: String, month: String, amount: String, currency: String, done: () -> Unit) = save(done) {
        val day = java.time.YearMonth.parse(month).atDay(1)
        repository.saveAllocation(AllocationRow(spaceId, epochDay(day), minor(amount, currency)))
    }
    fun item(row: SpaceItemRow, estimate: String, currency: String, done: () -> Unit) = save(done) {
        repository.saveItem(row.copy(estimated = estimate.takeIf(String::isNotBlank)?.let { minor(it, currency) }))
    }
    fun purchase(item: SpaceItemRow, account: String?, amount: String, date: String,
                 currency: String, existing: String?, done: () -> Unit) = save(done) {
        val now = System.currentTimeMillis()
        val entry = if (existing != null || account == null) null else EntryRow(
            newId(), "EXPENSE", minor(amount, currency), account, epochDay(LocalDate.parse(date)),
            null, null, item.spaceId, null, item.title, null, now, now,
        )
        repository.completePurchase(item.id, entry, existing)
    }


    fun automate(action: suspend () -> Unit) = save({}, action)

    private fun save(done: () -> Unit, action: suspend () -> Unit) {
        if (saving) return
        saving = true
        viewModelScope.launch {
            try {
                action()
                done()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error.value = "Could not save. Check the values and try again."
            } finally {
                saving = false
            }
        }
    }
}

private enum class Tab { Home, Activity, Spaces, Budgets, Insights, Accounts, Categories, Settings, Automation, Security, Statements }

@Composable
private fun MoneyMan(
    model: LedgerViewModel, insights: InsightsModel, lock: AppLock, backup: BackupController, statements: StatementImport,
    blockScreenshots: Boolean, changeScreenshots: (Boolean) -> Unit, hideLedger: () -> Unit,
) {
    val screen by model.screen.collectAsStateWithLifecycle()
    val error by model.error.collectAsStateWithLifecycle()
    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(Tab.Home) }
    var openAccount by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var openSpace by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var origin by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(Tab.Home) }
    var automationSettings by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val candidates by model.repository.candidates.collectAsStateWithLifecycle(initialValue = null)
    val pendingCount = candidates?.count { it.pending } ?: 0
    val management = tab in listOf(Tab.Accounts, Tab.Categories, Tab.Settings, Tab.Automation, Tab.Security, Tab.Statements)
    androidx.activity.compose.BackHandler(enabled = tab != Tab.Home) {
        when {
            tab == Tab.Spaces && openSpace != null -> openSpace = null
            tab == Tab.Accounts && openAccount != null -> openAccount = null
            tab == Tab.Security -> tab = Tab.Settings
            tab == Tab.Statements -> { statements.clear(); tab = Tab.Automation }
            else -> tab = if (management) origin else Tab.Home
        }
    }
    var addAccount by remember { mutableStateOf(false) }
    var entrySpace by remember { mutableStateOf<String?>(null) }
    var editEntry by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<EntryRow?>(null) }
    var remove by remember { mutableStateOf<EntryRow?>(null) }
    val categories by model.categories.collectAsStateWithLifecycle(emptyList())
    val spaces by model.spaces.collectAsStateWithLifecycle(emptyList())
    val spaceItems by model.items.collectAsStateWithLifecycle(emptyList())
    val allocations by model.allocations.collectAsStateWithLifecycle(emptyList())
    var search by remember { mutableStateOf("") }
    var filterCategory by remember { mutableStateOf("") }
    var showFilters by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var filterDate by remember { mutableStateOf("") }
    val dayFilter = remember(filterDate) {
        runCatching { epochDay(LocalDate.parse(filterDate.trim())) }.getOrNull()
    }
    val dark = when (screen?.settings?.theme) {
        "LIGHT" -> false
        "DARK" -> true
        else -> isSystemInDarkTheme()
    }
    val planning by model.planning.collectAsStateWithLifecycle()
    MaterialTheme(colorScheme = if (dark) LedgerDark else LedgerLight, typography = LedgerType) {
        Scaffold(
            bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    for (page in Tab.entries.take(5)) {
                        NavigationBarItem(tab == page, { tab = page; openSpace = null; openAccount = null }, icon = { LedgerGlyph(LedgerIcon.valueOf(page.name)) },
                            label = { Text(page.name) })
                    }
                }
            },
            floatingActionButton = {
                if (screen != null && (tab == Tab.Activity || (tab == Tab.Home && screen?.accounts?.isNotEmpty() == true))) ExtendedFloatingActionButton(onClick = {
                    if (screen?.accounts.isNullOrEmpty()) addAccount = true
                    else {
                        selected = null
                        entrySpace = null
                        editEntry = true
                    }
                }) { Text(if (screen?.accounts.isNullOrEmpty()) "Add account" else "Add transaction") }
            },
        ) { padding ->
            val data = screen
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = androidx.compose.ui.Alignment.TopCenter) {
              val listState = androidx.compose.foundation.lazy.rememberLazyListState()
              LaunchedEffect(tab, openSpace.takeIf { tab == Tab.Spaces }, openAccount.takeIf { tab == Tab.Accounts }) {
                  listState.scrollToItem(0)
              }
              LazyColumn(
                state = listState,
                modifier = Modifier.widthIn(max = 760.dp).fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    var menu by remember { mutableStateOf(false) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        if (management) TextButton(onClick = {
                            if (tab == Tab.Accounts && openAccount != null) openAccount = null else when (tab) {
                                Tab.Security -> tab = Tab.Settings
                                Tab.Statements -> { statements.clear(); tab = Tab.Automation }
                                else -> tab = origin
                            }
                        }) { Text("Back") }
                        Text(if (tab == Tab.Home) "MoneyMan" else tab.name, style = MaterialTheme.typography.headlineLarge)
                        Box {
                            IconButton(onClick = { menu = true }) { LedgerGlyph(LedgerIcon.Menu, "Manage accounts and settings") }
                            DropdownMenu(menu, { menu = false }) {
                                for (destination in listOf(Tab.Accounts, Tab.Categories, Tab.Settings)) {
                                    DropdownMenuItem({ Text(destination.name) }, { if (!management) origin = tab; openAccount = null; tab = destination; menu = false })
                                }
                            }
                        }
                    }
                }
                if (data == null) {
                    item { if (error == null) CircularProgressIndicator() else Text("Ledger unavailable") }
                } else {
                    val currency = data.settings.currency
                    when (tab) {
                        Tab.Home -> {
                            item {
                                OutlinedButton(onClick = { origin = Tab.Home; automationSettings = false; tab = Tab.Automation }) {
                                    Text(if (pendingCount == 0) "Automation inbox" else "Automation inbox · $pendingCount pending")
                                }
                            }
                            if (data.balances.isEmpty()) item {
                                Panel {
                                    Text("Where do you keep your money?", style = MaterialTheme.typography.titleMedium)
                                    Text("Start with cash, a bank account, or a credit card.")
                                    Button(onClick = { addAccount = true }) { Text("Add first account") }
                                    TextButton(onClick = { origin = tab; tab = Tab.Settings }) { Text("Ledger currency · $currency") }
                                }
                            }
                            if (data.accounts.isNotEmpty()) item {
                                MonthCard(today(data.settings).format(java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy")),
                                    formatMoney(data.spending.expenses, currency), formatMoney(data.spending.income, currency))
                            }
                            if (data.accounts.isNotEmpty()) item {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Text("Accounts", style = MaterialTheme.typography.titleLarge)
                                    TextButton(onClick = { origin = tab; tab = Tab.Accounts }) { Text("Manage") }
                                }
                            }
                            items(data.balances, key = { "account-${it.id}" }) { account ->
                                Panel(Modifier.clickable {
                                    origin = Tab.Home
                                    openAccount = account.id
                                    tab = Tab.Accounts
                                }) {
                                    Text(account.name, style = MaterialTheme.typography.labelLarge)
                                    Text(formatMoney(account.balance, currency), style = MaterialTheme.typography.headlineSmall)
                                }
                            }
                            planning?.let { plan ->
                                if (plan.configuredMonthly != null || plan.summary.combinedBudget > 0) item {
                                    Panel {
                                        Text("Budget remaining", style = MaterialTheme.typography.titleMedium)
                                        Text(formatMoney(plan.summary.combinedRemaining, currency), style = MaterialTheme.typography.headlineSmall)
                                        Text("Regular budget · ${formatMoney(plan.summary.remainingRegular, currency)} remaining")
                                    }
                                }
                            }
                            val active = spaces.filter { it.status == "ACTIVE" }
                            if (active.isNotEmpty()) {
                                item { Text("Active Spaces", style = MaterialTheme.typography.titleLarge) }
                                items(active, key = { "space-${it.id}" }) { space ->
                                    val remaining = planning?.spaces?.get(space.id)?.remaining
                                    TextButton(onClick = { openSpace = space.id; tab = Tab.Spaces }) {
                                        Text(if (remaining == null) space.name else
                                            "${space.name} · ${formatMoney(remaining, currency)} remaining")
                                    }
                                }
                            }
                            if (data.accounts.isNotEmpty()) item {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Text("Recent activity", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                                    if (data.entries.isNotEmpty()) TextButton(onClick = {
                                        search = ""; filterDate = ""; filterCategory = ""; tab = Tab.Activity
                                    }) { Text("View all") }
                                }
                            }
                        }
                        Tab.Activity -> item {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(search, { search = it }, label = { Text("Search transactions") },
                                    singleLine = true, modifier = Modifier.fillMaxWidth())
                                val active = listOf(filterDate, filterCategory).count { it.isNotEmpty() }
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    FilterChip(selected = showFilters || active > 0, onClick = { showFilters = !showFilters },
                                        label = { Text(if (active > 0) "Filters ($active)" else "Filters") })
                                    if (active > 0) TextButton(onClick = { filterDate = ""; filterCategory = "" }) { Text("Clear") }
                                }
                                if (showFilters) CalendarField("Filter date", filterDate, today(data.settings), optional = true) { filterDate = it }
                                if (showFilters) CategoryPicker(filterCategory.ifBlank { null },
                                    categories.map { it.id to it.name }, "All categories") {
                                    filterCategory = it.orEmpty()
                                }
                            }
                        }
                        Tab.Spaces -> item {
                            SpacesPanel(
                                data, spaces, spaceItems, allocations, planning, model, openSpace,
                                select = { openSpace = it },
                                addExpense = { spaceId ->
                                    selected = null
                                    entrySpace = spaceId
                                    editEntry = true
                                },
                                editExpense = { entry ->
                                    selected = entry
                                    entrySpace = null
                                    editEntry = true
                                },
                                deleteExpense = { remove = it },
                                addAccount = { addAccount = true },
                            )
                        }
                        Tab.Budgets -> item { BudgetsPanel(data.settings, spaces, planning, model) }
                        Tab.Accounts -> item {
                            AccountsPanel(data, model, openAccount) { openAccount = it }
                        }
                        Tab.Categories -> item { CategoriesPanel(categories, model) }
                        Tab.Settings -> {
                            item { SettingsPanel(data.settings, model) }
                            item {
                                OutlinedButton(onClick = { tab = Tab.Security }) { Text("Security & privacy") }
                            }
                            item {
                                OutlinedButton(onClick = { automationSettings = true; tab = Tab.Automation }) {
                                    Text("Automation settings")
                                }
                            }
                        }
                        Tab.Security -> item { SecurityScreen(lock, backup, blockScreenshots, changeScreenshots, hideLedger) }
                        Tab.Automation -> item {
                            AutomationInbox(model.repository, data, categories, spaces, candidates, automationSettings,
                                { automationSettings = !automationSettings }, { tab = Tab.Statements }, model::automate)
                        }
                        Tab.Statements -> item { StatementPanel(statements, model.repository, data, categories, model::automate) }
                        Tab.Insights -> item {
                            val controls by insights.controls.collectAsStateWithLifecycle()
                            val result by insights.results.collectAsStateWithLifecycle(initialValue = null)
                            val snapshot = result?.getOrNull()
                            InsightsScreen(
                                snapshot?.display, controls, { insights.controls.value = it },
                                data.accounts, categories, spaces, today(data.settings), currency,
                                onDay = { day -> InsightDrilldown(day.toString(), snapshot?.dayEntries?.get(epochDay(day)).orEmpty()) },
                                onCategory = { id ->
                                    InsightDrilldown(categories.firstOrNull { it.id == id }?.name ?: "Uncategorized",
                                        snapshot?.categoryEntries?.get(id).orEmpty())
                                },
                                error = result?.exceptionOrNull()?.let { "Analytics unavailable. Check the date range and try again." },
                            )
                        }
                    }
                    val visible = when (tab) {
                        Tab.Home -> data.entries.take(5)
                        Tab.Activity -> data.entries.filter {
                            it.title.contains(search, ignoreCase = true) &&
                                (filterCategory.isEmpty() || it.category == filterCategory) &&
                                (filterDate.isBlank() || it.day == dayFilter)
                        }
                        Tab.Accounts -> openAccount?.let { accountId ->
                            data.entries.filter { it.account == accountId || it.destination == accountId }
                        }.orEmpty()
                        else -> emptyList()
                    }
                    if (((tab == Tab.Home && data.accounts.isNotEmpty()) || tab == Tab.Activity) && visible.isEmpty()) {
                        item { Text(if (data.entries.isEmpty()) "No transactions yet." else "No matching transactions.") }
                    }
                    if (tab == Tab.Accounts && openAccount != null && visible.isEmpty()) {
                        item { Text("No transactions in this account yet.") }
                    }
                    items(visible, key = { it.id }) { entry ->
                        val typeLabel = if (tab == Tab.Accounts && entry.type == "TRANSFER") {
                            if (entry.destination == openAccount) "Transfer in" else "Transfer out"
                        } else entry.type.displayLabel()
                        LedgerRow(entry.title, "$typeLabel · ${LocalDate.ofEpochDay(entry.day.toLong())}",
                            formatMoney(entry.amount, currency), { selected = entry; entrySpace = null; editEntry = true }, { remove = entry })
                    }
                }
              }
            }
        }
        if (addAccount) AccountDialog(screen?.settings?.currency ?: "USD", {
            addAccount = false
            origin = tab
            tab = Tab.Settings
        }, { addAccount = false }) { name, kind ->
            model.account(name, kind) { addAccount = false }
        }
        val data = screen
        if (editEntry && data != null) EntryDialog(selected, data, categories, spaces, entrySpace, { editEntry = false }) {
                title, amount, date, type, account, destination, category, space ->
            model.entry(selected, title, amount, date, type, account, destination, data.settings.currency, category, space) {
                editEntry = false
            }
        }
        remove?.let { entry ->
            AlertDialog(onDismissRequest = { remove = null }, title = { Text("Delete transaction?") },
                confirmButton = { TextButton(onClick = { model.delete(entry.id); remove = null }) { Text("Delete") } },
                dismissButton = { TextButton(onClick = { remove = null }) { Text("Cancel") } })
        }
        error?.let { message ->
            AlertDialog(onDismissRequest = { model.error.value = null }, title = { Text(message) },
                confirmButton = { TextButton(onClick = { model.error.value = null }) { Text("OK") } })
        }
    }
}

@Composable
private fun AccountDialog(currency: String, currencySettings: () -> Unit, close: () -> Unit, save: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("CHECKING") }
    AlertDialog(onDismissRequest = close, title = { Text("New account") }, text = {
        Column {
            OutlinedTextField(name, { name = it }, label = { Text("Account name") }, singleLine = true)
            Choice("Account type", kind, listOf("CASH", "CHECKING", "SAVINGS", "CREDIT_CARD").map { it to it.displayLabel() }) { kind = it }
            TextButton(onClick = currencySettings) { Text("Account currency · $currency") }
        }
    }, confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { save(name, kind) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } })
}

@Composable
private fun EntryDialog(
    entry: EntryRow?,
    screen: LedgerScreen,
    categories: List<CategoryRow>,
    spaces: List<SpaceRow>,
    initialSpace: String?,
    close: () -> Unit,
    save: (String, String, String, EntryType, String, String?, String?, String?) -> Unit,
) {
    val precision = Currency.getInstance(screen.settings.currency).defaultFractionDigits
    var title by remember { mutableStateOf(entry?.title.orEmpty()) }
    var amount by remember { mutableStateOf(entry?.let { BigDecimal.valueOf(it.amount, precision).toPlainString() }.orEmpty()) }
    var date by remember { mutableStateOf((entry?.let { LocalDate.ofEpochDay(it.day.toLong()) }
        ?: LocalDate.now(ZoneId.of(screen.settings.reportingZone))).toString()) }
    var type by remember { mutableStateOf(entry?.let { EntryType.valueOf(it.type) } ?: EntryType.EXPENSE) }
    var account by remember { mutableStateOf(entry?.account ?: screen.accounts.first().id) }
    var destination by remember { mutableStateOf(entry?.destination) }
    var category by remember { mutableStateOf(entry?.category) }
    var space by remember { mutableStateOf(entry?.space ?: initialSpace) }
    val parsed = remember(amount, precision) { runCatching { parseMinorUnits(amount, precision) }.getOrNull() }
    val validAmount = parsed != null && (if (type == EntryType.OPENING) parsed != 0L else parsed > 0L)
    val validDestination = type != EntryType.TRANSFER || (destination != null && destination != account)
    val accounts = screen.accounts.map { it.id to it.name }
    AlertDialog(onDismissRequest = close, title = { Text(when { entry != null -> "Edit transaction"; initialSpace != null -> "Add Space expense"; else -> "New transaction" }) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Merchant or title") }, singleLine = true)
                OutlinedTextField(amount, { amount = it }, label = { Text("Amount in ${screen.settings.currency}") }, singleLine = true,
                    isError = amount.isNotBlank() && !validAmount,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal))
                if (amount.isNotBlank() && !validAmount) Text("Enter a nonzero amount with up to $precision decimal places. Expenses and income must be positive.",
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                CalendarField("Transaction date", date, today(screen.settings)) { date = it }
                if (entry?.item == null && initialSpace == null) {
                    Choice("Type", type.name, EntryType.entries.map { it.name to it.name.displayLabel() }) {
                        type = EntryType.valueOf(it)
                        category = null
                    }
                }
                Choice("Account", account, accounts) { account = it }
                if (type == EntryType.TRANSFER && accounts.size < 2) Text("Add a second account to record a transfer.")
                if (type == EntryType.TRANSFER) Choice("Destination", destination, accounts.filter { it.first != account }) { destination = it }
                if (type == EntryType.EXPENSE || type == EntryType.INCOME) {
                    CategoryPicker(category, categories.filter { it.type == type.name }.map { it.id to it.name },
                        "No category") { category = it }
                }
                if (initialSpace != null) {
                    spaces.firstOrNull { it.id == initialSpace }?.let { Text("Space · ${it.name}") }
                } else if (type == EntryType.EXPENSE && entry?.item == null) {
                    Choice("Space", space.orEmpty(), listOf("" to "None") +
                        spaces.filter { it.status != "ARCHIVED" || it.id == space }.map { it.id to it.name }) { space = it.ifBlank { null } }
                }
            }
        },
        confirmButton = { TextButton(enabled = title.isNotBlank() && validAmount && validDestination, onClick = {
            save(title, amount, date, type, account, destination.takeIf { type == EntryType.TRANSFER },
                category.takeIf { type == EntryType.EXPENSE || type == EntryType.INCOME }, space.takeIf { type == EntryType.EXPENSE })
        }) { Text("Save") } },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
    )
}

@Composable
internal fun Choice(label: String, selected: String?, options: List<Pair<String, String>>, change: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }, enabled = options.isNotEmpty(), modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelSmall)
                Text(options.firstOrNull { it.first == selected }?.second ?: "Select", style = MaterialTheme.typography.bodyLarge)
            }
            Text("▾")

        }
        DropdownMenu(expanded, { expanded = false }) {
            options.forEach { (value, name) ->
                DropdownMenuItem(text = { Text(name) }, onClick = { change(value); expanded = false })
            }
        }
    }
}

internal fun String.displayLabel() = lowercase().replace('_', ' ').replaceFirstChar(Char::uppercase)

internal fun formatMoney(value: Long, currency: String): String =
    "$currency ${BigDecimal.valueOf(value, Currency.getInstance(currency).defaultFractionDigits).toPlainString()}"
