package app.raahi.core

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * One GPS reading. Speed in metres per second, or negative when the phone gave none.
 * `speedAcc` (m/s) and `altAcc` (m) are negative when the phone does not say.
 */
data class Fix(val t: Long, val lat: Double, val lon: Double, val speed: Float, val acc: Float, val alt: Double, val speedAcc: Float = -1f, val altAcc: Float = -1f)

enum class Status { IDLE, RIDING, AUTO_PAUSED, PAUSED }

data class Snapshot(
    val status: Status = Status.IDLE,
    val startedAt: Long = 0,
    val distanceM: Double = 0.0,
    val movingMs: Long = 0,
    val speedKmh: Float = 0f,
    val maxKmh: Float = 0f,
    val climbM: Double = 0.0,
    val points: Int = 0,
    val gpsOk: Boolean = false,
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    val alt: Double? = null,
) {
    val avgKmh: Float get() = if (movingMs < 1000) 0f else (distanceM / (movingMs / 1000.0) * 3.6).toFloat()
}

/**
 * Turns raw GPS fixes into a ride: distance, moving time, top speed, climb,
 * and auto pause when the bike stands still. No Android classes, so it is unit tested.
 *
 * Distance comes from the satellite chip's Doppler speed added up over time, which is far
 * steadier than joining positions (those wander by metres and always add length). Positions
 * are used to draw the route, to bridge gaps such as tunnels, and when the chip gives no speed.
 */
class RideEngine(private val autoPause: Boolean = true) {
    var status = Status.IDLE; private set
    var startedAt = 0L; private set
    var distanceM = 0.0; private set
    var movingMs = 0L; private set
    var maxMps = 0f; private set
    var climbM = 0.0; private set
    var speedMps = 0f; private set
    val track = ArrayList<Fix>()

    private var last: Fix? = null               // last accepted reading
    private var lastV = 0f
    private var seenAt = 0L                     // last usable reading, accepted or not
    private var jump: Fix? = null
    private var jumps = 0
    private var parked: Fix? = null             // where the bike came to rest; null while it rolls
    private var parkedAt = 0L
    private var wake = 0                        // readings in a row that look like setting off
    private var anchor: Fix? = null             // for phones without Doppler: last position that counted
    private var spike = false
    private var altSmooth = Double.NaN
    private var altRef = Double.NaN
    private var altSamples = 0
    private var altAt = 0L

    fun start(now: Long) { if (status == Status.IDLE) { status = Status.RIDING; startedAt = now } }
    fun pause() { if (status == Status.RIDING || status == Status.AUTO_PAUSED) { status = Status.PAUSED; forget() } }
    fun resume() { if (status == Status.PAUSED || status == Status.AUTO_PAUSED) { status = Status.RIDING; forget() } }

    private fun forget() { last = null; anchor = null; parked = null; wake = 0; speedMps = 0f; lastV = 0f }

    /** Carries on from saved totals, for a ride that was cut off. */
    fun restore(distance: Double, moving: Long, max: Float, climb: Double) { distanceM = distance; movingMs = moving; maxMps = max; climbM = climb }

