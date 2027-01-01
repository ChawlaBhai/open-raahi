package app.raahi.ui

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.raahi.nav.MapsListener
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.raahi.core.Live
import app.raahi.core.RideEngine
import app.raahi.core.RideService
import app.raahi.dash.DashLink
import app.raahi.dash.DashRenderer
import app.raahi.dash.DashState
import app.raahi.nav.GoogleRoute
import app.raahi.nav.NavService
import app.raahi.nav.Routing
import app.raahi.nav.Search

/** A route or place from Google Maps, turned into Raahi's own. */
class Imported(val to: Place, val stops: List<Place>, val options: List<Route>, val chosen: Route, val note: String)

/** Blocking. `lat`/`lon` are where the rider is. Throws with a sentence the rider can read. */
fun importShared(text: String, lat: Double, lon: Double, avoidHighways: Boolean): Imported {
    val shared = GoogleRoute.read(text)
    val points = shared.url?.let { url ->
        val full = runCatching { GoogleRoute.expand(url) }.getOrElse { error("Couldn't open the Google Maps link. Check your internet and try again.") }
        GoogleRoute.points(full)
    } ?: Search.coordinates(text)?.let { listOf(GoogleRoute.Point("", it.lat, it.lon)) } ?: emptyList()
    if (points.isEmpty()) error("That doesn't have a place or route in it. In Google Maps open Directions, then ⋮, then Share directions.")

    // where Google gave only a name, find it on the free map; an unnamed point with no position means "your location"
    var places = points.mapNotNull { p ->
        if (p.lat != null && p.lon != null) p to Place(p.name, if (p.via) "Via point" else "", p.lat, p.lon)
        else if (p.name.isBlank()) null
        else p to (Search.find(p.name, lat, lon, true).firstOrNull() ?: error("Couldn't find \"${p.name}\" on the free map. In Google Maps press and hold the spot, then share that pin."))
    }.map { it.second }
    // the start of the shared route is where the rider already is: no need to ride to it
    if (places.size > 1 && RideEngine.haversine(lat, lon, places.first().lat, places.first().lon) < 1500) places = places.drop(1)
    if (places.isEmpty()) error("That route starts and ends where you are.")
    places = places.mapIndexed { i, p -> if (p.name.isNotBlank()) p else if (p.detail == "Via point") p.copy(name = "Via point") else if (i == places.lastIndex) Search.name(p.lat, p.lon) else p.copy(name = "Stop ${i + 1}") }

    val to = places.last(); val stops = places.dropLast(1)
    val options = Routing.routes(lat, lon, null, stops, to, avoidHighways)
    if (options.isEmpty()) error("No road route found to ${to.name}.")
    // without stops there are alternatives: take the one nearest in length to the line Google drew
    val chosen = shared.km?.let { km -> options.minByOrNull { kotlin.math.abs(it.metres / 1000 - km) } } ?: options.first()
    val here = "%.0f km".format(chosen.metres / 1000)
    val note = when {
        shared.url == null -> ""
        shared.km == null -> "From Google Maps."
        kotlin.math.abs(chosen.metres / 1000 - shared.km) > maxOf(2.0, shared.km * 0.12) ->
            "Google's route is %.0f km, this one is %s. Google shares stops, not the line: add a stop on the road you want there and share again.".format(shared.km, here)
        else -> "From Google Maps: %.0f km there, %s here.".format(shared.km, here)
    }
    return Imported(to, stops, options, chosen, note)
}

fun openGoogleMaps(ctx: Context) {
    val i = ctx.packageManager.getLaunchIntentForPackage("com.google.android.apps.maps") ?: Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://maps.google.com/"))
    runCatching { ctx.startActivity(i) }.onFailure { Toast.makeText(ctx, "Google Maps isn't on this phone.", Toast.LENGTH_LONG).show() }
}

fun clipboard(ctx: Context): String = ctx.getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()

