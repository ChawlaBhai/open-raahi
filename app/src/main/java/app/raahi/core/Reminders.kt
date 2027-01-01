package app.raahi.core

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.raahi.MainActivity
import app.raahi.R
import java.util.Calendar

/** Something with a date on it: a bike's paper, or the rider's licence. */
data class Due(val id: String, val what: String, val expiry: Long)
data class Notice(val key: String, val title: String, val text: String)

/** Tells the rider before a paper runs out or a service is due. All of it happens on the phone. */
object Reminders {
    private val stages = listOf(0, 1, 3, 7, 15, 30)

    /** One notice for each paper per stage: 30, 15, 7, 3 and 1 days ahead, on the day, and once after. */
    fun papers(items: List<Due>, now: Long, sent: Set<String>): List<Notice> = items.filter { it.expiry > 0 }.mapNotNull { d ->
        val left = GarageMath.daysLeft(d.expiry, now)
        val stage = if (left < 0) -1 else stages.firstOrNull { left <= it } ?: return@mapNotNull null
        val key = "${d.id}:${d.expiry}:$stage"
        if (key in sent) null else Notice(key, d.what, when {
            left < 0 -> "Expired on ${Days.show(d.expiry)}. Renew it before you ride."
            left == 0 -> "Runs out today."
            left == 1 -> "Runs out tomorrow."
            else -> "Runs out in $left days, on ${Days.show(d.expiry)}."
        })
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("raahi", Context.MODE_PRIVATE)
    fun on(ctx: Context) = prefs(ctx).getBoolean("reminders", true)
    fun set(ctx: Context, v: Boolean) { prefs(ctx).edit().putBoolean("reminders", v).apply(); schedule(ctx) }
    fun licenceTill(ctx: Context) = prefs(ctx).getLong("licenceTill", 0)
    fun setLicenceTill(ctx: Context, t: Long) { prefs(ctx).edit().putLong("licenceTill", t).apply() }
    fun allowed(ctx: Context) = NotificationManagerCompat.from(ctx).areNotificationsEnabled()

    /** Once a day around ten in the morning. Inexact on purpose: a few hours either way costs no battery and no harm. */
    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(ctx, 40, Intent(ctx, ReminderReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if (!on(ctx)) { am.cancel(pi); return }
        val at = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 10); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_MONTH, 1) }
        am.setInexactRepeating(AlarmManager.RTC_WAKEUP, at.timeInMillis, AlarmManager.INTERVAL_DAY, pi)
    }

    fun check(ctx: Context) {
        if (!on(ctx) || !allowed(ctx)) return
        val garage = Garage.get(ctx); val now = System.currentTimeMillis()
        val sent = prefs(ctx).getStringSet("sentReminders", emptySet())!!.toSet()
        val many = garage.bikes.size > 1
        val items = garage.bikes.flatMap { b -> b.papers.map { Due(it.id, if (many) "${it.name} · ${b.name}" else it.name, it.expiry) } } + Due("licence", "Driving licence", licenceTill(ctx))
        val service = garage.bikes.flatMap { b ->
            val odo = garage.odo(b)
            b.services.filter { GarageMath.dueIn(it, odo) < 0 }.map { Notice("${it.id}:${it.doneAtKm}:service", if (many) "${it.name} · ${b.name}" else it.name, GarageMath.overdueLine(it.name, (-GarageMath.dueIn(it, odo)).toInt())) }
        }.filter { it.key !in sent }
        val notices = papers(items, now, sent) + service
        if (notices.isEmpty()) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("reminders", "Papers and service", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(ctx, 41, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        notices.forEach { n ->
            runCatching {
                nm.notify(n.key.substringBefore(':'), 9, NotificationCompat.Builder(ctx, "reminders").setSmallIcon(R.drawable.ic_stat).setContentTitle(n.title)
                    .setContentText(n.text).setStyle(NotificationCompat.BigTextStyle().bigText(n.text)).setContentIntent(open).setAutoCancel(true).build())
            }
        }
        prefs(ctx).edit().putStringSet("sentReminders", (sent + notices.map { it.key }).toList().takeLast(300).toSet()).apply()
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        // alarms are forgotten on a restart and on an update
        if (i.action == Intent.ACTION_BOOT_COMPLETED || i.action == Intent.ACTION_MY_PACKAGE_REPLACED) Reminders.schedule(ctx)
        else runCatching { Reminders.check(ctx) }
    }
}
