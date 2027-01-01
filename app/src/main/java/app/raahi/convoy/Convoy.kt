package app.raahi.convoy

import android.Manifest
import android.annotation.SuppressLint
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
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.raahi.MainActivity
import app.raahi.R
import app.raahi.core.RideEngine
import app.raahi.core.Store
import kotlinx.coroutines.flow.MutableStateFlow
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

data class Peer(val id: String, val name: String, val addr: InetAddress?, val seen: Long, val lat: Double, val lon: Double, val kmh: Int, val talkedAt: Long = 0, val netSeen: Long = 0,
    val leader: Boolean = false, val fixAgeS: Int = -1) {
    fun metresFrom(lat0: Double, lon0: Double): Int? = if (lat == 0.0 || lat0 == 0.0) null else RideEngine.haversine(lat0, lon0, lat, lon).toInt()
    /** Reached over mobile data, not over the shared Wi-Fi. */
    fun far(now: Long) = now - seen > ConvoySession.LAN_MS
    /** When anything at all was last heard from them. */
    val heard get() = maxOf(seen, netSeen)
}

/** How this phone is reaching the group right now. */
enum class Reach { OFF, CONNECTING, ONLINE, NO_INTERNET, RELAY_DOWN, FULL, LOCAL_ONLY }

data class Here(val lat: Double, val lon: Double, val kmh: Int, val atElapsed: Long)

object Convoy {
    val on = MutableStateFlow(false)
    val muted = MutableStateFlow(false)
    val peers = MutableStateFlow<List<Peer>>(emptyList())
    val talking = MutableStateFlow(false)
    val route = MutableStateFlow("")
    /** true while the long-range relay is connected */
    val far = MutableStateFlow(false)
    val reach = MutableStateFlow(Reach.OFF)
    val here = MutableStateFlow<Here?>(null)
    val meet = MutableStateFlow<Meet?>(null)
    /** True while the rider holds (or has latched) the talk button. */
    val ptt = MutableStateFlow(false)
    /** Something the rider should be told, such as being removed from a group. */
    val notice = MutableStateFlow<String?>(null)
    /** An invite that arrived from a link and waits for the rider to say yes. */
    val invite = MutableStateFlow<Code.Invite?>(null)
    /** Goes up whenever the saved group changes, so screens read it again. */
    val changed = MutableStateFlow(0)
    const val BEACON = 47474; const val VOICE = 47475
    const val RATE = 16000; const val FRAME = 640           // 40 ms of sound

    /** True if the link was a ride invite. */
    fun open(link: String?): Boolean {
        if (link == null || !link.startsWith("raahi://join")) return false
        val i = Code.parse(link) ?: return false
        invite.value = i; return true
    }

    private fun send(ctx: Context, action: String, extra: String? = null) = Intent(ctx, ConvoyService::class.java).setAction(action).putExtra("x", extra)
    fun start(ctx: Context) { notice.value = null; ContextCompat.startForegroundService(ctx, send(ctx, "on")) }
    fun stop(ctx: Context) { if (on.value) ctx.startService(send(ctx, "off")) }
    /** Stop being part of the group. */
    fun leave(ctx: Context) { if (on.value) ctx.startService(send(ctx, "leave")) else { GroupStore(ctx).group = null; changed.value++ } }
    /** Leader only: close the group for everyone. Needs to be on air so riders can be told. */
    fun end(ctx: Context) { ContextCompat.startForegroundService(ctx, send(ctx, "end")) }
    fun remove(ctx: Context, id: String) { if (on.value) ctx.startService(send(ctx, "remove", id)) }
    fun setMeet(ctx: Context, m: Meet?) {
        if (on.value) ctx.startService(send(ctx, "meet", m?.let { "${it.lat}|${it.lon}|${it.label}" }))
    }
    fun refresh(ctx: Context) { if (on.value) ctx.startService(send(ctx, "refresh")) }
}

/**
 * Keeps one rider in their group: finds others on the same Wi-Fi or hotspot, keeps a connection
 * to the relay for riders further off, sends position and voice, and plays what comes back.
 */
class ConvoyService : Service() {
    @Volatile private var running = false
    private var session: ConvoySession? = null
    private val groups by lazy { GroupStore(this) }
    private lateinit var store: Store
    private lateinit var am: AudioManager
    private val main = Handler(Looper.getMainLooper())
    private var out = Executors.newSingleThreadScheduledExecutor()     // every send goes through here, never the main thread

