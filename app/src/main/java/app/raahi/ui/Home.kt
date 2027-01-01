package app.raahi.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.raahi.R
import app.raahi.core.Fmt
import app.raahi.core.Lines
import app.raahi.core.Live
import app.raahi.core.Ride
import app.raahi.core.Status
import app.raahi.core.Store
import java.util.Calendar

@Composable fun HomeScreen(store: Store, version: Int, onStart: () -> Unit, onLive: () -> Unit, onRide: (Ride) -> Unit, onProfile: () -> Unit, onGarage: () -> Unit = {}, onWhere: () -> Unit = {}) {
    val ctxH = androidx.compose.ui.platform.LocalContext.current
    val nudge = remember(version) { app.raahi.core.Garage.get(ctxH).nudge(System.currentTimeMillis()) }
    // only what this screen shows: otherwise the whole list is rebuilt on every GPS reading
    val status by remember { Live.state.map { it.status }.distinctUntilChanged() }.collectAsState(Live.state.value.status)
    val rides = remember(version, status == Status.IDLE) { store.rides.sortedByDescending { it.startedAt } }
    val total = remember(rides) { rides.sumOf { it.km } }
    val tag = remember { Lines.taglines.random() }
    val trip = store.activeTrip?.let { id -> store.trips.firstOrNull { it.id == id } }
    var sos by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)) {
        item {
            Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(C.Teal.copy(alpha = 0.13f), C.Bg)))) {
                Column(Modifier.padding(horizontal = 22.dp).padding(top = 14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        H("RAAHI", 24, C.Text, spacing = 0.3f)
                        Spacer(Modifier.weight(1f))
                        Pill("SOS", C.Red, onClick = { sos = true })
                        Spacer(Modifier.width(6.dp))
                        Pill("YOU", C.Text, onClick = onProfile)
                    }
                    Spacer(Modifier.height(26.dp))
                    H(Lines.greeting(store.rider, Calendar.getInstance().get(Calendar.HOUR_OF_DAY)), 30, lines = 3)
                    T(tag, 15, C.Dim, m = Modifier.padding(top = 8.dp))
                    Spacer(Modifier.height(22.dp))
                }
            }
        }
        item {
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (status == Status.IDLE) {
                    KickStart(onClick = onStart)
                    T(if (trip != null) "Counts towards ${trip.name}" else "One tap. Phone goes in the pocket.", 13, C.Faint, m = Modifier.padding(top = 4.dp))
                    Btn("Map · Where to?", Modifier.padding(horizontal = 20.dp).padding(top = 12.dp).fillMaxWidth(), ghost = true, onClick = onWhere)
                } else {
                    Panel(Modifier.padding(horizontal = 20.dp).fillMaxWidth(), color = C.Teal.copy(alpha = 0.12f), onClick = onLive) {
                        Label("Ride in progress", C.Teal)
                        Row(verticalAlignment = Alignment.Bottom) {
                            RunningKm(); H("  km", 22, C.Dim, m = Modifier.padding(bottom = 10.dp))
                            Spacer(Modifier.weight(1f)); Pill("OPEN", C.Teal, true)
                        }
                    }
                    Btn("Map · Where to?", Modifier.padding(horizontal = 20.dp).padding(top = 12.dp).fillMaxWidth(), ghost = true, onClick = onWhere)
                }
            }
        }
        item {
            Panel(Modifier.padding(horizontal = 20.dp).padding(top = 18.dp).fillMaxWidth()) {
                Label("Lifetime on the saddle")
                Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 2.dp)) {
                    Big("%,d".format(Math.round(total)), 62); H("  km", 22, C.Dim, m = Modifier.padding(bottom = 10.dp))
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth()) {
                    Stat("Rides", rides.size.toString(), "", Modifier.weight(1f), 26)
                    Stat("Saddle time", Fmt.dur(rides.sumOf { it.movingMs }), "", Modifier.weight(1.4f), 26)
                    Stat("Fastest", (rides.maxOfOrNull { it.maxKmh } ?: 0f).toInt().toString(), "km/h", Modifier.weight(1.1f), 26)
                }
                Lines.nextRank(total)?.let { (name, left) ->
                    Spacer(Modifier.height(16.dp))
                    val span = Lines.nextRank(total)!!.second + total
                    Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(C.Card2)) {
                        Box(Modifier.fillMaxWidth((total / span).toFloat().coerceIn(0.02f, 1f)).height(6.dp).background(C.Teal))
                    }
                    T("${left.toInt() + 1} km to \"$name\"", 13, C.Dim, m = Modifier.padding(top = 8.dp))
                }
            }
        }
        item {
            val now = System.currentTimeMillis(); val week = remember(version, rides.size) { app.raahi.core.Stats.daily(rides, now) }
            Panel(Modifier.padding(horizontal = 20.dp).padding(top = 12.dp).fillMaxWidth()) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f)) { Label("Last 7 days"); Row(verticalAlignment = Alignment.Bottom) { H(week.sumOf { it.second }.toInt().toString(), 34, C.Teal); H("  km", 16, C.Dim, m = Modifier.padding(bottom = 4.dp)) } }
                    Column(horizontalAlignment = Alignment.End) { Label("This month"); H("${app.raahi.core.Stats.monthKm(rides, now).toInt()} km", 22) }
                }
                Bars(week, Modifier.fillMaxWidth().padding(top = 14.dp))
                if (week.sumOf { it.second } == 0.0) T("A full week parked. The battery is writing its will.", 13, C.Dim, m = Modifier.padding(top = 10.dp))
            }
        }
        nudge?.let { n -> item { Panel(Modifier.padding(horizontal = 20.dp).padding(top = 12.dp).fillMaxWidth(), color = C.Amber.copy(alpha = 0.10f), pad = 16.dp, radius = 22.dp, onClick = onGarage) { Label("Garage", C.Amber); T(n, 15, m = Modifier.padding(top = 4.dp)) } } }
        item { Row(Modifier.padding(horizontal = 22.dp).padding(top = 26.dp, bottom = 10.dp)) { H("RIDES", 20, spacing = 0.1f) } }
        if (rides.isEmpty()) item { T(Lines.emptyGarage, 15, C.Dim, m = Modifier.padding(horizontal = 22.dp)) }
        items(rides, key = { it.id }) { r -> RideRow(store, r, Modifier.padding(horizontal = 20.dp, vertical = 5.dp)) { onRide(r) } }
    }
    if (sos) { val here = remember { lastKnown(ctxH) }
        SosSheet(here?.latitude ?: 0.0, here?.longitude ?: 0.0) { sos = false } }
    }
}

