# Database schema

Room schema version 1 declares accounts, categories, ledger entries, budgets, Spaces, Space items, monthly allocations and settings. Projects use the Android private database directory and a bundled SQLite driver. Room schema export is configured, but Gradle has yet to generate the schema JSON.

The ledger has a stable primary key, references its source account, and optionally references a destination account, category and Space. A composite Space/item foreign key checks Space membership for linked items. A unique nullable item index limits a purchase to one ledger entry. The repository checks the item, type and Space invariants before writing. Transfers use one ledger row and derive the source and destination changes from it.

Purchase completion, allocation validation and opening-balance uniqueness checks run inside SQLite immediate transactions. No destructive migration fallback is configured. The current schema has no Space category budget table.