    private var sockB: DatagramSocket? = null; private var sockV: DatagramSocket? = null
    private var multicast: WifiManager.MulticastLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private var wake: PowerManager.WakeLock? = null
    private var http: okhttp3.OkHttpClient? = null
    @Volatile private var ws: okhttp3.WebSocket? = null
    @Volatile private var wsUp = false
    @Volatile private var wsFails = 0
    private var wsGen = 0
    private var runGen = 0
    @Volatile private var internet = true
    private var netWatch: ConnectivityManager.NetworkCallback? = null
    private var deviceWatch: AudioDeviceCallback? = null
    private var locationWatch: LocationListener? = null
    private val voices = ConcurrentHashMap<String, Jitter>()

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        val extra = i?.getStringExtra("x")
        when (i?.action) {
            "on" -> begin()
            "off" -> { finish(goodbye = true) }
            "leave" -> { groups.group = null; finish(goodbye = true) }
            "end" -> { begin(); endGroup() }
            "remove" -> extra?.let { id -> session?.let { it.remove(id); saveLeader(); pushState(); publish() } }
            "meet" -> session?.let { s ->
                val p = extra?.split("|", limit = 3)
                s.setMeet(p?.let { Meet(it[0].toDouble(), it[1].toDouble(), it[2]) }); saveLeader(); pushState(); publish()
            }
            "mute" -> Convoy.muted.value = !Convoy.muted.value
            "talk" -> latch()
            "refresh" -> { note(); closeRelay(); wsFails = 0; connect(); publish() }
            else -> if (!running) stopSelf()
        }
        if (!running) stopSelf()
        return START_NOT_STICKY
    }

    private fun granted(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun begin() {
        if (running) return
        val g = groups.group ?: return
        if (!granted(Manifest.permission.RECORD_AUDIO) || !granted(Manifest.permission.ACCESS_FINE_LOCATION)) return
        store = Store.get(this); am = getSystemService(AudioManager::class.java)
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("convoy", "Convoy ride group", NotificationManager.IMPORTANCE_LOW))
        val types = ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or (if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0)
        startForeground(8, build(g), types)
        running = true; Convoy.on.value = true; Convoy.ptt.value = false; Convoy.peers.value = emptyList()
        if (out.isShutdown) out = Executors.newSingleThreadScheduledExecutor()

        multicast = getSystemService(WifiManager::class.java).createMulticastLock("raahi").apply { setReferenceCounted(false); acquire() }
        @Suppress("DEPRECATION")
        wifi = getSystemService(WifiManager::class.java).createWifiLock(if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF, "raahi:convoy").apply { setReferenceCounted(false); acquire() }
        wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "raahi:convoy").apply { setReferenceCounted(false); acquire(14 * 3600_000L) }
        am.mode = AudioManager.MODE_IN_COMMUNICATION; routeAudio(); watchDevices(); watchLocation()

        sockB = socket(Convoy.BEACON, broadcast = true); sockV = socket(Convoy.VOICE, broadcast = false)
        // deriving the key takes a moment, so it happens off the main thread
        val mine = ++runGen
        thread("start") {
            val s = ConvoySession(g.code, store.deviceId, g.leader, g.leaderFp)
            s.restore(g.meet, g.removed, g.version)
            main.post {
                if (!running || mine != runGen) return@post
                session = s; Convoy.meet.value = g.meet
                sockB?.let { thread("lan-in") { lanIn(it, s) } }; sockV?.let { thread("voice-in") { lanIn(it, s) } }
                thread("voice-out") { voiceOut(s) }; thread("speaker") { speaker() }
                watchNetwork(); connect()
                var n = 0
                out.scheduleWithFixedDelay({ runCatching { tick(s, n++) } }, 0, 2, TimeUnit.SECONDS)
            }
        }
    }

    private fun socket(port: Int, broadcast: Boolean) = runCatching { DatagramSocket(null).apply { reuseAddress = true; this.broadcast = broadcast; bind(InetSocketAddress(port)) } }.getOrNull()

    private fun thread(name: String, body: () -> Unit) = Thread({ runCatching(body) }, "raahi-$name").apply { isDaemon = true; start() }

    // ---- sending ----

    private fun broadcasts(): List<InetAddress> {
        val list = ArrayList<InetAddress>()
        runCatching { NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }.forEach { n -> n.interfaceAddresses.forEach { a -> a.broadcast?.let(list::add) } } }
        return list
    }

    private fun lanSend(sock: DatagramSocket?, port: Int, bytes: ByteArray, to: InetAddress) { runCatching { sock?.send(DatagramPacket(bytes, bytes.size, to, port)) } }

    /** A small message: to everyone on this network and to the relay. Call on the sender thread. */
    private fun everywhere(s: ConvoySession, bytes: ByteArray) {
        val now = System.currentTimeMillis()
        val direct = s.members().filter { it.lan(now) }.mapNotNull { m -> m.lanHost?.let { runCatching { InetAddress.getByName(it) }.getOrNull() } }
        (broadcasts() + direct).distinct().forEach { lanSend(sockB, Convoy.BEACON, bytes, it) }
        if (wsUp) runCatching { ws?.send(okio.ByteString.of(*bytes)) }
    }

    private fun tick(s: ConvoySession, n: Int) {
        val h = Convoy.here.value
        val age = h?.let { ((SystemClock.elapsedRealtime() - it.atElapsed) / 1000).toInt() } ?: -1
        everywhere(s, s.beacon(store.rider, h?.lat ?: 0.0, h?.lon ?: 0.0, if (age in 0..10) h!!.kmh else 0, age))
        if (s.isLeader && n % 3 == 0) s.state()?.let { everywhere(s, it) }
        main.post { if (running) { publish(); if (n % 5 == 0) note() } }
    }

    private fun pushState() { val s = session ?: return; if (running) out.execute { s.state()?.let { everywhere(s, it) } } }

    private fun endGroup() {
        val s = session
        if (s == null) { if (running) main.postDelayed({ endGroup() }, 300); return }
        if (!s.isLeader) return
        s.end(); groups.group = null; Convoy.changed.value++
        // give the relay a few seconds to connect, then say it three times
        var tries = 0
        fun say() {
            if (!running) return
            if (!wsUp && useRelay && internet && ++tries < 12) { main.postDelayed({ say() }, 500); return }
            out.execute { repeat(3) { s.state()?.let { everywhere(s, it) }; Thread.sleep(150) }; main.post { Convoy.notice.value = "You ended the ride group."; finish(goodbye = false) } }
        }
        say()
    }

    // ---- receiving ----

    private fun handle(s: ConvoySession, e: Event) {
        when (e) {
            is Event.Voice -> {
                val now = System.currentTimeMillis()
                voices.getOrPut(e.from) { Jitter() }.push(e.pcm, now)
                // show who is talking as they start, not at the next two-second round
                if (Convoy.peers.value.none { it.id == e.from && now - it.talkedAt < 400 }) main.post { if (running) publish() }
            }
            is Event.Roster -> { if (e.isNew) { if (s.isLeader) pushState() }; main.post { if (running) publish() } }
            Event.State -> main.post { if (running) { saveMember(s); publish() } }
            Event.Ended -> main.post { if (running) { groups.group = null; Convoy.notice.value = "The leader ended the ride."; finish(goodbye = false) } }
            Event.Removed -> main.post { if (running) { groups.group = null; Convoy.notice.value = "The leader removed you from the group."; finish(goodbye = false) } }
            Event.None -> {}
        }
    }

    private fun lanIn(sock: DatagramSocket, s: ConvoySession) {
        val buf = ByteArray(1500)
        while (running && !sock.isClosed) {
            val p = DatagramPacket(buf, buf.size); sock.receive(p)
            handle(s, s.receive(p.data, p.length, p.address.hostAddress))
        }
    }

    private fun saveMember(s: ConvoySession) {
        val g = groups.group ?: return
        groups.group = g.copy(leaderFp = s.leaderFp, meet = s.meet, version = s.version)
        Convoy.meet.value = s.meet; Convoy.changed.value++
    }

    private fun saveLeader() {
        val s = session ?: return; val g = groups.group ?: return
        groups.group = g.copy(meet = s.meet, removed = s.removed, version = s.version)
        Convoy.meet.value = s.meet; Convoy.changed.value++
    }

    private fun publish() {
        val s = session ?: return
        Convoy.peers.value = s.members().filter { !it.left }.map { m ->
            Peer(m.id, m.name, m.lanHost?.let { runCatching { InetAddress.getByName(it) }.getOrNull() }, m.lanHeard, m.lat, m.lon, m.kmh, m.talkedAt, m.heard,
                leader = m.id == s.leaderId, fixAgeS = m.fixAgeS)
        }
        Convoy.meet.value = s.meet
        Convoy.reach.value = when {
            !useRelay -> Reach.LOCAL_ONLY
            wsUp -> Reach.ONLINE
            !internet -> Reach.NO_INTERNET
            wsFails >= 3 -> if (Convoy.reach.value == Reach.FULL) Reach.FULL else Reach.RELAY_DOWN
            Convoy.reach.value == Reach.FULL -> Reach.FULL
            else -> Reach.CONNECTING
        }
        if (s.clockTrouble && Convoy.notice.value == null) Convoy.notice.value = "A rider's phone clock is wrong, so their messages are being ignored. Set date and time to automatic."
    }

    // ---- relay ----

    /** Long range needs both: an address of a relay, and the rider's yes to mobile data. */
    private val useRelay get() = groups.mobileData && store.relay.isNotBlank()

    private fun connect() {
        val s = session ?: return
        if (!running || !useRelay || ws != null) return
        val client = http ?: okhttp3.OkHttpClient.Builder().pingInterval(10, TimeUnit.SECONDS).build().also { http = it }
        val g = groups.group?.code ?: return
        val gen = ++wsGen
        thread("relay-open") {
            val url = store.relay.trim().trimEnd('/') + "/r/" + Seal.roomPath(g) + "?c=" + s.myId
            val req = runCatching { okhttp3.Request.Builder().url(url).build() }.getOrNull() ?: return@thread
            main.post {
                if (!running || gen != wsGen) return@post
                ws = client.newWebSocket(req, object : okhttp3.WebSocketListener() {
                    override fun onOpen(webSocket: okhttp3.WebSocket, response: okhttp3.Response) { main.post { if (gen == wsGen && running) { wsUp = true; wsFails = 0; Convoy.far.value = true; Convoy.reach.value = Reach.ONLINE; if (s.isLeader) pushState() } } }
                    override fun onMessage(webSocket: okhttp3.WebSocket, bytes: okio.ByteString) { handle(s, s.receive(bytes.toByteArray())) }
                    override fun onClosing(webSocket: okhttp3.WebSocket, code: Int, reason: String) { webSocket.close(1000, null) }
                    override fun onClosed(webSocket: okhttp3.WebSocket, code: Int, reason: String) { main.post { dropped(gen, false) } }
                    override fun onFailure(webSocket: okhttp3.WebSocket, t: Throwable, response: okhttp3.Response?) { main.post { dropped(gen, response?.code == 503) } }
                })
            }
        }
    }

    private fun dropped(gen: Int, full: Boolean) {
        if (gen != wsGen || !running) return
        ws = null; wsUp = false; Convoy.far.value = false; wsFails++
        if (full) Convoy.reach.value = Reach.FULL else if (Convoy.reach.value == Reach.ONLINE) Convoy.reach.value = Reach.CONNECTING
        main.postDelayed({ if (gen == wsGen) connect() }, minOf(15_000L, 1000L shl minOf(wsFails - 1, 4)))
    }

    private fun closeRelay() { wsGen++; runCatching { ws?.cancel() }; ws = null; wsUp = false; Convoy.far.value = false }

    /** Reconnects the moment mobile data comes back, instead of waiting for a timeout. */
    private fun watchNetwork() {
        val cm = getSystemService(ConnectivityManager::class.java)
        internet = cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        var current: Network? = cm.activeNetwork
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { main.post { val moved = current != network; current = network; internet = true; if (moved) { closeRelay(); wsFails = 0; connect() } } }
            override fun onLost(network: Network) { main.post { if (current == network) { current = null; internet = false; closeRelay(); Convoy.reach.value = Reach.NO_INTERNET; main.postDelayed({ connect() }, 5000) } } }
        }
        runCatching { cm.registerDefaultNetworkCallback(cb); netWatch = cb }
    }

    // ---- position ----

    @SuppressLint("MissingPermission")
    private fun watchLocation() {
        val lm = getSystemService(LocationManager::class.java)
        var best: Location? = null
        val l = object : LocationListener {
            override fun onLocationChanged(loc: Location) {
                val old = best
                // a coarse fix must not overwrite a fresh sharp one
                if (old != null && loc.accuracy > old.accuracy * 1.5f && loc.elapsedRealtimeNanos - old.elapsedRealtimeNanos < 8_000_000_000L) return
                best = loc
                Convoy.here.value = Here(loc.latitude, loc.longitude, if (loc.hasSpeed()) (loc.speed * 3.6f).toInt() else 0, loc.elapsedRealtimeNanos / 1_000_000)
            }
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
            @Deprecated("") override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        }
        locationWatch = l
        for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            runCatching { lm.getLastKnownLocation(p)?.let { if (SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos < 120_000_000_000L) l.onLocationChanged(it) } }
            runCatching { lm.requestLocationUpdates(p, 2000L, 0f, l, Looper.getMainLooper()) }
        }
    }

    // ---- sound ----

    /** A helmet headset or intercom if one is connected, then earphones, else the loudspeaker. */
    private fun routeAudio() {
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) {
                val devs = am.availableCommunicationDevices
                val pick = devs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET }
                    ?: devs.firstOrNull { it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET || it.type == AudioDeviceInfo.TYPE_USB_HEADSET }
                    ?: devs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER } ?: return
                if (am.communicationDevice?.id != pick.id) am.setCommunicationDevice(pick)
                Convoy.route.value = when (pick.type) {
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET -> "Headset: ${pick.productName}"
                    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Phone speaker and mic (no headset connected)"; else -> "Wired headset" }
            } else @Suppress("DEPRECATION") {
                val types = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type }
                when {
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO in types -> { am.isSpeakerphoneOn = false; am.startBluetoothSco(); am.isBluetoothScoOn = true; Convoy.route.value = "Bluetooth headset" }
                    AudioDeviceInfo.TYPE_WIRED_HEADSET in types || AudioDeviceInfo.TYPE_USB_HEADSET in types -> { am.isSpeakerphoneOn = false; Convoy.route.value = "Wired headset" }
                    else -> { am.isSpeakerphoneOn = true; Convoy.route.value = "Phone speaker and mic (no headset connected)" }
                }
            }
        }
    }

    private fun watchDevices() {
        val cb = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) { main.postDelayed({ if (running) routeAudio() }, 600) }
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) { main.postDelayed({ if (running) routeAudio() }, 600) }
        }
        am.registerAudioDeviceCallback(cb, main); deviceWatch = cb
    }

    private var latchOff: Runnable? = null
    /** Talk button in the notification: press once to talk, again to stop, and it closes itself. */
    private fun latch() {
        latchOff?.let(main::removeCallbacks)
        Convoy.ptt.value = !Convoy.ptt.value
        if (Convoy.ptt.value) Runnable { Convoy.ptt.value = false; note() }.also { latchOff = it; main.postDelayed(it, 30_000) }
        note()
    }

    @SuppressLint("MissingPermission")
    private fun voiceOut(s: ConvoySession) {
        val min = AudioRecord.getMinBufferSize(Convoy.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, Convoy.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, Convoy.FRAME * 4))
        runCatching { if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(rec.audioSessionId)?.enabled = true }
        runCatching { if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(rec.audioSessionId)?.enabled = true }
        rec.startRecording()
        val pcm = ShortArray(Convoy.FRAME); val gate = VoiceGate()
        try {
            while (running) {
                val n = rec.read(pcm, 0, Convoy.FRAME); if (n <= 0) { Thread.sleep(20); continue }
                val voice = gate.feed(pcm, n)
                val open = Convoy.ptt.value || (groups.handsFree && !Convoy.muted.value && voice)
                val now = System.currentTimeMillis()
                val others = s.members().filter { !it.left }
                Convoy.talking.value = open && others.isNotEmpty()
                if (!open || others.isEmpty() || out.isShutdown) continue
                val copy = pcm.copyOf(n)
                out.execute {
                    val frame = s.nextVoiceFrame()
                    val near = others.filter { it.lan(now) }.mapNotNull { m -> m.lanHost?.let { runCatching { InetAddress.getByName(it) }.getOrNull() } }
                    if (near.isNotEmpty()) { val p = s.voice(frame, copy, n, wide = true); near.forEach { lanSend(sockV, Convoy.VOICE, p, it) } }
                    val w = ws
                    // riders out of Wi-Fi reach get the same words over mobile data; on a slow link drop them, never queue them
                    if (wsUp && w != null && others.any { !it.lan(now) } && w.queueSize() < 6000) w.send(okio.ByteString.of(*s.voice(frame, copy, n, wide = false)))
                }
            }
        } finally { Convoy.talking.value = false; runCatching { rec.stop() }; rec.release() }
    }

    /** One speaker for everybody: mixes whoever is talking and turns music down while they do. */
    private fun speaker() {
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        val min = AudioTrack.getMinBufferSize(Convoy.RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val track = AudioTrack.Builder().setAudioAttributes(attrs)
            .setAudioFormat(AudioFormat.Builder().setSampleRate(Convoy.RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(maxOf(min, Convoy.FRAME * 2 * 3)).setTransferMode(AudioTrack.MODE_STREAM).build()
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attrs).build()
        val mix = IntArray(320); val pcm = ShortArray(320); var quietSince = 0L; var ducking = false
        track.play()
        try {
            while (running) {
                mix.fill(0); val now = System.currentTimeMillis(); var any = false
                voices.values.forEach { any = it.mixInto(mix, now) || any }
                if (any) {
                    if (!ducking) { am.requestAudioFocus(focus); ducking = true }
                    quietSince = 0
                    for (i in mix.indices) pcm[i] = mix[i].coerceIn(-32768, 32767).toShort()
                    track.write(pcm, 0, pcm.size)
                } else {
                    if (ducking) { if (quietSince == 0L) quietSince = now else if (now - quietSince > 1200) { am.abandonAudioFocusRequest(focus); ducking = false } }
                    Thread.sleep(10)
                }
            }
        } finally { if (ducking) am.abandonAudioFocusRequest(focus); runCatching { track.release() } }
    }

    // ---- off ----

    /** Says goodbye if asked, then takes everything down. */
    private fun finish(goodbye: Boolean) {
        val s = session
        if (running && goodbye && s != null) {
            val last = out.submit { everywhere(s, s.bye()) }
            runCatching { last.get(400, TimeUnit.MILLISECONDS) }
        }
        end(); Convoy.changed.value++; stopSelf()
    }

    private fun end() {
        if (!running) { Convoy.on.value = false; Convoy.reach.value = Reach.OFF; return }
        running = false
        out.shutdownNow(); main.removeCallbacksAndMessages(null)
        runCatching { sockB?.close() }; runCatching { sockV?.close() }
        wsGen++; runCatching { ws?.close(1000, null) }; ws = null; wsUp = false
        netWatch?.let { runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) } }; netWatch = null
        deviceWatch?.let { runCatching { am.unregisterAudioDeviceCallback(it) } }; deviceWatch = null
        locationWatch?.let { runCatching { getSystemService(LocationManager::class.java).removeUpdates(it) } }; locationWatch = null
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice() else @Suppress("DEPRECATION") { am.stopBluetoothSco(); am.isBluetoothScoOn = false }
            am.mode = AudioManager.MODE_NORMAL
        }
        runCatching { multicast?.release() }; runCatching { wifi?.release() }; runCatching { wake?.release() }
        session = null; voices.clear()
        Convoy.on.value = false; Convoy.peers.value = emptyList(); Convoy.talking.value = false; Convoy.ptt.value = false
        Convoy.far.value = false; Convoy.reach.value = Reach.OFF; Convoy.meet.value = null; Convoy.here.value = null
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onDestroy() { end(); super.onDestroy() }

    private fun note() { if (running) groups.group?.let { getSystemService(NotificationManager::class.java).notify(8, build(it)) } }

    private fun build(g: Group): Notification {
        fun act(code: Int, action: String) = PendingIntent.getService(this, code, Intent(this, ConvoyService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE)
        val n = Convoy.peers.value.size
        val b = NotificationCompat.Builder(this, "convoy").setSmallIcon(R.drawable.ic_stat).setOngoing(true).setOnlyAlertOnce(true)
            .setContentTitle(if (g.isLeader) "Leading a ride group" else "In a ride group")
            .setContentText("${if (n == 0) "No one else yet" else if (n == 1) "1 other rider" else "$n other riders"}. Your location is shared with the group.")
            .setContentIntent(PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        b.addAction(0, if (Convoy.ptt.value) "Stop talking" else "Talk", act(2, "talk"))
        if (groups.handsFree) b.addAction(0, if (Convoy.muted.value) "Unmute" else "Mute", act(3, "mute"))
        b.addAction(0, "Off air", act(4, "off"))
        return b.build()
    }
}
