package app.raahi

import app.raahi.convoy.Code
import app.raahi.convoy.ConvoySession
import app.raahi.convoy.Event
import app.raahi.convoy.Jitter
import app.raahi.convoy.LeaderKey
import app.raahi.convoy.Meet
import app.raahi.convoy.Seal
import app.raahi.convoy.VoiceGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The relay's rules, as in relay/worker.js: pass each message to everyone else, 16 riders, 1400 bytes. */
private class FakeRelay {
    val riders = LinkedHashMap<ConvoySession, MutableList<Event>>()
    val wire = ArrayList<ByteArray>()
    fun join(s: ConvoySession): MutableList<Event> { check(riders.size < 16); return riders.getOrPut(s) { ArrayList() } }
    fun drop(s: ConvoySession) { riders.remove(s) }
    fun send(from: ConvoySession, bytes: ByteArray) {
        assertTrue("message of ${bytes.size} bytes is over the relay's limit", bytes.size <= 1400)
        wire.add(bytes)
        riders.filterKeys { it !== from }.forEach { (s, got) -> got.add(s.receive(bytes)) }
    }
}

private class Group(now: LongArray) {
    val code = Code.new()
    val key = LeaderKey.new()
    val relay = FakeRelay()
    val clock = { now[0] }
    val leader = ConvoySession(code, "phone-asha", key, null, clock)
    val ravi = ConvoySession(code, "phone-ravi", null, key.fingerprint, clock)      // came by invite link
    val meena = ConvoySession(code, "phone-meena", null, null, clock)               // typed the code
    val inbox = listOf(leader, ravi, meena).associateWith { relay.join(it) }
    /** One round of what the service does every two seconds. */
    fun tick() {
        relay.send(leader, leader.beacon("Asha", 12.9716, 77.5946, 40, 1))
        relay.send(ravi, ravi.beacon("Ravi", 12.9816, 77.5946, 35, 1))
        relay.send(meena, meena.beacon("Meena", 0.0, 0.0, 0, -1))
        relay.send(leader, leader.state()!!)
    }
}

class CodeTest {
    @Test fun codesAreLongRandomAndReadable() {
        val a = List(200) { Code.new() }
        assertEquals(200, a.toSet().size)
        a.forEach { assertTrue(it, Regex("[2-9A-HJKMNP-TV-Z]{4}-[2-9A-HJKMNP-TV-Z]{4}-[2-9A-HJKMNP-TV-Z]{4}").matches(it)) }
    }

    @Test fun whateverIsPastedGivesTheCode() {
        val code = "ABCD-EFGH-JKMN"; val fp = "0123456789abcdef"; val relay = "wss://relay.example.workers.dev"
        assertEquals(Code.Invite(code, fp), Code.parse(Code.message(relay, code, fp, "Asha")))
        assertEquals(Code.Invite(code, fp), Code.parse(Code.appLink(code, fp)))
        assertEquals(Code.Invite(code, fp), Code.parse(Code.webLink(relay, code, fp)))
        assertEquals("https://relay.example.workers.dev/j#$code.$fp", Code.webLink(relay, code, fp))
        // no relay set: the invite is the app's own link, and still readable
        assertEquals("raahi://join/$code.$fp", Code.webLink("", code, fp)); assertEquals(Code.Invite(code, fp), Code.parse(Code.message("", code, fp, "Asha")))
        assertEquals(Code.Invite(code, null), Code.parse("  abcd efgh jkmn "))
        assertEquals(Code.Invite(code, null), Code.parse("abcdefghjkmn"))
        assertNull(Code.parse("SPITI")); assertNull(Code.parse("see you at the dhaba")); assertNull(Code.parse("ABCD-EFGH"))
    }
}

class ConvoySessionTest {
    private val now = longArrayOf(1_800_000_000_000L)

    @Test fun ridersSeeEachOtherAndWhoLeads() {
        val g = Group(now); g.tick(); g.tick()
        assertEquals(listOf("Asha", "Meena"), g.ravi.members().map { it.name })     // leader first
        assertEquals(g.leader.myId, g.ravi.leaderId); assertEquals(g.leader.myId, g.meena.leaderId)
        assertEquals(12.9716, g.ravi.members()[0].lat, 1e-9)
        assertEquals(setOf("Ravi", "Meena"), g.leader.members().map { it.name }.toSet())
        assertEquals(g.key.fingerprint, g.meena.leaderFp)                           // learnt from the first signed word
        assertFalse(g.ravi.members()[0].lan(now[0]))
        now[0] += 90_000
        assertEquals(90_000, now[0] - g.ravi.members()[0].heard)                    // still listed, with its age
    }

    @Test fun relayAndOutsidersLearnNothing() {
        val g = Group(now); g.tick()
        val all = g.relay.wire.joinToString("") { String(it, Charsets.ISO_8859_1) }
        listOf("Asha", "Ravi", "12.97", "77.59", g.code, g.code.replace("-", "")).forEach { assertFalse(it, all.contains(it)) }
        assertFalse(Seal.roomPath(g.code).contains(g.code.replace("-", ""), true))
        val outsider = ConvoySession(Code.new(), "phone-x", null, null, g.clock)
        g.relay.wire.forEach { assertEquals(Event.None, outsider.receive(it)) }
        assertTrue(outsider.members().isEmpty())
    }

