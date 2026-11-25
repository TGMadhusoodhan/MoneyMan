# Known issues

- The sandbox blocks Gradle daemon startup. Dependency resolution and Android build verification remain pending.
- Balances reject overflow at each intermediate step. The persistence layer must supply a deterministic ledger ordering.
- Monthly budget and period reports require caller-filtered data or explicit boundaries. Calendar settings and database-level validation are pending.
- The expanded Compose screens await a fresh APK and device verification. Encryption and Space category-specific budgets remain pending.

## Phase 2

- Phase 2 APK assembly, lint and physical-device verification still require a host Gradle run. Earlier alpha artifacts are available.
- Room input streams may transiently disagree after related rows are updated. Analytics recomputes on subsequent emissions.
- Forecast timing and reconciliation use approximate recurring schedules. Pending estimates without a Space end date remain visible in lifetime projections.
- Room encryption remains a commercial-release blocker.
