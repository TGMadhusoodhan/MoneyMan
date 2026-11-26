# Database encryption status

The active Android ledger is currently plaintext Room KMP using the bundled SQLite driver. Alpha 0.3.1 does not switch the driver or migrate the user's data. The database key helper is preparation for an encrypted implementation. Live automation stays disabled.

## Dependency evaluation

| Option | Findings |
|---|---|
| SQLCipher for Android Community Edition | The maintained `net.zetetic:sqlcipher-android` package provides native encrypted SQLite, including Android API 23+ on `armeabi-v7a`, `arm64-v8a`, `x86`, and `x86_64`. Zetetic reports 16 KB page support from version 4.6.1. Its current 4.20.0 integration example uses AndroidX SQLite 2.7.0. |
| SQLCipher Room compatibility | Zetetic documents `SupportOpenHelperFactory` for Room 2 and `SQLCipherDriver` for Room 3. The Room 2 route requires omitting `setDriver`. The vendor documentation does not demonstrate this project's pinned Room 2.7.2, SQLite 2.5.2, KMP migrations, connection and transaction tests, or current Android packaging. |
| Original Android SQLCipher package | The legacy Community package reached end of life and lacks 16 KB page compatibility. |
| Bundled SQLite | The current driver supports Room KMP. It does not supply database encryption. |

The maintained Community source license permits redistribution subject to its notice and endorsement terms. Review the exact selected AAR and all included notices before distributing it. The Android library belongs in the Android source set. KMP domain and JVM persistence tests can keep their existing abstractions. Integrations for other native platforms would need their own supported drivers and verification. [SQLCipher for Android upstream](https://github.com/sqlcipher/sqlcipher-android) · [Upstream license](https://github.com/sqlcipher/sqlcipher-android/blob/master/LICENSE) · [SQLCipher page alignment](https://www.zetetic.net/blog/2025/06/26/sqlcipher-for-android-16kb-page-size-support/) · [Room KMP setup](https://developer.android.com/kotlin/multiplatform/room)

No SQLCipher AAR was available in the local Gradle cache. A request for the vendor AAR from Maven Central failed with a DNS resolution error. Gradle and Android device verification remain necessary before the driver can be selected. There are no measured database encryption or migration costs for this build.

## Activation checks

Verify an isolated encrypted file on Android before integrating any ledger migration. Confirm native ABI and ELF alignment, SQLite and Room compatibility, wrong-key rejection, reopening, and transactions and migrations on the Android driver. Check database, WAL and journal files for plaintext fixture markers. Independently validate the v2 schema identity, integrity, foreign keys, index definitions, row counts and financial fixtures before moving the app to the encrypted file. Test unsuccessful migration and interrupted replacement with the plaintext source retained. Flash storage and wear leveling preclude a guarantee of physical erasure.

## Alpha 0.3.1b compatibility recheck

The independent recheck found no cached SQLCipher Android artifact. Maven Central remained inaccessible by DNS, and the session cannot open an Android Debug Bridge server socket or access a USB Android device. Room 2 compatibility mode and the vendor factory are documented, but the selected AAR, native ABI, pinned Room and SQLite combination, and actual device migration remain unverified. The existing app-private ledger is preserved with its existing storage path. Encrypted activation and full-ledger replacement remain blocked.

Alpha 0.3.2.1 adds a runnable compatibility matrix and isolated tests instead of switching the live database builder. [Test instructions and blocker outcomes](development/ALPHA_0321_BLOCKERS.md)