    @Test fun oldOrRepeatedMessagesAreIgnored() {
        val g = Group(now)
        val p = g.ravi.beacon("Ravi", 1.0, 1.0, 0, 0)
        assertTrue(g.leader.receive(p) is Event.Roster)
        assertEquals(Event.None, g.leader.receive(p))
        now[0] += 6 * 60_000
        val late = ConvoySession(g.code, "phone-late", null, null, g.clock)
        assertEquals(Event.None, late.receive(p)); assertTrue(late.clockTrouble)
        val bent = g.ravi.beacon("Ravi", 1.0, 1.0, 0, 0).also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
        assertEquals(Event.None, g.leader.receive(bent))
    }

    @Test fun leaderSetsAMeetingPointAndEveryoneGetsIt() {
        val g = Group(now); g.tick()
        g.leader.setMeet(Meet(13.0, 77.6, "Nandi Hills gate")); g.tick()
        assertEquals("Nandi Hills gate", g.ravi.meet?.label); assertEquals(13.0, g.meena.meet!!.lat, 1e-9)
        g.ravi.setMeet(Meet(1.0, 1.0, "mine"))                                      // only the leader may
        assertEquals("Nandi Hills gate", g.ravi.meet?.label)
        g.leader.setMeet(null); g.tick(); assertNull(g.ravi.meet)
    }

    @Test fun aRiderCannotPretendToLead() {
        val g = Group(now); g.tick()
        val fake = ConvoySession(g.code, "phone-meena", LeaderKey.new(), null, g.clock)     // has the code, not the leader's key
        fake.end()
        assertEquals(Event.None, g.ravi.receive(fake.state()!!))
        assertEquals(Event.None, g.meena.receive(fake.state()!!))
        assertFalse(g.ravi.ended); assertNull(g.ravi.state())
    }

    @Test fun removedRiderIsDroppedByEveryoneAndTold() {
        val g = Group(now); g.tick()
        g.leader.remove(g.meena.myId)
        g.inbox.getValue(g.meena).clear()
        g.tick(); g.tick()
        assertTrue(Event.Removed in g.inbox.getValue(g.meena))
        assertEquals(listOf("Ravi"), g.leader.members().map { it.name })
        assertEquals(listOf("Asha"), g.ravi.members().map { it.name })
        // the leader's app reopened: the removal is still there
        val again = ConvoySession(g.code, "phone-asha", g.key, null, g.clock)
        again.restore(g.leader.meet, g.leader.removed, g.leader.version)
        now[0] += 1000
        assertEquals(Event.None, again.receive(g.meena.beacon("Meena", 0.0, 0.0, 0, -1)))
    }

    @Test fun leaderEndsTheRide() {
        val g = Group(now); g.tick()
        g.leader.end(); g.relay.send(g.leader, g.leader.state()!!)
        assertTrue(Event.Ended in g.inbox.getValue(g.ravi)); assertTrue(Event.Ended in g.inbox.getValue(g.meena))
    }

    @Test fun leavingShows() {
        val g = Group(now); g.tick()
        g.relay.send(g.ravi, g.ravi.bye())
        assertTrue(g.leader.members().first { it.name == "Ravi" }.left)
        now[0] += 2000; g.relay.send(g.ravi, g.ravi.beacon("Ravi", 1.0, 1.0, 0, 0))
        assertFalse(g.leader.members().first { it.name == "Ravi" }.left)
    }

    @Test fun voiceReachesEveryoneOnceEvenWhenItComesBothWays() {
        val g = Group(now); g.tick()
        val pcm = ShortArray(640) { (kotlin.math.sin(it * 0.1) * 9000).toInt().toShort() }
        val frame = g.ravi.nextVoiceFrame()
        val wifi = g.ravi.voice(frame, pcm, 640, wide = true); val mobile = g.ravi.voice(frame, pcm, 640, wide = false)
        assertTrue("${mobile.size}", mobile.size < 400 && wifi.size < 800)
        val a = g.leader.receive(wifi, lanHost = "192.168.43.7")
        assertEquals(640, (a as Event.Voice).pcm.size); assertEquals(g.ravi.myId, a.from)
        assertEquals(Event.None, g.leader.receive(mobile))                          // the same words again
        assertEquals("192.168.43.7", g.leader.members().first { it.name == "Ravi" }.lanHost)
        assertTrue(g.leader.members().first { it.name == "Ravi" }.lan(now[0]))
        val far = g.meena.receive(mobile) as Event.Voice
        assertEquals(640, far.pcm.size)
        for (i in 8 until 600) assertTrue("$i", kotlin.math.abs(far.pcm[i] - pcm[i]) < 1500)
        assertEquals(now[0], g.meena.members().first { it.name == "Ravi" }.talkedAt)
    }

