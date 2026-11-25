# MoneyMan 2.0 architecture

The Android alpha lives in `v2/`. The original Flutter project remains at the repository root.

| Module | Responsibility |
|---|---|
| `domain` | Entries, money, budgets, Space plans, and portable offline Insights calculations |
| `data` | Room KMP entities and DAO, authoritative ledger and repositories |
| `app` | Material 3 Compose screens, Koin setup, reporting calendar, and reactive Insights presentation model |

Insights subscribes to the existing ledger snapshot and Room planning flows while its screen is visible. The model calculates on the default dispatcher and provides chart labels and transaction drill-downs to Compose. It uses the same monthly budget function as Home and Budgets. Calculations use recorded ledger entries, and drill-downs resolve to those same entries. There is no Insights table, financial cache, or network service. Review decisions persist in app-private preferences under hashed identifiers.

The reporting calendar converts to local epoch-day boundaries in the user's time zone. Insights refreshes the reporting day when left open across midnight. Independent Room flows can emit transitional snapshots when related tables change. The UI can briefly show unavailable results until those flows converge.

Alpha 0.3 adds a pure Kotlin fixture parser and merchant intelligence, Room candidate storage, and the Compose Automation Inbox. The listener is disabled. Only explicitly approved or linked candidates affect the ledger.

Alpha 0.3.1 keeps app authorization in the Android activity. The data module exports a transactionally consistent logical Room snapshot. The app owns the portable envelope and document-provider workflow. Backup inspection opens an in-memory verifier independent of the active database.