@Composable private fun RunningKm() {
    val km by remember { Live.state.map { Fmt.km(it.distanceM) }.distinctUntilChanged() }.collectAsState(Fmt.km(Live.state.value.distanceM))
    Big(km, 64)
}

@Composable fun RideRow(store: Store, r: Ride, m: Modifier = Modifier, onClick: () -> Unit) {
    // the route is read off the screen's thread, or scrolling stutters on every card that comes into view
    val pts by produceState(store.thumbReady(r.id) ?: emptyList(), r.id) { value = withContext(Dispatchers.IO) { store.thumb(r.id) } }
    Panel(m.fillMaxWidth(), pad = 16.dp, radius = 24.dp, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(62.dp).clip(RoundedCornerShape(18.dp)).background(C.Card2)) { Trace(pts, Modifier.fillMaxSize().padding(6.dp), 1.8.dp, dot = false) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                H(r.name, 20, lines = 1)
                T("${Fmt.day(r.startedAt)}  ·  ${Fmt.dur(r.movingMs)}  ·  top ${r.maxKmh.toInt()}", 13, C.Dim, lines = 1)
            }
            Column(horizontalAlignment = Alignment.End) { Big(Fmt.km(r.distanceM), 30, C.Teal); Label("km") }
        }
    }
}

@Composable fun Toggle(text: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Panel(Modifier.fillMaxWidth().semantics { role = Role.Switch; stateDescription = if (on) "On" else "Off" }, pad = 16.dp, radius = 20.dp, onClick = { onChange(!on) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            T(text, 15, m = Modifier.weight(1f).padding(end = 12.dp)); Pill(if (on) "ON" else "OFF", if (on) C.Teal else C.Faint, on, Modifier.unsaid())
        }
    }
}
