package app.rei.smartreply

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class BeeperListener : NotificationListenerService() {

    companion object {
        @Volatile var instance: BeeperListener? = null
    }

    override fun onListenerConnected() {
        instance = this
        val active = try { activeNotifications ?: emptyArray() } catch (e: Exception) {
            AppLog.error("activeNotifications failed", e); emptyArray()
        }
        Coordinator.onListenerConnected(active)
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
        AppLog.line("LISTENER-DISCONNECTED")
        Coordinator.onChange?.invoke()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = Coordinator.onPosted(sbn)

    override fun onNotificationRemoved(sbn: StatusBarNotification) = Coordinator.onRemoved(sbn)
}