/** Shown on "Where to" before a destination is picked: how to bring a route over, with live traffic decided in Google's app. */
@Composable fun GoogleGuide(onPaste: (String) -> Unit) {
    val ctx = LocalContext.current
    Panel(Modifier.fillMaxWidth().padding(top = 8.dp), pad = 14.dp) {
        Label("Best way: plan it in Google Maps", C.Teal)
        T("1. Search the place, tap Directions, add stops, pick the fastest road.\n2. ⋮ at the top, Share directions.\n3. Pick Raahi. It opens here, ready for the dash.", 14, m = Modifier.padding(top = 6.dp))
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.spacedBy(10.dp)) {
            Btn("Google Maps", Modifier.weight(1f)) { openGoogleMaps(ctx) }
            Btn("Paste", Modifier.weight(1f), ghost = true) {
                val t = clipboard(ctx)
                if (GoogleRoute.looksShared(t) || Search.coordinates(t) != null) onPaste(t)
                else Toast.makeText(ctx, "Copy a Google Maps link or a pin's numbers first.", Toast.LENGTH_LONG).show()
            }
        }
    }
}

/** The button for riding with Google Maps behind Raahi's screen, or for switching that on the first time. */
@Composable fun GoogleStart(m: Modifier, onGo: () -> Unit) {
    val ctx = LocalContext.current
    var allowed by remember { mutableStateOf(MapsListener.allowed(ctx)) }
    LaunchedEffect(Unit) { while (true) { delay(1000); allowed = MapsListener.allowed(ctx) } }
    if (allowed) Btn("Start with live traffic", m) { onGo() }
    else {
        Btn("Switch on live traffic for the dash", m) { openNoticeAccess(ctx) }
        T("Turn on Raahi in the list, then come back. Raahi reads only Google Maps' navigation notice.", 12, C.Faint, m = Modifier.padding(top = 4.dp))
    }
}

@Composable fun GoogleStartSwitch() {
    val ctx = LocalContext.current
    var allowed by remember { mutableStateOf(MapsListener.allowed(ctx)) }
    LaunchedEffect(Unit) { while (true) { delay(1000); allowed = MapsListener.allowed(ctx) } }
    Btn(if (allowed) "Switched on. Change" else "Switch on", Modifier.fillMaxWidth().padding(top = 10.dp), ghost = allowed) { openNoticeAccess(ctx) }
}

fun openNoticeAccess(ctx: Context) {
    runCatching { ctx.startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
}

/** Raahi's screen on the dash, Google Maps thinking behind it: same stops, its traffic, its arrival time. */
fun startWithGoogle(ctx: Context, record: Boolean) {
    val to = Plan.to ?: return
    val stops = Plan.stops
    startOnDash(ctx, record)
    // this form starts guiding at once, with the stops; "l" is Google's two-wheeler roads
    val url = Uri.parse("google.navigation:q=${to.lat},${to.lon}" +
        (if (stops.isEmpty()) "" else "&waypoints=" + stops.joinToString("|") { "${it.lat},${it.lon}" }) + "&mode=l")
    val handler = Handler(Looper.getMainLooper())
    var waited = 0
    // Maps comes to the front only once the dash is joined, so Android's "connect to device" question is not hidden
    fun go() {
        if (DashLink.state.value == DashState.CONNECTING && waited++ < 24) { handler.postDelayed({ go() }, 500); return }
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, url).setPackage(MapsListener.MAPS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { Toast.makeText(ctx, "Couldn't open Google Maps.", Toast.LENGTH_LONG).show() }
    }
    handler.postDelayed({ go() }, 800)
}

/** Is the Tripper Dash set up on this phone? */
fun dashSaved(ctx: Context) = ctx.getSharedPreferences("raahi", Context.MODE_PRIVATE).getString("dashSsid", "").orEmpty().isNotBlank()

/** Guidance on the bike's own dash: starts navigating, joins the dash and shows Raahi's map there. */
fun startOnDash(ctx: Context, record: Boolean) {
    val p = ctx.getSharedPreferences("raahi", Context.MODE_PRIVATE)
    if (!app.raahi.nav.Nav.active) NavService.start(ctx, false)
    if (record && !Live.active) RideService.send(ctx, RideService.START)
    if (DashLink.state.value == DashState.IDLE || DashLink.state.value == DashState.FAILED)
        DashLink.start(ctx, p.getString("dashSsid", "").orEmpty(), p.getString("dashPass", DashLink.DEFAULT_PASS).orEmpty())
    else DashLink.page.value = DashRenderer.NAV_PAGE
    Toast.makeText(ctx, "Sending the route to the dash", Toast.LENGTH_SHORT).show()
}
