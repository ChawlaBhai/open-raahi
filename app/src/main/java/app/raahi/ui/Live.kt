package app.raahi.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.onClick
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.produceState
import kotlin.math.roundToInt
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.raahi.core.Fmt
import app.raahi.core.Lines
import app.raahi.core.Live
import app.raahi.core.RideService
import app.raahi.core.Status
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable fun LiveScreen(onMinimise: () -> Unit) {
    val ctx = LocalContext.current
    val s by Live.state.collectAsState()
    val line by Live.line.collectAsState()
    val paused = s.status == Status.PAUSED || s.status == Status.AUTO_PAUSED
    val accent = when (s.status) { Status.PAUSED -> C.Amber; Status.AUTO_PAUSED -> C.Amber; else -> if (s.speedKmh >= 100) C.Red else C.Teal }
    LaunchedEffect(line) { if (line != null) { delay(7000); Live.line.value = null } }

    val tall = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp >= 820
    var sos by remember { androidx.compose.runtime.mutableStateOf(false) }
    val store = remember { app.raahi.core.Store.get(ctx) }
    // asking the system whether location is on costs a round trip, so not on every frame
    val gpsOn by produceState(locationOn(ctx)) { while (true) { value = locationOn(ctx); delay(2000) } }
    // a coarse position only helps before the satellites lock
    val here = if (s.lat == 0.0) rememberHere() else null
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(C.Bg, C.Bg)))) {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Pill(when (s.status) { Status.PAUSED -> "PAUSED"; Status.AUTO_PAUSED -> "STANDING · CLOCK ON HOLD"; else -> if (s.gpsOk) "RIDING" else "FINDING GPS" + (here?.let { " · ±${it.accuracy.toInt()} m" } ?: "") }, accent, onClick = { if (!gpsOn) openLocationSettings(ctx) })
                Spacer(Modifier.weight(1f))
                Pill("SOS", C.Red, onClick = { sos = true })
                Spacer(Modifier.width(8.dp))
                Pill("HIDE", C.Dim, onClick = onMinimise)
            }
            Spacer(Modifier.height(18.dp))
            Speedo(s.speedKmh, s.gpsOk || paused, tall, accent, paused)
            Box(Modifier.fillMaxWidth().height(if (tall) 40.dp else 34.dp), contentAlignment = Alignment.Center) {
                AnimatedContent(if (!gpsOn) "Location is off on this phone. Tap the label above." else line ?: if (!s.gpsOk && !paused) Lines.noGps[0] else "", transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "line") { t ->
                    T(t, 15, C.Dim, align = TextAlign.Center, m = Modifier.fillMaxWidth(), lines = 2)
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f).clip(androidx.compose.foundation.shape.RoundedCornerShape(28.dp)).background(C.Card)) {
                LiveMap(s.lat, s.lon, here?.latitude, here?.longitude)
            }
            Spacer(Modifier.height(12.dp))
            Line("Trip", Fmt.km(s.distanceM) + " km", if (tall) 34 else 28)
            Line("Saddle time", Fmt.clock(s.movingMs), if (tall) 34 else 28)
            Line("Altitude", s.alt?.let { "${it.toInt()} m" } ?: "--", if (tall) 34 else 28)
            Line("Avg · Top", "${s.avgKmh.toInt()} · ${s.maxKmh.toInt()}", if (tall) 34 else 28)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Btn(if (paused) "Resume" else "Pause", Modifier.weight(1f).height(62.dp), if (paused) C.Teal else C.Amber, ghost = !paused) {
                    RideService.send(ctx, if (paused) RideService.RESUME else RideService.PAUSE)
                }
                HoldButton(Modifier.weight(1f).height(62.dp)) { RideService.send(ctx, RideService.STOP) }
            }
            T(Lines.endHold, 12, C.Faint, m = Modifier.padding(top = 8.dp, bottom = 10.dp))
        }
        if (sos) SosSheet(s.lat, s.lon) { sos = false }
    }
}

