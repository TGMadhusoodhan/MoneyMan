# Alpha 0.3 agent work

| Owner | Work and evidence |
|---|---|
| Lead | Inspected Git, committed the alpha checkpoint, created the automation branch, implemented Compose review and merchant intelligence, and integrated the diagnostic APK |
| Parser agent | Implemented fixture registry, source gate, monetary grammar, six tests and parser benchmark. Direct Kotlin/JUnit passed all six |
| Data agent | Implemented Room migration, candidate storage, deduplication, atomic approvals and integration regressions. Generated Android Room source and schema with cached KSP |
| Privacy agent | Implemented the disabled notification service, manifest and privacy disclosure. Compiled listener against Android SDK 35 and inspected backup declarations |
| QA agent | Independently reviewed persistence and approval source and added three merchant tests. Direct Kotlin/JUnit passed the 28-test domain suite |
| Architecture agent | Generated the diagnostic binary manifest and compared it with the existing APK resource IDs and merged manifest |

## Alpha 0.3.1

| Owner | Files and evidence |
|---|---|
| Lead | Security branch, threat model, MainActivity, SecurityScreen, SAF controller, snapshot format and Room validation. Integrated diagnostic package and documentation. |
| Backup agent | BackupCodec, Android JCA compatibility review, isolated tamper tests and synthetic host benchmarks. |
| Authentication agent | AppLock using system authentication and monotonic lifecycle policy. Kotlin and Android SDK source compilation passed. |
| Cryptography agent | AndroidLedgerKeyStore, key management and encryption research. SDK compilation passed. SQLCipher unavailable for validation. |
| Build agent | Attempted standard Gradle tasks and produced the resource-compatible diagnostic manifest. Gradle was blocked at its daemon socket. |
| Security agent | Independently inspected crypto, recovery, Android exposure and lifecycle, and documented findings. |
| QA agent | Authored host backup tests and file-backed Room export regression. Tested hostile backups, export limits and prior Room behavior. |
