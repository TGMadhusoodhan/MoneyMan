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

## Resume and Alpha 0.3.2

| Lane | Result |
|---|---|
| Build | Reproduced host sandbox IP-socket restriction and verified signing on the Alpha 0.3.1 artifact |
| Encryption | Independently checked the official Room and SQLCipher compatibility route and found no downloaded dependency or accessible Android runtime |
| CSV parser | Implemented bounded parsing, configurable formats and host regressions |
| Wallet fixtures | Implemented separate synthetic wallet grammars, transfer exclusion and parser regressions |
| Room | Added batch staging, possible matches and atomic bulk review with no schema bump. Verified fresh Android/JVM KSP and acceptance tests |
| Security review | Flagged stale previews, corrected bank references, account-scope linking and transfer ambiguity. Lead integrated guardrails and added regressions |
| Lead | Checkpointed security compatibility review, implemented the document picker and preview, coordinated repository changes, built the diagnostic APK and ran final verification |

## Alpha 0.3.2.1

| Work package | Evidence |
|---|---|
| Build | Independently inspected Gradle, API 35 alternatives, artifact alignment and reproducible host commands. |
| SQLCipher | Wrote Android Room instrumentation for encrypted reopen, WAL, migrations, transactional rollback and plaintext rejection. Cached source shape check used stubs. |
| Migration | Implemented durable host protocol and six tests, including interrupted file-backed marker replacement. |
| Restore | Implemented isolated staging and three file-backed Room tests, including both budget modes and replay prevention. |
| Security and QA | Independently reviewed the staging boundary, validation, key ownership and encrypted-open gate. Lead applied guardrails and reran all host tests. |
