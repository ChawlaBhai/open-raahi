package app.raahi.nav

import app.raahi.core.Fix
import app.raahi.core.RideEngine
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** The sums navigation needs. No Android classes. */
object Geo {
    private const val M_PER_DEG = 111_195.0

    fun dist(lat1: Double, lon1: Double, lat2: Double, lon2: Double) = RideEngine.haversine(lat1, lon1, lat2, lon2)

    fun bearing(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val a = Math.toRadians(lat1); val b = Math.toRadians(lat2); val d = Math.toRadians(lon2 - lon1)
        return (Math.toDegrees(atan2(sin(d) * cos(b), cos(a) * sin(b) - sin(a) * cos(b) * cos(d))) + 360) % 360
    }

    fun angle(a: Double, b: Double): Double { val d = abs(a - b) % 360; return if (d > 180) 360 - d else d }

    /** Nearest point on the segment a-b to p: how far away, and how far along the segment (0..1). Flat-earth, fine for short segments. */
    fun project(lat: Double, lon: Double, a: Fix, b: Fix): Pair<Double, Double> {
        val k = cos(Math.toRadians(lat))
        val ax = (a.lon - lon) * k * M_PER_DEG; val ay = (a.lat - lat) * M_PER_DEG
        val dx = (b.lon - a.lon) * k * M_PER_DEG; val dy = (b.lat - a.lat) * M_PER_DEG
        val l2 = dx * dx + dy * dy
        val t = if (l2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / l2).coerceIn(0.0, 1.0)
        return hypot(ax + t * dx, ay + t * dy) to t
    }

    /** Metres from the start to each point of the line. */
    fun cumulative(line: List<Fix>): DoubleArray {
        val c = DoubleArray(line.size)
        for (i in 1 until line.size) c[i] = c[i - 1] + dist(line[i - 1].lat, line[i - 1].lon, line[i].lat, line[i].lon)
        return c
    }

    /** The point `m` metres along the line, and the direction of travel there. */
    fun at(line: List<Fix>, cum: DoubleArray, m: Double): Pair<Fix, Double> {
        var i = cum.binarySearch(m).let { if (it >= 0) it else -it - 2 }.coerceIn(0, line.size - 2)
        while (i < line.size - 2 && cum[i + 1] == cum[i]) i++
        val a = line[i]; val b = line[i + 1]
        val t = if (cum[i + 1] > cum[i]) ((m - cum[i]) / (cum[i + 1] - cum[i])).coerceIn(0.0, 1.0) else 0.0
        return Fix(0, a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t, 0f, 0f, 0.0) to bearing(a.lat, a.lon, b.lat, b.lon)
    }

    /** Douglas-Peucker: the same shape with fewer points, so a long route fits in a web query. */
    fun simplify(line: List<Fix>, tolerance: Double): List<Fix> {
        if (line.size < 3) return line
        val keep = BooleanArray(line.size); keep[0] = true; keep[line.size - 1] = true
        val todo = ArrayDeque<Pair<Int, Int>>(); todo.add(0 to line.size - 1)
        while (todo.isNotEmpty()) {
            val (from, to) = todo.removeLast()
            var worst = 0.0; var at = -1
            for (i in from + 1 until to) { val d = project(line[i].lat, line[i].lon, line[from], line[to]).first; if (d > worst) { worst = d; at = i } }
            if (worst > tolerance) { keep[at] = true; todo.add(from to at); todo.add(at to to) }
        }
        return line.filterIndexed { i, _ -> keep[i] }
    }
}