/** The needle and the number glide between readings instead of stepping once a second. Only this redraws while they do. */
@Composable private fun Speedo(kmh: Float, known: Boolean, tall: Boolean, accent: Color, paused: Boolean) {
    val needle = animateFloatAsState(kmh, tween(600, easing = LinearEasing), label = "needle")
    val shown by remember { derivedStateOf { needle.value.roundToInt() } }
    Dial(shown.toFloat(), Modifier.fillMaxWidth().height(if (tall) 240.dp else 196.dp), accent) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // without GPS there is no speed to report, so a dash rather than a zero
            Big(if (known) shown.toString() else "--", if (tall) 118 else 96, if (paused) C.Dim else C.Text)
            Label("km / h")
        }
    }
}

/** On its own so the map is only touched when the position moves, not each time a number changes. */
@Composable private fun LiveMap(lat: Double, lon: Double, hereLat: Double?, hereLon: Double?) {
    val trace by Live.trace.collectAsState()
    val peers by app.raahi.convoy.Convoy.peers.collectAsState()
    // the saved trace lags a second or two behind; the live position closes the gap so the line meets the dot
    val line = remember(trace, lat, lon) { if (lat != 0.0 && trace.isNotEmpty()) trace + app.raahi.core.Fix(0, lat, lon, 0f, 0f, 0.0) else trace }
    val others = remember(peers) { peers.filter { it.lat != 0.0 }.map { it.lat to it.lon } }
    val at = if (lat != 0.0) lat to lon else if (hereLat != null && hereLon != null) hereLat to hereLon else null
    RideMap(line, Modifier.fillMaxSize(), follow = true, me = at, gestures = false, plan = Plan.route?.line ?: emptyList(), others = others)
}

/** Ending a ride needs a held press, so a glove brushing the screen can't do it. */
@Composable fun HoldButton(m: Modifier = Modifier, onDone: () -> Unit) {
    val prog = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    Box(m.clip(androidx.compose.foundation.shape.RoundedCornerShape(22.dp)).background(C.Red.copy(alpha = 0.14f)).pointerInput(Unit) {
        detectTapGestures(onPress = {
            val job = scope.launch { prog.animateTo(1f, tween(1100, easing = LinearEasing)); onDone() }
            tryAwaitRelease(); job.cancel(); scope.launch { prog.animateTo(0f, tween(180)) }
        })
    }.semantics(mergeDescendants = true) { role = Role.Button; onClick("end the ride") { onDone(); true } }, contentAlignment = Alignment.CenterStart) {
        Canvas(Modifier.fillMaxSize()) { drawRect(C.Red.copy(alpha = 0.85f), size = Size(size.width * prog.value, size.height)) }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { H("END RIDE", 17, if (prog.value > 0.5f) C.Bg else C.Red, FontWeight.Bold, spacing = 0.08f) }
    }
}

private var swept = false

/** The big round start button on the home screen. */
@Composable fun KickStart(m: Modifier = Modifier, onClick: () -> Unit) {
    val sweep = remember { Animatable(0f) }
    // the needle sweep a bike does when the key turns: once per opening of the app, not every time the list scrolls back up
    LaunchedEffect(Unit) { if (!swept) { swept = true; sweep.animateTo(120f, tween(700)); sweep.animateTo(0f, tween(600)) } }
    Dial(sweep.value, m.fillMaxWidth().padding(horizontal = 36.dp).aspectRatio(1.18f).pointerInput(Unit) { detectTapGestures(onTap = { onClick() }) }.semantics(mergeDescendants = true) { role = Role.Button; onClick("start a ride") { onClick(); true } }) {
        Box(Modifier.size(150.dp).clip(CircleShape).background(C.Teal), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) { Big("KICK", 36, C.Bg); Big("START", 36, C.Bg) }
        }
    }
}
