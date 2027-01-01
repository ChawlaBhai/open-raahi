package app.raahi.nav

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.raahi.MainActivity
import app.raahi.R
import app.raahi.core.Fix
import app.raahi.ui.Plan
import kotlinx.coroutines.flow.MutableStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What a screen (phone now, the dash later) needs to show the next turn. Null state means not navigating. */
data class NavState(
    val destination: String,
    val turn: Turn = Turn.STRAIGHT,
    val instruction: String = "",
    val street: String = "",
    val toTurnM: Double = 0.0,
    val thenTurn: Turn? = null,
    val remainingM: Double = 0.0,
    val remainingS: Double = 0.0,
    val offRoute: Boolean = false,
    val rerouting: Boolean = false,
    val arrived: Boolean = false,
    val simulated: Boolean = false,
    val gps: Boolean = false,
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    val bearing: Double = 0.0,
    val speedKmh: Float = 0f,
    /** Trouble worth telling the rider about, such as no network for a new route. */
    val note: String? = null,
) {
    /** Arrival time on the clock, or null when the route came without timing (GPX). */
    fun eta(now: Long = System.currentTimeMillis()): String? = if (remainingS <= 0) null else SimpleDateFormat("h:mm a", Locale.ENGLISH).format(Date(now + (remainingS * 1000).toLong()))
}

object Nav {
    val state = MutableStateFlow<NavState?>(null)
    val active get() = state.value != null
}

/** Keeps guiding and talking with the screen off or another app in front. */
class NavService : Service(), LocationListener {
    private var guide: Guide? = null
    private var sim: Sim? = null
    private val ui = Handler(Looper.getMainLooper())
    private var wake: PowerManager.WakeLock? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pending: String? = null
    private var focus: AudioFocusRequest? = null
    private var last: Location? = null
    private var lastFixAt = 0L
    private var lastGpsAt = 0L
    private var bearing = 0.0
    private var rerouting = false
    private var rerouteAfter = 0L
    private var failures = 0
    private var saidOff = false
    private var noted: String? = null
    private var shownNote = ""
    private var generation = 0

