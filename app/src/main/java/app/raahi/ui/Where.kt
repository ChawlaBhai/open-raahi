package app.raahi.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import app.raahi.core.Fmt
import app.raahi.core.Live
import app.raahi.core.RideEngine
import app.raahi.core.RideService
import app.raahi.nav.Geo
import app.raahi.nav.Gpx
import app.raahi.nav.Nav
import app.raahi.nav.NavScreen
import app.raahi.nav.NavService
import app.raahi.nav.Poi
import app.raahi.nav.PoiKind
import app.raahi.nav.Pois
import app.raahi.nav.Routing
import app.raahi.nav.Saved
import app.raahi.nav.Search
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

typealias Place = app.raahi.nav.Place
typealias Route = app.raahi.nav.Route

/** The trip being planned. `route` is the chosen line; the ride screen and the car screen draw it too. */
object Plan {
    var route by mutableStateOf<Route?>(null)
    var options by mutableStateOf<List<Route>>(emptyList())
    var to by mutableStateOf<Place?>(null)
    var stops by mutableStateOf<List<Place>>(emptyList())
    var open by mutableStateOf(false)   // another screen asking for the map, with a destination set
    var incoming by mutableStateOf<String?>(null)   // text just shared from Google Maps, waiting to be read
    var note by mutableStateOf("")                  // what to say about an imported route
    fun clear() { route = null; options = emptyList(); to = null; stops = emptyList(); note = "" }

    /** Stops in the order the current line passes them, so a pump added later does not send the rider back. */
    fun ordered(all: List<Place>): List<Place> {
        val line = route?.line ?: return all
        val cum = Geo.cumulative(line)
        fun along(p: Place): Double {
            var best = Double.MAX_VALUE; var at = 0.0
            for (i in 0 until line.size - 1) { val (d, t) = Geo.project(p.lat, p.lon, line[i], line[i + 1]); if (d < best) { best = d; at = cum[i] + (cum[i + 1] - cum[i]) * t } }
            return at
        }
        return all.sortedBy { along(it) }
    }
}

/** Where the phone is right now, for drawing only. Uses every source, so the map has a position before satellites lock. */
@SuppressLint("MissingPermission")
@Composable fun rememberHere(): Location? {
    val ctx = LocalContext.current
    var here by remember { mutableStateOf<Location?>(null) }
    val allowed = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    DisposableEffect(allowed) {
        val lm = ctx.getSystemService(LocationManager::class.java)
        val listener = object : LocationListener {
            override fun onLocationChanged(l: Location) {
                val old = here
                // a coarse fix must not overwrite a fresh sharp one
                if (old == null || l.accuracy <= old.accuracy * 1.5f || l.time - old.time > 8000) here = l
            }
            override fun onProviderEnabled(p: String) {}
            override fun onProviderDisabled(p: String) {}
            @Deprecated("") override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
        }
        if (allowed) {
            val providers = lm.getProviders(true).filter { it != LocationManager.PASSIVE_PROVIDER }
            here = providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
            providers.forEach { runCatching { lm.requestLocationUpdates(it, 1500L, 0f, listener, Looper.getMainLooper()) } }
        }
        onDispose { lm.removeUpdates(listener) }
    }
    return here
}

@SuppressLint("MissingPermission")
fun lastKnown(ctx: Context): Location? = runCatching {
    val lm = ctx.getSystemService(LocationManager::class.java)
    lm.getProviders(true).mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
}.getOrNull()

fun locationOn(ctx: Context) = ctx.getSystemService(LocationManager::class.java).isLocationEnabled
fun openLocationSettings(ctx: Context) { runCatching { ctx.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) } }

/** The fallback for a rider who wants live traffic: hand the destination to Google Maps in two-wheeler mode. */
fun navigate(ctx: Context, p: Place) {
    val i = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=${p.lat},${p.lon}&mode=l")).setPackage("com.google.android.apps.maps")
    runCatching { ctx.startActivity(i) }.onFailure { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:${p.lat},${p.lon}?q=${p.lat},${p.lon}"))) } }
}

/** Google knows far more places than the free map does. */
fun searchGoogle(ctx: Context, words: String) {
    val i = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(words))).setPackage("com.google.android.apps.maps")
    runCatching { ctx.startActivity(i) }
}

