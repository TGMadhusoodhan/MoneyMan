# Alpha 0.3.1 threat model

The ledger, automation records, and backup contents are sensitive. The trust boundary is the Android app sandbox and system authentication UI. A user-selected backup destination is outside that boundary. Backup input is untrusted. The design assumes an uncompromised operating system.

| Threat | Required control |
|---|---|
| Lost device or unattended session | System authentication, foreground checks, and monotonic background timeout |
| Screenshots and recent apps | Secure window flag and locked UI rendered before ledger navigation |
| Database extraction | Verified encrypted SQLite and a separately wrapped device-bound key |
| Missing device key | Fail closed and preserve existing files for recovery |
| Migration failure | Preserve source and require verified replacement before switching |
| Corrupt or malicious backup | Authenticated encryption, bounded decoding, and validation before replacement |
| Duplicate or interrupted work | Serialized operations and atomic database transitions |
| Backup or debug disclosure | Android backup exclusions, app-private staging and generic errors |
| Notification contents | Disabled listener and fail-closed activation policy |
| Compromised operating system | Outside the app trust boundary |
