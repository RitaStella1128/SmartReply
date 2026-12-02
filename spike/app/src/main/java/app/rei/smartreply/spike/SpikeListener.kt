package app.rei.smartreply.spike

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.util.concurrent.ConcurrentHashMap

class SpikeListener : NotificationListenerService() {

    companion object {
        const val TARGET_PKG = "com.beeper.android"
        val store = ConcurrentHashMap<String, Captured>()
        @Volatile var instance: SpikeListener? = null
        /** UI refresh hook, invoked on the listener thread. */
        @Volatile var onChange: (() -> Unit)? = null

        /** Re-reads activeNotifications from the connected service. Returns false if not connected. */
        fun refresh(): Boolean {
            val svc = instance ?: return false
            svc.reloadActive("REFRESH")
            return true
        }
    }

    override fun onListenerConnected() {
        instance = this
        reloadActive("LISTENER-CONNECTED")
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
        SpikeLog.line(this, "LISTENER-DISCONNECTED")
    }

    fun reloadActive(reason: String) {
        val active = try { activeNotifications ?: emptyArray() } catch (e: Exception) {
            SpikeLog.line(this, "$reason: activeNotifications failed: $e"); emptyArray()
        }
        store.clear()
        val beeper = active.filter { it.packageName == TARGET_PKG }
        beeper.forEach { sbn -> parseSafe(sbn)?.let { store[sbn.key] = it } }
        SpikeLog.line(this, "$reason: active total=${active.size} beeper=${beeper.size} stored=${store.size}")
        onChange?.invoke()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != TARGET_PKG) return
        val c = parseSafe(sbn) ?: return
        store[sbn.key] = c
        SpikeLog.block(this, "POSTED key=${sbn.key}", c.dump())
        onChange?.invoke()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName != TARGET_PKG) return
        store.remove(sbn.key)
        val body = parseSafe(sbn)?.dump() ?: ""
        SpikeLog.block(this, "REMOVED key=${sbn.key}", body)
        onChange?.invoke()
    }

    private fun parseSafe(sbn: StatusBarNotification): Captured? = try {
        Captured.parse(sbn)
    } catch (e: Exception) {
        SpikeLog.line(this, "PARSE-ERROR key=${sbn.key}: $e")
        null
    }
}
