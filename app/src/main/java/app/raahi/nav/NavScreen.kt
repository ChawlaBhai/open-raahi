package app.raahi.nav

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DirectionsBoat
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.ForkLeft
import androidx.compose.material.icons.rounded.ForkRight
import androidx.compose.material.icons.rounded.Merge
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.RampLeft
import androidx.compose.material.icons.rounded.RampRight
import androidx.compose.material.icons.rounded.RoundaboutLeft
import androidx.compose.material.icons.rounded.Straight
import androidx.compose.material.icons.rounded.TurnLeft
import androidx.compose.material.icons.rounded.TurnRight
import androidx.compose.material.icons.rounded.TurnSharpLeft
import androidx.compose.material.icons.rounded.TurnSharpRight
import androidx.compose.material.icons.rounded.TurnSlightLeft
import androidx.compose.material.icons.rounded.TurnSlightRight
import androidx.compose.material.icons.rounded.UTurnRight
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import app.raahi.core.Fix
import app.raahi.core.Fmt
import app.raahi.core.Live
import app.raahi.ui.Big
import app.raahi.ui.Btn
import app.raahi.ui.C
import app.raahi.ui.H
import app.raahi.ui.Label
import app.raahi.ui.NavMap
import app.raahi.ui.Panel
import app.raahi.ui.Pill
import app.raahi.ui.Pin
import app.raahi.ui.Plan
import app.raahi.ui.Rider
import app.raahi.ui.Stat
import app.raahi.ui.T
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun icon(t: Turn) = when (t) {
    Turn.START -> Icons.Rounded.Navigation; Turn.STRAIGHT -> Icons.Rounded.Straight
    Turn.SLIGHT_LEFT -> Icons.Rounded.TurnSlightLeft; Turn.LEFT -> Icons.Rounded.TurnLeft; Turn.SHARP_LEFT -> Icons.Rounded.TurnSharpLeft
    Turn.SLIGHT_RIGHT -> Icons.Rounded.TurnSlightRight; Turn.RIGHT -> Icons.Rounded.TurnRight; Turn.SHARP_RIGHT -> Icons.Rounded.TurnSharpRight
    Turn.UTURN -> Icons.Rounded.UTurnRight                       // traffic keeps left in India, so U-turns go to the right
    Turn.KEEP_LEFT -> Icons.Rounded.ForkLeft; Turn.KEEP_RIGHT -> Icons.Rounded.ForkRight
    Turn.EXIT_LEFT -> Icons.Rounded.RampLeft; Turn.EXIT_RIGHT -> Icons.Rounded.RampRight
    Turn.MERGE -> Icons.Rounded.Merge; Turn.ROUNDABOUT -> Icons.Rounded.RoundaboutLeft
    Turn.FERRY -> Icons.Rounded.DirectionsBoat; Turn.ARRIVE -> Icons.Rounded.Flag
}

