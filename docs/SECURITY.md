# Security and privacy

The source Android manifest declares no permissions, exposes the launcher activity and configures backup exclusions. The Android application ID differs from the legacy app. The app opens a private bundled SQLite database and has no authentication, analytics or networking integration. Inspect the merged manifest and test offline operation on a device once an APK builds.

The database is plaintext SQLite. App-private storage and backup exclusions limit ordinary access. Privileged device access and access through an unlocked app remain in scope. Secure storage and biometric interfaces define future integration boundaries. Android SQLCipher compatibility and native storage require runtime verification before selecting an encrypted implementation.

Ledger writes are mediated by the repository. Room parameter binding, foreign keys and immediate transactions protect persisted relationships and multi-step purchase updates. The UI reports generic write failures. Fresh host JVM Room tests cover persistence, concurrent approval and restart. Android device behavior still requires verification.

## Alpha 0.3 automation gate

The Android notification listener is declared disabled and non-exported, with the system binding permission on the service. The listener performs no notification reads, defines no posting callback and immediately requests unbinding if connected. The source manifest adds no app-level notification permission, and there is no permission request while live collection is disabled. Existing cloud, device transfer and legacy backup exclusions cover the database and preferences. The diagnostic Alpha 0.3 APK manifest was checked with AAPT2. Device behavior still needs verification. [Android listener API](https://developer.android.com/reference/android/service/notification/NotificationListenerService)

## Encrypted storage investigation

The Android builder uses Room KMP with a bundled SQLite driver. The current database is plaintext. The Android SQLCipher library documents the `SupportOpenHelperFactory` adapter. Room KMP documents its Android compatibility path when a support factory is configured and no driver is set. That makes SQLCipher a candidate for a device-backed spike. It does not verify interoperability with this project's pinned Room KMP version, its immediate transactions, or its current migration setup. [Room KMP](https://developer.android.com/kotlin/multiplatform/room) · [SQLCipher adapter](https://www.zetetic.net/sqlcipher/sqlcipher-for-android-migration/)

A migration spike should generate a random database key, wrap it with a non-exportable Android Keystore key, and export a stable SQLite snapshot into a separate encrypted file. Test that Room can reopen it with expected schema identity and version, correct row counts and financial totals, and working transaction and invalidation behavior. Close both files, verify reopening, and switch the live path only after those checks. Test interruption, absent or invalidated keys, and rollback. Preserve the original until successful migration is verified, and never replace a missing key or delete finance data as a fallback. Keystore protects key material. It does not encrypt an existing plaintext SQLite database by itself. [Android Keystore](https://developer.android.com/privacy-and-security/keystore)

Database encryption, biometric or credential locking, and live collection remain unverified and unavailable. Enable live notifications only after device-backed encryption, migration and data retention tests succeed.

## Alpha 0.3.1

Application lock, a privacy cover, secure window controls and portable encrypted backup export are integrated. Backup inspection uses read-only verification against a disposable in-memory database. Ledger encryption and backup replacement remain unavailable. [Threat model](THREAT_MODEL.md) · [Authentication](AUTHENTICATION.md) · [Backup and recovery](BACKUP_RECOVERY.md) · [Independent audit](development/SECURITY_AUDIT.md)
