package app.raahi.dash

import java.math.BigInteger
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.security.KeyFactory
import java.security.SecureRandom
import java.security.spec.RSAPublicKeySpec
import java.util.Calendar
import javax.crypto.Cipher

enum class DashState { IDLE, CONNECTING, AUTHENTICATING, READY, STREAMING, FAILED }

data class PhoneStatus(val batteryPct: Int = 50, val charging: Boolean = false, val gps: Boolean = true, val signal: Boolean = true, val headingDeg: Int = 0)

class DashConfig(
    val ssid: String,
    val phoneName: String = "Raahi",
    val control: InetSocketAddress = InetSocketAddress("192.168.1.255", 2000),
    val video: InetSocketAddress = InetSocketAddress("192.168.1.1", 5000),
    val txPort: Int = 2000, val rxPort: Int = 2002,
    /** Ties a socket to the dash's Wi-Fi so mobile data keeps serving everything else. */
    val bind: (DatagramSocket) -> Unit = {},
)

interface DashHooks {
    fun state(s: DashState, why: String = "") {}
    fun button(code: Int) {}
    /** true when the rider has put the dash on its analog face, where no video shows. */
    fun analog(on: Boolean) {}
    fun status(): PhoneStatus = PhoneStatus()
    /** The gold title line on the dash, 19 letters at most. */
    fun title(): String = "RAAHI"
    fun log(s: String) {}
}

/**
 * One connection to a Royal Enfield Tripper Dash over its own Wi-Fi.
 *
 * The dash only shows video while it believes navigation is running, drops its Wi-Fi when the
 * phone is quiet for about ten seconds, and blanks any field it has not heard for that long.
 * So this class says hello, proves it knows the dash's name, opens a navigation session, and
 * then keeps repeating itself politely for as long as the ride lasts.
 */
class DashSession(private val cfg: DashConfig, private val hooks: DashHooks) {
    @Volatile var state = DashState.IDLE; private set
    @Volatile private var running = false
    private var tx: DatagramSocket? = null; private var rx: DatagramSocket? = null; private var rtp: DatagramSocket? = null
    private val sendLock = Any(); private var seq = 0; private var lastSendNs = 0L
    private val rnd = SecureRandom()
    @Volatile private var modulus: ByteArray? = null
    @Volatile private var exponent: ByteArray? = null
    @Volatile private var keySent = false
    @Volatile private var accepted = false
    @Volatile private var rejected = 0
    @Volatile private var heartbeat = -1
    @Volatile private var lastRxAt = 0L
    @Volatile private var analog = false
    @Volatile private var projecting = false
    @Volatile var firmware = ""; private set
    @Volatile var sawPicture = false; private set
    private var aesKey = ByteArray(32)
    private var video: DashVideo? = null
    private var worker: Thread? = null; private var reader: Thread? = null

    val canSendVideo get() = state == DashState.STREAMING && projecting && !analog
    val needsKeyframe get() = video?.let { !it.started || it.needKeyframe } ?: true

    fun start() {
        if (running) return
        running = true; set(DashState.CONNECTING)
        worker = Thread({ runCatching { run() }.onFailure { fail(it.message ?: it.javaClass.simpleName) } }, "raahi-dash").apply { isDaemon = true; start() }
    }

    fun stop() {
        if (!running) return
        running = false
        runCatching { ctl(K1G.e(0x05, 0x56, K1G.OFF)); ctl(K1G.e(0x06, 0x05, K1G.OFF)) }
        close(); set(DashState.IDLE)
    }

    private fun close() { runCatching { tx?.close() }; runCatching { rx?.close() }; runCatching { rtp?.close() } }
    private fun set(s: DashState, why: String = "") { if (state != s) { state = s; hooks.state(s, why) } }
    private fun fail(why: String) { if (!running) return; running = false; close(); set(DashState.FAILED, why) }

    // ---------------------------------------------------------------- sending