/** Full-screen guidance: the turn in letters big enough to read from the saddle, the map heading up underneath. */
@Composable fun NavScreen(onBack: () -> Unit, onRide: () -> Unit) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val s = Nav.state.collectAsState().value ?: return
    val route = Plan.route
    val saved = remember { Saved.get(ctx) }
    var follow by remember { mutableStateOf(true) }
    var sos by remember { mutableStateOf(false) }
    var voice by remember { mutableStateOf(saved.voice) }
    var fast by remember { mutableStateOf(NavService.simFast) }
    var kind by remember { mutableStateOf<PoiKind?>(null) }
    var pois by remember { mutableStateOf<List<Poi>>(emptyList()) }
    var note by remember { mutableStateOf("") }
    DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }

    fun find(k: PoiKind) {
        if (kind == k) { kind = null; pois = emptyList(); note = ""; return }
        val r = route ?: return
        kind = k; pois = emptyList(); note = "Looking ahead for ${k.label.lowercase()}…"
        val done = (Geo.cumulative(r.line).last() - s.remainingM).coerceAtLeast(0.0)
        scope.launch {
            val res = withContext(Dispatchers.IO) { runCatching { Pois.find(k, r.line, done) } }
            if (kind != k) return@launch
            pois = res.getOrDefault(emptyList()).filter { it.along > 0 }.take(8)
            note = if (res.isFailure) { kind = null; "The places server is busy. Try again shortly." } else if (pois.isEmpty()) "None mapped ahead on this route." else ""
        }
    }
    fun addStop(p: Place) {
        val r = route ?: return
        note = "Adding the stop…"
        val stops = Plan.ordered(remainingStops(r, s.remainingM) + p)
        val to = r.to
        scope.launch {
            val res = withContext(Dispatchers.IO) { runCatching { Routing.routes(s.lat, s.lon, s.bearing.takeIf { s.speedKmh > 10 }, stops, to, saved.avoidHighways).firstOrNull() }.getOrNull() }
            if (res == null) { note = "Couldn't add the stop. Check your internet."; return@launch }
            Plan.stops = stops; Plan.options = listOf(res); Plan.route = res; kind = null; pois = emptyList(); note = ""
            NavService.start(ctx, s.simulated)
        }
    }

    Column(Modifier.fillMaxSize()) {
        // the next turn
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(top = 6.dp).clip(RoundedCornerShape(24.dp)).background(if (s.offRoute) C.Red.copy(alpha = 0.22f) else C.Card2).padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon(s.turn), null, Modifier.size(84.dp), tint = C.Teal)   // the words beside it say the turn
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Big(if (s.arrived) "Arrived" else if (!s.gps && !s.simulated) "GPS…" else Guide.short(s.toTurnM), 62)
                    H(if (s.rerouting) "Finding a new route…" else s.instruction.ifBlank { "Waiting for a GPS fix" }, 22, lines = 3)
                }
                s.thenTurn?.let { Column(horizontalAlignment = Alignment.CenterHorizontally) { Label("Then"); Icon(icon(it), it.name.lowercase().replace('_', ' '), Modifier.size(40.dp), tint = C.Dim) } }
            }
            s.note?.let { T(it, 13, C.Amber, m = Modifier.padding(top = 6.dp)) }
        }
        Box(Modifier.fillMaxWidth().weight(1f).padding(top = 6.dp)) {
            val pins = remember(route, pois) { pois.map { Pin(it.place.lat, it.place.lon, "poi") } + (route?.stops?.map { Pin(it.lat, it.lon, "stop") } ?: emptyList()) + listOfNotNull(route?.to?.let { Pin(it.lat, it.lon, "to") }) }
            NavMap(route?.line ?: emptyList(), Modifier.fillMaxSize(), pins = pins,
                me = if (s.lat == 0.0) null else Rider(s.lat, s.lon, s.bearing), follow = follow && s.lat != 0.0,
                // closer in for a junction, further out on an open road
                zoom = if (s.toTurnM < 200) 17.2 else if (s.speedKmh > 60) 15.2 else 16.2,
                fit = "overview", onPan = { follow = false })
            Row(Modifier.align(Alignment.TopStart).padding(10.dp), Arrangement.spacedBy(8.dp)) {
                Box(Modifier.clip(RoundedCornerShape(24.dp)).background(C.Bg)) { Pill("SOS", C.Red, onClick = { sos = true }) }
                if (s.simulated) {
                    Pill("SIMULATION", C.Red, true)
                    Box(Modifier.clip(RoundedCornerShape(24.dp)).background(C.Bg)) { Pill(if (fast) "5×" else "1×", C.Amber, fast, onClick = { fast = !fast; NavService.simFast = fast }) }
                } else {
                    Column(Modifier.clip(RoundedCornerShape(16.dp)).background(C.Bg.copy(alpha = 0.85f)).padding(horizontal = 14.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Big(if (s.gps) s.speedKmh.toInt().toString() else "--", 34); Label("km/h")
                    }
                }
            }
            Box(Modifier.align(Alignment.BottomEnd).padding(10.dp).clip(RoundedCornerShape(24.dp)).background(C.Bg)) { Pill(if (follow) "OVERVIEW" else "RE-CENTRE", C.Teal, !follow, onClick = { follow = !follow }) }
            if (pois.isNotEmpty() || note.isNotEmpty()) Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = 260.dp).background(C.Bg.copy(alpha = 0.95f)).verticalScroll(rememberScrollState()).padding(10.dp)) {
                if (note.isNotEmpty()) T(note, 14, C.Dim)
                val done = route?.let { it.metres - s.remainingM } ?: 0.0
                pois.forEach { p ->
                    Panel(Modifier.fillMaxWidth().padding(bottom = 6.dp), pad = 14.dp, radius = 14.dp, onClick = { addStop(p.place) }) {
                        H(p.place.name, 20); T("in ${Fmt.km(p.along.coerceAtLeast(0.0))} km · ${p.off.toInt()} m off the road · tap to add as a stop", 13, C.Dim)
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth()) {
                Stat("Left", Guide.short(s.remainingM), "", Modifier.weight(1f), 28)
                Stat("Time", if (s.remainingS > 0) minutes(s.remainingS) else "--", "", Modifier.weight(1f), 28)
                Stat("Arrive", s.eta() ?: "--", "", Modifier.weight(1.2f), 28)
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                PoiKind.entries.forEach { k -> Pill(k.label.uppercase(), C.Amber, kind == k, onClick = { find(k) }) }
                Pill(if (voice) "VOICE ON" else "MUTED", C.Teal, voice, onClick = { voice = !voice; saved.voice = voice })
            }
            if (!s.simulated && app.raahi.ui.dashSaved(ctx) && app.raahi.dash.DashLink.state.collectAsState().value.let { it == app.raahi.dash.DashState.IDLE || it == app.raahi.dash.DashState.FAILED })
                Btn("Show on Tripper Dash", Modifier.fillMaxWidth().padding(top = 10.dp), ghost = true) { app.raahi.ui.startOnDash(ctx, false) }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.spacedBy(10.dp)) {
                var ending by remember { mutableStateOf(false) }   // a glove brushing the screen must not end the route
                androidx.compose.runtime.LaunchedEffect(ending) { if (ending) { kotlinx.coroutines.delay(3000); ending = false } }
                Btn(if (s.arrived) "Done" else if (ending) "Tap again" else "End", Modifier.weight(1f), C.Red) { if (s.arrived || ending) { NavService.stop(ctx); Plan.clear() } else ending = true }
                if (Live.active) Btn("Ride", Modifier.weight(1f), ghost = true, onClick = onRide)      // never start recording from here by surprise
                Btn("Hide", Modifier.weight(1f), C.Dim, ghost = true, onClick = onBack)
            }
        }
    }
    if (sos) app.raahi.ui.SosSheet(s.lat, s.lon) { sos = false }
}

private fun minutes(seconds: Double): String { val m = ((seconds + 59) / 60).toInt(); return if (m < 60) "$m min" else "%dh %02dm".format(m / 60, m % 60) }

/** Stops the rider has not reached yet. */
fun remainingStops(r: Route, remainingM: Double): List<Place> {
    val done = Geo.cumulative(r.line).last() - remainingM
    return r.stops.filterIndexed { i, _ -> (r.stopAt.getOrNull(i) ?: Double.MAX_VALUE) > done + 30 }
}
