# Application authentication

The optional lock uses Android system authentication. Android 11 and later prompt for strong biometrics or the device credential. Android 8 through 10 use the device credential. A secure Android screen lock is required. The timeout uses monotonic elapsed time while the activity is away and supports immediate, 30-second, one-minute, five-minute, and fifteen-minute locking.

The activity renders a cover outside the ledger's Compose navigation. Lock policy is persisted and authorization is held in memory. Recreation and process restart require a fresh unlock when the lock is enabled. Screen-off ends the session. Authentication cancellation leaves protected UI locked. Disabling the lock or changing the active timeout requires fresh system authentication.

Screenshot blocking defaults on. The activity sets the secure window flag before displaying financial content and when it pauses. On Android 13 and later it also disables task snapshots through the activity API. Hidden mode replaces the whole ledger UI with a cover, including accessibility content and charts. These controls protect UI visibility. The existing ledger remains app-private plaintext. Verify dialogs, transitions, multi-window, lockouts, and physical capture behavior on a device.
