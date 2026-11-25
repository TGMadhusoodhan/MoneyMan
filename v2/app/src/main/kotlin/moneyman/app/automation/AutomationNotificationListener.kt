package moneyman.app.automation

import android.service.notification.NotificationListenerService

internal object AutomationNotificationAccess {
    // Alpha 0.3.1 has no verified encrypted ledger or validated live sources.
    // Any future activation must evaluate actual storage, migration, and consent
    // evidence before reading a notification and during permission revocation.
    fun mayReadNotifications(): Boolean = false
    const val disclosure =
        "Android notification access can expose notifications from all apps. MoneyMan's live collection " +
            "is disabled while encrypted storage and migration are being verified. You can review synthetic " +
            "examples without granting notification access."
}

/**
 * Alpha safety boundary. The manifest disables the component and an unexpected binding is
 * terminated without fetching active notifications or overriding any notification callback.
 */
class AutomationNotificationListener : NotificationListenerService() {
    override fun onListenerConnected() {
        if (!AutomationNotificationAccess.mayReadNotifications()) requestUnbind()
    }
}