    private val tick = object : Runnable {
        override fun run() {
            val s = sim
            if (s != null) { val (f, b) = s.next(if (simFast) 5.0 else 1.0); feed(f, b) }
            else if (System.currentTimeMillis() - lastFixAt > 6000) Nav.state.value = Nav.state.value?.copy(gps = false, speedKmh = 0f)
            ui.postDelayed(this, 1000)
        }
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        when (i?.action) {
            START -> begin(i.getBooleanExtra(SIM, false))
            STOP -> { end(); return START_NOT_STICKY }
            else -> if (guide == null) stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun begin(simulate: Boolean) {
        val route = Plan.route
        val allowed = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CH, "Navigation", NotificationManager.IMPORTANCE_LOW))
        if (route == null || !allowed) { stopSelf(); return }
        halt()
        guide = Guide(route); sim = if (simulate) Sim(route) else null
        Nav.state.value = NavState(route.to.name, simulated = simulate, remainingM = route.metres, remainingS = route.seconds)
        startForeground(NID, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "raahi:nav").apply { acquire(18 * 60 * 60 * 1000L) }
        if (tts == null) tts = TextToSpeech(applicationContext) { status -> ui.post { voiceReady(status == TextToSpeech.SUCCESS) } }
        if (!simulate) runCatching {
            val lm = getSystemService(LocationManager::class.java)
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this, Looper.getMainLooper())
            if (android.os.Build.VERSION.SDK_INT >= 31 && lm.hasProvider(LocationManager.FUSED_PROVIDER)) lm.requestLocationUpdates(LocationManager.FUSED_PROVIDER, 2000L, 0f, this, Looper.getMainLooper())
            lm.getProviders(true).mapNotNull { lm.getLastKnownLocation(it) }.filter { System.currentTimeMillis() - it.time < 120_000 }.maxByOrNull { it.time }?.let { onLocationChanged(it) }
        }
        speak((if (simulate) "Simulation. " else "") + "Starting route to ${route.to.name}. " + (route.steps.firstOrNull()?.text ?: ""))
        ui.post(tick)
    }

    override fun onLocationChanged(l: Location) {
        if (guide == null || sim != null) return
        if (l.provider == LocationManager.GPS_PROVIDER) lastGpsAt = System.currentTimeMillis()
        else if (System.currentTimeMillis() - lastGpsAt < 5000) return     // satellites win while they are talking
        lastFixAt = System.currentTimeMillis()
        val p = last
        // the direction of travel: from GPS when moving, held while standing
        if (l.hasBearing() && l.speed >= Guide.MOVING) bearing = l.bearing.toDouble()
        last = l
        val f = Fix(l.time, l.latitude, l.longitude, if (l.hasSpeed()) l.speed else if (p != null && l.time > p.time) l.distanceTo(p) / ((l.time - p.time) / 1000f) else 0f,
            if (l.hasAccuracy()) l.accuracy else 99f, if (l.hasAltitude()) l.altitude else 0.0)
        feed(f, if (l.hasBearing()) bearing else null)
    }

    @Deprecated("") override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
    override fun onProviderEnabled(p: String) {}
    override fun onProviderDisabled(p: String) { noted = "Location is switched off on this phone."; Nav.state.value = Nav.state.value?.copy(gps = false, note = noted) }

    private fun feed(f: Fix, heading: Double?) {
        val g = guide ?: return
        val was = Nav.state.value ?: return
        if (was.arrived) return
        val p = g.update(f, heading)
        if (heading != null) bearing = heading
        val track = g.route.steps.isEmpty()
        if (!p.offRoute) { saidOff = false; failures = 0; noted = null }
        else if (!saidOff) { saidOff = true; speak(if (track) "You have left the track." else "Off route.") }
        if (p.offRoute && !track && sim == null) reroute(f, heading, g, p.stopsDone)
        val next = p.next
        val back = if (p.offRoute && track) "Head back to the track, ${Guide.short(p.offByM)} away." else null
        Nav.state.value = was.copy(
            turn = if (p.arrived) Turn.ARRIVE else next?.turn ?: Turn.STRAIGHT,
            instruction = if (p.arrived) "You have arrived." else back ?: next?.text ?: "Follow the line.",
            street = next?.street ?: "",
            toTurnM = if (back != null) p.offByM else p.toNextM,
            thenTurn = p.after?.takeIf { next != null && it.at - next.at < 200 }?.turn,
            remainingM = p.remainingM, remainingS = p.remainingS,
            offRoute = p.offRoute, rerouting = rerouting, arrived = p.arrived, gps = true,
            lat = f.lat, lon = f.lon, bearing = if (heading == null && f.speed < Guide.MOVING) p.routeBearing else bearing,
            speedKmh = f.speed * 3.6f, note = noted,
        )
        p.say?.let { speak(it) }
        val shown = "${Nav.state.value?.instruction}|${Guide.short(p.toNextM)}|$rerouting"
        if (shown != shownNote) { shownNote = shown; getSystemService(NotificationManager::class.java).notify(NID, note()) }
        if (p.arrived) { val gen = generation; ui.postDelayed({ if (gen == generation) end() }, 60_000) }
    }

    /** One request at a time, and longer waits each time the network lets us down. */
    private fun reroute(f: Fix, heading: Double?, g: Guide, stopsDone: Int) {
        val now = System.currentTimeMillis()
        if (rerouting || now < rerouteAfter) return
        rerouting = true; rerouteAfter = now + 10_000
        val gen = generation
        val stops = g.route.stops.drop(stopsDone)
        val avoid = Saved.get(this).avoidHighways
        Thread {
            val r = runCatching { Routing.routes(f.lat, f.lon, heading?.takeIf { f.speed > 3f }, stops, g.route.to, avoid).firstOrNull() }.getOrNull()
            ui.post {
                if (gen != generation) return@post
                rerouting = false
                if (r != null) { failures = 0; saidOff = false; noted = null; guide = Guide(r); Plan.route = r; speak("New route.") }
                else { failures++; rerouteAfter = System.currentTimeMillis() + minOf(120_000L, 10_000L shl minOf(failures, 4)); noted = "No new route yet (no network?). The old line is still shown." }
                Nav.state.value = Nav.state.value?.copy(rerouting = false, note = noted)
            }
        }.start()
    }

    private val audio by lazy { AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build() }

    private fun voiceReady(ok: Boolean) {
        val t = tts ?: return
        if (!ok) { noted = "This phone has no working text-to-speech, so turns are not spoken."; return }
        if (t.setLanguage(Locale("en", "IN")) < TextToSpeech.LANG_AVAILABLE) t.setLanguage(Locale.US)
        t.setAudioAttributes(audio)
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { ui.post { if (tts?.isSpeaking != true) release() } }
            @Deprecated("") override fun onError(id: String?) { ui.post { release() } }
        })
        ttsReady = true
        pending?.let { pending = null; speak(it) }
    }

    private fun speak(text: String) {
        if (!Saved.get(this).voice || GoogleLive.active) return     // Google Maps is already saying it
        val t = tts
        if (t == null || !ttsReady) { pending = text; return }
        val am = getSystemService(AudioManager::class.java)
        if (focus == null) focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(audio).build().also { am.requestAudioFocus(it) }
        t.playSilentUtterance(250, TextToSpeech.QUEUE_FLUSH, "wake")   // many helmet intercoms swallow the first syllable
        t.speak(text, TextToSpeech.QUEUE_ADD, null, "nav${System.nanoTime()}")
    }

    private fun release() { focus?.let { getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }; focus = null }

    private fun note(): Notification {
        val s = Nav.state.value
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 2, Intent(this, NavService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        val title = when {
            s == null -> "Navigation"
            s.rerouting -> "Finding a new route"
            s.instruction.isBlank() -> "To ${s.destination}"
            else -> "${Guide.short(s.toTurnM)} · ${s.instruction}"
        }
        return NotificationCompat.Builder(this, CH)
            .setSmallIcon(R.drawable.ic_stat).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION).setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentTitle(title)
            .setContentText(s?.let { listOfNotNull("Simulation".takeIf { _ -> it.simulated }, "${Guide.short(it.remainingM)} left", it.eta()?.let { t -> "arrive $t" }).joinToString(" · ") } ?: "")
            .addAction(0, "Stop", stop)
            .build()
    }

    /** Stops guidance but not the service, so a new route can start straight away. */
    private fun halt() {
        generation++
        ui.removeCallbacks(tick)
        runCatching { getSystemService(LocationManager::class.java).removeUpdates(this) }
        runCatching { wake?.takeIf { it.isHeld }?.release() }
        guide = null; sim = null; last = null; lastFixAt = 0; rerouting = false; rerouteAfter = 0; failures = 0; saidOff = false; noted = null; shownNote = ""; pending = null
    }

    private fun end() { halt(); Nav.state.value = null; stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }

    override fun onDestroy() { halt(); Nav.state.value = null; release(); tts?.shutdown(); tts = null; ttsReady = false; super.onDestroy() }

    companion object {
        private const val START = "app.raahi.nav.START"; private const val STOP = "app.raahi.nav.STOP"; private const val SIM = "sim"
        private const val CH = "nav"; private const val NID = 11
        /** Simulation only: five seconds of riding per second. */
        @Volatile var simFast = false

        /** Guides along the route in Plan. Needs location permission already granted. */
        fun start(ctx: Context, simulate: Boolean = false) {
            // a foreground service that cannot go foreground takes the app down with it, so check first
            if (Plan.route == null || ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
            ContextCompat.startForegroundService(ctx, Intent(ctx, NavService::class.java).setAction(START).putExtra(SIM, simulate))
        }
        fun stop(ctx: Context) { ctx.startService(Intent(ctx, NavService::class.java).setAction(STOP)) }
    }
}
