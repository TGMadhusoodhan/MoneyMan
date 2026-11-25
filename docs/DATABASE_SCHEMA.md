# Database schema

Room schema version 1 declares accounts, categories, ledger entries, budgets, Spaces, Space items, monthly allocations and settings. Projects use the Android private database directory and a bundled SQLite driver. Room schema export is configured, but Gradle has yet to generate the schema JSON.

The ledger has a stable primary key, references its source account, and optionally references a destination account, category and Space. A composite Space/item foreign key checks Space membership for linked items. A unique nullable item index limits a purchase to one ledger entry. The repository checks the item, type and Space invariants before writing. Transfers use one ledger row and derive the source and destination changes from it.

Purchase completion, allocation validation and opening-balance uniqueness checks run inside SQLite immediate transactions. No destructive migration fallback is configured. The current schema has no Space category budget table.

## Version 2

The additive Room 1 → 2 migration creates `automation_candidates`, `automation_merchant_rules`, and `automation_account_mappings` and indexes ledger matches by amount, type and day. The candidate fingerprint is unique. Ledger links are foreign keys with set-null deletion. Category and account rules use foreign keys. Approvals and optional remembered categories are written atomically. Schema exports are in `v2/data/schemas`.

The Alpha 0.3.1 snapshot reads all 11 tables under one Room read transaction. The Room schema remains at version 2. Inspection validates a decoded payload against a disposable in-memory Room schema before reporting a preview.
