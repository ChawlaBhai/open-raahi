package app.raahi.convoy

// Everything about a ride group that does not need Android: codes and invites, sealing, the messages
// riders send each other, who is in the group, what the leader may do, and the voice buffers.
// The unit tests run several riders against each other with exactly this code.

import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.sqrt

private fun sha(vararg parts: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").run { parts.forEach { update(it) }; digest() }
private fun sha(s: String) = sha(s.toByteArray(Charsets.UTF_8))
fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }

/** The group code is the secret. It is long and random because anyone holding it can see the group. */
object Code {
    private const val ABC = "23456789ABCDEFGHJKMNPQRSTVWXYZ"   // nothing that reads two ways
    private const val LEN = 12                                  // about 59 bits
    private val shape = Regex("(?<![A-Z0-9])([$ABC]{4})-([$ABC]{4})-([$ABC]{4})(?:\\.([0-9A-F]{16}))?(?![A-Z0-9])")

    fun new(rnd: SecureRandom = SecureRandom()): String = String(CharArray(LEN) { ABC[rnd.nextInt(ABC.length)] }).chunked(4).joinToString("-")

    /** A code, with the leader's fingerprint when it came from an invite. */
    data class Invite(val code: String, val leaderFp: String?)

    /** Finds a group code in whatever the rider pasted: the code, the link, or the whole message. */
    fun parse(text: String): Invite? {
        val up = text.trim().uppercase()
        shape.find(up)?.let { m -> return Invite("${m.groupValues[1]}-${m.groupValues[2]}-${m.groupValues[3]}", m.groupValues[4].lowercase().ifEmpty { null }) }
        // typed without the dashes
        val bare = up.filter { it != ' ' && it != '-' }
        return if (bare.length == LEN && bare.all { it in ABC }) Invite(bare.chunked(4).joinToString("-"), null) else null
    }

    private fun tail(code: String, fp: String?) = if (fp == null) code else "$code.$fp"
    /** The relay's web page that opens the app, or without a relay the app's own link. The part after # never leaves the phone that opens it. */
    fun webLink(relay: String, code: String, fp: String?) = if (relay.isBlank()) appLink(code, fp) else relay.trim().trimEnd('/').replaceFirst("wss://", "https://").replaceFirst("ws://", "http://") + "/j#" + tail(code, fp)
    fun appLink(code: String, fp: String?) = "raahi://join/" + tail(code, fp)
    fun message(relay: String, code: String, fp: String?, leader: String) =
        "${leader.ifBlank { "A rider" }} is leading a ride on Raahi. Join in: ${webLink(relay, code, fp)}\n\nIf the link does not open the app: Raahi > Convoy > Join, and paste this whole message.\nGroup code: $code\nAnyone with this code can see the group, so share it only with your riders."
}

/** Messages are sealed on the phone. The relay and other Wi-Fi users only ever see noise. */
object Seal {
    private val masters = ConcurrentHashMap<String, ByteArray>()
    private fun norm(room: String) = room.uppercase().filter { it.isLetterOrDigit() }
    /** Slow on purpose, so guessing codes from a recording is expensive. */
    private fun master(room: String): ByteArray = masters.getOrPut(norm(room)) {
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(norm(room).toCharArray(), "raahi-convoy-v2".toByteArray(), 60_000, 256)).encoded
    }
    fun key(room: String): ByteArray = sha("key".toByteArray(), master(room))
    fun roomPath(room: String): String = sha("room".toByteArray(), master(room)).copyOf(12).hex()
    fun seal(key: ByteArray, nonce: ByteArray, plain: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        return nonce + c.doFinal(plain)
    }
    fun open(key: ByteArray, msg: ByteArray, len: Int = msg.size): ByteArray? = runCatching {
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, msg, 0, 12))
        c.doFinal(msg, 12, len - 12)
    }.getOrNull()
    /** 16 kHz to 8 kHz and back: half the mobile data, still clear speech. */
    fun down(pcm: ShortArray, n: Int, out: ShortArray): Int { var j = 0; var i = 0; while (i + 1 < n) { out[j++] = ((pcm[i] + pcm[i + 1]) / 2).toShort(); i += 2 }; return j }
    fun up(pcm: ShortArray, n: Int, out: ShortArray): Int { for (i in 0 until n) { val a = pcm[i].toInt(); val b = if (i + 1 < n) pcm[i + 1].toInt() else a; out[i * 2] = a.toShort(); out[i * 2 + 1] = ((a + b) / 2).toShort() }; return n * 2 }
}

