# Verification

The portable domain compiled with Android Studio's Kotlin compiler and ran via JUnit 4.13.2. Both financial acceptance cases, ledger and precision tests, and Space allocation regressions passed.

The Gradle wrapper reported Gradle 8.11.1 on JDK 17. An offline run of domain tests, Room JVM tests, debug APK assembly and lint stopped before project configuration because the sandbox denied the local daemon socket. CI config requests those tasks. APK, Room code generation, persistence tests and lint remain unverified.

## Host Gradle run

The host run generated Room code for JVM and Android. Its JUnit XML reports 11 domain and two Room JVM tests, all passing. The debug APK was produced and its ZIP integrity was checked. Android lint crashed in the Compose Runtime detector due to a Kotlin analysis API mismatch. The project now selects lint 8.8.2, which still needs a host rerun. Device runtime remains unverified.

Phase 2 results and measurements are in [PHASE_2_REPORT.md](PHASE_2_REPORT.md).

## Alpha 0.3

Standard build attempt from `v2/` used `./gradlew --offline :domain:jvmTest :data:jvmTest :app:lintDebug :app:assembleDebug`. Exit 1 occurred in the wrapper because its distribution lock was on a read-only filesystem. A cached Gradle 8.11.1 executable with a writable temporary user home and `--offline --no-daemon` exited 1 with `java.net.SocketException: Operation not permitted` before configuration. Standard lint and packaging remain unverified.

- Direct Kotlin and JUnit compilation passed 28 domain tests. This includes all 19 existing tests, six parser cases and three merchant intelligence cases.
- Standalone KSP 2.1.21-2.0.1 generated fresh Android and JVM Room code and matching v2 schema exports.
- Fresh Kotlin and JUnit ran six Room tests, including both baseline tests and four automation tests. They cover persisted schema 1 → 2 migration, reopen, duplicate and replay prevention, concurrent approval, linking, rejection, currency constraints and checklist assignment.
- The repository-level acceptance case passed in both budget modes. Additional allocation leaves USD 1,505 of USD 2,300 after USD 795 spent. Allocated mode leaves USD 705 of USD 1,500. Checking and Insights reflect one USD 25 grocery charge.
- Direct Kotlin and Compose compilation used the fresh Android Room source. D8, AAPT2, zipalign and apksigner produced a diagnostic debug APK. It reuses verified prior dependency DEX and resource artifacts. D8 emitted Kotlin metadata-version warnings. Verify runtime behavior with the [phone checklist](ALPHA_03_PHONE_CHECKLIST.md).

### Synthetic performance

On the host JVM, median parser time for 1,000, 10,000, and 100,000 alerts was 2.784 ms, 27.588 ms, and 279.309 ms. The benchmark used prebuilt fixtures, five warmups, and eleven timed batches. SQLite 3.51.1 in-memory indexed lookup medians for the same sizes were 1.34, 1.36, and 1.42 µs for exact event IDs, 3.19, 3.30, and 3.42 µs for candidate matches, and 1.89, 2.40, and 7.89 µs for possible ledger matches. EXPLAIN used the fingerprint, candidate, and ledger match indexes. Measurement excludes Room and Android overhead, peak memory, background battery and UI latency.

## Alpha 0.3.1

- Host Kotlin and JUnit passed 28 domain and 4 backup format tests. Wrong passphrases, authenticated-header and ciphertext changes, version/length violations, truncation and oversized fields were rejected.
- Standalone Kotlin and fresh generated JVM Room code passed eight tests. The two new export tests used a file-backed ledger. Both budget modes preserved USD 795 of spending with the USD 500 transfer excluded from income and expenses. The additional budget remained USD 2,300 with USD 1,505 left. Allocated mode retained USD 1,500 with USD 705 left. These are export and unchanged-ledger tests.
- Standalone KSP successfully regenerated the Android Room sources. Outputs matched the previous generation byte-for-byte. Android Kotlin and Compose compilation and D8 packaging passed. SDK verification confirmed signature, alignment, integrity, Alpha 0.3 signing compatibility, and the disabled notification listener. The diagnostic APK reused existing resource and dependency artifacts.
- Standard `./gradlew --offline --no-daemon :domain:jvmTest :data:jvmTest :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` exited 1 on the sandbox daemon socket with `java.net.SocketException: Operation not permitted`. Current lint and standard APK build remain unverified.
- No physical-device or encrypted database test ran. See the [phone checklist](ALPHA_031_PHONE_CHECKLIST.md).

