package app.ringan.launcher

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

// Pembaca notifikasi: memberi tahu pusat notifikasi saat ada perubahan
class NotifService : NotificationListenerService() {

    companion object {
        var inst: NotifService? = null
        var onChange: (() -> Unit)? = null
    }

    override fun onListenerConnected() {
        inst = this
        onChange?.invoke()
    }

    override fun onListenerDisconnected() {
        inst = null
        onChange?.invoke()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        onChange?.invoke()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        onChange?.invoke()
    }
}
