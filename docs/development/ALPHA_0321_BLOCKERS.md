# Alpha 0.3.2.1 blocker resolution

Baseline `9162668` is preserved. The app ID is `com.moneyman.alpha`. The Android notification listener remains disabled. Experiments use disposable ledgers and local instrumentation only.

| Blocker | Status | Root cause and evidence |
|---|---|---|
| A · Standard Gradle and lint | **BLOCKED** | The default Gradle home is read-only in this session. Using the cached distribution with a writable temporary home, one worker, and in-process Kotlin still fails at Gradle's daemon TCP socket before project configuration. Scoped escalation was rejected by the session approval policy. Direct Kotlin, Room KSP, JUnit and SDK packaging ran separately. |
| B · SQLCipher compatibility | **PARTIALLY RESOLVED** | The repository now contains a test-only Room 2 compatibility probe. No vendor AAR or suitable device is available here. Maven Central failed DNS resolution. SDK 35 is installed. Actual artifact metadata, native loading, WAL and 16 KB execution remain unverified. |
| C · Device key activation | **PARTIALLY RESOLVED** | The wrapper supports isolated fixture directories and Keystore aliases. Android tests cover reopening, missing alias and existing sidecars. Actual Android execution and integration into the live database opener await the isolated cipher result. |
| D · Encrypted migration | **PARTIALLY RESOLVED** | Host tests cover the proposed durable phases, interruption at every marker, wrong or missing keys, validation failures and original retention. A real file adapter, encrypted copy and active selection require the verified device driver. |
| E · Full backup restore | **PARTIALLY RESOLVED** | The logical snapshot copies all 11 schema-v2 tables into an empty database in a single transaction. Host tests verify reopen and rollback. Android's existing preview uses an in-memory destination. Authenticated persistent replacement remains blocked until encrypted staging and recovery are proven. |

## Android compatibility matrix

- **Path A, first experiment.** SQLCipher Community Android `4.20.0`, AndroidX SQLite `2.7.0`, Room `2.7.2`. Uses `SupportOpenHelperFactory` and omits `setDriver` in the fixture. The vendor builds this tag with compile SDK 36 and lists API 23+ at runtime. Resolve the real AAR metadata before changing compile tools. Keep Android instrumentation dependencies separate from the app artifact. The Community license requires its notices. [Vendor integration](https://github.com/sqlcipher/sqlcipher-android/tree/v4.20.0) · [Vendor license](https://github.com/sqlcipher/sqlcipher-android/blob/v4.20.0/LICENSE) · [Room compatibility](https://developer.android.com/kotlin/multiplatform/room)
- **Path A, API 35 comparison.** The vendor's 4.17.0 tag builds against API 34 with SQLite 2.6.2. The script takes explicit probe versions. An older artifact is an isolated compatibility experiment. Its package metadata, native ABI and security review still determine suitability. [Vendor build](https://github.com/sqlcipher/sqlcipher-android/blob/v4.17.0/sqlcipher/build.gradle) · [Vendor pins](https://github.com/sqlcipher/sqlcipher-android/blob/v4.17.0/build.gradle)
- **Path B, after Path A results.** The 4.20.0 vendor driver implements AndroidX `SQLiteDriver` and retains its passphrase array. An opt-in test opens and reopens the actual Room 2 ledger with this driver. Room 2 behavior remains unverified. [Driver source](https://raw.githubusercontent.com/sqlcipher/sqlcipher-android/v4.20.0/sqlcipher/src/main/java/net/zetetic/database/sqlcipher/driver/SQLCipherDriver.java)
- **Path C.** If the latest artifact requires a newer compile SDK, evaluate an SDK/AGP adjustment against its actual metadata. Default versions remain AGP 8.7.2, SDK 35, Kotlin 2.1.21, KSP 2.1.21-2.0.1 and bundled SQLite 2.5.2. Upgrading Room requires a separate compatibility reason.

The tests exercise random keys, correct and incorrect reopening, wrong-key file preservation, framework plaintext rejection, actual WAL marker scans, writer rollback, reactive observation and encrypted schema 1→2 migration. The script checks ZIP and arm64 ELF alignment and defaults to an ARM64 Android device reporting 16 KiB pages. This separates APK layout evidence from actual 16 KiB execution. [Android page-size requirements](https://developer.android.com/guide/practices/page-sizes)

## Exact host actions

From the Arch Linux terminal, with a JDK 17 shell, Android SDK and one authorized device or emulator attached:

```bash
cd ~/Projects/MoneyMan2.0/checkout/v2
./scripts/verify-encryption-probe.sh
```

The command cleans build outputs, compiles and lints, runs JVM tests, builds the instrumentation APK, prints resolved dependency versions, checks signatures and alignment, and runs the device tests. Preserve any older build-output APK you need before running it. Tests target the data-module fixture, which uses UUID-named databases in its cache and independent Keystore aliases. A 4 KiB device is useful for a preliminary run:

```bash
PROBE_PAGE_SIZE=4096 ./scripts/verify-encryption-probe.sh
```

If the newest test dependency fails an API 35 metadata check, run the isolated compatibility profile:

```bash
PROBE_SQLCIPHER_VERSION=4.17.0 PROBE_SQLITE_VERSION=2.6.2 ./scripts/verify-encryption-probe.sh
```

After collecting Path A evidence, use `PROBE_DRIVER=true` with the default 4.20.0 profile to run Path B. Record the first Gradle error or device test results and dependencyInsight output. A 4 KiB run cannot establish the 16 KiB runtime gate. CI offers an optional compile-only probe under workflow dispatch.

## Device regression after compatibility

Confirm the fixture's native checks first. Install the app update in place only when package and signer match. Check existing balances, lock behavior, statement replay, backup export and inspection, bad passphrase and tamper rejection, and privacy and live-notification status. A later encrypted migration and restore adapter must independently prove the full synthetic $835 fixture across interruptions, restarts and reopening before it is allowed near a real ledger.
