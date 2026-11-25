package moneyman.app

import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneId
import java.util.Currency
import java.util.UUID
import moneyman.data.AllocationRow
import moneyman.data.BudgetRow
import moneyman.data.SettingsRow
import moneyman.data.SpaceRow
import moneyman.domain.*

internal fun newId(): String = UUID.randomUUID().toString()
internal fun epochDay(date: LocalDate): Int = Math.toIntExact(date.toEpochDay())
internal fun today(settings: SettingsRow): LocalDate = LocalDate.now(ZoneId.of(settings.reportingZone))
internal fun minor(value: String, currency: String): Long =
    parseMinorUnits(value, Currency.getInstance(currency).defaultFractionDigits)
internal fun decimal(value: Long, currency: String): String =
    BigDecimal.valueOf(value, Currency.getInstance(currency).defaultFractionDigits).toPlainString()

internal data class PlanningOverview(
    val month: LocalDate,
    val week: LocalDate,
    val summary: BudgetSummary,
    val configuredMonthly: Long?,
    val configuredWeekly: Long?,
    val weeklyExpenses: Long,
    val spaces: Map<String, SpaceSpending>,
)

internal fun planningOverview(
    screen: LedgerScreen,
    spaces: List<SpaceRow>,
    budgets: List<BudgetRow>,
    allocations: List<AllocationRow>,
): PlanningOverview? = runCatching {
    val date = today(screen.settings)
    val month = date.withDayOfMonth(1)
    val week = date.minusDays(((date.dayOfWeek.value - screen.settings.weekStart + 7) % 7).toLong())
    val entries = screen.entries.map { it.toDomain() }
    val monthly = budgets.firstOrNull { it.period == "MONTH" && it.startDay == epochDay(month) }?.amount
    val weekly = budgets.firstOrNull { it.period == "WEEK" && it.startDay == epochDay(week) }?.amount
    val spaceModes = spaces.associate { it.id to BudgetMode.valueOf(it.mode) }
    val currentAllocations = allocations.filter { it.monthStart == epochDay(month) }.mapNotNull {
        val mode = spaceModes[it.spaceId] ?: return@mapNotNull null
        Allocation(it.spaceId, it.amount, mode)
    }
    val monthEntries = entries.filter { it.day >= epochDay(month) && it.day < epochDay(month.plusMonths(1)) }
    PlanningOverview(
        month, week, monthlyBudget(monthly ?: 0, currentAllocations, monthEntries), monthly, weekly,
        report(entries, epochDay(week), epochDay(week.plusWeeks(1))).expenses,
        spaces.associate { row ->
            row.id to spaceSpending(SpacePlan(row.id, row.name, row.totalBudget), entries)
        },
    )
}.getOrNull()
