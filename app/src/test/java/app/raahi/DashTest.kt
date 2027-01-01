package app.raahi

import app.raahi.dash.DashConfig
import app.raahi.dash.DashHooks
import app.raahi.dash.DashSession
import app.raahi.dash.DashState
import app.raahi.dash.DashVideo
import app.raahi.dash.Entry
import app.raahi.dash.Joy
import app.raahi.dash.K1G
import org.junit.Assert.*
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey
import java.util.concurrent.CopyOnWriteArrayList
import javax.crypto.Cipher

/** A stand-in dash on this computer. It behaves the way the protocol notes say a real one does. */
class FakeDash(val ssid: String, private val phoneRx: Int) {
    val ctl = DatagramSocket(0, InetAddress.getLoopbackAddress()); val vid = DatagramSocket(0, InetAddress.getLoopbackAddress())
    private val out = DatagramSocket()
    private val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()
    val seen = CopyOnWriteArrayList<Entry>(); val seqs = CopyOnWriteArrayList<Int>(); val rtp = CopyOnWriteArrayList<ByteArray>()
    @Volatile var accepted = false; @Volatile var sessionKey: ByteArray? = null; @Volatile var alive = true
    @Volatile var uptime = 40

    private fun send(vararg e: Entry) {
        // dash packets: length, count, four spare bytes, then entries
        val body = e.flatMap { listOf(it.type.toByte(), it.sub.toByte(), (it.value.size shr 8).toByte(), it.value.size.toByte()) + it.value.toList() }
        val d = ByteArray(8 + body.size); d[1] = d.size.toByte(); d[3] = e.size.toByte(); body.forEachIndexed { i, b -> d[8 + i] = b }
        out.send(DatagramPacket(d, d.size, InetAddress.getLoopbackAddress(), phoneRx))
    }
    fun press(code: Int) = send(K1G.e(0x09, 0x00, 0x00, code))
    fun notice(sub: Int, v: Int) = send(K1G.e(0x09, sub, v))

    fun start() {
        Thread { while (alive) { runCatching { send(K1G.e(0x01, 0x01, 'K'.code, '1'.code, 'G'.code, 0, uptime++ and 0xFF)) }; Thread.sleep(200) } }.apply { isDaemon = true }.start()
        Thread {
            val buf = ByteArray(4096)
            while (alive) {
                val p = DatagramPacket(buf, buf.size); try { ctl.receive(p) } catch (_: Throwable) { break }
                assertEquals("K1G ", String(buf, 12, 4)); seqs.add(buf[16].toInt() and 0xFF)
                val es = K1G.parse(buf, p.length).drop(1)          // the first entry is the phone's own header entry
                seen.addAll(es)
                for (e in es) when (e.key) {
                    0x0804 -> { val pub = keys.public as RSAPublicKey
                        send(K1G.e(0x07, 0x00, pub.modulus.toByteArray().let { if (it[0].toInt() == 0) it.copyOfRange(1, it.size) else it })); send(K1G.e(0x07, 0x03, pub.publicExponent.toByteArray())) }
                    0x0800 -> { val plain = Cipher.getInstance("RSA/ECB/PKCS1Padding").apply { init(Cipher.DECRYPT_MODE, keys.private) }.doFinal(e.value)
                        val name = String(plain, 0, plain.size - 32); sessionKey = plain.copyOfRange(plain.size - 32, plain.size)
                        accepted = name == ssid; send(K1G.e(0x07, 0x01, if (accepted) 1 else 0)) }
                    0x0605 -> send(K1G.e(0x09, 0x04, e.first))
                }
            }
        }.apply { isDaemon = true }.start()
        Thread { val buf = ByteArray(2048); while (alive) { val p = DatagramPacket(buf, buf.size); try { vid.receive(p) } catch (_: Throwable) { break }; rtp.add(buf.copyOf(p.length)) } }.apply { isDaemon = true }.start()
    }
    fun stop() { alive = false; ctl.close(); vid.close(); out.close() }
}

