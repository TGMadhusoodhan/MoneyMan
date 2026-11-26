# Encrypted ledger migration

Alpha 0.3.1 leaves the existing version-2 database in place. No migration into encrypted storage is activated. Database encryption requires a compatible driver and Android verification.

The future migration needs a writer gate and a consistent source snapshot that includes WAL state. Produce an encrypted staging file, verify the database key, schema identity, rows, relationships, budget and transfer totals, and close and reopen the encrypted copy. Commit the replacement only after those checks. A durable state record must allow a restart to distinguish preparation, validation, and replacement. The original remains the rollback source until the replacement survives normal startup.

Verify failures at each boundary with disposable fixtures. Missing or invalidated keys require recovery so they must never replace a valid key. File deletion on flash storage cannot guarantee physical erasure of old data. Exclude the database, temporary files, and state metadata from device transfer and cloud backup.

Alpha 0.3.2.1 adds the host-verified marker protocol. It advances through preparation, copying, validation, readiness, selection and verification. Staging is checked twice before selection and reopened after selection. Recovery never selects a plaintext fallback. A platform adapter must supply cross-process writer exclusion, durable marker replacement, actual encrypted copy and key checks.
