package moneyman.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import kotlin.math.roundToInt
import moneyman.data.AccountRow
import moneyman.data.CategoryRow
import moneyman.data.EntryRow
import moneyman.data.SpaceRow

internal enum class InsightPeriod(val label: String) {
    TODAY("Today"),
    CURRENT_WEEK("This week"),
    CURRENT_MONTH("This month"),
    PREVIOUS_MONTH("Last month"),
    LAST_THREE_MONTHS("Last three months"),
    LAST_SIX_MONTHS("Last six months"),
    CURRENT_YEAR("This year"),
    CUSTOM("Custom dates"),
}

internal data class InsightsControls(
    val period: InsightPeriod = InsightPeriod.CURRENT_MONTH,
    val start: LocalDate? = null,
    val end: LocalDate? = null,
    val account: String? = null,
    val category: String? = null,
    val space: String? = null,
)

internal data class InsightDay(val date: LocalDate, val expenseMinor: Long, val cumulativeMinor: Long, val amountLabel: String)
internal data class InsightCategory(val id: String?, val name: String, val amountLabel: String, val shareLabel: String, val shareFraction: Float)
internal data class InsightAction(val label: String, val run: () -> Unit)
internal data class InsightRow(
    val title: String,
    val value: String? = null,
    val description: String? = null,
    val actions: List<InsightAction> = emptyList(),
)
internal data class InsightSection(val title: String, val rows: List<InsightRow>, val empty: String? = null)
internal data class InsightDrilldown(val title: String, val entries: List<EntryRow>)

private sealed interface DrilldownSelection {
    data class Day(val date: LocalDate) : DrilldownSelection
    data class Category(val id: String?) : DrilldownSelection
}

internal data class InsightsUiModel(
    val periodLabel: String,
    val summary: List<Pair<String, String>>,
    val days: List<InsightDay>,
    val categories: List<InsightCategory>,
    val sections: List<InsightSection>,
    val hasTransactions: Boolean,
    val weekStart: Int,
)

@Composable
internal fun InsightsScreen(
    model: InsightsUiModel?,
    controls: InsightsControls,
    onControlsChange: (InsightsControls) -> Unit,
    accounts: List<AccountRow>,
    categories: List<CategoryRow>,
    spaces: List<SpaceRow>,
    today: LocalDate,
    currency: String,
    onDay: (LocalDate) -> InsightDrilldown,
    onCategory: (String?) -> InsightDrilldown,
    error: String? = null,
) {
    var selection by remember(controls) { mutableStateOf<DrilldownSelection?>(null) }
    var openReport by rememberSaveable { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (model != null && error == null) InsightSummary(model)
        InsightsFilters(controls, onControlsChange, accounts, categories, spaces, today)
        when {
            error != null -> Panel { Text(error, color = MaterialTheme.colorScheme.error) }
            model == null -> Panel {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    Text("Loading insights")
                }
            }
            else -> {
                if (!model.hasTransactions) {
                    Panel { Text("No income or expenses match these filters.") }
                }
                if (model.hasTransactions && model.days.any { it.expenseMinor > 0 }) {
                    SpendingTrend(model.days) { selection = DrilldownSelection.Day(it) }
                    if (model.categories.isNotEmpty()) {
                        CategoryBreakdown(model.categories) { selection = DrilldownSelection.Category(it) }
                    }
                }
                if (model.days.isNotEmpty()) {
                    SpendingCalendar(model.days, model.weekStart) { selection = DrilldownSelection.Day(it) }
                }
                if (model.sections.isNotEmpty()) Text("Explore reports", style = MaterialTheme.typography.titleLarge)
                model.sections.forEach { section ->
                    InsightDetailSection(section, openReport == section.title) {
                        openReport = if (openReport == section.title) null else section.title
                    }
                }
            }
        }
    }
    val drilldown = when (val selected = selection) {
        is DrilldownSelection.Day -> onDay(selected.date)
        is DrilldownSelection.Category -> onCategory(selected.id)
        null -> null
    }
    if (drilldown != null) {
        InsightsTransactions(drilldown, accounts.associate { it.id to it.name }, currency) { selection = null }
    }
}

