package app.raahi.ui

import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.raahi.core.Fmt
import app.raahi.core.Lines
import app.raahi.core.PackItem
import app.raahi.core.Ride
import app.raahi.core.Store
import app.raahi.core.Trip

@Composable fun TripsScreen(store: Store, version: Int, onOpen: (Trip) -> Unit, onChanged: () -> Unit) {
    var name by remember { mutableStateOf("") }
    val trips = remember(version) { store.trips.sortedByDescending { it.createdAt } }
    fun add() { val n = name.trim().ifEmpty { "Trip on " + java.text.SimpleDateFormat("d MMM", java.util.Locale.ENGLISH).format(java.util.Date()) }; run { val t = Trip(Store.newId(), n, "", System.currentTimeMillis()); store.trips.add(t); store.save(); name = ""; onChanged(); onOpen(t) } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            H("TRIPS", 30, spacing = 0.08f)
            T("A trip is many rides under one name. Ladakh in nine days, Goa over a long weekend. Every day gets its own ride, the trip adds them up.", 14, C.Dim, m = Modifier.padding(top = 6.dp, bottom = 6.dp))
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Field(name, { name = it }, "Trip name", Modifier.weight(1f), onDone = ::add)
                Btn("Plan", onClick = ::add)
            }
        }
        if (trips.isEmpty()) item { T(Lines.emptyTrips, 15, C.Dim, m = Modifier.padding(top = 10.dp)) }
        items(trips, key = { it.id }) { t ->
            val rides = store.ridesOf(t.id); val active = store.activeTrip == t.id
            Panel(Modifier.fillMaxWidth(), onClick = { onOpen(t) }, color = if (active) C.Teal.copy(alpha = 0.10f) else C.Card) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    H(t.name.uppercase(), 24, m = Modifier.weight(1f), spacing = 0.04f)
                    if (active) Pill("RIDING THIS", C.Teal, true)
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth()) {
                    Stat("Distance", "%,d".format(rides.sumOf { it.km }.toInt()), "km", Modifier.weight(1f), 28, C.Teal)
                    Stat("Days", days(rides).size.toString(), "", Modifier.weight(0.6f), 28)
                    Stat("Packed", "${t.pack.count { it.done }}/${t.pack.size}", "", Modifier.weight(0.8f), 28)
                }
            }
        }
    }
}

private fun days(rides: List<Ride>): List<Pair<String, List<Ride>>> = rides.groupBy { Fmt.day(it.startedAt) }.toList()

