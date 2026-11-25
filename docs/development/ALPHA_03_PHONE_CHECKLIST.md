# Alpha 0.3 phone checklist

Use a disposable test profile with a USD ledger. The two fixture alerts are synthetic. Approval writes to that ledger.

1. Install the Alpha 0.3 debug APK over the earlier debug build using the same signer. Open Home and verify that existing accounts, transactions, budgets, Spaces, and Insights are still present.
2. Open **Automation inbox → Automation settings**. Read the notification-access disclosure. Confirm that the screen shows capture disabled and offers no permission request. Reopen the app and confirm that this state persists.
3. In the test ledger, create or select a checking account and choose it as the Chase sample mapping. Load the grocery examples. Confirm that candidates have the same USD 25 amount, Walmart merchant, and Groceries suggestion. Verify that the pending count updates.
4. Open the category picker. Open the keyboard, search for Groceries, clear the search, and scroll the list. Repeat in dark mode or with a larger font.
5. Review the first alert, confirm the matching-alert acknowledgment, and approve it. Verify one expense and the matching decrease in checking. Review the second alert and link it to the expense. Reopen the app and verify only one expense.
6. On a separate test ledger, reject the sample alerts. Verify that account, budget, Space, and Insights totals stay the same. Reloading the same events should add no pending alerts.
7. Try Space assignment and a planned purchase in another disposable ledger. Verify that the same approved entry appears once in the ledger and in Space reporting.
8. Once encrypted storage, recovery and migration are verified and the live capability is explicitly enabled for testing, verify Android onboarding and permission revocation. Send authorized sanitized alerts, test source allowlisting and disabling, and verify disabled automation does not read or retain additional alerts. The current build gates off this step.