@Composable
private fun InsightsFilters(
    controls: InsightsControls,
    update: (InsightsControls) -> Unit,
    accounts: List<AccountRow>,
    categories: List<CategoryRow>,
    spaces: List<SpaceRow>,
    today: LocalDate,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val active = listOfNotNull(controls.account, controls.category, controls.space).size
    Panel {
        Choice("Reporting period", controls.period.name, InsightPeriod.entries.map { it.name to it.label }) {
            val period = InsightPeriod.valueOf(it)
            update(if (period == InsightPeriod.CUSTOM) {
                controls.copy(period = period, start = controls.start ?: today.withDayOfMonth(1), end = controls.end ?: today)
            } else controls.copy(period = period))
        }
        if (controls.period == InsightPeriod.CUSTOM) {
            CalendarField("Start date", controls.start?.toString().orEmpty(), today) {
                val start = LocalDate.parse(it)
                update(controls.copy(start = start, end = maxOf(start, controls.end ?: today)))
            }
            CalendarField("End date", controls.end?.toString().orEmpty(), today) {
                val end = LocalDate.parse(it)
                update(controls.copy(end = end, start = minOf(end, controls.start ?: today)))
            }
        }
        TextButton(onClick = { expanded = !expanded }) {
            Text(if (expanded) "Hide filters" else if (active > 0) "Filters ($active active)" else "Filter by account, category, or Space")
        }
        if (expanded) {
            Choice("Account", controls.account.orEmpty(), listOf("" to "All accounts") + accounts.map { it.id to it.name }) {
                update(controls.copy(account = it.ifBlank { null }))
            }
            CategoryPicker(controls.category, categories.map { it.id to it.name }, "All categories") {
                update(controls.copy(category = it))
            }
            Choice("Space", controls.space.orEmpty(), listOf("" to "All Spaces") + spaces.map { it.id to it.name }) {
                update(controls.copy(space = it.ifBlank { null }))
            }
            if (active > 0) TextButton(onClick = { update(controls.copy(account = null, category = null, space = null)) }) {
                Text("Clear filters")
            }
        }
    }
}

@Composable
private fun InsightSummary(model: InsightsUiModel) {
    val color = MaterialTheme.colorScheme
    var details by rememberSaveable { mutableStateOf(false) }
    Surface(
        color = color.secondaryContainer,
        contentColor = color.onSecondaryContainer,
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(model.periodLabel, style = MaterialTheme.typography.labelLarge)
            val net = model.summary.firstOrNull { it.first.equals("Net cash flow", ignoreCase = true) }
            if (net != null) {
                Text(net.first, style = MaterialTheme.typography.bodyMedium)
                Text(net.second, style = MaterialTheme.typography.headlineLarge)
                HorizontalDivider(color = color.onSecondaryContainer.copy(alpha = 0.18f))
            }
            for ((label, amount) in model.summary) {
                if (label == net?.first || (!details && label !in listOf("Income", "Expenses"))) continue
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text(amount, style = MaterialTheme.typography.titleMedium)
                }
            }
            TextButton(onClick = { details = !details }) {
                Text(if (details) "Hide breakdown" else "Show full breakdown")
            }
        }
    }
}

