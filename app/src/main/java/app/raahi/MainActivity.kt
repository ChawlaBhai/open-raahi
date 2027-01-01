package app.raahi

import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.raahi.core.Live
import app.raahi.core.RideService
import app.raahi.core.Status
import app.raahi.core.Store
import app.raahi.ui.C
import app.raahi.ui.ConvoyScreen
import app.raahi.ui.DashScreen
import app.raahi.ui.H
import app.raahi.ui.HomeScreen
import app.raahi.ui.LiveScreen
import app.raahi.ui.SummaryScreen
import app.raahi.ui.TripScreen
import app.raahi.ui.TripsScreen

sealed interface Over { data object None : Over; data object Ride : Over; data object Profile : Over; data object Onboard : Over; data object Where : Over
    data class Summary(val id: String, val fresh: Boolean) : Over; data class TripView(val id: String) : Over }

class MainActivity : ComponentActivity() {
    private var after: (() -> Unit)? = null
    private val perms = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        val a = after; after = null
        if (res.entries.filter { it.key != Manifest.permission.POST_NOTIFICATIONS && it.key != Manifest.permission.ACCESS_COARSE_LOCATION }.all { it.value }) a?.invoke()
        else Toast.makeText(this, "Needs your permission first. If it no longer asks: Settings, Apps, Raahi.", Toast.LENGTH_LONG).show()
    }

    private fun need(list: List<String>, then: () -> Unit) {
        val all = if (Build.VERSION.SDK_INT >= 33) list + Manifest.permission.POST_NOTIFICATIONS else list
        val missing = all.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) then() else { after = then; perms.launch(missing.toTypedArray()) }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        val store = Store.get(this); RideService.recover(this)
        if (b == null) openInvite(intent)
        app.raahi.core.Reminders.schedule(this); app.raahi.core.Reminders.check(this)
        setContent { App(store) }
    }

    override fun onNewIntent(intent: android.content.Intent) { super.onNewIntent(intent); openInvite(intent) }
    private fun openInvite(i: android.content.Intent?) {
        if (i == null) return
        // a route or a pin shared from Google Maps
        val shared = when {
            i.action == android.content.Intent.ACTION_SEND -> i.getStringExtra(android.content.Intent.EXTRA_TEXT)
            i.action == android.content.Intent.ACTION_VIEW && i.data?.scheme == "geo" -> i.dataString
            else -> null
        }
        if (shared != null) { app.raahi.ui.Plan.clear(); app.raahi.ui.Plan.incoming = shared.take(4000); app.raahi.ui.Plan.open = true; i.action = android.content.Intent.ACTION_MAIN; return }
        if (i.getBooleanExtra("sos", false)) { sos = true; i.removeExtra("sos") }
        if (app.raahi.convoy.Convoy.open(i.dataString)) i.data = null
    }
    private var sos by mutableStateOf(false)

    @Composable private fun App(store: Store) {
        var tab by remember { mutableIntStateOf(0) }
        var over by remember { mutableStateOf<Over>(if (app.raahi.nav.Nav.active) Over.Where else if (Live.active) Over.Ride else if (!store.onboarded) Over.Onboard else Over.None) }
        var version by remember { mutableIntStateOf(0) }
        val s by Live.state.collectAsState()
        val finished by Live.finished.collectAsState()

        // A ride group invite goes straight to the convoy page, even before this phone has been set up.
        val invite by app.raahi.convoy.Convoy.invite.collectAsState()
        LaunchedEffect(invite) { if (invite != null) { tab = 2; over = Over.None } }

        LaunchedEffect(app.raahi.ui.Plan.open) { if (app.raahi.ui.Plan.open) {
            app.raahi.ui.Plan.open = false
            if (app.raahi.ui.Plan.incoming != null) { if (app.raahi.nav.Nav.active) app.raahi.nav.NavService.stop(this@MainActivity)
                need(listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) {} }
            over = Over.Where
        } }

        LaunchedEffect(finished) {
            val f = finished ?: return@LaunchedEffect
            Live.finished.value = null; version++
            over = if (f == RideService.TOO_SHORT) { Toast.makeText(this@MainActivity, "Under 50 metres. That was a parking adjustment, not a ride.", Toast.LENGTH_LONG).show(); Over.None } else Over.Summary(f, true)
        }
        DisposableEffect(over, s.status) {
            val keep = over == Over.Ride && s.status != Status.IDLE
            if (keep) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            onDispose { }
        }
        BackHandler(over != Over.None && over != Over.Onboard) { over = when (val o = over) { is Over.Summary -> store.rides.firstOrNull { it.id == o.id }?.tripId?.takeIf { !o.fresh && tab == 1 }?.let { Over.TripView(it) } ?: Over.None; else -> Over.None } }

        Box(Modifier.fillMaxSize().background(C.Bg)) {
            AnimatedContent(over, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "over") { o ->
                when (o) {
                    Over.Ride -> {
                        // The service takes a moment to start; only give up if nothing is riding after a few seconds.
                        LaunchedEffect(s.status) { if (s.status == Status.IDLE) { kotlinx.coroutines.delay(3500); if (!Live.active && over == Over.Ride) over = Over.None } }
                        LiveScreen { over = Over.None }
                    }
                    Over.Where -> Box(Modifier.fillMaxSize().systemBarsPadding().imePadding()) { app.raahi.ui.WhereScreen({ over = Over.None }) { need(listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) { if (!Live.active) RideService.send(this@MainActivity, RideService.START); over = Over.Ride } } }
                    Over.Profile -> Box(Modifier.fillMaxSize().systemBarsPadding().imePadding()) { app.raahi.ui.RiderScreen(store) { version++; over = Over.None } }
                    Over.Onboard -> Box(Modifier.fillMaxSize().systemBarsPadding().imePadding()) { app.raahi.ui.Onboarding(store) { version++; over = Over.None } }
                    is Over.Summary -> store.rides.firstOrNull { it.id == o.id }?.let { r ->
                        Box(Modifier.fillMaxSize().systemBarsPadding().imePadding()) { SummaryScreen(store, r, o.fresh, { over = Over.None }) { version++ } }
                    } ?: LaunchedEffect(Unit) { over = Over.None }
                    is Over.TripView -> store.trips.firstOrNull { it.id == o.id }?.let { t ->
                        Box(Modifier.fillMaxSize().systemBarsPadding().imePadding()) { TripScreen(store, t, version, { over = Over.None }, { over = Over.Summary(it.id, false) }) { version++ } }
                    } ?: LaunchedEffect(Unit) { over = Over.None }
                    Over.None -> Column(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(1f).statusBarsPadding().imePadding()) {
                            when (tab) {
                                0 -> HomeScreen(store, version, onStart = { need(listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) { RideService.send(this@MainActivity, RideService.START); over = Over.Ride } },
                                    onLive = { over = Over.Ride }, onWhere = { need(listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) { over = Over.Where } }, onRide = { over = Over.Summary(it.id, false) }, onProfile = { over = Over.Profile }, onGarage = { tab = 3 })
                                1 -> TripsScreen(store, version, { over = Over.TripView(it.id) }) { version++ }
                                2 -> ConvoyScreen(store) { go -> need(listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), go) }
                                3 -> app.raahi.ui.GarageScreen(store, version, { version++ }) { over = Over.Profile }
                                else -> DashScreen { go -> need(listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), go) }
                            }
                        }
                        Tabs(tab) { tab = it }
                    }
                }
            }
            if (sos) { val at = app.raahi.ui.lastKnown(this@MainActivity); app.raahi.ui.SosSheet(at?.latitude ?: 0.0, at?.longitude ?: 0.0) { sos = false } }
        }
    }

    @Composable private fun Tabs(tab: Int, onTab: (Int) -> Unit) {
        Row(Modifier.fillMaxWidth().background(C.Bg).navigationBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp).clip(RoundedCornerShape(26.dp)).background(C.Card).padding(6.dp)) {
            listOf("RIDE", "TRIPS", "CONVOY", "GARAGE", "DASH").forEachIndexed { i, t ->
                Box(Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(if (tab == i) C.Teal else C.Card).selectable(tab == i, role = Role.Tab) { onTab(i) }.padding(vertical = 13.dp), contentAlignment = Alignment.Center) {
                    H(t, (14 * minOf(1f, 1.15f / androidx.compose.ui.platform.LocalDensity.current.fontScale)).toInt(), if (tab == i) C.Bg else C.Dim, FontWeight.Bold, spacing = 0.06f)
                }
            }
        }
    }
}