/** G.711 mu-law: halves the data, costs nothing, and every radio engineer since 1972 trusts it. */
object MuLaw {
    private const val BIAS = 0x84; private const val CLIP = 32635
    fun encode(pcm: ShortArray, n: Int, out: ByteArray, off: Int) {
        for (i in 0 until n) {
            var s = pcm[i].toInt(); val sign = if (s < 0) { s = -s; 0x80 } else 0
            if (s > CLIP) s = CLIP; s += BIAS
            var exp = 7; var mask = 0x4000
            while (exp > 0 && (s and mask) == 0) { exp--; mask = mask shr 1 }
            out[off + i] = (sign or (exp shl 4) or ((s shr (exp + 3)) and 0x0F)).inv().toByte()
        }
    }
    fun decode(b: ByteArray, off: Int, n: Int, out: ShortArray) {
        for (i in 0 until n) {
            val u = b[off + i].toInt().inv() and 0xFF
            val t = (((u and 0x0F) shl 3) + BIAS) shl ((u and 0x70) shr 4)
            out[i] = (if (u and 0x80 != 0) BIAS - t else t - BIAS).toShort()
        }
    }
}

/** The leader's signing key. Riders all share the group code; only the leader holds this. */
class LeaderKey(val privateDer: ByteArray, val publicDer: ByteArray) {
    val fingerprint: String = fingerprintOf(publicDer)
    fun sign(data: ByteArray): ByteArray = Signature.getInstance("SHA256withECDSA").run {
        initSign(KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(privateDer))); update(data); sign()
    }
    companion object {
        fun new(): LeaderKey = KeyPairGenerator.getInstance("EC").run { initialize(ECGenParameterSpec("secp256r1")); generateKeyPair() }.let { LeaderKey(it.private.encoded, it.public.encoded) }
        fun fingerprintOf(publicDer: ByteArray) = sha(publicDer).copyOf(8).hex()
        fun verify(publicDer: ByteArray, data: ByteArray, sig: ByteArray): Boolean = runCatching {
            Signature.getInstance("SHA256withECDSA").run { initVerify(KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(publicDer))); update(data); verify(sig) }
        }.getOrDefault(false)
    }
}

data class Meet(val lat: Double, val lon: Double, val label: String)

/** One other rider, as this phone knows them. Times are this phone's clock; 0 means never. */
data class Member(
    val id: String, val name: String, val lat: Double = 0.0, val lon: Double = 0.0, val kmh: Int = 0,
    val fixAgeS: Int = -1, val heard: Long = 0, val lanHeard: Long = 0, val lanHost: String? = null, val left: Boolean = false, val talkedAt: Long = 0,
) {
    fun lan(now: Long) = lanHeard != 0L && now - lanHeard < ConvoySession.LAN_MS
}

sealed interface Event {
    data object None : Event
    /** Someone joined, moved or left. `isNew` asks the leader to repeat the group's state at once. */
    data class Roster(val isNew: Boolean) : Event
    class Voice(val from: String, val pcm: ShortArray) : Event
    data object State : Event
    data object Ended : Event
    data object Removed : Event
}

/**
 * One rider's view of one group. Takes sealed packets in, hands sealed packets out, and does not
 * care whether they travelled over Wi-Fi or the relay.
 *
 * Packet: 12 byte nonce, then AES-GCM of [type 1][sender 6][seq 8][time 8][body].
 */
