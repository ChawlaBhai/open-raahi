package app.raahi.nav

import app.raahi.core.Fix
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class Progress(
    val along: Double, val remainingM: Double, val remainingS: Double,
    val next: Step?, val toNextM: Double, val after: Step?,
    val offRoute: Boolean, val offByM: Double, val arrived: Boolean,
    val routeBearing: Double,
    /** Stops already passed. */
    val stopsDone: Int,
    /** Something to say aloud now, or null. */
    val say: String?,
)

/**
 * Follows a rider along one route: how far along, what comes next, whether they have left it,
 * and what to say. Feed it every GPS fix. No Android classes, so it is unit tested.
 */
class Guide(val route: Route) {
    private val line = route.line
    private val cum = Geo.cumulative(line)
    val length = if (cum.isEmpty()) 0.0 else cum.last()
    private var along = 0.0
    private var seg = 0
    private var offCount = 0
    private var off = false
    private var arrived = false
    private var stopsDone = 0
    private val said = HashSet<String>()

    private class Hit(val seg: Int, val d: Double, val along: Double, val bearing: Double)

    private fun hit(i: Int, f: Fix): Hit {
        val (d, t) = Geo.project(f.lat, f.lon, line[i], line[i + 1])
        return Hit(i, d, cum[i] + (cum[i + 1] - cum[i]) * t, Geo.bearing(line[i].lat, line[i].lon, line[i + 1].lat, line[i + 1].lon))
    }

    /** `bearing` is the direction of travel, or null when standing or unknown. */
    fun update(f: Fix, bearing: Double?): Progress {
        if (f.acc > MAX_ACC || line.size < 2) return progress(0.0, null)
        val heading = bearing?.takeIf { f.speed >= MOVING }
        val limit = max(40.0, f.acc * 1.5)
        // cost: distance, plus a penalty for a segment that runs the other way (out-and-back roads)
        fun cost(h: Hit) = h.d + if (heading != null && Geo.angle(heading, h.bearing) > 90) 25.0 else 0.0

        var best: Hit? = null
        var i = max(0, seg - 4)
        while (i < line.size - 1 && (i <= seg || cum[i] <= along + WINDOW)) {
            val h = hit(i, f); if (best == null || cost(h) < cost(best)) best = h; i++
        }
        // not near the piece we expected: the rider may have rejoined further on. Take the first place that fits, not the closest anywhere.
        if (best == null || best.d > limit) {
            var j = i; var found: Hit? = null
            while (j < line.size - 1) {
                val h = hit(j, f)
                val fits = h.d <= limit * 0.7 && (heading == null || Geo.angle(heading, h.bearing) <= 60)
                if (fits && (found == null || h.d < found.d)) found = h else if (found != null && cum[j] > found.along + 100) break
                j++
            }
            if (found != null && heading != null) best = found
        }
        val b = best!!
        val wrongWay = heading != null && f.speed > 3f && Geo.angle(heading, b.bearing) > 135
        if (b.d > limit || wrongWay) {
            offCount++
            if (offCount >= OFF_FIXES || (b.d > 150 && offCount >= 2)) off = true
        } else { offCount = 0; off = false; seg = b.seg; along = b.along }

        var say: String? = null
        while (stopsDone < route.stopAt.size && !off && along >= route.stopAt[stopsDone] - 30) {
            say = "You have reached ${route.stops.getOrNull(stopsDone)?.name ?: "your stop"}."; stopsDone++
        }
        val near = Geo.dist(f.lat, f.lon, line.last().lat, line.last().lon)
        if (!arrived && stopsDone >= route.stopAt.size && !off && (length - along < ARRIVE_M || (near < ARRIVE_M && along > length * 0.8))) {
            arrived = true
            return progress(b.d, "You have arrived at ${route.to.name}.")
        }
        if (!arrived && !off && say == null) say = prompt(max(f.speed, 0f).toDouble())
        return progress(b.d, say)
    }

    private fun nextIndex(): Int = route.steps.indexOfFirst { it.turn != Turn.START && it.at > along + PASSED_M }

