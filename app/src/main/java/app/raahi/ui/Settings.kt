package app.raahi.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.raahi.core.Backup
import app.raahi.core.Days
import app.raahi.core.Live
import app.raahi.core.Reminders
import app.raahi.core.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A row that opens a page. */
@Composable fun Door(title: String, sub: String, onClick: () -> Unit) {
    Panel(Modifier.fillMaxWidth(), pad = 16.dp, radius = 20.dp, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.foundation.layout.Column(Modifier.weight(1f)) { H(title, 19); T(sub, 13, C.Dim) }
            H("›", 26, C.Teal, m = Modifier.unsaid())
        }
    }
}

/** Only switches that change something the app does. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun SettingsPage(store: Store) {
    val ctx = LocalContext.current
    var auto by remember { mutableStateOf(store.autoPause) }; var lines by remember { mutableStateOf(store.speedLines) }; var breaks by remember { mutableStateOf(store.breakNudges) }
    var remind by remember { mutableStateOf(Reminders.on(ctx)) }; var allowed by remember { mutableStateOf(Reminders.allowed(ctx)) }
    var licence by remember { mutableStateOf(Reminders.licenceTill(ctx)) }; var dating by remember { mutableStateOf(false) }
    fun phoneSettings() { runCatching { ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)) } }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = Reminders.allowed(ctx); if (!it) phoneSettings() }

    H("ON THE RIDE", 18, spacing = 0.1f)
    Toggle("Auto pause at signals and chai stops (from the next ride)", auto) { auto = it; store.autoPause = it }
    Toggle("Speed commentary", lines) { lines = it; store.speedLines = it }
    Toggle("Remind me to take a break on long stretches", breaks) { breaks = it; store.breakNudges = it }

    H("KEEP THE RIDE RECORDING", 18, m = Modifier.padding(top = 8.dp), spacing = 0.1f)
    val exempt = batteryExempt()
    Door(if (exempt) "Battery saving: Raahi is left alone" else "Battery saving can stop a ride", if (exempt) "Android won't shut Raahi down to save battery. Tap to see the phone's list." else "Android may shut Raahi down while the screen is off. Tap to open the phone's list and change it.") { Battery.open(ctx) }
    T(if (exempt) Battery.WHY else Battery.WHY + " " + Battery.HOW, 12, C.Faint)
    MakerLines()

    H("REMINDERS", 18, m = Modifier.padding(top = 8.dp), spacing = 0.1f)
    Toggle("Notify me before papers expire and when service is due", remind) {
        remind = it; Reminders.set(ctx, it)
        if (it && !allowed && Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    if (remind && !allowed) Door("Notifications are off", "Reminders can't reach you until you allow them.") { if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else phoneSettings() }
    Door(if (licence == 0L) "Driving licence expiry" else "Licence valid till ${Days.show(licence)}", "Only the date is kept, not the number.") { dating = true }
    T("Insurance, PUC and registration dates are set on each bike, under Papers. Raahi warns 30, 15, 7, 3 and 1 days ahead, around mid-morning.", 12, C.Faint)

    if (dating) {
        val st = rememberDatePickerState(initialSelectedDateMillis = licence.takeIf { it > 0 }?.let { Days.toPicker(it) })
        fun set(t: Long) { licence = t; Reminders.setLicenceTill(ctx, t); dating = false }
        DatePickerDialog(onDismissRequest = { dating = false }, confirmButton = { Pill("SAVE", C.Teal, true, Modifier.padding(12.dp)) { st.selectedDateMillis?.let { set(Days.fromPicker(it)) } ?: run { dating = false } } },
            dismissButton = { if (licence != 0L) Pill("CLEAR", C.Dim, m = Modifier.padding(12.dp)) { set(0) } }) { DatePicker(st) }
    }
}

@Composable fun DataPage() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(0) }
    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_LONG).show()
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) { busy = true; scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { Backup.export(ctx, uri) } }
            busy = false; toast(if (r.isSuccess) "Saved." else "Couldn't write the file. Try another place.")
        } }
    }
    val restore = restorer()
    T("The zip holds your profile and settings, saved places, bikes, papers, photos, trips and rides with their routes (in Raahi's own form to restore from, and as GPX for other map apps). It contains your documents, so keep it somewhere private.", 14, C.Dim)
    Btn(if (busy) "Saving…" else "Export my data", Modifier.fillMaxWidth()) { if (!busy) save.launch("raahi-export.zip") }
    Spacer(Modifier.padding(top = 8.dp))
    T("Restoring puts a zip you exported back, on this phone or a new one. It is read and checked whole first, and you are asked before it takes the place of what is here.", 14, C.Dim)
    Btn(if (restore.busy) "Working…" else "Restore from a Raahi zip", Modifier.fillMaxWidth(), ghost = true) { restore.start() }
    Spacer(Modifier.padding(top = 8.dp))
    T("Deleting erases everything Raahi keeps on this phone and closes the app. Export first if you may want it back.", 14, C.Dim)
    Btn("Delete all my data", Modifier.fillMaxWidth(), C.Red, ghost = true) { if (Live.active) toast("End the ride first.") else asking = 1 }
    if (asking == 1) Confirm("Delete everything?", "Rides, tracks, trips, bikes, papers, photos, profile and settings. It can't be undone.", "CONTINUE", { asking = 0 }) { asking = 2 }
    if (asking == 2) Confirm("Last check", "Raahi will close and start empty next time.", "DELETE IT ALL", { asking = 0 }) { asking = 0; if (!Backup.eraseEverything(ctx)) toast("Android refused. Use phone Settings, Apps, Raahi, Clear data.") }
}