private fun share(ctx: Context, r: Route) {
    runCatching {
        val f = java.io.File(ctx.cacheDir, "share/raahi-route.gpx").apply { parentFile?.mkdirs() }
        f.writeText(Gpx.write(r))
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/gpx+xml").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share route"))
    }.onFailure { Toast.makeText(ctx, "Couldn't share the route.", Toast.LENGTH_SHORT).show() }
}

@Composable fun WhereScreen(onBack: () -> Unit, onRide: () -> Unit) {
    val nav by Nav.state.collectAsState()
    if (nav != null) NavScreen(onBack, onRide) else Planner(onBack, onRide)
}

@Composable private fun Planner(onBack: () -> Unit, onRide: () -> Unit) {
    val ctx = LocalContext.current
    val here = rememberHere()
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val saved = remember { Saved.get(ctx) }
    var edit by remember { mutableIntStateOf(0) }                 // bumps when saved places change
    var q by remember { mutableStateOf("") }
    var typing by remember { mutableStateOf(false) }              // the search sheet is open
    var adding by remember { mutableStateOf(false) }              // the next place picked is a stop
    var found by remember { mutableStateOf<List<Place>>(emptyList()) }
    var card by remember { mutableStateOf<Place?>(null) }         // a place being looked at
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var pois by remember { mutableStateOf<List<Poi>>(emptyList()) }
    var poiKind by remember { mutableStateOf<PoiKind?>(null) }
    var avoid by remember { mutableStateOf(saved.avoidHighways) }
    var record by remember { mutableStateOf(saved.record) }
    var ticket by remember { mutableIntStateOf(0) }
    val route = Plan.route
    if (Plan.incoming != null && card != null) card = null
    val recents = remember(edit) { saved.recents }
    val favourites = remember(edit) { saved.favourites }
    val home = remember(edit) { saved.home }
    val work = remember(edit) { saved.work }

    suspend fun look(words: String, typed: Boolean) {
        val r = withContext(Dispatchers.IO) { runCatching { Search.find(words, here?.latitude, here?.longitude, typed) } }
        if (words != q.trim()) return          // the rider has typed on
        found = r.getOrDefault(emptyList())
        note = if (r.isFailure) "Couldn't reach the place search. Check your internet." else if (found.isEmpty() && typed) "Not in the free map. Long-press the spot on the map, or try Google Maps." else ""
    }
    LaunchedEffect(q) {                        // suggestions as you type
        val words = q.trim()
        if (words.length < 3) { found = emptyList(); return@LaunchedEffect }
        delay(450); look(words, false)
    }

    fun plan() {
        val to = Plan.to ?: return
        val from = here ?: run { note = "Waiting for your position first."; return }
        val mine = ++ticket
        busy = true; note = "Finding the road…"; pois = emptyList(); poiKind = null
        scope.launch {
            val stops = Plan.stops
            val r = withContext(Dispatchers.IO) { runCatching { Routing.routes(from.latitude, from.longitude, null, stops, to, avoid) } }
            if (mine != ticket) return@launch
            busy = false
            val list = r.getOrDefault(emptyList())
            Plan.options = list; Plan.route = list.firstOrNull()
            note = if (r.isFailure) "Couldn't reach the route service. Check your internet." else if (list.isEmpty()) "No road route found." else ""
        }
    }
    fun bring(text: String) { Plan.incoming = text; focus.clearFocus(); typing = false; q = ""; found = emptyList(); card = null }
    // a route from Google Maps: read it once we know where the rider is
    LaunchedEffect(Plan.incoming, here != null) {
        val text = Plan.incoming ?: return@LaunchedEffect
        val from = here ?: run { note = "Got your Google Maps route. Waiting for your position…"; return@LaunchedEffect }
        val mine = ++ticket
        busy = true; note = "Reading your Google Maps route…"; pois = emptyList(); poiKind = null
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { importShared(text, from.latitude, from.longitude, avoid) } }
            if (mine != ticket) return@launch
            busy = false; Plan.incoming = null
            r.onSuccess { Plan.to = it.to; Plan.stops = it.stops; Plan.options = it.options; Plan.route = it.chosen; Plan.note = it.note; note = ""; saved.used(it.to); edit++ }
                .onFailure { note = (it as? IllegalStateException)?.message ?: "Couldn't read that route. Check your internet and try again." }
        }
    }
    fun pick(p: Place) {
        focus.clearFocus(); typing = false; q = ""; found = emptyList(); card = null; Plan.note = ""
        saved.used(p); edit++
        if (adding && Plan.to != null) Plan.stops = Plan.ordered(Plan.stops + p) else { Plan.to = p; Plan.stops = emptyList() }
        adding = false; plan()
    }
    fun choose(p: Place) { focus.clearFocus(); typing = false; if (adding) pick(p) else card = p }
    // a route drawn from somewhere the rider no longer is gets drawn again from here
    var checked by remember { mutableStateOf(false) }
    LaunchedEffect(here != null) {
        val at = here ?: return@LaunchedEffect
        val r = Plan.route ?: return@LaunchedEffect
        if (checked || r.steps.isEmpty() || r.line.isEmpty()) return@LaunchedEffect      // a GPX track is kept as it is
        checked = true
        if (RideEngine.haversine(at.latitude, at.longitude, r.line.first().lat, r.line.first().lon) > 200) { Plan.note = ""; plan() }
    }
    // a destination picked before the first position arrived
    LaunchedEffect(here != null) { if (here != null && route == null && Plan.to != null && !busy) plan() }

    fun along(kind: PoiKind) {
        if (poiKind == kind) { poiKind = null; pois = emptyList(); return }
        val line = route?.line ?: here?.let { listOf(app.raahi.core.Fix(0, it.latitude, it.longitude, 0f, 0f, 0.0)) } ?: run { note = "Waiting for your position first."; return }
        poiKind = kind; pois = emptyList(); note = "Looking for ${kind.label.lowercase()}…"
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { Pois.find(kind, line, 0.0) } }
            if (poiKind != kind) return@launch
            pois = r.getOrDefault(emptyList())
            note = if (r.isFailure) { poiKind = null; "The places server is busy. Try again in a minute." } else if (pois.isEmpty()) "None mapped ${if (route != null) "along this route" else "within 5 km"}. That does not mean there is none." else ""
        }
    }

    val gpx = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openInputStream(uri)?.use { Gpx.read(it) } }.getOrNull() }
            if (r == null) note = "That file has no route or track in it."
            else { ticket++; busy = false; typing = false; Plan.stops = emptyList(); Plan.to = r.to; Plan.options = listOf(r); Plan.route = r; note = "" }
        }
    }

    fun begin(sim: Boolean) {
        if (Plan.route == null) return
        NavService.start(ctx, sim)
        if (!sim && record && !Live.active) RideService.send(ctx, RideService.START)
    }

    BackHandler(typing || card != null || adding) { focus.clearFocus(); typing = false; card = null; adding = false; q = "" }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Pill("BACK", C.Dim, onClick = { if (typing || adding || card != null) { focus.clearFocus(); typing = false; adding = false; card = null; q = "" } else onBack() })
            Spacer(Modifier.width(8.dp))
            Field(q, { if (app.raahi.nav.GoogleRoute.looksShared(it)) bring(it) else { q = it; if (it.isNotEmpty()) typing = true } }, if (adding) "Search a stop" else "Where to?", Modifier.weight(1f), onDone = {
                if (q.isNotBlank()) { typing = true; scope.launch { look(q.trim(), true) } }
            })
            Spacer(Modifier.width(8.dp))
            Pill(if (typing) "MAP" else "SAVED", C.Teal, typing, onClick = { if (typing) { focus.clearFocus(); typing = false } else typing = true })
        }
        val status = when {
            !locationOn(ctx) -> "Location is switched off on this phone. Tap to turn it on."
            note.isNotEmpty() -> note
            here == null -> "Finding you…"
            adding -> "Pick a stop: search, or long-press the map"
            else -> null
        }
        status?.let { Pill(it, if (locationOn(ctx)) C.Dim else C.Red, m = Modifier.padding(horizontal = 14.dp).padding(bottom = 6.dp), onClick = { if (!locationOn(ctx)) openLocationSettings(ctx) }) }

        Box(Modifier.fillMaxWidth().weight(1f)) {
            val pins = remember(Plan.to, Plan.stops, pois, card) {
                pois.map { Pin(it.place.lat, it.place.lon, "poi") } + Plan.stops.map { Pin(it.lat, it.lon, "stop") } + listOfNotNull((card ?: Plan.to)?.let { Pin(it.lat, it.lon, "to") })
            }
            val alts = remember(Plan.options, route) { Plan.options.filter { it !== route }.map { it.line } }
            NavMap(route?.line ?: emptyList(), Modifier.fillMaxSize(), alts, pins,
                me = here?.let { Rider(it.latitude, it.longitude, if (it.hasBearing()) it.bearing.toDouble() else 0.0) },
                fit = card ?: Plan.to ?: (here != null),
                onLongPress = { lat, lon ->
                    focus.clearFocus(); typing = false
                    scope.launch { val p = withContext(Dispatchers.IO) { Search.name(lat, lon) }; choose(p) }
                })

            // search results, or saved places while nothing is typed
            if (typing) Column(Modifier.fillMaxSize().background(C.Bg).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
                @Composable fun row(p: Place, tag: String? = null) {
                    val km = here?.let { RideEngine.haversine(it.latitude, it.longitude, p.lat, p.lon) / 1000 }
                    Panel(Modifier.fillMaxWidth().padding(bottom = 6.dp), pad = 14.dp, radius = 14.dp, onClick = { choose(p) }) {
                        tag?.let { Label(it, C.Teal) }
                        H(p.name, 19); T(listOfNotNull(km?.let { "%.1f km".format(it) }, p.detail.ifBlank { null }).joinToString(" · "), 13, C.Dim, lines = 1)
                    }
                }
                if (q.isBlank()) {
                    if (home == null || work == null) T("Long-press a spot on the map, or pick a search result, to save it as Home, Work or a favourite.", 13, C.Dim, m = Modifier.padding(bottom = 8.dp))
                    home?.let { row(it, "Home") }; work?.let { row(it, "Work") }
                    favourites.forEach { row(it, "Favourite") }
                    if (recents.isNotEmpty()) {
                        Label("Recent", C.Dim, Modifier.padding(vertical = 8.dp))
                        recents.forEach { row(it) }
                        Pill("CLEAR RECENT", C.Dim, onClick = { saved.forgetRecents(); edit++ })
                    }
                    Btn("Open a GPX route", Modifier.fillMaxWidth().padding(vertical = 12.dp), ghost = true) { gpx.launch(arrayOf("*/*")) }
                } else {
                    found.forEach { row(it) }
                    Pill("SEARCH \"${q.trim().take(20).uppercase()}\" IN GOOGLE MAPS", C.Dim, m = Modifier.padding(vertical = 8.dp), onClick = { searchGoogle(ctx, q.trim()) })
                    T("Press search on the keyboard for a deeper look. Names © OpenStreetMap.", 12, C.Faint, m = Modifier.padding(bottom = 10.dp))
                }
            }
        }

        if (!typing) card?.let { p ->
            Panel(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), pad = 14.dp) {
                H(p.name, 22); if (p.detail.isNotBlank()) T(p.detail, 13, C.Dim, lines = 2)
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.spacedBy(10.dp)) {
                    Btn("Go here", Modifier.weight(1f)) { adding = false; pick(p) }
                    if (Plan.to != null) Btn("Add stop", Modifier.weight(1f), ghost = true) { adding = true; pick(p) }
                }
                Row(Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    Pill("SET HOME", C.Teal, home?.let { Saved.same(it, p) } == true, onClick = { saved.home = p; edit++ })
                    Pill("SET WORK", C.Teal, work?.let { Saved.same(it, p) } == true, onClick = { saved.work = p; edit++ })
                    Pill("FAVOURITE", C.Teal, favourites.any { Saved.same(it, p) }, onClick = { saved.toggleFavourite(p); edit++ })
                    Pill("CLOSE", C.Dim, onClick = { card = null })
                }
            }
        } ?: Column(Modifier.fillMaxWidth().heightIn(max = 400.dp).verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 8.dp)) {
            if (route == null && !adding) Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
                home?.let { p -> Pill("HOME", C.Teal, true, onClick = { pick(p) }) }
                work?.let { p -> Pill("WORK", C.Teal, true, onClick = { pick(p) }) }
                recents.take(3).forEach { p -> Pill(p.name.take(18).uppercase(), C.Teal, onClick = { pick(p) }) }
            }
            if (Plan.to == null) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                PoiKind.entries.forEach { k -> Pill(k.label.uppercase() + if (route != null) " ON ROUTE" else " NEAR ME", C.Amber, poiKind == k, onClick = { along(k) }) }
            }
            if (pois.isNotEmpty()) Column(Modifier.fillMaxWidth().heightIn(max = 180.dp).verticalScroll(rememberScrollState()).padding(top = 8.dp)) {
                pois.take(30).forEach { s ->
                    Panel(Modifier.fillMaxWidth().padding(bottom = 6.dp), pad = 10.dp, radius = 12.dp, onClick = { adding = Plan.to != null; pick(s.place) }) {
                        H(s.place.name, 17)
                        T(listOfNotNull(if (route != null) "at ${Fmt.km(s.along.coerceAtLeast(0.0))} km, ${s.off.toInt()} m off the road" else "${Fmt.km(s.off)} km away", s.place.detail.ifBlank { null }).joinToString(" · "), 12, C.Dim, lines = 1)
                    }
                }
            }
            if (Plan.to == null && !adding) GoogleGuide { bring(it) }
            if (Plan.to != null) Panel(Modifier.fillMaxWidth().padding(top = 8.dp), pad = 14.dp) {
                H(Plan.to!!.name, 21)
                Plan.stops.forEachIndexed { i, s ->
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        T("Stop ${i + 1}: ${s.name}", 14, C.Text, m = Modifier.weight(1f), lines = 1)
                        Pill("REMOVE", C.Dim, onClick = { Plan.stops = Plan.stops.filterIndexed { n, _ -> n != i }; plan() })
                    }
                }
                if (Plan.options.size > 1) Row(Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    Plan.options.forEach { r -> Pill("${Fmt.km(r.metres)} KM · ${Fmt.dur((r.seconds * 1000).toLong())}".uppercase(), C.Teal, r === route, onClick = { Plan.route = r }) }
                }
                route?.let { r ->
                    T("${Fmt.km(r.metres)} km" + (if (r.seconds > 0) " · about ${Math.max(1, Math.round(r.seconds / 60.0))} min without traffic" else "") + (if (r.source.contains("OSRM", true)) " · car route" else ""), 13, C.Dim, m = Modifier.padding(top = 8.dp))
                    if (Plan.note.isNotBlank()) T(Plan.note, 13, C.Amber, m = Modifier.padding(top = 6.dp))
                    if (dashSaved(ctx)) {
                        GoogleStart(Modifier.fillMaxWidth().padding(top = 10.dp)) { startWithGoogle(ctx, record) }
                        Btn("Start on Tripper Dash, no traffic", Modifier.fillMaxWidth().padding(top = 8.dp), ghost = true) { startOnDash(ctx, record) }
                        Btn("Start on this phone", Modifier.fillMaxWidth().padding(top = 8.dp), ghost = true) { begin(false) }
                    } else Btn("Start", Modifier.fillMaxWidth().padding(top = 10.dp)) { begin(false) }
                    Row(Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                        Pill(if (record) "RECORDS THE RIDE" else "NOT RECORDING", C.Teal, record, onClick = { record = !record; saved.record = record })
                        Pill("PREVIEW (SIMULATED)", C.Amber, onClick = { begin(true) })
                    }
                } ?: if (!busy) Btn("Try again", Modifier.fillMaxWidth().padding(top = 10.dp), ghost = true) { plan() } else Unit
                Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    Pill("ADD STOP", C.Teal, adding, onClick = { adding = true; typing = true })
                    Pill("AVOID HIGHWAYS", C.Teal, avoid, onClick = { avoid = !avoid; saved.avoidHighways = avoid; plan() })
                    route?.let { r -> Pill("SHARE GPX", C.Dim, onClick = { share(ctx, r) }) }
                    Pill("GOOGLE MAPS", C.Dim, onClick = { navigate(ctx, Plan.to!!) })
                    Pill("CLEAR", C.Red, onClick = { ticket++; busy = false; Plan.clear(); pois = emptyList(); poiKind = null; note = "" })
                }
                T("Free map data: no live traffic or closures. Some expressways do not allow two-wheelers, so obey the road signs.", 12, C.Faint, m = Modifier.padding(top = 8.dp))
            }
        }
    }
}