class ConvoySession(
    code: String, deviceId: String, private val leaderKey: LeaderKey? = null, pinnedFp: String? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val key = Seal.key(code)
    private val room = Seal.roomPath(code)
    private val me: ByteArray = sha("$room/$deviceId").copyOf(6)
    val myId: String = me.hex()
    val isLeader = leaderKey != null

    private val nonceHead = ByteArray(4).also { SecureRandom().nextBytes(it) }
    private var seq = clock() * 1000           // climbs across restarts, so old packets cannot be played back
    private var voiceFrame = clock() * 1000

    /** The fingerprint this rider trusts as leader. From the invite, or else the first leader heard. */
    var leaderFp: String? = leaderKey?.fingerprint ?: pinnedFp; private set
    var leaderId: String? = if (isLeader) myId else null; private set
    var meet: Meet? = null; private set
    var removed: Set<String> = emptySet(); private set
    var ended = false; private set
    var version = 0L; private set
    /** A packet arrived that was sealed for this group but badly out of date: a phone clock is wrong. */
    var clockTrouble = false; private set

    private val members = LinkedHashMap<String, Member>()
    private val seen = HashMap<String, Window>()
    private val voiceSeen = HashMap<String, Window>()

    /** Remembers which numbers were already used, allowing a little reordering. */
    private class Window {
        var top = Long.MIN_VALUE; var mask = 0L
        fun take(n: Long): Boolean {
            if (top == Long.MIN_VALUE || n > top) { val d = if (top == Long.MIN_VALUE) 64 else n - top; mask = (if (d >= 64) 0L else mask shl d.toInt()) or 1L; top = n; return true }
            val d = top - n; if (d >= 64 || mask and (1L shl d.toInt()) != 0L) return false
            mask = mask or (1L shl d.toInt()); return true
        }
    }

    @Synchronized fun members(): List<Member> = members.values.filter { it.id !in removed }.sortedWith(compareByDescending<Member> { it.id == leaderId }.thenBy { it.left }.thenBy { it.name.lowercase() })

    /** What the leader set before, after the app was closed and opened again. */
    @Synchronized fun restore(meet: Meet?, removed: Set<String>, version: Long) { this.meet = meet; this.removed = removed; this.version = version }

    private fun pack(type: Char, body: ByteArray): ByteArray {
        val plain = ByteBuffer.allocate(23 + body.size).put(type.code.toByte()).put(me).putLong(++seq).putLong(clock()).put(body).array()
        val nonce = ByteBuffer.allocate(12).put(nonceHead).putLong(seq).array()
        return Seal.seal(key, nonce, plain)
    }

    @Synchronized fun beacon(name: String, lat: Double, lon: Double, kmh: Int, fixAgeS: Int): ByteArray =
        pack('B', JSONObject().put("n", name.ifBlank { "Rider" }.take(24)).put("a", lat).put("o", lon).put("k", kmh).put("f", fixAgeS).toString().toByteArray())

    @Synchronized fun bye(): ByteArray = pack('X', ByteArray(0))

    /** The leader's word on the group, signed. Null for everyone else. */
    @Synchronized fun state(): ByteArray? {
        val k = leaderKey ?: return null
        val j = JSONObject().put("v", version).put("r", room).put("end", ended).put("out", JSONArray(removed.toList()))
        meet?.let { j.put("meet", JSONObject().put("a", it.lat).put("o", it.lon).put("l", it.label.take(48))) }
        val data = j.toString().toByteArray(); val sig = k.sign(data)
        return pack('S', ByteBuffer.allocate(4 + sig.size + k.publicDer.size + data.size).putShort(sig.size.toShort()).put(sig).putShort(k.publicDer.size.toShort()).put(k.publicDer).put(data).array())
    }

    @Synchronized fun setMeet(m: Meet?) { if (isLeader) { meet = m; version++ } }
    @Synchronized fun remove(id: String) { if (isLeader && id != myId) { removed = removed + id; members.remove(id); version++ } }
    @Synchronized fun end() { if (isLeader) { ended = true; version++ } }

    /** A number for one 40 ms slice of speech, shared by its Wi-Fi and mobile data copies. */
    @Synchronized fun nextVoiceFrame(): Long = ++voiceFrame

    /** 40 ms of speech at 16 kHz. `wide` keeps full quality for Wi-Fi; otherwise half the data. */
    @Synchronized fun voice(frame: Long, pcm: ShortArray, n: Int, wide: Boolean): ByteArray {
        val src: ShortArray; val m: Int
        if (wide) { src = pcm; m = n } else { src = ShortArray(n / 2); m = Seal.down(pcm, n, src) }
        val body = ByteArray(8 + m); ByteBuffer.wrap(body).putLong(frame); MuLaw.encode(src, m, body, 8)
        return pack(if (wide) 'V' else 'v', body)
    }

    /** `lanHost` is set when the packet came straight from another phone on the same network. */
    @Synchronized fun receive(packet: ByteArray, len: Int = packet.size, lanHost: String? = null): Event {
        if (len < 12 + 23 + 16) return Event.None
        val plain = Seal.open(key, packet, len) ?: return Event.None
        val b = ByteBuffer.wrap(plain)
        val type = b.get().toInt().toChar(); val idb = ByteArray(6); b.get(idb); val n = b.long; val at = b.long
        val body = ByteArray(b.remaining()); b.get(body)
        val id = idb.hex(); val now = clock()
        if (id == myId || id in removed) return Event.None
        if (kotlin.math.abs(now - at) > MAX_SKEW_MS) { clockTrouble = true; return Event.None }
        val voice = type == 'V' || type == 'v'
        if (!voice && !seen.getOrPut(id) { Window() }.take(n)) return Event.None
        val old = members[id]
        fun touch(m: Member) = m.copy(heard = now, lanHeard = if (lanHost != null) now else m.lanHeard, lanHost = lanHost ?: m.lanHost)
        return when (type) {
            'B' -> runCatching {
                val j = JSONObject(String(body))
                if (old == null && members.size >= MAX_MEMBERS) return Event.None
                members[id] = touch((old ?: Member(id, "Rider")).copy(name = j.optString("n", "Rider").take(24), lat = j.optDouble("a", 0.0), lon = j.optDouble("o", 0.0), kmh = j.optInt("k"), fixAgeS = j.optInt("f", -1), left = false))
                Event.Roster(old == null || old.left)
            }.getOrDefault(Event.None)
            'X' -> if (old == null) Event.None else { members[id] = old.copy(left = true, heard = now, lanHeard = 0); Event.Roster(false) }
            'S' -> readState(id, body)
            'V', 'v' -> {
                if (old == null || body.size <= 8) return Event.None
                val frame = ByteBuffer.wrap(body).long
                if (!voiceSeen.getOrPut(id) { Window() }.take(frame)) return Event.None
                val m = body.size - 8; val pcm = ShortArray(m); MuLaw.decode(body, 8, m, pcm)
                members[id] = touch(old).copy(talkedAt = now)
                Event.Voice(id, if (type == 'V') pcm else ShortArray(m * 2).also { Seal.up(pcm, m, it) })
            }
            else -> Event.None
        }
    }

    private fun readState(from: String, body: ByteArray): Event = runCatching {
        if (isLeader) return Event.None
        val b = ByteBuffer.wrap(body)
        val sig = ByteArray(b.short.toInt()); b.get(sig)
        val pub = ByteArray(b.short.toInt()); b.get(pub)
        val data = ByteArray(b.remaining()); b.get(data)
        val fp = LeaderKey.fingerprintOf(pub)
        if (leaderFp != null && fp != leaderFp) return Event.None
        if (!LeaderKey.verify(pub, data, sig)) return Event.None
        val j = JSONObject(String(data))
        if (j.getString("r") != room) return Event.None
        val v = j.getLong("v"); if (leaderId != null && v < version) return Event.None
        val changed = leaderId != from || v != version
        leaderFp = fp; leaderId = from; version = v
        meet = j.optJSONObject("meet")?.let { Meet(it.getDouble("a"), it.getDouble("o"), it.optString("l")) }
        val out = j.getJSONArray("out"); removed = (0 until out.length()).map { out.getString(it) }.toSet()
        removed.forEach { members.remove(it) }
        ended = j.getBoolean("end")
        when { ended -> Event.Ended; myId in removed -> Event.Removed; changed -> Event.State; else -> Event.None }
    }.getOrDefault(Event.None)

    companion object {
        const val LAN_MS = 8_000L
        const val MAX_MEMBERS = 32
        private const val MAX_SKEW_MS = 5 * 60_000L
    }
}

