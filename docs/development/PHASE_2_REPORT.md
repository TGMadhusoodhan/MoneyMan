# Phase 2 verification

The alpha baseline had an installable debug APK, 13 passing JVM tests, and an Android lint report with zero errors and 28 warnings. The source and index were checkpointed before branching to `feature/moneyman-v2-insights`.

| Work package | Owner and evidence |
|---|---|
| Architecture and integration | Lead integrated Insights with existing Room and Compose, and documented formulas and boundaries |
| Aggregation | Analytics subagent implemented portable totals, filters and equal-day comparisons. Standalone compiler and smoke checks passed |
| Statistical intelligence | Intelligence subagent implemented forecasts, recurrence, anomalies and recommendations. Synthetic backtest and timings recorded |
| Space analytics | Lead implemented Space metrics and commitment handling. QA independently tested conservation and recorded purchase deduplication |
| UI | UI subagent implemented the local Compose dashboard, charts, calendar, filters, drill-downs, and review actions. Source compilation passed |
| Performance and build | Architecture subagent independently inspected reactive streams and attempted the Gradle build |
| Financial integrity and privacy | Security subagent reviewed forecast commitments, data scope, cross-table invalidation, and app privacy |
| Independent QA | QA subagent added eight domain tests. Direct JVM run passed all 19 domain tests |

The mandatory fixture verifies 230,000 combined budget, 77,000 total expenses, 45,000 regular expenses, 32,000 Space expenses, and 153,000 remaining, all in minor units. The 50,000 transfer adds zero income and expenses.

The two existing Room persistence tests also passed when rerun against existing compiled Room artifacts. Full Gradle verification stopped at the sandbox daemon socket before project configuration. Kotlin and Compose compiled directly against cached dependencies. That source check does not regenerate Room or package an APK. Phase 2 lint and Android device testing remain pending.

## Host JVM measurements

| Synthetic rows | Aggregation median | Aggregation p95 | Forecast, recurrence, and anomalies median |
|---:|---:|---:|---:|
| 1,000 | 0.155 ms | 0.371 ms | 6 ms |
| 10,000 | 0.812 ms | 1.257 ms | 47 ms |
| 100,000 | 15.012 ms | 23.439 ms | 151 ms |

Aggregation used 20 warmups and 25 samples at each reported size. Intelligence used three warmups and five samples per size. Both tests prebuilt fixtures outside timed sections. Measurements exclude database access, app orchestration, and chart rendering.

## Open verification and limitations

- Cross-table Room flows can briefly represent different committed snapshots. Insights does not add a duplicate persistence layer.
- Structured recommendations use selected filters for category changes and the whole ledger for the current month budget forecast. Space lifetime analytics report lifetime actuals and current allocations.
- Recurrence reconciliation is exact-date and approximate-amount. The local UI does not generate future ledger transactions.
- Automated Android date, lifecycle, reactive repository, lint and device acceptance checks remain pending.
- Debug Room storage is plaintext and app-private. Commercial release requires verified encryption. The manifest permission model remains unmodified.