    fun onFix(f: Fix) {
        if (status == Status.IDLE || status == Status.PAUSED) return
        if (!(f.acc <= MAX_ACC) || f.lat.isNaN() || f.lon.isNaN()) return
        val quiet = f.t - seenAt > BRIDGE_MS       // the phone itself went silent: tunnel, flyover, deep shade
        val p = last
        if (p == null || f.t > seenAt) seenAt = f.t
        if (p == null) { last = f; anchor = f; track.add(f); lastV = f.speed.coerceAtLeast(0f); speedMps = shown(lastV); if (lastV <= STILL_MPS) park(f); return }
        val dt = f.t - p.t
        if (dt <= 0) return
        val sec = dt / 1000.0
        val d = haversine(p.lat, p.lon, f.lat, f.lon)
        val doppler = f.speed >= 0f
        // further than the bike could have gone: the position is wrong, not the rider fast
        val reach = if (doppler && !quiet) maxOf(f.speed, lastV) * sec * 1.5 + f.acc + p.acc + 25 else MAX_MPS * sec
        if (d > reach || d / sec > MAX_MPS) {
            // but when the next readings all agree with each other, it was the old spot that was wrong: carry on from here
            val j = jump; val near = j != null && f.t > j.t && haversine(j.lat, j.lon, f.lat, f.lon) / ((f.t - j.t) / 1000.0) <= MAX_MPS
            jumps = if (near) jumps + 1 else 1; jump = f
            if (jumps >= JUMP_AGREE) { if (distanceM == 0.0) track.clear(); track.add(f); last = f; anchor = f; lastV = f.speed.coerceAtLeast(0f); parked = null; jump = null; jumps = 0 }
            return
        }
        jump = null; jumps = 0

        var v = if (doppler) f.speed else fromPositions(f)
        // no bike changes speed this hard: hold the old value until a second reading agrees
        if (doppler && !quiet && abs(v - lastV) / sec > MAX_ACCEL && !spike) { spike = true; return }
        val wasSpike = spike; spike = false

        if (quiet && d > maxOf(50f, f.acc + p.acc)) {         // bridge it with a straight line
            distanceM += d
            // ridden straight through: all of it is saddle time. Barely moved: only as long as those metres take
            movingMs += if (d / sec >= BRIDGE_MPS) dt.coerceAtMost(MAX_BRIDGE_MS) else (d / maxOf(v, lastV, 3f) * 1000).toLong().coerceAtMost(dt)
            if (status == Status.AUTO_PAUSED) status = Status.RIDING
            parked = null; wake = 0; climb(f); track.add(f); last = f; anchor = f; lastV = v; speedMps = shown(v)
            if (v <= STILL_MPS) park(f)
            return
        }

        val rest = parked
        if (rest != null) {
            val away = haversine(rest.lat, rest.lon, f.lat, f.lon)
            wake = if (v > RESUME_MPS) wake + 1 else 0
            val off = if (doppler) (wake >= 2 && away > 5) || (v > STILL_MPS && away > maxOf(12f, f.acc)) else v > STILL_MPS
            if (!off) {
                last = f; lastV = v; speedMps = 0f
                if (autoPause && status == Status.RIDING && f.t - parkedAt >= STILL_MS) status = Status.AUTO_PAUSED
                return
            }
            // setting off: the metres since the bike last stood there still count
            parked = null; wake = 0; if (status == Status.AUTO_PAUSED) status = Status.RIDING
            distanceM += away; movingMs += (away / maxOf(v, if (doppler) RESUME_MPS else 4f) * 1000).toLong().coerceAtMost(f.t - parkedAt)
            climb(f); track.add(f); last = f; anchor = f; lastV = v; speedMps = shown(v); return
        }

        if (v <= STILL_MPS) { park(f); last = f; lastV = v; speedMps = 0f; return }

        if (doppler) {
            val s = sec.coerceAtMost(BRIDGE_MS / 1000.0)        // speed can only speak for a few seconds
            distanceM += if (dt <= BRIDGE_MS) (lastV.takeIf { !wasSpike && it > STILL_MPS } ?: v) * s / 2 + v * s / 2 else maxOf(d, v * s)
            movingMs += dt.coerceAtMost(MAX_BRIDGE_MS)
            // one wild reading must not become the record: take the lower of two neighbours, both sharp
            if (!wasSpike && lastV > 0 && trusted(f) && trusted(p)) maxMps = maxOf(maxMps, minOf(v, lastV))
        } else {
            val a = anchor ?: p
            val moved = haversine(a.lat, a.lon, f.lat, f.lon)
            if (moved < maxOf(12f, f.acc * 1.5f)) { last = f; lastV = v; speedMps = shown(v); return }
            val secs = (f.t - a.t) / 1000.0
            distanceM += moved; movingMs += minOf(f.t - a.t, (moved / RESUME_MPS * 1000).toLong())
            v = (moved / secs).toFloat(); anchor = f
            // top speed over a few seconds of road, or position noise would set the record
            track.lastOrNull { f.t - it.t >= 4000 }?.let { o -> if (f.t - o.t <= 8000 && f.acc <= 10f && o.acc <= 10f) maxMps = maxOf(maxMps, (haversine(o.lat, o.lon, f.lat, f.lon) / ((f.t - o.t) / 1000.0)).toFloat()) }
        }
        climb(f)
        track.add(f); last = f; lastV = v; speedMps = shown(v)
    }

