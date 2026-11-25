# Security and privacy

The source Android manifest declares no permissions, exposes the launcher activity and configures backup exclusions. The Android application ID differs from the legacy app. The app opens a private bundled SQLite database and has no authentication, analytics or networking integration. Inspect the merged manifest and test offline operation on a device once an APK builds.

The database is plaintext SQLite. App-private storage and backup exclusions limit ordinary access. Privileged device access and access through an unlocked app remain in scope. Secure storage and biometric interfaces define future integration boundaries. Android SQLCipher compatibility and native storage require runtime verification before selecting an encrypted implementation.

Ledger writes are mediated by the repository. Room parameter binding, foreign keys and immediate transactions protect persisted relationships and multi-step purchase updates. The UI reports generic write failures. Persistence, concurrency and restart tests remain unverified until Gradle can run.
