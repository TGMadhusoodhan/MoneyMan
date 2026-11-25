# Duplicate prevention

Candidate identity uses a SHA-256 fingerprint of the synthetic source and event ID, protected by a unique index. Repeated delivery resolves to the existing candidate, even following rejection or expiry.

Possible candidate duplicates match currency, amount, type, canonical merchant, and a 15-minute window. Possible manual matches use amount, type and adjacent ledger dates, then compare normalized transaction titles. A review compares account, title, amount and date for links. Matching is heuristic and may miss renamed merchants or alerts outside the window.

Approval checks for conflicts again inside the writer transaction. A reviewed pending match and an explicit override for a different recorded purchase are distinct decisions. If a pending match has been posted in the meantime, approval requires a new decision or linking. A deterministic ledger ID and terminal candidate state make repeated approval idempotent.
