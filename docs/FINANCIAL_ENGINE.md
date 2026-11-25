# Financial engine

The staged domain expects all ledger entries in one currency and all amounts in integer minor units. Decimal parsing uses the caller-supplied currency precision and rejects excess digits. Currency lookup and the single-currency invariant belong in application configuration and persistence, which are pending.

An opening balance is signed. Income credits the account. Expenses debit it. A transfer debits its source and credits its destination using the same entry ID. A negative credit-card balance represents debt. Transfers and opening balances contribute neither income nor expenses. Reports use a starting day inclusive and an ending day exclusive. Calendar and timezone conversion are pending.

Combined monthly budget equals the regular budget plus additional allocations. Remaining regular budget equals the regular budget less allocated reservations and expenses outside Spaces. Each Space's monthly remainder equals its allocation less actual spending, with an implicit zero allocation when there is no reservation for that month. Combined remaining equals combined budget less all expenses. The monthly caller supplies the month-filtered ledger entries and allocations. Space lifetime spending includes expenses outside the scheduled dates.
