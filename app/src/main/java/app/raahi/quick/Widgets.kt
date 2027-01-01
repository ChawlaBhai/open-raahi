package app.raahi.quick

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import app.raahi.R

private fun tap(ctx: Context, what: String): PendingIntent = PendingIntent.getActivity(ctx, what.hashCode(),
    Intent(ctx, QuickActivity::class.java).setAction("app.raahi.quick.$what").putExtra(QuickActivity.DO, what).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

/** One big button: put Raahi on the bike's dash. */
class DashWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) {
        val v = RemoteViews(ctx.packageName, R.layout.widget_dash)
        v.setOnClickPendingIntent(R.id.w_dash, tap(ctx, QuickActivity.DASH))
        ids.forEach { m.updateAppWidget(it, v) }
    }
}

/** Help, one tap from the home screen. */
class SosWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) {
        val v = RemoteViews(ctx.packageName, R.layout.widget_sos)
        v.setOnClickPendingIntent(R.id.w_sos, tap(ctx, QuickActivity.SOS))
        ids.forEach { m.updateAppWidget(it, v) }
    }
}

/** Dash and ride, side by side. */
class PanelWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) {
        val v = RemoteViews(ctx.packageName, R.layout.widget_panel)
        v.setOnClickPendingIntent(R.id.w_dash, tap(ctx, QuickActivity.DASH))
        v.setOnClickPendingIntent(R.id.w_ride, tap(ctx, QuickActivity.RIDE))
        ids.forEach { m.updateAppWidget(it, v) }
    }
}

/** Asks the home screen to take one of the widgets; false if this launcher can't. */
fun pinWidget(ctx: Context, panel: Boolean, sos: Boolean = false): Boolean {
    val m = ctx.getSystemService(AppWidgetManager::class.java)
    return m.isRequestPinAppWidgetSupported && m.requestPinAppWidget(ComponentName(ctx, if (sos) SosWidget::class.java else if (panel) PanelWidget::class.java else DashWidget::class.java), null, null)
}
