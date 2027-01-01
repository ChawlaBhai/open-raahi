package app.raahi.core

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
import android.location.altitude.AltitudeConverter
import android.os.Build
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.raahi.MainActivity
import app.raahi.R
import kotlinx.coroutines.flow.MutableStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What the phone screen and the bike's dash both read. */
object Live {
    val state = MutableStateFlow(Snapshot())
    val line = MutableStateFlow<String?>(null)
    val trace = MutableStateFlow<List<Fix>>(emptyList())
    val finished = MutableStateFlow<String?>(null)
    val active get() = state.value.status != Status.IDLE
}

class RideService : Service(), LocationListener {
    private var engine: RideEngine? = null
    private lateinit var store: Store
    private val ui = Handler(Looper.getMainLooper())
    private var usableAt = 0L                                  // last reading good enough to count, on the phone's steady clock
    @Volatile private var mslOffset = 0.0                      // sea level minus GPS height; India is tens of metres off without it
    private var mslAsked = 0L
    private var wake: PowerManager.WakeLock? = null
    private val saidMarks = HashSet<Int>()
    private var lastStatus = Status.IDLE
    private var ticks = 0
    private var tracePoints = 0
    private var lineText: String? = null; private var lineAt = 0L
    private var stretchMs = 0L; private var stoppedMs = 0L; private var nextBreakAt = 90 * 60_000L

    private val tick = object : Runnable {
        override fun run() {
            publish()
            // a quip stays for a few seconds whether or not the phone screen is on, since the dash shows it too
            val l = Live.line.value; if (l != lineText) { lineText = l; lineAt = System.currentTimeMillis() } else if (l != null && System.currentTimeMillis() - lineAt > 7000) Live.line.value = null
            // long stretches: a nudge at 90 minutes of riding without a real stop, then every hour
            engine?.let { e ->
                if (e.status == Status.RIDING) { stretchMs += 1000; stoppedMs = 0 } else { stoppedMs += 1000; if (stoppedMs > 4 * 60_000) { stretchMs = 0; nextBreakAt = 90 * 60_000L } }
                if (store.breakNudges && stretchMs >= nextBreakAt) { Live.line.value = Lines.breakLine(stretchMs / 60_000); nextBreakAt += 60 * 60_000L }
            }
            if (++ticks % 5 == 0) notifyNow()
            if (ticks % 15 == 0) checkpoint()
            ui.postDelayed(this, 1000)
        }
    }

    override fun onBind(i: Intent?): IBinder? = null

    /** Kept in a file because the system log is overwritten within minutes. No coordinates. Written off the screen's thread. */
    private fun diag(s: String) {
        android.util.Log.i("RaahiGPS", s)
        val at = System.currentTimeMillis()
        io.execute {
            runCatching {
                val f = java.io.File(getExternalFilesDir(null), "gps.log")
                if (f.length() > 500_000) f.delete()
                f.appendText(SimpleDateFormat("dd HH:mm:ss", Locale.US).format(Date(at)) + " " + s + "\n")
            }
        }
    }