@Composable fun TripScreen(store: Store, trip: Trip, version: Int, onBack: () -> Unit, onRide: (Ride) -> Unit, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    var rev by remember { mutableIntStateOf(0) }
    var text by remember { mutableStateOf("") }
    var who by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    val rides = remember(version, rev) { store.ridesOf(trip.id) }
    val pack = remember(rev) { trip.pack.toList() }
    val active = store.activeTrip == trip.id
    fun touch() { store.save(); rev++; onChanged() }
    fun add() { val t = text.trim(); if (t.isNotEmpty()) { trip.pack.add(PackItem(Store.newId(), t, who.trim())); text = ""; touch() } }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 30.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Pill("BACK", C.Dim, onClick = onBack); Spacer(Modifier.weight(1f))
                Pill(if (active) "RIDING THIS TRIP" else "RIDE THIS TRIP", C.Teal, active) { store.activeTrip = if (active) null else trip.id; rev++; onChanged() }
            }
            H(trip.name.uppercase(), 34, m = Modifier.padding(top = 16.dp), lines = 2, spacing = 0.04f)
            T(if (active) "New rides get added here on their own." else "Tap \"Ride this trip\" before you leave. Each day's ride then lands here.", 14, C.Dim, m = Modifier.padding(top = 4.dp))
        }
        item {
            Panel(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.Bottom) { Big("%,d".format(rides.sumOf { it.km }.toInt()), 60, C.Teal); H("  km", 22, C.Dim, m = Modifier.padding(bottom = 10.dp)) }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth()) {
                    Stat("Days", days(rides).size.toString(), "", Modifier.weight(0.7f), 26)
                    Stat("Saddle time", Fmt.dur(rides.sumOf { it.movingMs }), "", Modifier.weight(1.3f), 26)
                    Stat("Top", (rides.maxOfOrNull { it.maxKmh } ?: 0f).toInt().toString(), "km/h", Modifier.weight(1f), 26)
                }
            }
        }
        days(rides).forEachIndexed { i, (day, list) ->
            item { Row(Modifier.padding(top = 10.dp, start = 2.dp), verticalAlignment = Alignment.Bottom) { H("DAY ${i + 1}", 20, C.Teal, spacing = 0.1f); T("   $day  ·  ${list.sumOf { it.km }.toInt()} km", 13, C.Dim) } }
            items(list, key = { it.id }) { r -> RideRow(store, r) { onRide(r) } }
        }
        item {
            Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                H("PACKING AND WHO BRINGS WHAT", 20, m = Modifier.weight(1f), spacing = 0.08f)
                if (pack.isNotEmpty()) Pill("SEND", C.Teal) { sharePack(ctx, trip) }
            }
            T(Lines.packPuns[trip.name.length % Lines.packPuns.size], 13, C.Dim, m = Modifier.padding(top = 4.dp))
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(text, { text = it }, "Add an item", Modifier.weight(1.5f), onDone = ::add, size = 15)
                Field(who, { who = it }, "Who", Modifier.weight(0.8f), onDone = ::add, size = 15)
                Btn("+", says = "Add to the packing list", onClick = ::add)
            }
        }
        if (pack.isEmpty()) item { Pill("ADD THE USUAL RIDER KIT", C.Teal) { Lines.starterPack.forEach { (g, list) -> list.forEach { trip.pack.add(PackItem(Store.newId(), it, "", false, g)) } }; touch() } }
        items(pack.sortedBy { it.done }, key = { it.id }) { p ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(C.Card).toggleable(p.done, role = Role.Checkbox) { p.done = it; touch() }.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(24.dp).clip(RoundedCornerShape(8.dp)).background(if (p.done) C.Teal else C.Card2), contentAlignment = Alignment.Center) { if (p.done) H("✓", 16, C.Bg, m = Modifier.unsaid()) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    T(p.text, 15, if (p.done) C.Faint else C.Text, lines = 2)
                    if (p.group.isNotBlank()) Label(p.group, C.Faint)
                }
                if (p.who.isNotBlank()) Pill(p.who.uppercase(), C.Amber)
                Spacer(Modifier.width(6.dp))
                H("×", 22, C.Faint, FontWeight.Medium, Modifier.clickable { trip.pack.remove(p); touch() }.says("Remove ${p.text}").padding(horizontal = 8.dp))
            }
        }
        item {
            Spacer(Modifier.height(16.dp))
            if (!confirm) Pill("DELETE THIS TRIP", C.Red) { confirm = true }
            else Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                T("Rides stay, the trip goes.", 14, C.Dim)
                Pill("DELETE", C.Red, true) { store.rides.filter { it.tripId == trip.id }.forEach { it.tripId = null }; if (active) store.activeTrip = null; store.trips.remove(trip); store.save(); onChanged(); onBack() }
                Pill("KEEP", C.Teal) { confirm = false }
            }
        }
    }
}

private fun sharePack(ctx: android.content.Context, trip: Trip) {
    val sb = StringBuilder("${trip.name}: who brings what\n")
    trip.pack.groupBy { it.who.ifBlank { "Everyone" } }.forEach { (w, list) -> sb.append("\n$w\n"); list.forEach { sb.append(if (it.done) "  [x] " else "  [ ] ").append(it.text).append('\n') } }
    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, sb.toString().trim()), "Send list"))
}
