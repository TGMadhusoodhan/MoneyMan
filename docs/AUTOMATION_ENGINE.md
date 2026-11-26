# Transaction automation

Alpha 0.3 processes synthetic events only. On Home, open **Automation inbox**. With a USD ledger, load the two synthetic grocery alerts. Configure sample source accounts under **Automation settings** or select an account during review. Confirming a synthetic alert creates a real row in the local test ledger, so use a test ledger to try approval.

The parser verifies the source and grammar before producing normalized minor-unit values. The app suggests a merchant, category, and account. Room stores candidates. Approval uses the authoritative ledger and runs in a single writer transaction. Regular and Space spending, balances, budget reports and Insights observe that ledger.

Review supports editing the title, choosing an account and category, selecting an optional Space and linking an unrecorded planned purchase. A matching ledger transaction can be linked during review. Bulk rejection requires confirmation. Candidates with potential matches require deliberate acknowledgment. Acknowledging another pending alert does not authorize a separate charge after that alert posts.

| State | Result |
|---|---|
| Needs review | Await explicit approval, link, rejection or expiry |
| Possible duplicate | Show the matching evidence in review |
| Confirmed | Owns one ledger entry |
| Linked | Points to an existing ledger entry |
| Rejected or expired | Financial content is cleared and the fingerprint is retained |

A posted entry may be edited through ordinary ledger operations. Deleting it clears the candidate link and leaves the candidate closed. Pending alerts expire after 30 days on application startup. Closed fingerprints prevent the same alert from reappearing.

The synthetic button uses stable event IDs. Loading the same pair again exercises exact deduplication. Content from real Android notifications is inaccessible in this build. Amount and currency follow the accepted parser result.

## Alpha 0.3.2 statements

CSV and TSV rows use the same candidate inbox and ledger approval rules. The new synthetic wallet profiles and statement matching use date-appropriate evidence before allowing a post. [Statement workflow](STATEMENT_IMPORT.md)
