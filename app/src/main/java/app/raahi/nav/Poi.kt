package app.raahi.nav

import app.raahi.core.Fix
import app.raahi.core.Services
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

enum class PoiKind(val label: String, val filter: String, val radius: Int, val plain: String) {
    FUEL("Fuel", """["amenity"="fuel"]""", 400, "Fuel pump"),
    MECHANIC("Mechanic", """["shop"~"^(motorcycle_repair|motorcycle|tyres)$"]""", 600, "Bike or tyre shop"),
    FOOD("Food", """["amenity"~"^(restaurant|cafe|fast_food|food_court)$"]""", 250, "Food stop"),
}

/** `along` is metres down the route (or from the rider when there is no route), `off` metres away from it. */
data class Poi(val place: Place, val along: Double, val off: Double)

/** Things a rider needs, from OpenStreetMap through the public Overpass server. Coverage differs a lot from place to place. */
object Pois {
    private const val AHEAD_M = 80_000.0
    private val cache = HashMap<String, Pair<Long, List<Poi>>>()

    /** The part of the route from `from` metres onwards, thinned to something the server will accept. */
    fun corridor(line: List<Fix>, from: Double): List<Fix> {
        val cum = Geo.cumulative(line)
        val part = line.filterIndexed { i, _ -> cum[i] >= from - 500 && cum[i] <= from + AHEAD_M }
        var tol = 60.0; var out = Geo.simplify(part, tol)
        while (out.size > 120) { tol *= 1.6; out = Geo.simplify(part, tol) }
        return out
    }

    fun query(kind: PoiKind, pts: List<Fix>): String {
        val around = if (pts.size == 1) "around:5000," else "around:${kind.radius},"
        val coords = pts.joinToString(",") { "%.5f,%.5f".format(Locale.US, it.lat, it.lon) }
        return "[out:json][timeout:25];nwr${kind.filter}($around$coords);out center 150;"
    }

    fun parse(body: String, kind: PoiKind, line: List<Fix>, from: Double): List<Poi> {
        val els = JSONObject(body).getJSONArray("elements")
        val cum = Geo.cumulative(line)
        return (0 until els.length()).mapNotNull { i ->
            val e = els.getJSONObject(i); val c = e.optJSONObject("center") ?: e
            if (!c.has("lat")) return@mapNotNull null
            val lat = c.getDouble("lat"); val lon = c.getDouble("lon")
            val tags = e.optJSONObject("tags") ?: JSONObject()
            val name = tags.optString("name").ifBlank { tags.optString("brand") }.ifBlank { tags.optString("operator") }.ifBlank { kind.plain }
            val detail = listOf(tags.optString("opening_hours"), tags.optString("phone").ifBlank { tags.optString("contact:phone") }).filter { it.isNotBlank() }.joinToString(" · ")
            var along: Double; var off: Double
            if (line.size < 2) { off = if (line.isEmpty()) 0.0 else Geo.dist(line[0].lat, line[0].lon, lat, lon); along = off }
            else {
                off = Double.MAX_VALUE; along = 0.0
                for (s in 0 until line.size - 1) {
                    val (d, t) = Geo.project(lat, lon, line[s], line[s + 1])
                    if (d < off) { off = d; along = cum[s] + (cum[s + 1] - cum[s]) * t }
                }
            }
            Poi(Place(name, detail, lat, lon), along - from, off)
        }.filter { it.along > -100 }.sortedBy { it.along }
    }

    /** `line` is the route, or a single point for "near me". Results are kept for ten minutes. */
    fun find(kind: PoiKind, line: List<Fix>, from: Double): List<Poi> {
        val pts = if (line.size < 2) line else corridor(line, from)
        if (pts.isEmpty()) return emptyList()
        val q = query(kind, pts)
        val now = System.currentTimeMillis()
        synchronized(cache) { cache[q]?.takeIf { now - it.first < 600_000 } }?.let { return it.second }
        val body = Http.get(Services.OVERPASS, "data=" + URLEncoder.encode(q, "UTF-8"), "application/x-www-form-urlencoded", 30_000)
        // a busy server answers 200 with a note in place of results
        JSONObject(body).optString("remark").takeIf { it.contains("error", true) }?.let { throw java.io.IOException(it) }
        return parse(body, kind, line, from).also { synchronized(cache) { cache[q] = now to it } }
    }
}