    override fun onCreate() { super.onCreate(); store = Store.get(this) }

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        when (i?.action) {
            START -> begin()
            PAUSE -> { engine?.pause(); publish(); notifyNow() }
            RESUME -> { engine?.resume(); publish(); notifyNow() }
            STOP -> finish()
            else -> if (engine == null) stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun begin() {
        if (engine != null) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) { stopSelf(); return }
        recover(this)   // a cut-off ride is saved before a new one writes over its checkpoint
        val e = RideEngine(store.autoPause); e.start(System.currentTimeMillis()); engine = e
        saidMarks.clear(); Live.finished.value = null; Live.line.value = null
        usableAt = 0; mslAsked = 0; ticks = 0; tracePoints = 0; stretchMs = 0; stoppedMs = 0; nextBreakAt = 90 * 60_000L
        val ch = NotificationChannel(CH, "Ride in progress", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        // Android refuses a location service started from the background unless one is already running
        if (runCatching { startForeground(NID, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION) }.isFailure) {
            engine = null; Live.line.value = "Start the ride from the phone screen."; diag("ride refused from the background"); stopSelf(); return
        }
        wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "raahi:ride").apply { acquire(18 * 60 * 60 * 1000L) }
        val lm = getSystemService(LocationManager::class.java)
        runCatching { lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this, Looper.getMainLooper()) }
        diag("ride started, gps enabled=${lm.isProviderEnabled(LocationManager.GPS_PROVIDER)}, left alone by battery saving=${app.raahi.ui.Battery.exempt(this)}")
        ui.post(tick)
    }

    // Android 10 calls these and has no built-in version of them
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}
    @Deprecated("Deprecated in Java") override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}

    override fun onLocationChanged(l: Location) {
        val e = engine ?: return
        // a position remembered from before the ride started is not part of it
        if (SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos > 10_000_000_000L) return
        val acc = if (l.hasAccuracy()) l.accuracy else 99f
        if (acc <= RideEngine.MAX_ACC) usableAt = SystemClock.elapsedRealtime()
        e.onFix(Fix(l.time, l.latitude, l.longitude, if (l.hasSpeed()) l.speed else -1f, acc, if (l.hasAltitude()) l.altitude else Double.NaN,
            if (l.hasSpeedAccuracy()) l.speedAccuracyMetersPerSecond else -1f, if (l.hasVerticalAccuracy()) l.verticalAccuracyMeters else -1f))
        seaLevel(l)
        // no coordinates in the log: just enough to see why a ride did or did not count
        diag("acc=${acc.toInt()} speed=${if (l.hasSpeed()) "%.1f".format(l.speed) else "none"} status=${e.status} metres=${e.distanceM.toInt()}")
        if (e.status != lastStatus) {
            if (e.status == Status.AUTO_PAUSED) Live.line.value = Lines.autoPaused.random()
            if (e.status == Status.RIDING && lastStatus == Status.AUTO_PAUSED) Live.line.value = Lines.resumed.random()
            lastStatus = e.status
        }
        if (store.speedLines) {
            val kmh = (e.speedMps * 3.6f).toInt()
            Lines.speedMarks.lastOrNull { kmh >= it }?.let { mark -> if (saidMarks.add(mark)) Lines.speed(kmh)?.let { Live.line.value = it } }
            if (kmh < 70) saidMarks.clear()
        }
        if (e.track.size >= tracePoints + 3 || e.track.size < tracePoints) { tracePoints = e.track.size; Live.trace.value = thin(e.track) }
        publish()
    }

    /** Android 14 carries the sea level model; the gap barely changes over a few km, so ask now and then. */
    private fun seaLevel(l: Location) {
        if (Build.VERSION.SDK_INT < 34 || !l.hasAltitude()) return
        val now = SystemClock.elapsedRealtime(); if (mslAsked != 0L && now - mslAsked < 120_000) return
        mslAsked = now
        val copy = Location(l)
        io.execute { runCatching { AltitudeConverter().addMslAltitudeToLocation(this, copy); if (copy.hasMslAltitude()) mslOffset = copy.mslAltitudeMeters - copy.altitude } }
    }

    private fun publish() {
        val e = engine ?: return
        val snap = e.snapshot(usableAt != 0L && SystemClock.elapsedRealtime() - usableAt < GPS_STALE_MS)
        Live.state.value = snap.copy(alt = snap.alt?.plus(mslOffset))
    }

    /** Copied here, written in the background: a long ride's track takes too long to write between two frames. */
    private fun checkpoint() {
        val e = engine ?: return
        val pts = ArrayList(e.track); val totals = Totals(e.distanceM, e.movingMs, e.maxMps, e.climbM)
        io.execute { runCatching { store.saveTrack(LIVE_ID, pts); store.saveTotals(totals) } }
    }

    private fun finish() {
        val e = engine
        if (e != null) diag("ride ended, metres=${e.distanceM.toInt()} points=${e.track.size}")
        if (e != null) {
            val now = System.currentTimeMillis()
            if (e.distanceM >= 50) {
                val r = Ride(Store.newId(), defaultName(e.startedAt), e.startedAt, now, e.distanceM, e.movingMs, e.maxMps * 3.6f, e.climbM, store.activeTrip, null, store.bike)
                store.saveTrack(r.id, e.track); store.rides.add(r); store.save()
                Live.finished.value = r.id
            } else Live.finished.value = TOO_SHORT
        }
        io.execute { runCatching { store.saveTrack(LIVE_ID, emptyList()); store.saveTotals(null) } }
        teardown(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
    }

    private fun teardown() {
        ui.removeCallbacks(tick)
        runCatching { getSystemService(LocationManager::class.java).removeUpdates(this) }
        runCatching { wake?.takeIf { it.isHeld }?.release() }
        engine = null; lastStatus = Status.IDLE; tracePoints = 0
        Live.state.value = Snapshot(); Live.trace.value = emptyList()
    }

    override fun onDestroy() { if (engine != null) { checkpoint(); teardown() }; super.onDestroy() }

    private fun notifyNow() { if (engine != null) getSystemService(NotificationManager::class.java).notify(NID, note()) }

    private fun note(): Notification {
        val s = engine?.snapshot(true) ?: Snapshot()
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        fun act(a: String, code: Int) = PendingIntent.getService(this, code, Intent(this, RideService::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE)
        val paused = s.status == Status.PAUSED || s.status == Status.AUTO_PAUSED
        val title = when (s.status) { Status.PAUSED -> "Paused"; Status.AUTO_PAUSED -> "Standing still, clock on hold"; else -> "Riding" }
        return NotificationCompat.Builder(this, CH)
            .setSmallIcon(R.drawable.ic_stat).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open)
            .setContentTitle(title)
            .setContentText("%.1f km  ·  %s  ·  avg %d km/h".format(s.distanceM / 1000, Fmt.dur(s.movingMs), s.avgKmh.toInt()))
            .addAction(0, if (paused) "Resume" else "Pause", act(if (paused) RESUME else PAUSE, 1))
            .build()
    }

    companion object {
        const val START = "app.raahi.START"; const val PAUSE = "app.raahi.PAUSE"; const val RESUME = "app.raahi.RESUME"; const val STOP = "app.raahi.STOP"
        const val CH = "ride"; const val NID = 7; const val LIVE_ID = "_live"; const val TOO_SHORT = "_short"

        fun send(ctx: Context, action: String) {
            val i = Intent(ctx, RideService::class.java).setAction(action)
            if (action == START && ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                android.widget.Toast.makeText(ctx.applicationContext, "Open Raahi on the phone and allow location first.", android.widget.Toast.LENGTH_LONG).show(); return
            }
            if (action == START) ContextCompat.startForegroundService(ctx, i) else ctx.startService(i)
        }

        fun defaultName(t: Long): String {
            val h = SimpleDateFormat("H", Locale.US).format(Date(t)).toInt()
            val part = when (h) { in 4..10 -> "Morning"; in 11..15 -> "Afternoon"; in 16..18 -> "Evening"; else -> "Night" }
            return "$part ride"
        }

        /** Keep the live trace light: at most ~400 points on screen. */
        fun thin(t: List<Fix>): List<Fix> { val step = (t.size / 400).coerceAtLeast(1); return t.filterIndexed { i, _ -> i % step == 0 || i == t.size - 1 } }

        /** One thread for everything written while riding, so writes stay in order. */
        private val io = java.util.concurrent.Executors.newSingleThreadExecutor()
        const val GPS_STALE_MS = 4000L

        /** A ride that was cut off (battery died, app killed) is rebuilt from its last checkpoint. */
        fun recover(ctx: Context) {
            if (Live.active) return
            val store = Store.get(ctx); val pts = store.track(LIVE_ID)
            if (pts.size < 10) return
            // the saved totals are what the screen showed; replaying the route is only for checkpoints without them
            val saved = store.totals()
            val e = RideEngine(false); e.start(pts.first().t)
            if (saved == null) pts.forEach { e.onFix(it.copy(acc = 5f)) } else e.restore(saved.distanceM, saved.movingMs, saved.maxMps, saved.climbM)
            if (e.distanceM >= 50) {
                val r = Ride(Store.newId(), defaultName(e.startedAt) + " (recovered)", e.startedAt, pts.last().t, e.distanceM, e.movingMs, e.maxMps * 3.6f, e.climbM, store.activeTrip, null, store.bike)
                store.saveTrack(r.id, pts); store.rides.add(r); store.save()
            }
            store.saveTrack(LIVE_ID, emptyList()); store.saveTotals(null)
        }
    }
}

object Fmt {
    fun dur(ms: Long): String { val s = ms / 1000; val h = s / 3600; val m = (s % 3600) / 60; return if (h > 0) "%dh %02dm".format(h, m) else "%dm %02ds".format(m, s % 60) }
    fun clock(ms: Long): String { val s = ms / 1000; return "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60) }
    fun km(m: Double): String = if (m < 100_000) "%.1f".format(m / 1000) else "%.0f".format(m / 1000)
    fun date(t: Long): String = SimpleDateFormat("d MMM yyyy", Locale.ENGLISH).format(Date(t))
    fun day(t: Long): String = SimpleDateFormat("EEE, d MMM", Locale.ENGLISH).format(Date(t))
    fun time(t: Long): String = SimpleDateFormat("h:mm a", Locale.ENGLISH).format(Date(t))
}