@Composable
private fun SpendingTrend(days: List<InsightDay>, select: (LocalDate) -> Unit) {
    val max = days.maxOf { it.cumulativeMinor }.coerceAtLeast(1)
    val lineColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val latestSelect by rememberUpdatedState(select)
    Panel {
        Text("Cumulative spending", style = MaterialTheme.typography.titleMedium)
        Canvas(
            Modifier.fillMaxWidth().height(140.dp).semantics {
                contentDescription = "Cumulative spending chart. Use the spending calendar to open transactions by day."
            }.pointerInput(days) {
                detectTapGestures {
                    val index = (it.x / size.width * days.lastIndex).roundToInt().coerceIn(days.indices)
                    latestSelect(days[index].date)
                }
            },
        ) {
            val pad = 3.dp.toPx()
            val width = size.width - pad * 2
            val height = size.height - pad * 2
            for (line in 0..3) {
                val y = pad + (height * line / 3f)
                drawLine(gridColor, Offset(pad, y), Offset(size.width - pad, y))
            }
            if (days.size == 1) {
                drawCircle(lineColor, radius = pad, center = Offset(size.width / 2, pad))
            } else {
                val path = Path()
                days.forEachIndexed { index, day ->
                    val x = pad + width * index / days.lastIndex
                    val y = pad + height * (1f - (day.cumulativeMinor.toDouble() / max).toFloat())
                    if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, color = lineColor, style = Stroke(width = 2.dp.toPx()))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(shortDate(days.first().date), style = MaterialTheme.typography.labelMedium)
            if (days.size > 1) Text(shortDate(days.last().date), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun CategoryBreakdown(categories: List<InsightCategory>, select: (String?) -> Unit) {
    var shown by remember(categories) { mutableIntStateOf(8) }
    Panel {
        Text("Spending by category", style = MaterialTheme.typography.titleMedium)
        for (category in categories.take(shown)) {
            Column(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                    .clickable(onClickLabel = "View transactions") { select(category.id) }
                    .padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(category.name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Text(category.amountLabel, style = MaterialTheme.typography.labelLarge)
                    Text(category.shareLabel, style = MaterialTheme.typography.labelLarge)
                }
                LinearProgressIndicator(
                    progress = { category.shareFraction.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(4.dp),
                )
            }
        }
        if (shown < categories.size) {
            TextButton(onClick = { shown += 8 }) { Text("Show more categories") }
        }
    }
}

@Composable
private fun SpendingCalendar(days: List<InsightDay>, weekStart: Int, select: (LocalDate) -> Unit) {
    val months = remember(days) { days.groupBy { YearMonth.from(it.date) }.entries.toList() }
    val intensityPeak = remember(days) { days.maxOf { it.expenseMinor }.coerceAtLeast(1) }
    var allMonths by rememberSaveable { mutableStateOf(false) }
    val latestMonth = months.last()
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Spending calendar", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (months.size > 1) {
                TextButton(onClick = { allMonths = !allMonths }) {
                    Text(if (allMonths) "Latest month" else "All months")
                }
            }
        }
        if (allMonths && months.size > 1) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val calendarWidth = maxWidth.coerceAtMost(420.dp)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(months, key = { it.key.toString() }) { (month, activity) ->
                        CalendarMonth(month, activity, weekStart, intensityPeak, select, Modifier.width(calendarWidth))
                    }
                }
            }
            Text("Swipe to see all months", style = MaterialTheme.typography.labelMedium)
        } else {
            CalendarMonth(latestMonth.key, latestMonth.value, weekStart, intensityPeak, select, Modifier.fillMaxWidth())
        }
        Text("Outlined days had no spending. Stronger color marks higher spending.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun CalendarMonth(
    month: YearMonth,
    days: List<InsightDay>,
    weekStart: Int,
    peak: Long,
    select: (LocalDate) -> Unit,
    modifier: Modifier,
) {
    val byDate = remember(days) { days.associateBy { it.date } }
    val offset = Math.floorMod(month.atDay(1).dayOfWeek.value - weekStart, 7)
    val weeks = (offset + month.lengthOfMonth() + 6) / 7
    val locale = java.util.Locale.getDefault()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(month.format(DateTimeFormatter.ofPattern("MMMM yyyy")), style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            repeat(7) { column ->
                val day = DayOfWeek.of(Math.floorMod(weekStart - 1 + column, 7) + 1)
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(day.getDisplayName(TextStyle.NARROW, locale), style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.semantics { contentDescription = day.getDisplayName(TextStyle.FULL, locale) })
                }
            }
        }
        repeat(weeks) { week ->
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                repeat(7) { column ->
                    val day = week * 7 + column - offset + 1
                    val value = if (day in 1..month.lengthOfMonth()) byDate[month.atDay(day)] else null
                    val slot = Modifier.weight(1f).heightIn(min = 48.dp)
                    if (value == null) {
                        Spacer(slot)
                    } else {
                        HeatCell(value, peak, select, slot)
                    }
                }
            }
        }
    }
}

