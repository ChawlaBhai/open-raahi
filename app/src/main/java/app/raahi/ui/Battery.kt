package app.raahi.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect

/** Phones stop apps that work with the screen off, to save battery. A ride recorder is exactly that, so the rider is asked to exempt it. */
object Battery {
    const val WHY = "To save battery, a phone may shut down an app that keeps working with the screen off. On a ride that is a track which stops halfway up the ghat. Raahi keeps the phone awake while it records, but the phone has the last word until you tell it to leave Raahi alone."
    const val HOW = "Android opens its own list. Choose All apps, find Raahi, and pick Don't optimise (some phones say Unrestricted)."
    /** Makers add a switch of their own on top of Android's, which Raahi can't see or open. */
    val makers = listOf(
        "Xiaomi, Redmi, Poco" to "Settings, Apps, Manage apps, Raahi: switch on Autostart, and set Battery saver to No restrictions.",
        "Realme, Oppo" to "Settings, Apps, App management, Raahi, Battery usage: allow background activity and auto launch.",
        "Samsung" to "Settings, Battery, Background usage limits: add Raahi to Never auto sleeping apps.",
    )

    /** What Android itself says. True means the standard battery saving will not stop the app. */
    fun exempt(ctx: Context): Boolean = runCatching { ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName) }.getOrDefault(false)

    /** The system's list of apps and their battery setting. Opening it needs no permission; the rider makes the change. */
    fun open(ctx: Context) {
        if (runCatching { ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }.isFailure)
            runCatching { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))) }
    }
}

/** Android's answer, read again each time the rider comes back from the phone's settings. */
@Composable fun batteryExempt(): Boolean {
    val ctx = LocalContext.current
    var ok by remember { mutableStateOf(Battery.exempt(ctx)) }
    LifecycleResumeEffect(Unit) { ok = Battery.exempt(ctx); onPauseOrDispose { } }
    return ok
}

@Composable fun MakerLines(m: Modifier = Modifier) {
    Column(m) {
        T("Some makers add a switch of their own, which Raahi can't see. If yours is here, set it once:", 12, C.Faint)
        Battery.makers.forEach { (who, where) -> T("$who: $where", 12, C.Faint, m = Modifier.padding(top = 4.dp)) }
    }
}