    @Test fun aLongVoiceMessageStaysUnderTheRelayLimit() {
        val g = Group(now)
        g.leader.setMeet(Meet(13.0, 77.6, "x".repeat(200)))
        repeat(16) { g.leader.remove("%012x".format(it)) }
        assertTrue(g.leader.state()!!.size <= 1400)
    }
}

class SoundTest {
    @Test fun jitterWaitsThenPlaysAndDropsOldSoundRatherThanLag() {
        val j = Jitter(startAt = 100, max = 400, patienceMs = 200)
        val out = IntArray(50)
        j.push(ShortArray(60) { 1 }, 0); assertFalse(j.mixInto(out, 10))             // not enough yet
        j.push(ShortArray(60) { 1 }, 20); assertTrue(j.mixInto(out, 20)); assertEquals(1, out[0])
        j.push(ShortArray(1000) { 2 }, 30)                                           // a burst after a gap
        var played = 0; while (j.mixInto(out.also { it.fill(0) }, 40)) played++
        assertEquals(8, played)                                                      // only the newest 400 samples
        j.push(ShortArray(20) { 3 }, 1000); assertFalse(j.mixInto(out, 1000)); assertTrue(j.mixInto(out, 1300))   // a short "ok" still comes out
    }

    @Test fun gateOpensForSpeechNotForSteadyNoise() {
        val g = VoiceGate(); val r = java.util.Random(1)
        fun frame(a: Int) = ShortArray(640) { (r.nextGaussian() * a).toInt().toShort() }
        repeat(200) { g.feed(frame(400), 640) }
        assertFalse(g.feed(frame(400), 640))
        assertTrue(g.feed(frame(4000), 640))
        repeat(30) { g.feed(frame(400), 640) }
        assertFalse(g.feed(frame(400), 640))
    }
}

/** Real sockets against the worker: `npx wrangler dev`, then RAAHI_RELAY=ws://127.0.0.1:8787. Skipped otherwise. */
class LiveRelayTest {
    private class Rider(url: String, val s: ConvoySession) {
        val got = java.util.concurrent.LinkedBlockingQueue<Event>()
        val opened = java.util.concurrent.CountDownLatch(1); val closed = java.util.concurrent.CountDownLatch(1)
        var refused = 0
        val ws = client.newWebSocket(okhttp3.Request.Builder().url(url).build(), object : okhttp3.WebSocketListener() {
            override fun onOpen(webSocket: okhttp3.WebSocket, response: okhttp3.Response) { opened.countDown() }
            override fun onMessage(webSocket: okhttp3.WebSocket, bytes: okio.ByteString) { got.add(s.receive(bytes.toByteArray())) }
            override fun onClosing(webSocket: okhttp3.WebSocket, code: Int, reason: String) { webSocket.close(1000, null); closed.countDown() }
            override fun onFailure(webSocket: okhttp3.WebSocket, t: Throwable, response: okhttp3.Response?) { refused = response?.code ?: -1; opened.countDown(); closed.countDown() }
        })
        fun send(b: ByteArray) = ws.send(okio.ByteString.of(*b))
        fun next(): Event = got.poll(5, java.util.concurrent.TimeUnit.SECONDS) ?: Event.None
        fun isOpen() = opened.await(5, java.util.concurrent.TimeUnit.SECONDS) && refused == 0
        companion object { val client = okhttp3.OkHttpClient() }
    }

    @Test fun ridersTalkThroughTheWorker() {
        val relay = System.getenv("RAAHI_RELAY").orEmpty()
        assumeTrue(relay.isNotBlank())
        val code = Code.new(); val key = LeaderKey.new(); val url = "$relay/r/${Seal.roomPath(code)}"
        fun rider(id: String, k: LeaderKey? = null) = ConvoySession(code, id, k).let { Rider("$url?c=${it.myId}", it) }
        val lead = rider("a", key); val join = rider("b")
        assertTrue(lead.isOpen() && join.isOpen())
        lead.send(lead.s.beacon("Asha", 12.0, 77.0, 0, 0)); assertTrue(join.next() is Event.Roster)
        join.send(join.s.beacon("Ravi", 12.1, 77.0, 0, 0)); assertTrue(lead.next() is Event.Roster)
        lead.send(lead.s.state()!!); assertEquals(Event.State, join.next())
        val pcm = ShortArray(640) { 1000 }
        join.send(join.s.voice(join.s.nextVoiceFrame(), pcm, 640, wide = false)); assertNotNull(lead.next() as? Event.Voice)

        // the same phone coming back replaces its old connection
        val back = rider("b")
        assertTrue(back.isOpen()); assertTrue(join.closed.await(5, java.util.concurrent.TimeUnit.SECONDS))

        // sixteen riders fit, the seventeenth is told the group is full
        val more = (1..14).map { rider("r$it") }
        more.forEach { assertTrue(it.isOpen()) }
        val extra = rider("late"); assertFalse(extra.isOpen()); assertEquals(503, extra.refused)
        (more + listOf(lead, back)).forEach { it.ws.close(1000, null) }

        val page = Rider.client.newCall(okhttp3.Request.Builder().url(relay.replaceFirst("ws", "http") + "/j").build()).execute()
        assertTrue(page.body!!.string().contains("raahi://join/"))
    }
}