/**
 * Smooths one rider's voice. Mobile data delivers in lumps: wait a moment before starting,
 * and throw away the oldest sound rather than fall further and further behind.
 */
class Jitter(private val startAt: Int = 1600 /* 100 ms */, private val max: Int = 9600 /* 600 ms */, private val patienceMs: Long = 200) {
    private val buf = ShortArray(max); private var head = 0; private var size = 0; private var playing = false; private var since = 0L
    @Synchronized fun push(pcm: ShortArray, now: Long) {
        if (size == 0 && !playing) since = now
        for (s in pcm) { if (size == max) { head = (head + 1) % max; size-- }; buf[(head + size) % max] = s; size++ }
    }
    /** Adds up to `out.size` samples on top of what is already in `out`. False when there is nothing to play. */
    @Synchronized fun mixInto(out: IntArray, now: Long): Boolean {
        if (!playing) { if (size >= startAt || (size > 0 && now - since >= patienceMs)) playing = true else return false }
        if (size == 0) { playing = false; return false }
        val n = minOf(out.size, size)
        for (i in 0 until n) { out[i] += buf[head].toInt(); head = (head + 1) % max }
        size -= n
        return true
    }
}

/** Opens the mic for speech. Wind and engine drone are steady; a voice jumps above them. */
class VoiceGate(private val holdFrames: Int = 12 /* half a second of 40 ms frames */) {
    private var floor = 300.0; private var hang = 0
    fun feed(pcm: ShortArray, n: Int): Boolean {
        var sum = 0.0; for (i in 0 until n) sum += pcm[i] * pcm[i].toDouble()
        val rms = sqrt(sum / n.coerceAtLeast(1))
        floor = if (rms < floor * 1.6) floor * 0.96 + rms * 0.04 else floor * 0.998 + rms * 0.002
        if (rms > maxOf(floor * 2.2, 500.0)) hang = holdFrames else if (hang > 0) hang--
        return hang > 0
    }
}
