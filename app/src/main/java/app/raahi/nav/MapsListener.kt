package app.raahi.nav

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Icon
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Listens for one thing only: Google Maps' navigation notification. Everything else is ignored on the first line,
 * and nothing is written down or sent anywhere. Needs "Notification access", which the rider grants and can take back.
 */
class MapsListener : NotificationListenerService() {
    override fun onListenerConnected() { runCatching { activeNotifications?.forEach { read(it) } } }
    override fun onNotificationPosted(n: StatusBarNotification) = read(n)
    override fun onNotificationRemoved(n: StatusBarNotification) { if (guidance(n)) GoogleLive.state.value = null }
    override fun onListenerDisconnected() { GoogleLive.state.value = null }

    private fun guidance(n: StatusBarNotification) = n.packageName == MAPS && (n.notification.category == Notification.CATEGORY_NAVIGATION || n.isOngoing)

    private fun read(n: StatusBarNotification) {
        if (!guidance(n)) return
        val e = n.notification.extras
        fun s(k: String) = e.getCharSequence(k)?.toString().orEmpty()
        val step = GoogleLive.parse(s(Notification.EXTRA_TITLE), s(Notification.EXTRA_TEXT), s(Notification.EXTRA_SUB_TEXT)) ?: return
        val arrow = runCatching { n.notification.getLargeIcon()?.let { picture(it) } }.getOrNull()
        GoogleLive.state.value = step.copy(arrow = arrow, at = System.currentTimeMillis())
    }

    private fun picture(i: Icon): Bitmap? {
        val d = i.loadDrawable(this) ?: return null
        return Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888).also { d.setBounds(0, 0, 96, 96); d.draw(Canvas(it)) }
    }

    companion object {
        const val MAPS = "com.google.android.apps.maps"
        fun allowed(ctx: Context) = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners").orEmpty()
            .split(':').any { ComponentName.unflattenFromString(it)?.packageName == ctx.packageName }
    }
}
