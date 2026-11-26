# Alpha 0.1 progress

The legacy checkout is available at the sibling MoneyMan directory. A separate clone inside MoneyMan2.0 carries the feature/moneyman-v2-foundation branch and preserves the original history. The new Gradle project lives in v2/.

- Lead implemented ledger validation, balances, expense reporting, precision-aware decimal parsing, budget calculations and Space allocation validation in the portable domain.
- Architecture agent staged the KMP module, Gradle wrapper and version catalog. Gradle startup was blocked by sandbox socket permissions and dependency access.
- QA agent independently authored and ran the mandatory budget tests. The lead ran the combined domain suite with the Android Studio Kotlin compiler and JUnit 4.13.2.
- Security agent reviewed legacy Hive storage and Android backup exposure. Android Room compatibility integration for SQLCipher is documented by the vendor. Encryption is pending implementation and verification.

Android build and runtime testing remain pending.

- Added a Room KMP schema and repository with transactional checklist completion and budget reservation validation. Added JVM persistence and concurrency tests pending Gradle execution.
- Connected Compose screens to Room flows for accounts and ledger entry creation, editing, deletion, search and monthly summaries. Spaces and Budgets UI remain pending.
- Added Android backup rules and a GitHub Actions workflow for domain tests, Room JVM tests, lint and APK assembly.

- Connected Spaces and Budgets to Room. Added Space metadata and status editing, checklist and purchase flows, monthly allocations, and monthly and weekly budget panels.
- Added account editing, category management and ledger settings screens. Activity supports date and category filters, and expense editing supports Space reassignment for unlinked expenses.

## Alpha 0.3

The existing Android implementation was checkpointed at `eed8d66` and automation work proceeded on `feature/moneyman-v2-automation`. The synthetic inbox is wired to the shared ledger. Live notification access stays disabled while encryption remains unverified. [Automation engine](../AUTOMATION_ENGINE.md)

## Alpha 0.3.1

Preserved `f0f9dff` and created `feature/moneyman-v2-security`. Integrated app lock, privacy controls, encrypted portable export and authenticated inspection. The existing SQLite ledger stays in place pending validation of encrypted migration and restore.

## Alpha 0.3.2

Alpha 0.3.1 phone testing was user-reported. The encrypted storage activation remains blocked after an independent recheck. CSV import, reusable mappings, statement history, bulk review and synthetic wallet and statement reconciliation are implemented on the imports branch. [Statement import](../STATEMENT_IMPORT.md)

## Alpha 0.3.2.1

Preserved `9162668` and created `feature/moneyman-v2-blocker-resolution`. The milestone freezes features. Native encryption experiments, a durable migration protocol, and full logical backup staging are checked in. Live encrypted migration and restore remain gated on the Android experiment.
