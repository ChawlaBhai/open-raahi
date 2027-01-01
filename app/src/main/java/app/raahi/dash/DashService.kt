package app.raahi.dash

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.view.Surface
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.raahi.MainActivity
import app.raahi.car.CarBoard
import app.raahi.R
import app.raahi.convoy.Convoy
import app.raahi.core.Diag
import app.raahi.core.Fmt
import app.raahi.core.Live
import app.raahi.core.RideService
import app.raahi.core.Status
import kotlinx.coroutines.flow.MutableStateFlow
import java.net.DatagramSocket
import java.net.InetSocketAddress

/** What the Dash tab shows. */
object DashLink {
    val state = MutableStateFlow(DashState.IDLE)
    val note = MutableStateFlow("")
    val picture = MutableStateFlow(false)
    val firmware = MutableStateFlow("")
    val analog = MutableStateFlow(false)
    const val DEFAULT_PASS = "12345678"

    fun start(ctx: Context, ssid: String, pass: String) = ContextCompat.startForegroundService(ctx, Intent(ctx, DashService::class.java).setAction("on").putExtra("ssid", ssid).putExtra("pass", pass))
    fun stop(ctx: Context) { ctx.startService(Intent(ctx, DashService::class.java).setAction("off")) }

    /** The screen on the dash: [CarBoard.TRIP], [CarBoard.MAP], [CarBoard.CONVOY] or [DashRenderer.NAV_PAGE]. */
    val page = MutableStateFlow(CarBoard.TRIP)
    /** Steps in or out on the guidance map. */
    @Volatile var navZoom = 0

    fun frame(now: Long = System.currentTimeMillis()) = DashFrame(Live.state.value, Convoy.peers.value, page.value, now)

    /**
     * The joystick, one press at a time. The dash reports two sets of codes, one for its map side and
     * one for its media side, and both mean the same here.
     *
     * Left and right move between trip, map and convoy. Down goes to the guidance page and back.
     * Centre starts, pauses or resumes the ride, or mutes the microphone on the convoy page.
     * On the guidance page left and right zoom and centre resets the zoom.
     */
    fun onButton(ctx: Context, code: Int) {
        val left = code == Joy.LEFT || code == Joy.M_LEFT
        val right = code == Joy.RIGHT || code == Joy.M_RIGHT
        val down = code == Joy.DOWN || code == Joy.M_DOWN
        val centre = code == Joy.CENTRE || code == Joy.M_CENTRE
        val now = page.value
        when {
            code == Joy.M_UP -> page.value = CarBoard.TRIP
            down -> page.value = if (now == DashRenderer.NAV_PAGE) CarBoard.TRIP else DashRenderer.NAV_PAGE
            now == DashRenderer.NAV_PAGE -> if (left) navZoom = (navZoom - 1).coerceAtLeast(-2) else if (right) navZoom = (navZoom + 1).coerceAtMost(2) else if (centre) navZoom = 0
            left || right -> page.value = (now + (if (left) -1 else 1) + DashRenderer.PAGES) % DashRenderer.PAGES
            centre && now == CarBoard.CONVOY -> Convoy.muted.value = !Convoy.muted.value
            centre -> runCatching { RideService.send(ctx, when (Live.state.value.status) { Status.RIDING -> RideService.PAUSE; Status.IDLE -> RideService.START; else -> RideService.RESUME }) }
        }
        DashCanvas.hurry()
    }

    /** Pictures a second. 4 suits every dash tried so far; 6 is for one that keeps up. */
    fun fps(ctx: Context): Int = ctx.getSharedPreferences("raahi", Context.MODE_PRIVATE).getInt("fps", 4)
    fun setFps(ctx: Context, v: Int) { ctx.getSharedPreferences("raahi", Context.MODE_PRIVATE).edit().putInt("fps", v).apply(); DashCanvas.fps = v }
}

/**
 * Keeps Raahi on the bike's dash: joins the dash Wi-Fi, runs the session, draws our screen
 * four times a second into a video encoder and hands the result to the session.
 */
