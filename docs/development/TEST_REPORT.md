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