class DashTest {
    private fun freePort() = DatagramSocket(0).use { it.localPort }
    private fun await(ms: Long, ok: () -> Boolean): Boolean { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { if (ok()) return true; Thread.sleep(25) }; return ok() }

    private fun session(dash: FakeDash, ssid: String, rx: Int, buttons: MutableList<Int>, states: MutableList<DashState>) = DashSession(
        DashConfig(ssid, "Raahi", InetSocketAddress(InetAddress.getLoopbackAddress(), dash.ctl.localPort), InetSocketAddress(InetAddress.getLoopbackAddress(), dash.vid.localPort), freePort(), rx),
        object : DashHooks { override fun button(code: Int) { buttons.add(code) }; override fun state(s: DashState, why: String) { states.add(s) }; override fun title() = "RAAHI 42 KM" })

    @Test fun packetRoundTrip() {
        val d = K1G.build(7, listOf(K1G.e(0x05, 0x56, 0x55), K1G.e(0x05, 0x01, K1G.text("Rohtang Pass é", 19))))
        assertEquals(d.size, ((d[0].toInt() and 0xFF) shl 8) or (d[1].toInt() and 0xFF)); assertEquals(3, d[3].toInt()); assertEquals(7, d[16].toInt())
        val es = K1G.parse(d); assertEquals(0x0201, es[0].key); assertEquals(0x0556, es[1].key); assertEquals(0x55, es[1].first)
        assertEquals(0xE9, es[2].value[13].toInt() and 0xFF); assertEquals(0, es[2].last)                 // é is one Latin-1 byte, then the zero
        assertEquals(1, K1G.parse(d, d.size - 3).size - 1)                                               // a cut-off entry is dropped whole
    }