### Host backup codec performance

Five paired trials on JDK 17 used approximately 141 bytes per synthetic row. Median encryption and decryption were 115/118 ms at 1,000 rows, 131/129 ms at 10,000, and 293/296 ms at 100,000. The envelope adds 63 bytes. Measurements exclude SQLite snapshots, Android providers, memory profiling, migration, authentication and encrypted reads.

## Resume checkpoint

The user reports completing Alpha 0.3.1 physical phone testing. Device model, test-by-test results and logs were not supplied. This report does not validate a future encrypted database, migration or restore.

The resume build retried Gradle with `--offline --no-daemon --no-watch-fs -Dorg.gradle.jvmargs= -Dorg.gradle.internal.instrumentation.agent=false`. It failed during Gradle cache initialization with `Could not determine a usable wildcard IP`. The environment rejects local IPv4 and IPv6 socket creation. The Android SDK and cached compiler artifacts are available. No physical device can be accessed from this sandbox.

## Alpha 0.3.2

The final direct Kotlin/JUnit run passed 53 tests in 1.656 s. This includes 37 domain tests, 12 Room tests and four backup-format tests. It preserves the earlier 40 tests and adds CSV, wallet and statement persistence cases. Fresh Android and JVM KSP generated schema 2 identically to the committed schema. There is no migration for statement support.

The acceptance fixture started with USD 795 in expenses, linked the already-recorded USD 25 expense across bank, wallet and CSV, and approved one new USD 40 expense. Both modes reported USD 835 in expenses. Additional mode retained USD 2,300 budget with USD 1,465 left. Allocated mode retained USD 1,500 budget with USD 665 left. Reimport and repeated approval kept those totals. Additional tests cover stale date evidence, edited titles, reference conflicts, cross-account linking, and bulk rollback.

`./gradlew --offline :domain:jvmTest :data:jvmTest :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` exited 1 at the read-only distribution lock. The alternate writable-cache/in-process retry described above remains blocked by IP socket restrictions. Standard Gradle and lint did not reach project tasks. Direct Kotlin/Compose compilation and AAPT2, D8, zipalign and apksigner packaging succeeded using cached resources and dependencies. The diagnostic APK is `v2/app/build/outputs/apk/debug/MoneyMan-Alpha-0.3.2-debug.apk`, with 18,216,530 bytes. It preserves app ID and Alpha 0.3.1 signing certificate. Signature, alignment, ZIP integrity and the listener's disabled state were checked. No Alpha 0.3.2 physical-device run was performed by the engineering session. [Phone checklist](ALPHA_032_PHONE_CHECKLIST.md)

## Alpha 0.3.2.1

- Cached Gradle 8.11.1 with writable temporary `GRADLE_USER_HOME` ran `--offline --no-daemon --max-workers=1 -Pkotlin.compiler.execution.strategy=in-process :domain:jvmTest :data:jvmTest :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :data:assembleDebugAndroidTest`. Exit 1 was caused by `java.net.SocketException: Operation not permitted` while opening the Gradle daemon socket. Escalated execution was rejected by the session policy. The wrapper-based run is provided in the probe script for the host.
- Standalone KSP regenerated Android and JVM sources and produced byte-identical schema v2 files. Direct Kotlin/JUnit passed all 62 tests in 1.713 seconds, including all previous 53, six migration protocol tests, and three Room staging tests.
- The staging tests reopened a complete file-backed fixture. Both budget modes preserved USD 835 expenses and the USD 500 transfer classification. Remaining budgets were USD 1,465 additional and USD 665 allocated. The tests verified checklist and statement records, replay idempotence and write rollback.
- Android instrumentation source passed a shape compile with cached SDK 35 and Room 2.7.2 using temporary signatures for unavailable vendor and runner dependencies. No instrumentation APK was assembled and no native encryption or Keystore device test ran.
- The diagnostic app APK was assembled using direct Kotlin/Compose, generated Room code, AAPT2, D8, zipalign and apksigner. It is `v2/app/build/outputs/apk/debug/MoneyMan-Alpha-0.3.2.1-debug.apk`, exactly 18,224,722 bytes. APK SHA-256 is `f5f50d365c54f98332d81dd010699eeeeee8e504950bff0b41b0eb362cc16cf0`. Package and debug certificate match Alpha 0.3.2. ZIP alignment and integrity passed. The app APK contains bundled SQLite and excludes the probe's SQLCipher library.
- [Blocker matrix and device commands](ALPHA_0321_BLOCKERS.md)
