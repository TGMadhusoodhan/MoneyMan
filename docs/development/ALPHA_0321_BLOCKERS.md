# Alpha 0.3.2.1 blocker resolution

Baseline `9162668` is preserved. The app ID is `com.moneyman.alpha`. The Android notification listener remains disabled. Experiments use disposable ledgers and local instrumentation only.

| Blocker | Status | Root cause and evidence |
|---|---|---|
| A · Standard Gradle and lint | **RESOLVED on Arch host** | The user's run completed the clean standard build, JVM tests, app lint and both APK builds. Local XML reports show 62 tests passed. The restricted agent sandbox previously failed at the Gradle daemon socket before project configuration. |
| B · SQLCipher compatibility | **PARTIALLY RESOLVED** | The SDK 35 probe built with SQLCipher 4.17.0, AndroidX SQLite 2.6.2 and Room 2.7.2. The host script passed APK alignment and ARM64 ELF segment checks. ADB found no device, so native loading, encrypted reopening and 16 KiB execution remain pending. |
| C · Device key activation | **PARTIALLY RESOLVED** | The wrapper supports isolated fixture directories and Keystore aliases. Android tests cover reopening, missing alias and existing sidecars. Actual Android execution and integration into the live database opener await the isolated cipher result. |
| D · Encrypted migration | **PARTIALLY RESOLVED** | Host tests cover the proposed durable phases, interruption at every marker, wrong or missing keys, validation failures and original retention. A real file adapter, encrypted copy and active selection require the verified device driver. |
| E · Full backup restore | **PARTIALLY RESOLVED** | The logical snapshot copies all 11 schema-v2 tables into an empty database in a single transaction. Host tests verify reopen and rollback. Android's existing preview uses an in-memory destination. Authenticated persistent replacement remains blocked until encrypted staging and recovery are proven. |

## Android compatibility matrix

- **Path A, API 36 comparison.** SQLCipher Community Android `4.20.0`, AndroidX SQLite `2.7.0`, Room `2.7.2`. Uses `SupportOpenHelperFactory` and omits `setDriver` in the fixture. The vendor builds this tag with compile SDK 36 and lists API 23+ at runtime. The Arch host resolved the AAR and Gradle confirmed its minimum compile SDK is 36. This profile requires a supported API 36 toolchain. Keep Android instrumentation dependencies separate from the app artifact. The Community license requires its notices. [Vendor integration](https://github.com/sqlcipher/sqlcipher-android/tree/v4.20.0) · [Vendor license](https://github.com/sqlcipher/sqlcipher-android/blob/v4.20.0/LICENSE) · [Room compatibility](https://developer.android.com/kotlin/multiplatform/room)
- **Path A, API 35 default.** The vendor's 4.17.0 tag builds against API 34 with SQLite 2.6.2. The script takes explicit probe versions. An older artifact is an isolated compatibility experiment. Its package metadata, native ABI and security review still determine suitability. [Vendor build](https://github.com/sqlcipher/sqlcipher-android/blob/v4.17.0/sqlcipher/build.gradle) · [Vendor pins](https://github.com/sqlcipher/sqlcipher-android/blob/v4.17.0/build.gradle)
- **Path B, after Path A results.** The 4.20.0 vendor driver implements AndroidX `SQLiteDriver` and retains its passphrase array. An opt-in test opens and reopens the actual Room 2 ledger with this driver. Room 2 behavior remains unverified. [Driver source](https://raw.githubusercontent.com/sqlcipher/sqlcipher-android/v4.20.0/sqlcipher/src/main/java/net/zetetic/database/sqlcipher/driver/SQLCipherDriver.java)
- **Path C.** If the latest artifact requires a newer compile SDK, evaluate an SDK/AGP adjustment against its actual metadata. Default versions remain AGP 8.7.2, SDK 35, Kotlin 2.1.21, KSP 2.1.21-2.0.1 and bundled SQLite 2.5.2. Upgrading Room requires a separate compatibility reason.

The tests exercise random keys, correct and incorrect reopening, wrong-key file preservation, framework plaintext rejection, actual WAL marker scans, writer rollback, reactive observation and encrypted schema 1→2 migration. The script checks ZIP and arm64 ELF alignment and defaults to an ARM64 Android device reporting 16 KiB pages. This separates APK layout evidence from actual 16 KiB execution. [Android page-size requirements](https://developer.android.com/guide/practices/page-sizes)

## Exact host actions

From the Arch Linux terminal, with a JDK 17 shell, Android SDK and one authorized device or emulator attached:

```bash
cd ~/Projects/MoneyMan2.0/checkout/v2
./scripts/verify-encryption-probe.sh
```

The command cleans build outputs, compiles and lints, runs JVM tests, builds the instrumentation APK, prints resolved dependency versions, checks signatures and alignment, and runs the device tests. Preserve any older build-output APK you need before running it. Tests target the data-module fixture, which uses UUID-named databases in its cache and independent Keystore aliases. After the host steps pass, connect one authorized device or start an emulator and resume with `./scripts/verify-encryption-probe.sh --device-only`. This skips the clean, host tests and APK inspection. A 4 KiB ARM64 device is useful for a preliminary run:

```bash
PROBE_PAGE_SIZE=4096 ./scripts/verify-encryption-probe.sh --device-only
```

The isolated API 35 profile is now the default. To specify it explicitly, run:

```bash
PROBE_SQLCIPHER_VERSION=4.17.0 PROBE_SQLITE_VERSION=2.6.2 ./scripts/verify-encryption-probe.sh
```

After collecting Path A evidence, use `PROBE_DRIVER=true PROBE_SQLCIPHER_VERSION=4.20.0 PROBE_SQLITE_VERSION=2.7.0` with an API 36-compatible toolchain to run Path B. Record the first Gradle error or device test results and dependencyInsight output. A 4 KiB run cannot establish the 16 KiB runtime gate. CI offers an optional compile-only probe under workflow dispatch.

## Device regression after compatibility

Confirm the fixture's native checks first. Install the app update in place only when package and signer match. Check existing balances, lock behavior, statement replay, backup export and inspection, bad passphrase and tamper rejection, and privacy and live-notification status. A later encrypted migration and restore adapter must independently prove the full synthetic $835 fixture across interruptions, restarts and reopening before it is allowed near a real ledger.