    @Test fun handshakeNavigationAndJoystick() {
        val rx = freePort(); val dash = FakeDash("RE_AB12_345678", rx); dash.start()
        val buttons = CopyOnWriteArrayList<Int>(); val states = CopyOnWriteArrayList<DashState>()
        val s = session(dash, "RE_AB12_345678", rx, buttons, states); s.start()
        try {
            assertTrue("never reached streaming: $states", await(9000) { s.state == DashState.STREAMING })
            assertTrue(dash.accepted); assertEquals(32, dash.sessionKey!!.size)
            val keys = dash.seen.map { it.key }
            assertEquals(0x0804, keys.first())                                                           // asks for the key before anything else
            val iCard = keys.indexOf(0x0501); val iProj = dash.seen.indexOfFirst { it.key == 0x0556 && it.first == 0x55 }; val iStart = dash.seen.indexOfFirst { it.key == 0x0680 && it.first == 0x0B }
            assertTrue("route card must come before projection and start", iCard in 0 until iProj && iProj < iStart)
            assertEquals(1, dash.seen.count { it.key == 0x0680 && it.first == 0x0B })                     // navigation start exactly once
            assertTrue(dash.seen.any { it.key == 0x0501 && String(it.value, Charsets.ISO_8859_1).startsWith("RAAHI 42 KM") })
            // sequence numbers leave in order
            dash.seqs.toList().zipWithNext().forEach { (a, b) -> assertEquals((a + 1) and 0xFF, b) }
            // joystick: echoed straight back, and reported to the app
            dash.press(Joy.LEFT)
            assertTrue(await(1500) { buttons.contains(Joy.LEFT) && dash.seen.any { it.key == 0x0680 && it.first == Joy.LEFT } && dash.seen.any { it.key == 0x060C } })
            // the dash's timer mark must be answered
            dash.notice(0x06, 0x55); assertTrue(await(1500) { dash.seen.any { it.key == 0x0611 && it.first == 0x55 } }); assertTrue(s.sawPicture)
            assertTrue(await(1500) { dash.seen.any { it.key == 0x0612 } })                                // and the latch echo
            // keep-alives keep coming
            val before = dash.seen.count { it.key == 0x0556 }; Thread.sleep(2600); assertTrue(dash.seen.count { it.key == 0x0556 } > before)
            // video: a keyframe is bundled with its SPS and PPS as one unit, fragmented, SPS rewritten
            val sps = byteArrayOf(0x67, 0x42, 0xC0.toByte(), 0x1F, 1, 2, 3); val pps = byteArrayOf(0x68, 9, 9); val idr = ByteArray(3000) { if (it == 0) 0x65 else (it % 251).toByte() }
            val sc = byteArrayOf(0, 0, 0, 1)
            s.onEncoded(sc + sps + sc + pps, sps.size + pps.size + 8, 0); assertEquals(0, dash.rtp.size)   // parameter sets never travel alone
            s.onEncoded(sc + idr, idr.size + 4, 250)
            assertTrue(await(1500) { dash.rtp.size >= 3 })
            val first = dash.rtp[0]; assertEquals(0x80, first[0].toInt() and 0xFF); assertEquals(96, first[1].toInt() and 0x7F)
            assertEquals(0x7C, first[12].toInt() and 0xFF); assertEquals(0x87, first[13].toInt() and 0xFF)  // FU-A of "type 7", start bit
            assertEquals(listOf(0x42, 0x00, 0x29), listOf(first[14].toInt() and 0xFF, first[15].toInt() and 0xFF, first[16].toInt() and 0xFF))
            assertTrue(dash.rtp.all { it.size <= 12 + 1380 }); assertEquals(0x80, dash.rtp.last()[1].toInt() and 0x80)  // marker on the last piece
            val whole = dash.rtp.flatMap { it.drop(14) }; assertEquals(sps.size - 1 + 4 + pps.size + 4 + idr.size, whole.size)
            // rider says yes to "Exit navigation?": projection goes off and video stops
            dash.press(Joy.UP_EXIT); assertTrue(await(1500) { dash.seen.last { it.key == 0x0556 }.first == 0xAA }); assertFalse(s.canSendVideo)
            dash.press(Joy.OPEN_NAV); assertTrue(await(1500) { s.canSendVideo })
        } finally { s.stop(); dash.stop() }
    }

    @Test fun wrongNameIsRefused() {
        val rx = freePort(); val dash = FakeDash("RE_AB12_345678", rx); dash.start()
        val states = CopyOnWriteArrayList<DashState>(); val s = session(dash, "RE_WRONG", rx, CopyOnWriteArrayList(), states); s.start()
        try { assertTrue(await(9000) { s.state == DashState.FAILED }); assertFalse(dash.accepted) } finally { s.stop(); dash.stop() }
    }

    @Test fun nalSplitAndSmallKeyframe() {
        val out = ArrayList<ByteArray>(); val v = DashVideo(1, 100, 0) { out.add(it) }
        val b = byteArrayOf(0, 0, 0, 1, 0x67, 0x42, 0x80.toByte(), 0x1F, 0, 0, 1, 0x68, 1, 0, 0, 0, 1, 0x06, 5, 0, 0, 1, 0x65, 7, 7)
        assertEquals(4, DashVideo.split(b).size)
        v.onEncoded(byteArrayOf(0, 0, 0, 1, 0x41, 1), 6, 0); assertEquals(0, out.size)                  // no P-frame before the first keyframe
        v.onEncoded(b, b.size, 0); assertEquals(1, out.size); assertEquals(0x67, out[0][12].toInt() and 0xFF); assertEquals(0x80 or 96, out[0][1].toInt() and 0xFF)
        v.onEncoded(byteArrayOf(0, 0, 0, 1, 0x41, 1), 6, 250); assertEquals(2, out.size); assertEquals(101, ((out[1][2].toInt() and 0xFF) shl 8) or (out[1][3].toInt() and 0xFF))
    }
}
