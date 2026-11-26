# Known issues

- The sandbox blocks Gradle daemon startup. Dependency resolution and Android build verification remain pending.
- Balances reject overflow at each intermediate step. The persistence layer must supply a deterministic ledger ordering.
- Monthly budget and period reports require caller-filtered data or explicit boundaries. Calendar settings and database-level validation are pending.
- The expanded Compose screens await a fresh APK and device verification. Encryption and Space category-specific budgets remain pending.

## Phase 2

- Phase 2 APK assembly, lint and physical-device verification still require a host Gradle run. Earlier alpha artifacts are available.
- Room input streams may transiently disagree after related rows are updated. Analytics recomputes on subsequent emissions.
- Forecast timing and reconciliation use approximate recurring schedules. Pending estimates without a Space end date remain visible in lifetime projections.
- Room encryption remains a commercial-release blocker.

## Alpha 0.3

Live parser compatibility, encrypted storage and migration, device locking, standard Gradle build, lint and phone verification remain open. The sample demonstration uses USD and requires explicit review. Reference-based deduplication for live sources, individual live-source settings and CSV imports remain pending. Real notification testing requires verified encrypted storage.

## Alpha 0.3.1

- Active Room storage is plaintext and the Keystore wrapper is preparatory. No encrypted migration or ledger replacement is available.
- Android biometric and credential behavior, capture protection, document-provider interoperability and lower-memory devices need testing.
- Ledger, chart and encryption overhead on real Android devices remains unmeasured.
- Gradle and current Android lint remain blocked in the execution environment.

## Alpha 0.3.2

- Encrypted Room startup, Keystore activation, migration and full-ledger replacement remain blocked on a verified Android driver and device.
- Live notification collection and permission requests remain disabled. Real parser compatibility is unknown.
- CSV supports explicit date, amount and direction mappings. Transfer pairing across two accounts and full pending-to-settled lifecycle are not automated. Known ambiguous rows need separate review.
- Standard Gradle and current Android lint remain blocked. Try provider interoperability, statement splits, lock and resume, and the complete UI flow on a phone.

## Alpha 0.3.2.1

The isolated cipher and Keystore tests await a connected Android device and dependency resolution. The app still opens its original app-private Room ledger. Crash-safe encrypted migration and live backup replacement require native verification and a production staging adapter. Standard Gradle and current lint remain blocked here. [Migration and build gates](ALPHA_0321_BLOCKERS.md)
