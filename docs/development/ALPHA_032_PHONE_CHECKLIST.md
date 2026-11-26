# Alpha 0.3.2 phone verification

Use a disposable USD ledger with both budget modes and the documented synthetic fixture.

1. Install the signed update over Alpha 0.3.1 without uninstalling. Verify the expected accounts, budgets, Spaces, privacy and backup settings.
2. Enable app lock. Open **Automation inbox → Import statement**, select a local synthetic UTF-8 file, unlock if prompted, and return to the import screen.
3. Map the account, date, merchant, amount and sign. Change the delimiter or account during preview and verify stale rows cannot be staged. Check optional currency and status mapping, large text, keyboard layout, and scroll behavior.
4. Stage the file. Verify that ledger totals stay unchanged. Reimport the identical file and confirm zero additional pending candidates. Reopen it and verify the reusable mapping.
5. Link the duplicate $25 bank, wallet and statement candidates to the recorded purchase. Reject a changed-reference conflict. Approve the distinct $40 expense once and verify the required budget and account results.
6. Select eligible rows for bulk review. Verify a possible duplicate blocks the whole operation. Restart and verify import history and idempotent approvals.
7. Verify the live notification switch remains unavailable. Use the previous security checklist to smoke-test backup inspection and app lock.
