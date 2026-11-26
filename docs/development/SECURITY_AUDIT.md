# Alpha 0.3.1 security audit

Independent static review of `AppLock.kt`, `BackupCodec.kt`, `BackupController.kt`, `SnapshotFormat.kt`, `VerifyBackup.kt`, `AndroidLedgerKeyStore.kt`, the Android manifest, and their call sites. Reviewed source with `rg` and `cat`. Android authentication, screenshot behavior, provider interoperability, and memory use were outside the evidence available in this review.

## Findings

| Severity | Affected code | Observation | Remediation |
| --- | --- | --- | --- |
| High before live restore | `VerifyBackup.kt` | Scratch Room verifies schema, foreign keys, SQLite integrity, and some ledger semantics. Repository constraints on monthly reservations, total Space allocations, purchase linkage, category types, and settings can still be violated. | Keep verification read-only. Reuse application invariant validators in a transactional restore path before allowing a backup to replace or modify live data. |
| High if claiming snapshot protection | `AppLock.kt`, `MainActivity.kt` | The pause observer emits a lock state. Rendering that state does not provide an Android window capture guarantee. | Apply window-level secure capture policy before rendering data, including controlled dialogs where necessary. Verify recent-task thumbnails, screenshots, and screen recordings on supported Android versions. |
| Medium | `BackupController.kt` | Export and inspection methods accept passphrases directly. Fresh system authentication is a responsibility of the activity integration. A picker callback can outlive the originating authorization screen. | Authorize at the operation boundary and define when in-flight consent expires. Clear pending actions on cancellation and stale picker results. Test that cancelling or locking does not accidentally continue a new operation. |
| Medium | `SnapshotFormat.kt`, `BackupController.kt`, `VerifyBackup.kt` | A 32 MiB authenticated payload can coexist with encrypted buffers, decoded row objects, and an entire scratch database. The byte and row caps do not cap aggregate heap consumption. | Verify limits on a low-memory device. Use bounded streaming for parsing and batched validation or lower caps to demonstrated safe values. |
| Medium | `AndroidLedgerKeyStore.kt`, `AndroidLedger.kt` | The key wrapper is preparatory. The live Room builder still uses bundled SQLite. Disk protection for the database is limited to Android storage and app isolation. A crash after generating an alias but before committing wrapped metadata blocks subsequent initialization by design. | Keep encryption status explicit. Before activating encryption, verify driver, migration, restart, interruption, missing/invalidation behavior, and recovery without replacing an existing ledger or key. |
| Low | `BackupCodec.kt` | Encryption accepts a one-character passphrase. PBKDF2 raises the cost of guessing, but the portable file remains subject to offline guessing. | Apply strength guidance and reasonable minimum length at export entry, while permitting verification of compatible existing files. |

## Verified source properties

- The portable backup envelope uses AES-GCM with a fresh random salt and nonce, PBKDF2-HMAC-SHA256, a fixed iteration count, and authenticated version and length fields. Plaintext reaches the parser after tag authentication.
- The backup verifier uses fixed table and column specifications and binds cell values. Verification uses a disposable in-memory database.
- The source manifest disables platform backup and references cloud and device-transfer exclusions. The notification listener is disabled in the manifest and guarded by the platform binding permission.
- The app lock starts locked when policy is enabled, keeps its authenticated session in memory, clears pending authentication on screen-off, and delegates credential verification to Android. It controls UI authorization. The ledger key wrapper uses a separate Android Keystore alias.

## Integration follow-up

| ID | Severity | Preconditions and impact | Status |
|---|---|---|---|
| MM-031-01 | High for live restore | A structurally valid payload could violate ledger rules and corrupt balances if applied | Remediated for this build by keeping inspection read-only. Added explicit budget, allocation, linked-purchase and settings checks. Full replacement remains blocked. |
| MM-031-02 | High for capture claims | A stopped activity or transition could leak a snapshot if only Compose visibility were used | Window protection runs before rendering and during pause. API 33+ disables Recents screenshots explicitly. Physical verification pending. |
| MM-031-03 | Medium | A backup operation could start without fresh device authentication if exposed as an ordinary settings action | UI requires system authentication before opening the backup picker or passphrase prompt. The controller owns encrypted picker state for the current activity. Cancellation and lifecycle behavior remain pending on-device verification. |
| MM-031-04 | Medium | Large authenticated snapshots can put pressure on the heap due to overlapping buffers and in-memory verification | Envelope, row, and cell limits enforced. Representative low-memory device testing pending. |
| MM-031-05 | Medium | The active Room database can be read after compromise of app storage | Plaintext status is shown in settings. Encrypted migration and verified Keystore activation remain release blockers. |
| MM-031-06 | Low | A weak export passphrase is exposed to offline guessing | Export UI requires a repeated passphrase of at least 12 characters. Imported files retain compatibility with their original passphrase. |

## Alpha 0.3.2 import review

An independent reviewer found that delayed previews could use a newer account selection, a stored bank reference did not participate in matching, and CSV transfers or reversals could inflate cash flow if treated as ordinary income and expenses. The importer now binds preview results to the chosen file, delimiter, account, currency and mapping. Room checks reference conflicts inside its writer transaction and limits statement links to the selected statement account. The parser excludes known transfer, repayment, reversal and pending labels and supports an explicit settled-status column. Ambiguous bank descriptions still require human review. Device and overlapping real-export tests remain pending.

The listener remains disabled and unbinds without retrieving notification contents. Raw statements remain in controller memory until the file is closed or the activity is destroyed. A generation check prevents a cleared read from publishing late results.

## Alpha 0.3.2.1 independent review

- **MM-0321-01 · High before active restore.** The previously public snapshot writer could accept an empty live Room instance. It is now internal and the Android call path supplies only a disposable in-memory instance. The host populated-destination regression passed.
- **MM-0321-02 · High before active restore.** Additional account, category, title, timestamp, budget overflow and automation constraints were missing. Staging now rejects those inputs inside the copy transaction. Terminal candidates may have a null entry link after ordinary ledger deletion.
- **MM-0321-03 · High before any live switch.** The verified marker is insufficient to prove current file or key availability. A future opener must reauthenticate the target and fail closed if it cannot reopen. No production selector is wired.
- **MM-0321-04 · Medium.** The key wrapper returns a caller-owned array that a lazy SQLCipher factory may retain. Its lifecycle documentation now requires clearing after the last consumer releases it. Actual Android key and factory ownership still require the test run.

The independent source review located no path from live notification handling to a parser. The key fixture uses an isolated alias and directory. SQLCipher belongs only to the instrumentation configuration. The device and native activation gate remains open.
