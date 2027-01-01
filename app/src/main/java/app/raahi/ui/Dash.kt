package app.raahi.ui

import android.content.Context
import android.net.wifi.WifiManager
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import app.raahi.core.Store
import app.raahi.dash.DashLink
import app.raahi.dash.DashState
import app.raahi.dash.Joy

private val lh = TextUnit(21f, TextUnitType.Sp)

/** The Dash tab: Raahi's own screens on Royal Enfield's Tripper Dash, over the dash's Wi-Fi. */
@Composable fun DashScreen(onNeedLocation: (() -> Unit) -> Unit) {
    val ctx = LocalContext.current
    val state by DashLink.state.collectAsState()
    val note by DashLink.note.collectAsState()
    val picture by DashLink.picture.collectAsState()
    val firmware by DashLink.firmware.collectAsState()
    val analog by DashLink.analog.collectAsState()
    val prefs = remember { ctx.getSharedPreferences("raahi", Context.MODE_PRIVATE) }
    var ssid by remember { mutableStateOf(prefs.getString("dashSsid", "") ?: "") }
    var pass by remember { mutableStateOf(prefs.getString("dashPass", DashLink.DEFAULT_PASS) ?: DashLink.DEFAULT_PASS) }
    var found by remember { mutableStateOf<List<String>>(emptyList()) }
    var scanned by remember { mutableStateOf(false) }
    var fps by remember { mutableStateOf(DashLink.fps(ctx)) }
    val on = state != DashState.IDLE && state != DashState.FAILED

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        H("TRIPPER DASH", 30, spacing = 0.06f)
        T("Your trip, map, directions and convoy on the round dash of the Himalayan 450 and bikes that share it. The phone stays in the pocket.", 15, C.Dim, lh = lh)

        Panel(Modifier.fillMaxWidth(), color = C.Amber.copy(alpha = 0.12f)) {
            Label("Before you connect", C.Amber)
            T("Independent work, not made, approved or supported by Royal Enfield. It can misbehave, so use it at your own risk. Set it up while parked and never operate it while riding.", 14, lh = lh, m = Modifier.padding(top = 6.dp))
        }

        Panel(Modifier.fillMaxWidth(), color = if (state == DashState.STREAMING) C.Teal.copy(alpha = 0.10f) else C.Card) {
            if (!on) {
                Row2 {
                    Field(ssid, { ssid = it }, "Dash Wi-Fi name, e.g. RE_AB12_345678", Modifier.weight(1f), size = 15)
                    Btn("Find", ghost = true) { onNeedLocation { found = runCatching { @Suppress("DEPRECATION") ctx.getSystemService(WifiManager::class.java).let { w -> w.startScan(); w.scanResults.mapNotNull { r -> r.SSID?.takeIf { it.startsWith("RE_") } }.distinct() } }.getOrDefault(emptyList()); scanned = true } }
                }
                if (found.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 8.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { found.forEach { n -> Pill(n, C.Teal, ssid == n) { ssid = n } } }
                else if (scanned) T("No RE_ network in range yet. Ignition on, wait half a minute, tap Find again.", 13, C.Dim, m = Modifier.padding(top = 8.dp))
                Field(pass, { pass = it }, "Dash Wi-Fi password", Modifier.fillMaxWidth().padding(top = 8.dp), size = 15)
                Btn("Connect to the dash", Modifier.fillMaxWidth().padding(top = 12.dp)) {
                    if (ssid.isNotBlank()) { prefs.edit().putString("dashSsid", ssid.trim()).putString("dashPass", pass).apply(); onNeedLocation {
                        if (!app.raahi.core.Live.active) app.raahi.core.RideService.send(ctx, app.raahi.core.RideService.START)   // the bike is running, so the trip is
                        DashLink.start(ctx, ssid.trim(), pass) } }
                }
                if (state == DashState.FAILED && note.isNotBlank()) T(note, 13, C.Red, m = Modifier.padding(top = 10.dp))
            } else {
                H(when (state) { DashState.STREAMING -> if (analog) "DASH IS ON ITS ANALOG FACE" else if (picture) "ON THE DASH" else "SENDING PICTURE"; DashState.AUTHENTICATING -> "SAYING HELLO"; else -> "JOINING WI-FI" }, 26, C.Teal)
                T(if (analog) "Switch the dash to its Digital screen (Appearance, Screen type) to see it." else note, 13, C.Dim, m = Modifier.padding(top = 4.dp))
                if (firmware.isNotBlank()) T("Dash software $firmware", 12, C.Faint, m = Modifier.padding(top = 4.dp))
                Btn("Disconnect", Modifier.fillMaxWidth().padding(top = 12.dp), C.Red, ghost = true) { DashLink.stop(ctx) }
            }
        }

        Panel(Modifier.fillMaxWidth()) {
            Label("Google Maps on the dash, live traffic", C.Teal)
            T("Start navigating in Google Maps and Raahi's screen shows its turn, road and arrival time.", 14, lh = lh, m = Modifier.padding(top = 6.dp))
            GoogleStartSwitch()
        }

        Panel(Modifier.fillMaxWidth()) {
            Label("One tap from the home screen", C.Teal)
            T("Long-press the Raahi icon for shortcuts, or add a widget.", 14, lh = lh, m = Modifier.padding(top = 6.dp))
            Row2(Modifier.padding(top = 10.dp)) {
                Btn("Dash", Modifier.weight(1f)) { app.raahi.quick.pinWidget(ctx, false) }
                Btn("SOS", Modifier.weight(1f), C.Red) { app.raahi.quick.pinWidget(ctx, false, true) }
                Btn("Ride panel", Modifier.weight(1f), ghost = true) { app.raahi.quick.pinWidget(ctx, true) }
            }
        }

        Panel(Modifier.fillMaxWidth()) {
            Label("Joystick", C.Teal)
            T("Left / right   trip, map, convoy\nDown   directions, and back\nCentre   start, pause or resume the ride; on the convoy page, mute\nOn the directions page left and right zoom", 14, lh = lh, m = Modifier.padding(top = 6.dp))
            if (on) {
                Label("Try them from here", m = Modifier.padding(top = 12.dp))
                Row2(Modifier.padding(top = 8.dp)) {
                    Btn("◀", Modifier.weight(1f), ghost = true, says = "Joystick left") { DashLink.onButton(ctx, Joy.LEFT) }
                    Btn("▼", Modifier.weight(1f), ghost = true, says = "Joystick down") { DashLink.onButton(ctx, Joy.DOWN) }
                    Btn("▶", Modifier.weight(1f), ghost = true, says = "Joystick right") { DashLink.onButton(ctx, Joy.RIGHT) }
                }
            }
        }

        Panel(Modifier.fillMaxWidth()) {
            Label("Refresh", C.Teal)
            Row2(Modifier.padding(top = 8.dp)) {
                Btn("Steady", Modifier.weight(1f), ghost = fps != 4) { DashLink.setFps(ctx, 4); fps = 4 }
                Btn("Faster", Modifier.weight(1f), ghost = fps != 6) { DashLink.setFps(ctx, 6); fps = 6 }
            }
            T("Faster sends half as many pictures again. If the dash stutters or ignores the joystick, go back to Steady.", 13, C.Dim, m = Modifier.padding(top = 8.dp))
        }

        Panel(Modifier.fillMaxWidth(), color = C.Card2.copy(alpha = 0.5f)) {
            Label("First time")
            T("1. Ignition on. On the dash set Appearance, Screen type to Digital.\n2. Tap Find and pick your dash, or type its Wi-Fi name exactly. The password is 12345678 unless you changed it.\n3. Accept Android's one-time \"Connect to device\" prompt.\n4. Close the Royal Enfield app first. Only one app can talk to the dash at a time.", 14, lh = lh, m = Modifier.padding(top = 8.dp))
            T("Mobile data keeps working while the dash Wi-Fi is joined. Sound stays in your helmet headset; the dash has no speaker.", 13, C.Dim, m = Modifier.padding(top = 10.dp))
        }
    }
}
