# Legacy Hive migration

The legacy Flutter app opens three Hive boxes. Transactions use adapter type 0 with fields 0 ID, 1 title, 2 amount as double, 3 date, and 4 tag. Todos use adapter type 1 with fields 0 ID, 1 title, and 2 completion state. The settings box stores the monthly budget as a double under monthlyBudget. The legacy UI displays INR, but entries lack a currency field.

A future import should read a snapshot, ask the user to confirm the ledger currency and historical date conversion, and preview rounded amounts, invalid records and totals. Retain source identity and Hive keys so an import can be retried without duplication. Import expenses into a user-selected account, map tags to categories and preserve todos separately. Perform writes in one transaction and retain the original snapshot. Import is pending.
