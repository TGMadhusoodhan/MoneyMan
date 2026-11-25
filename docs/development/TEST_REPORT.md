# Verification

The portable domain compiled with Android Studio's Kotlin compiler and ran via JUnit 4.13.2. Both financial acceptance cases, ledger and precision tests, and Space allocation regressions passed.

The Gradle wrapper reported Gradle 8.11.1 on JDK 17. An offline run of domain tests, Room JVM tests, debug APK assembly and lint stopped before project configuration because the sandbox denied the local daemon socket. CI config requests those tasks. APK, Room code generation, persistence tests and lint remain unverified.

## Host Gradle run

The host run generated Room code for JVM and Android. Its JUnit XML reports 11 domain and two Room JVM tests, all passing. The debug APK was produced and its ZIP integrity was checked. Android lint crashed in the Compose Runtime detector due to a Kotlin analysis API mismatch. The project now selects lint 8.8.2, which still needs a host rerun. Device runtime remains unverified.

Phase 2 results and measurements are in [PHASE_2_REPORT.md](PHASE_2_REPORT.md).
