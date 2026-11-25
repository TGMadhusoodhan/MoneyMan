# Insights and forecasting

Period totals include income and expense entries. Transfers and opening balances never contribute to income or expenses. A Space expense contributes once to spending and to its Space and category breakdowns. All monetary values use integer minor units. The net is income minus expenses. Averages round half up, percentages truncate to basis points, and an undefined percentage keeps its absolute change. Presentation uses floating-point ratios only for drawing.

The reporting calendar uses the configured zone and first day of the week. Windows include the first date and exclude the end. Current presets include today. Custom ranges include the selected end date and cap at 3,660 days. Week and month comparisons use equal elapsed days, bounded by the shorter prior period. The comparison cards use current week and current month with the selected account, category, and Space filters.

The monthly forecast and allowance use the whole ledger. Ordinary spending uses the current completed-day rate after seven complete days and three distinct spending days. The prior 28-day rate is available with three spending days spanning the required history. When both rates qualify, the midpoint is the forecast and the separate projections form scenarios. These scenarios have no confidence percentage. Projections round down to a minor unit.

Actual Space spending is counted separately from ordinary spending. An unlinked, incomplete purchase estimate enters the monthly forecast when its Space ends in the remaining month. Other estimates remain visible under lifetime Space performance. A recorded purchase counts in actuals even if its checklist item is reopened. Archived Spaces keep historical spend and exclude pending estimates.

Known regular commitments are a floor for projected regular spending. Confirmed recurring candidates project future occurrences at the reviewed interval. Exactly dated future ledger rows with matching account, normalized merchant and similar amount consume one matching occurrence. A missed expected date is flagged and withheld from projections until supporting ledger history changes. Timing is approximate, including for monthly payments. Confirmation and interval corrections store decisions only.

Daily allowance is the nonnegative regular budget remaining after recorded regular spend and identified upcoming regular commitments, divided by remaining days including today. Allocated Space reservations lower the regular budget. Additional allocations raise the combined budget. This calculation concerns budget only.

Recurring candidates require at least three similarly sized, consistently timed charges from the same merchant and account. Unusual spending uses a rolling same-category and same-Space median and median absolute deviation. It describes changes in expense size. Seasonal and income-change models remain future work.

Synthetic forecast backtesting at a day-14 cutoff used three 30-day rising-spend windows. Mean absolute error was 3,520 minor units and maximum error was 4,080. No production history was used.