    private fun prompt(mps: Double): String? {
        val k = nextIndex(); if (k < 0) return null
        val s = route.steps[k]; val d = s.at - along
        if (s.turn == Turn.ARRIVE && route.stops.isEmpty()) {
            return if (d <= max(200.0, mps * 20) && d > ARRIVE_M * 2 && said.add("$k far")) "In ${spoken(d)}, you will arrive." else null
        }
        val nearAt = max(45.0, mps * 8); val farAt = max(350.0, mps * 30)
        if (d <= nearAt) {
            if (!said.add("$k near")) return null
            said.add("$k far"); said.add("$k long")
            val then = route.steps.getOrNull(k + 1)?.takeIf { it.turn != Turn.ARRIVE && it.at - s.at < 120 }
            if (then != null) said.add("${k + 1} far")
            return s.text.trimEnd('.') + (then?.let { ", then ${it.text.trimEnd('.').replaceFirstChar { c -> c.lowercase(Locale.US) }}" } ?: "") + "."
        }
        if (d <= farAt && d > nearAt * 1.6) {
            if (!said.add("$k far")) return null
            said.add("$k long")
            return "In ${spoken(d)}, ${s.text.replaceFirstChar { it.lowercase(Locale.US) }}"
        }
        if (d > 2000 && said.add("$k long")) return "Continue for ${spoken(d)}."
        return null
    }

    private fun progress(offBy: Double, say: String?): Progress {
        val k = nextIndex()
        val next = route.steps.getOrNull(k)
        val left = max(0.0, length - along)
        var secs = 0.0
        if (route.steps.isNotEmpty()) {
            val cur = route.steps.indexOfLast { it.at <= along + PASSED_M }.coerceAtLeast(0)
            val c = route.steps[cur]; val end = route.steps.getOrNull(cur + 1)?.at ?: length
            secs = c.seconds * ((end - along) / max(1.0, end - c.at)).coerceIn(0.0, 1.0)
            for (j in cur + 1 until route.steps.size) secs += route.steps[j].seconds
        } else if (length > 0) secs = route.seconds * left / length
        val bear = if (line.size > 1) Geo.at(line, cum, along + 1).second else 0.0
        return Progress(along, if (arrived) 0.0 else left, if (arrived) 0.0 else secs, next, next?.let { max(0.0, it.at - along) } ?: left,
            route.steps.getOrNull(k + 1).takeIf { k >= 0 }, off, offBy, arrived, bear, stopsDone, say)
    }

    companion object {
        const val MAX_ACC = 60f
        const val MOVING = 2f           // m/s, below this GPS direction is noise
        const val WINDOW = 600.0
        const val OFF_FIXES = 4
        const val ARRIVE_M = 35.0
        const val PASSED_M = 8.0

        fun spoken(m: Double): String = if (m < 950) "${max(50, (min(m, 950.0) / 50).roundToInt() * 50)} metres"
            else if (m < 10_000) { val km = (m / 500).roundToInt() / 2.0; if (km == 1.0) "1 kilometre" else "${if (km % 1 == 0.0) km.toInt().toString() else km.toString()} kilometres" }
            else "${(m / 1000).roundToInt()} kilometres"

        fun short(m: Double): String = if (m < 1000) "${(m / 10).roundToInt() * 10} m" else if (m < 100_000) "%.1f km".format(Locale.US, m / 1000) else "${(m / 1000).roundToInt()} km"
    }
}

/** A pretend rider for rehearsing a route without leaving the chair. Its fixes are never recorded as a ride. */
class Sim(route: Route, private val kmh: Float = 40f) {
    private val line = route.line
    private val cum = Geo.cumulative(line)
    var along = 0.0; private set
    private var t = 0L
    val done get() = along >= cum.last()

    fun next(seconds: Double): Pair<Fix, Double> {
        along = min(cum.last(), along + kmh / 3.6 * seconds); t += (seconds * 1000).toLong()
        val (p, b) = Geo.at(line, cum, along)
        return p.copy(t = t, speed = kmh / 3.6f, acc = 5f) to b
    }
}