    /** Every datagram, control or video, keeps 2 ms clear of the previous one. A burst can restart the dash. */
    private fun pace() {
        val wait = 2_000_000L - (System.nanoTime() - lastSendNs)
        if (wait > 0) Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt())
        lastSendNs = System.nanoTime()
    }

    /** Sequence number and send happen under one lock: the dash drops commands that arrive out of order. */
    private fun ctl(vararg entries: Entry) = ctl(entries.toList())
    private fun ctl(entries: List<Entry>) {
        val s = tx ?: return
        synchronized(sendLock) {
            pace(); val d = K1G.build(seq, entries); seq = (seq + 1) and 0xFF
            s.send(DatagramPacket(d, d.size, cfg.control))
        }
    }

    private fun sendRtp(p: ByteArray) { val s = rtp ?: return; synchronized(sendLock) { pace(); runCatching { s.send(DatagramPacket(p, p.size, cfg.video)) } } }

    /** Encoder output goes in here. Dropped silently unless the dash is ready for pictures. */
    fun onEncoded(buf: ByteArray, len: Int, ptsMs: Long) { if (canSendVideo) video?.onEncoded(buf, len, ptsMs) }

    // ---------------------------------------------------------------- messages

    private fun clock(): Entry { val c = Calendar.getInstance(); return K1G.e(0x06, 0x06, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), c.get(Calendar.SECOND)) }

    private fun statusGroup(): List<Entry> {
        val st = hooks.status(); val h = ((st.headingDeg % 360) + 360) % 360
        return listOf(
            K1G.e(0x06, 0x08, 0xFF),                                         // no weather; the temperature entry is left out with it
            K1G.e(0x06, 0x03, if (st.gps) K1G.ON else K1G.OFF),
            K1G.e(0x06, 0x04, st.batteryPct.coerceIn(0, 100) + 100),
            K1G.e(0x06, 0x0F, if (st.charging) K1G.ON else K1G.OFF),
            K1G.e(0x06, 0x01, if (st.signal) 1 else 0),
            K1G.e(0x05, 0x4C, 0x10 + 5), K1G.e(0x05, 0x2D, h shr 8, h and 0xFF), K1G.e(0x05, 0x1B, 0x10 + 5),
            K1G.e(0x05, 0x21, 0x32), K1G.e(0x05, 0x4D, 0x32),
        )
    }

    /** The dash's navigation card. The pin glyph stays on so the joystick keeps reporting. */
    private fun routeCard(latch: Boolean): List<Entry> {
        val c = Calendar.getInstance(); val hhmm = "%02d%02d".format(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
        return listOf(
            K1G.e(0x05, 0x01, K1G.text(hooks.title(), 19)), K1G.e(0x05, 0x02, 0x3C), K1G.e(0x05, 0x03, 0xFF),
            K1G.e(0x05, 0x06, 0x30), K1G.e(0x05, 0x07, 0x30), K1G.e(0x05, 0x08, hhmm.toByteArray(Charsets.US_ASCII)), K1G.e(0x05, 0x54, 0x30),
            K1G.e(0x05, 0x0A, K1G.ON), K1G.e(0x05, 0x0C, 0x04),
            K1G.e(0x06, 0x05, if (latch) K1G.ON else K1G.OFF), K1G.e(0x06, 0x0D, K1G.OFF),
        )
    }

    private fun greet() {
        val burst = listOf(
            listOf(K1G.e(0x08, 0x04, 0x01)), listOf(K1G.e(0x06, 0x0B, K1G.text(cfg.phoneName, 200))), listOf(clock()),
            listOf(K1G.e(0x05, 0x57, K1G.ON)), listOf(K1G.e(0x05, 0x56, K1G.OFF)), listOf(K1G.e(0x06, 0x05, K1G.OFF)), listOf(K1G.e(0x05, 0x17, K1G.OFF)),
            listOf(K1G.e(0x0A, 0x02, 0xAA, 0x55, 0, 0, 0, 0, 0, 0)), statusGroup(),
        )
        for (p in burst) { ctl(p); Thread.sleep(20) }
        ctl(statusGroup())
    }

    // ---------------------------------------------------------------- the session

    private fun run() {
        // The listening socket opens first: the dash's early key reply must have somewhere to land.
        rx = DatagramSocket(null).apply { reuseAddress = true; soTimeout = 500; receiveBufferSize = 65535; bind(InetSocketAddress(cfg.rxPort)); cfg.bind(this) }
        tx = DatagramSocket(null).apply { reuseAddress = true; broadcast = true; runCatching { trafficClass = 0xC0 }; bind(InetSocketAddress(cfg.txPort)); cfg.bind(this) }
        rtp = DatagramSocket().apply { runCatching { trafficClass = 0x88 }; cfg.bind(this) }
        video = DashVideo(rnd.nextInt(), rnd.nextInt(0x10000), rnd.nextInt()) { sendRtp(it) }
        reader = Thread({ read() }, "raahi-dash-rx").apply { isDaemon = true; start() }

        set(DashState.AUTHENTICATING)
        val began = System.currentTimeMillis(); var lastGreet = 0L
        while (running && !accepted) {
            val now = System.currentTimeMillis()
            if (now - began > 30_000) return fail(if (modulus == null) "The dash never answered. Is its screen type set to Digital?" else "The dash refused the key. Check the Wi-Fi name is typed exactly.")
            if (rejected > 5) return fail("The dash keeps refusing the key. Check the Wi-Fi name is typed exactly.")
            if (modulus == null && now - lastGreet >= 2500) { greet(); lastGreet = now }       // a freshly switched-on dash ignores us for ~25 s
            if (modulus != null && exponent != null && !keySent) sendKey()
            ctlStatusIfDue(now)
            Thread.sleep(100)
        }
        if (!running) return

        // Open the navigation session; only then will the dash start its video decoder.
        ctl(K1G.e(0x05, 0x2E, 0x1E)); Thread.sleep(40)
        ctl((0x2F..0x33).map { K1G.e(0x05, it, 0x00) }); Thread.sleep(40)
        ctl(routeCard(false)); Thread.sleep(100)
        repeat(3) { ctl(routeCard(false)); Thread.sleep(500) }
        ctl(K1G.e(0x05, 0x56, K1G.ON)); Thread.sleep(60)
        ctl(K1G.e(0x06, 0x0A, 0, 0)); Thread.sleep(10)
        ctl(K1G.e(0x06, 0x80, Joy.OPEN_NAV)); Thread.sleep(40)
        ctl(routeCard(true)); ctl(K1G.e(0x06, 0x0C, 0x30))
        projecting = true; set(DashState.READY); set(DashState.STREAMING)

        // Keep-alives. Every shown field is repeated about every two seconds, staggered.
        var tick = 0; var lastTitle = ""
        while (running) {
            val now = System.currentTimeMillis()
            if (lastRxAt != 0L && now - lastRxAt > 6000) return fail("The dash went quiet.")
            if (projecting) {
                val title = hooks.title()
                when (tick % 8) { 0 -> ctl(K1G.e(0x05, 0x56, K1G.ON)); 2 -> ctl(statusGroup()); 4 -> { ctl(routeCard(true)); lastTitle = title }; 6 -> ctl(clock()) }
                if (title != lastTitle && tick % 8 != 4 && tick % 4 == 1) { ctl(routeCard(true)); lastTitle = title }
            } else when (tick % 8) { 2 -> ctl(statusGroup()); 6 -> ctl(clock()) }
            tick++; Thread.sleep(250)
        }
    }

    private var lastStatusAt = 0L
    private fun ctlStatusIfDue(now: Long) { if (now - lastStatusAt >= 1000) { lastStatusAt = now; runCatching { ctl(statusGroup()); ctl(clock()) } } }

    /** Proof we belong: the dash's exact Wi-Fi name plus a fresh session key, sealed with the dash's own public key. */
    private fun sendKey() {
        val m = modulus ?: return; val e = exponent ?: return
        try {
            val pub = KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(BigInteger(1, m), BigInteger(1, e)))
            rnd.nextBytes(aesKey)
            // the dash takes this padding and no other. The phone only seals here and never opens, so it gives nobody an answer to learn from
            val sealed = Cipher.getInstance("RSA/ECB/PKCS1Padding").apply { init(Cipher.ENCRYPT_MODE, pub) }.doFinal(cfg.ssid.toByteArray(Charsets.UTF_8) + aesKey)
            keySent = true; ctl(K1G.e(0x08, 0x00, sealed))
        } catch (t: Throwable) { hooks.log("bad dash key: ${t.message}"); modulus = null; exponent = null }
    }

    private fun read() {
        val buf = ByteArray(65535); val s = rx ?: return; var bad = 0
        while (running) {
            val p = DatagramPacket(buf, buf.size)
            try { s.receive(p) } catch (_: SocketTimeoutException) { continue } catch (_: Throwable) { break }
            lastRxAt = System.currentTimeMillis()
            try { K1G.parse(buf, p.length).forEach(::handle); bad = 0 } catch (t: Throwable) { if (++bad >= 20) { fail("The dash is sending nonsense."); break } }
        }
    }

    private fun handle(e: Entry) {
        when (e.key) {
            0x0101 -> if (e.value.size >= 5) heartbeat = e.value[4].toInt() and 0xFF
            0x0700 -> if (modulus == null) modulus = e.value
            0x0703 -> if (exponent == null) exponent = e.value
            0x0701 -> if (!accepted) {                       // a refusal after we are in is ignored: it could be someone else on the Wi-Fi
                if (e.first == 1) accepted = true
                else { rejected++; modulus = null; exponent = null; keySent = false; ctl(K1G.e(0x08, 0x04, 0x01)) }
            }
            0x0900 -> {
                val code = e.last
                if (code == Joy.OPEN_NAV) { if (!projecting && accepted) reopen() }
                else {
                    ctl(K1G.e(0x06, 0x80, code))             // echo first: this delay is what the rider feels
                    if (code == Joy.LEFT || code == Joy.RIGHT || code == Joy.DOWN) ctl(K1G.e(0x06, 0x0C, 0x30))
                    if (code == Joy.UP_EXIT && projecting) leave()
                    hooks.button(code)
                }
            }
            0x0906 -> if (e.first == K1G.ON) { ctl(K1G.e(0x06, 0x11, K1G.ON)); if (state == DashState.STREAMING) sawPicture = true }
            0x0904 -> if (e.first == K1G.ON) ctl(K1G.e(0x06, 0x12, K1G.ON))
            0x0907 -> { val a = e.first == K1G.ON; if (a != analog) { analog = a; if (!a) video?.let { video = DashVideo(rnd.nextInt(), rnd.nextInt(0x10000), rnd.nextInt()) { p -> sendRtp(p) } }; hooks.analog(a) } }
            0x0B02 -> firmware = String(e.value.drop(2).toByteArray(), Charsets.US_ASCII).trim { it <= ' ' || it.code == 0 }.replace(Regex("[^0-9. ]"), " ").trim()
        }
    }

    /** The rider answered yes to the dash's own "Exit navigation?". Step back until asked in again. */
    private fun leave() { projecting = false; ctl(K1G.e(0x06, 0x05, K1G.OFF)); ctl(K1G.e(0x05, 0x56, K1G.OFF)) }

    /** Put our screen back on the dash after the rider left it. */
    fun reopen() {
        if (state != DashState.STREAMING || projecting) return
        ctl(routeCard(false)); ctl(K1G.e(0x05, 0x56, K1G.ON)); ctl(routeCard(true))
        video = DashVideo(rnd.nextInt(), rnd.nextInt(0x10000), rnd.nextInt()) { sendRtp(it) }; projecting = true
    }
}
