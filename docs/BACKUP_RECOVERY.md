# Backup and recovery

Open **Settings → Security & privacy**. Export requires Android authentication and a passphrase confirmed twice. Choose the destination with Android's document picker. The app uses a single Room read transaction and keeps the logical plaintext snapshot in memory.

The .moneyman v1 envelope has an eight-byte magic, version, cipher and KDF identifiers, rounds, payload size, 16-byte random salt, and 12-byte random nonce. It uses AES-256-GCM, a 16-byte tag, and PBKDF2-HMAC-SHA256 with 600,000 rounds. The header is authenticated. The payload cap is 32 MiB, the logical format applies a row cap of 250,000, and individual cells are capped at 1 MiB. The format uses Android platform cryptography and supports portable passphrases.

The logical snapshot carries all 11 Room tables, including ledger records, Spaces, allocations, categories, budgets, ledger settings, and automation metadata. Device keys, lock session and policy, privacy preferences, backup history and Insights review preferences are excluded. The app reopens the encrypted buffer before export and reads back the provider output before reporting success. A provider can retain an incomplete encrypted file if the write fails or is cancelled.

To inspect a file, choose **Open backup for validation**, authenticate, and enter its passphrase. The app verifies the content before constructing a disposable in-memory database. It checks schema structure, relationships, and selected financial invariants and shows record counts. Active ledger replacement is disabled until encrypted storage and crash-safe replacement are verified.

Passphrases cannot be recovered by MoneyMan. Keep a separate record of the passphrase and verify the exported file on a compatible build. Lost Keystore material must never cause a silent reset. Recovery of an active encrypted ledger requires the future replacement workflow.

Alpha 0.3.2.1 shares one atomic staging routine between Android inspection and host recovery tests. It accepts the schema-v2 format from Alpha 0.3.1 and Alpha 0.3.2, checks all tables and preserves candidate metadata and import history. The Android inspection destination is in-memory. The app still has no active encrypted replacement operation.