@Composable
private fun HeatCell(value: InsightDay, peak: Long, select: (LocalDate) -> Unit, modifier: Modifier) {
    val color = MaterialTheme.colorScheme
    val level = when {
        value.expenseMinor <= 0 -> 0
        value.expenseMinor.toDouble() / peak <= 0.25 -> 1
        value.expenseMinor.toDouble() / peak <= 0.60 -> 2
        else -> 3
    }
    val label = if (level == 0) "No spending" else value.amountLabel
    val shape = RoundedCornerShape(6.dp)
    Surface(
        onClick = { select(value.date) },
        modifier = modifier.semantics { contentDescription = "${longDate(value.date)}, $label" },
        shape = shape,
        border = if (level == 0) androidx.compose.foundation.BorderStroke(1.dp, color.outlineVariant) else null,
        color = when (level) {
            0 -> color.surface
            1 -> lerp(color.surface, color.primary, 0.18f)
            2 -> lerp(color.surface, color.primary, 0.36f)
            else -> color.primary
        },
        contentColor = if (level == 3) color.onPrimary else color.onSurface,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(value.date.dayOfMonth.toString(), style = MaterialTheme.typography.labelMedium,
                fontWeight = if (level > 0) FontWeight.Bold else FontWeight.Normal)
        }
    }
}

@Composable
private fun InsightDetailSection(section: InsightSection, expanded: Boolean, toggle: () -> Unit) {
    if (section.rows.isEmpty() && section.empty == null) return
    var shown by remember(section.title) { mutableIntStateOf(8) }
    Panel {
        Row(Modifier.fillMaxWidth().clickable(onClickLabel = if (expanded) "Collapse report" else "Expand report",
            onClick = toggle).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(section.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(if (expanded) "−" else "+", color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.titleLarge)
        }
        if (!expanded) return@Panel
        if (section.rows.isEmpty()) section.empty?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        for ((index, row) in section.rows.take(shown).withIndex()) {
            if (index > 0) HorizontalDivider()
            Text(row.title, style = MaterialTheme.typography.titleSmall)
            row.value?.let {
                Text(it, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
            row.description?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (row.actions.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(row.actions) { action -> TextButton(onClick = action.run) { Text(action.label) } }
                }
            }
        }
        if (shown < section.rows.size) {
            TextButton(onClick = { shown += 8 }) { Text("Show more") }
        }
    }
}

@Composable
private fun InsightsTransactions(
    drilldown: InsightDrilldown,
    accounts: Map<String, String>,
    currency: String,
    close: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text(drilldown.title) },
        text = {
            if (drilldown.entries.isEmpty()) {
                Text("No matching transactions.")
            } else {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                    items(drilldown.entries, key = { it.id }) { entry ->
                        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(entry.title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                Text(formatMoney(entry.amount, currency), style = MaterialTheme.typography.labelLarge)
                            }
                            val date = shortDate(LocalDate.ofEpochDay(entry.day.toLong()))
                            val details = listOfNotNull(date, accounts[entry.account]).joinToString(" · ")
                            Text(details, style = MaterialTheme.typography.bodySmall)
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("Done") } },
    )
}

private fun shortDate(date: LocalDate): String = date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT))
private fun longDate(date: LocalDate): String = date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL))