    private fun park(f: Fix) { if (parked == null) { parked = f; parkedAt = f.t; wake = 0 }; anchor = f }

    private fun trusted(f: Fix) = f.acc <= 30f && f.speedAcc <= 3f

    /** Speed for phones whose chip gives none: distance from where the bike was a few seconds ago. */
    private fun fromPositions(f: Fix): Float {
        val a = anchor ?: return 0f
        val d = haversine(a.lat, a.lon, f.lat, f.lon); val s = (f.t - a.t) / 1000.0
        if (s <= 0) return 0f
        // inside the wander of the position itself, only a short while of no progress means standing
        return if (d < maxOf(12f, f.acc * 1.5f)) { if (s > 6 || parked != null) 0f else lastV } else (d / s).toFloat()
    }

    /** What the speedo shows: nothing for walking-pace noise, and no flicker between two neighbouring numbers. */
    private fun shown(v: Float): Float = when {
        v <= STILL_MPS -> 0f
        abs(v - speedMps) < 1.0f -> speedMps + (v - speedMps) * 0.6f
        else -> v
    }

    /** GPS height wanders by tens of metres, so it is averaged over half a minute and only real rises are added. */
    private fun climb(f: Fix) {
        if (f.alt.isNaN() || f.alt == 0.0 || f.altAcc > 30f) return
        val secs = ((f.t - altAt) / 1000.0).coerceIn(0.0, 10.0); altAt = f.t
        if (altSmooth.isNaN()) { altSmooth = f.alt; altSamples = 1; return }
        altSamples++
        altSmooth += (f.alt - altSmooth) * maxOf(secs / (secs + ALT_TAU), 1.0 / altSamples)
        if (altSamples < ALT_SETTLE) return
        if (altRef.isNaN()) altRef = altSmooth
        val up = altSmooth - altRef
        if (up > CLIMB_STEP) { climbM += up; altRef = altSmooth } else if (up < -CLIMB_STEP) altRef = altSmooth
    }

    /** `gpsOk` false means the readings have stopped, so there is no speed to show. */
    fun snapshot(gpsOk: Boolean): Snapshot {
        val at = track.lastOrNull()
        return Snapshot(
            status, startedAt, distanceM, movingMs, if (gpsOk) speedMps * 3.6f else 0f, maxMps * 3.6f, climbM, track.size, gpsOk,
            at?.lat ?: 0.0, at?.lon ?: 0.0,
            altSmooth.takeIf { !it.isNaN() } ?: at?.alt?.takeIf { !it.isNaN() && it != 0.0 },
        )
    }

    companion object {
        const val MAX_ACC = 35f
        const val MAX_MPS = 83f          // about 300 km/h
        const val MAX_ACCEL = 12f        // m/s per second; harder than any brake or throttle
        const val JUMP_AGREE = 5
        const val STILL_MPS = 0.9f       // under ~3 km/h counts as standing
        const val RESUME_MPS = 1.9f      // ~7 km/h to wake up again
        const val STILL_MS = 8_000L
        const val BRIDGE_MS = 3_500L     // a longer silence is bridged by position, not by speed
        const val BRIDGE_MPS = 3f         // average speed across a gap that means it was ridden
        const val MAX_BRIDGE_MS = 15 * 60_000L
        const val ALT_TAU = 40.0
        const val ALT_SETTLE = 20
        const val CLIMB_STEP = 8.0

        fun haversine(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val r = 6_371_000.0
            val dLat = Math.toRadians(lat2 - lat1); val dLon = Math.toRadians(lon2 - lon1)
            val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
            return 2 * r * asin(sqrt(a))
        }
    }
}