class DashService : Service() {
    private var session: DashSession? = null
    private var cm: ConnectivityManager? = null
    private var netCb: ConnectivityManager.NetworkCallback? = null
    private var wake: PowerManager.WakeLock? = null
    @Volatile private var running = false
    private var drawer: Thread? = null
    private val main = Handler(Looper.getMainLooper())

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        if (i?.action == "on") begin(i.getStringExtra("ssid").orEmpty().trim(), i.getStringExtra("pass").orEmpty()) else { end("") ; stopSelf() }
        return START_NOT_STICKY
    }

    /** Goes to the foreground. Falls back to the dash link alone if Android refuses the extras, and never takes the app down. */
    private fun hold(text: String): Boolean = listOf(types(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE).any { t ->
        runCatching { startForeground(9, note(text), t) }.onFailure { Diag.log(this, "dash foreground refused: ${it.message}") }.isSuccess
    }

    /** What this service may do, from what has been allowed so far. */
    private fun types(): Int {
        var t = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        val yes = android.content.pm.PackageManager.PERMISSION_GRANTED
        if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == yes) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        return t
    }

    private fun begin(ssid: String, pass: String) {
        if (running) return
        running = true
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("dash", "Bike dash", NotificationManager.IMPORTANCE_LOW))
        if (!hold("Looking for the dash")) { end("Android would not let Raahi run in the background. Open Raahi and tap Connect again."); stopSelf(); return }
        wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "raahi:dash").apply { acquire(18 * 60 * 60 * 1000L) }
        DashLink.page.value = if (app.raahi.nav.Nav.active || app.raahi.nav.GoogleLive.active) DashRenderer.NAV_PAGE else CarBoard.TRIP
        DashLink.state.value = DashState.CONNECTING; DashLink.note.value = "Joining $ssid. Accept the Wi-Fi prompt once."; DashLink.picture.value = false

        // A bench address ("bench@10.0.2.2") talks to a test dash on a computer instead of joining Wi-Fi.
        // "bench@host:port" moves the control and video ports, for a relay running on the phone itself.
        if (ssid.startsWith("bench@")) {
            val at = ssid.substringAfter('@'); val host = at.substringBefore(':'); val port = at.substringAfter(':', "").toIntOrNull()
            open("RE_BENCH", InetSocketAddress(host, port ?: 2000), InetSocketAddress(host, port?.plus(5) ?: 5000), null); return
        }

        val spec = WifiNetworkSpecifier.Builder().setSsid(ssid).apply { if (pass.isNotBlank()) runCatching { setWpa2Passphrase(pass) } }.build()
        // The dash has no internet. Asking for it makes Android refuse to tie our sockets to this network.
        val req = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).setNetworkSpecifier(spec).build()
        cm = getSystemService(ConnectivityManager::class.java)
        netCb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(n: Network) { if (running && session == null) open(ssid, InetSocketAddress("192.168.1.255", 2000), InetSocketAddress("192.168.1.1", 5000), n) }
            override fun onUnavailable() { end("Couldn't join $ssid. Is the ignition on and the name exact?") }
            override fun onLost(n: Network) { if (running) { session?.stop(); session = null; DashLink.state.value = DashState.CONNECTING; DashLink.note.value = "Lost the dash Wi-Fi. Waiting for it to come back." } }
        }
        runCatching { cm!!.requestNetwork(req, netCb!!, 120_000) }.onFailure { end("Android refused the Wi-Fi request: ${it.message}") }
    }

    private fun open(ssid: String, control: InetSocketAddress, video: InetSocketAddress, net: Network?) {
        DashLink.note.value = "Wi-Fi joined. Saying hello to the dash."
        val s = DashSession(DashConfig(ssid, "Raahi", control, video, bind = { sock: DatagramSocket -> net?.bindSocket(sock) }), object : DashHooks {
            override fun state(s: DashState, why: String) {
                if (!running) return   // the goodbye after Disconnect must not bring the notification back
                DashLink.state.value = s
                Diag.log(this@DashService, "dash link $s $why")
                DashLink.note.value = when (s) { DashState.AUTHENTICATING -> "Waiting for the dash to answer. A dash that was just switched on takes about 25 seconds."
                    DashState.STREAMING -> "Raahi is on the dash."; DashState.FAILED -> why; else -> DashLink.note.value }
                main.post { runCatching { getSystemService(NotificationManager::class.java).notify(9, note(if (s == DashState.STREAMING) "Raahi is on the dash" else "Connecting to the dash")) } }
                if (s == DashState.FAILED) main.postDelayed({ if (running && session?.state == DashState.FAILED) { session = null; open(ssid, control, video, net) } }, 4000)
            }
            override fun button(code: Int) {
                runCatching { java.io.File(getExternalFilesDir(null), "buttons.log").appendText("0x%02X\n".format(code)) }   // to learn which press each physical button sends
                DashLink.onButton(this@DashService, code)
            }
            override fun analog(on: Boolean) { DashLink.analog.value = on }
            override fun status(): PhoneStatus {
                val b = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val pct = b?.let { it.getIntExtra(BatteryManager.EXTRA_LEVEL, 50) * 100 / it.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1) } ?: 50
                return PhoneStatus(pct, (b?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0, Live.state.value.gpsOk, true, 0)
            }
            override fun title(): String { val r = Live.state.value
                return when (r.status) { Status.IDLE -> "RAAHI"; Status.RIDING -> "${Fmt.km(r.distanceM)} KM  ${r.movingMs / 3_600_000}H ${(r.movingMs / 60_000) % 60}M"; else -> "PAUSED  ${Fmt.km(r.distanceM)} KM" } }
        })
        session = s; s.start()
        if (drawer == null) drawer = Thread({ runCatching { drawLoop() } }, "raahi-dash-draw").apply { isDaemon = true; start() }
    }

    /**
     * Feeds the dash. [DashCanvas] draws into the encoder; this thread only collects what comes out.
     * Four frames a second is all the dash's decoder is happy with, plus one at once after a button.
     */
    private fun drawLoop() {
        val renderer = DashRenderer(this)
        val frame = Bitmap.createBitmap(DashCanvas.W, DashCanvas.H, Bitmap.Config.ARGB_8888); val canvas = Canvas(frame)
        var guided = app.raahi.nav.GoogleLive.active
        DashCanvas.picture = { renderer.draw(canvas, DashLink.frame()); frame }
        DashCanvas.fps = DashLink.fps(this)
        var codec: MediaCodec? = null; var surface: Surface? = null
        val info = MediaCodec.BufferInfo(); var lastSync = 0L; val t0 = System.nanoTime()
        fun format(tuned: Boolean) = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, DashCanvas.W, DashCanvas.H).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 400_000); setInteger(MediaFormat.KEY_FRAME_RATE, DashCanvas.fps); setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline); setInteger(MediaFormat.KEY_LEVEL, MediaCodecInfo.CodecProfileLevel.AVCLevel41)
            setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 900_000L)
            if (tuned) {     // hand each frame back at once
                setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)
                setInteger(MediaFormat.KEY_PRIORITY, 0); setInteger(MediaFormat.KEY_LATENCY, 1)
            }
        }
        fun build(): Boolean = listOf(true, false).any { tuned ->
            runCatching {
                val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC); c.configure(format(tuned), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                surface = c.createInputSurface(); c.start(); codec = c; DashCanvas.target(surface)
            }.isSuccess
        }
        fun drop() { DashCanvas.target(null); runCatching { codec?.stop(); codec?.release(); surface?.release() }; codec = null; surface = null }

        while (running) {
            // Google Maps has just started guiding: put its turns in front
            if (app.raahi.nav.GoogleLive.active != guided) { guided = !guided; if (guided) { DashLink.page.value = DashRenderer.NAV_PAGE; DashCanvas.hurry() } }
            val s = session
            DashLink.firmware.value = s?.firmware.orEmpty(); DashLink.picture.value = s?.sawPicture == true
            if (s != null && s.canSendVideo) {
                if (codec == null && !build()) { DashLink.note.value = "This phone's video encoder refused the dash's picture size."; Thread.sleep(3000); continue }
                val c = codec!!
                val now = System.currentTimeMillis()
                if (s.needsKeyframe && now - lastSync > 1000) { lastSync = now; runCatching { c.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) }) } }
                val i = c.dequeueOutputBuffer(info, 30_000)
                if (i >= 0) {
                    val buf = c.getOutputBuffer(i)
                    if (buf != null && info.size > 0) { val bytes = ByteArray(info.size); buf.position(info.offset); buf.get(bytes); s.onEncoded(bytes, bytes.size, (System.nanoTime() - t0) / 1_000_000) }
                    c.releaseOutputBuffer(i, false)
                }
            } else { if (codec != null) drop(); Thread.sleep(150) }     // a fresh stream next time, keyframe first
        }
        drop()
    }

    private fun end(why: String) {
        val was = running; running = false
        Thread { runCatching { session?.stop() }; session = null }.start()      // network sends never run on the main thread
        runCatching { netCb?.let { cm?.unregisterNetworkCallback(it) } }; netCb = null
        runCatching { wake?.takeIf { it.isHeld }?.release() }
        drawer = null
        DashLink.state.value = if (why.isBlank()) DashState.IDLE else DashState.FAILED; DashLink.note.value = why; DashLink.picture.value = false
        if (was) stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onDestroy() { end(""); super.onDestroy() }

    private fun note(t: String): Notification = NotificationCompat.Builder(this, "dash").setSmallIcon(R.drawable.ic_stat).setOngoing(true).setOnlyAlertOnce(true)
        .setContentTitle(t).setContentText("Open Raahi to disconnect.")
        .setContentIntent(PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)).build()

}
