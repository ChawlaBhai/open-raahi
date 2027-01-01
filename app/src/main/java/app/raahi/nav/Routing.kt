package app.raahi.nav

import app.raahi.core.Fix
import app.raahi.core.Services
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Road routes. First choice is the public Valhalla server run by FOSSGIS, which has a motorcycle profile,
 * alternatives and spoken-style instructions and needs no key (fair use, about one request a second).
 * If it does not answer, the OSRM demo server, which only knows cars.
 */
object Routing {
    /** Up to three choices, best first. Alternatives only come without stops. Empty when there is no road. */
    fun routes(lat: Double, lon: Double, heading: Double?, stops: List<Place>, to: Place, avoidHighways: Boolean): List<Route> {
        try {
            return parseValhalla(Http.get(Services.VALHALLA, valhallaBody(lat, lon, heading, stops, to, avoidHighways).toString()), stops, to)
        } catch (e: Exception) {
            // down, busy, or a ride longer than its 1500 km limit: ask the other server
        }
        val pts = (listOf(lon to lat) + stops.map { it.lon to it.lat } + (to.lon to to.lat)).joinToString(";") { "%.6f,%.6f".format(Locale.US, it.first, it.second) }
        return try { parseOsrm(Http.get("${Services.OSRM}$pts?overview=full&geometries=geojson&steps=true" + if (stops.isEmpty()) "&alternatives=2" else ""), stops, to) }
        catch (e: Http.Failed) { if (e.code == 400) emptyList() else throw e }        // 400: no road between these points
    }

    fun valhallaBody(lat: Double, lon: Double, heading: Double?, stops: List<Place>, to: Place, avoidHighways: Boolean): JSONObject {
        val from = JSONObject().put("lat", lat).put("lon", lon).put("type", "break")
        if (heading != null) from.put("heading", heading.toInt()).put("heading_tolerance", 60)
        val locs = JSONArray().put(from)
        (stops + to).forEach { locs.put(JSONObject().put("lat", it.lat).put("lon", it.lon).put("type", "break")) }
        val body = JSONObject().put("locations", locs).put("costing", "motorcycle").put("language", "en-US")
        if (avoidHighways) body.put("costing_options", JSONObject().put("motorcycle", JSONObject().put("use_highways", 0.0).put("use_tolls", 0.0)))
        if (stops.isEmpty()) body.put("alternates", 2)
        return body
    }

    fun parseValhalla(body: String, stops: List<Place>, to: Place): List<Route> {
        val o = JSONObject(body)
        val trips = ArrayList<JSONObject>()
        o.optJSONObject("trip")?.let { trips.add(it) }
        o.optJSONArray("alternates")?.let { a -> for (i in 0 until a.length()) a.getJSONObject(i).optJSONObject("trip")?.let { trips.add(it) } }
        return trips.mapNotNull { trip ->
            val legs = trip.getJSONArray("legs")
            val line = ArrayList<Fix>(); val raw = ArrayList<Pair<Int, JSONObject>>(); val stopIndex = ArrayList<Int>()
            for (l in 0 until legs.length()) {
                val leg = legs.getJSONObject(l)
                val pts = decode(leg.getString("shape"))
                val base = if (line.isEmpty()) 0 else line.size - 1          // legs share their joining point
                line.addAll(if (line.isEmpty()) pts else pts.drop(1))
                val m = leg.getJSONArray("maneuvers")
                for (i in 0 until m.length()) {
                    val x = m.getJSONObject(i); val type = x.getInt("type")
                    if (l > 0 && type in 1..3) continue                        // no "drive north" after a stop
                    raw.add(base + x.getInt("begin_shape_index") to x)
                }
                if (l < legs.length() - 1) stopIndex.add(line.size - 1)
            }
            if (line.size < 2) return@mapNotNull null
            val cum = Geo.cumulative(line)
            val steps = ArrayList<Step>()
            raw.forEach { (idx, x) ->
                val type = x.getInt("type"); val secs = x.optDouble("time", 0.0)
                // "road name changes" and "continue" are not turns: fold their time into the step before
                if ((type == 7 || type == 8) && steps.isNotEmpty()) { steps[steps.lastIndex] = steps.last().let { it.copy(seconds = it.seconds + secs) }; return@forEach }
                val turn = valhallaTurn(type)
                val street = x.optJSONArray("street_names")?.optString(0) ?: ""
                var text = x.getString("instruction")
                if (type == 26) { val n = x.optInt("roundabout_exit_count", 0); if (n > 0) text = "At the roundabout, take the ${ordinal(n)} exit" + (if (street.isNotBlank()) " onto $street" else "") + "." }
                if (turn == Turn.ARRIVE) text = if (idx >= line.size - 2) "Arrive at ${to.name}." else "Arrive at your stop."
                if (turn == Turn.START) text = text.replace("Drive ", "Head ")
                steps.add(Step(turn, text, street, cum[idx.coerceIn(0, line.size - 1)], secs))
            }
            val sum = trip.getJSONObject("summary")
            Route(to, line, sum.getDouble("length") * 1000, sum.getDouble("time"), steps, stops, stopIndex.map { cum[it] }, "Valhalla · motorcycle")
        }
    }

    fun valhallaTurn(type: Int): Turn = when (type) {
        1, 2, 3 -> Turn.START; 4, 5, 6 -> Turn.ARRIVE
        9 -> Turn.SLIGHT_RIGHT; 10 -> Turn.RIGHT; 11 -> Turn.SHARP_RIGHT; 12, 13 -> Turn.UTURN
        14 -> Turn.SHARP_LEFT; 15 -> Turn.LEFT; 16 -> Turn.SLIGHT_LEFT
        18, 20 -> Turn.EXIT_RIGHT; 19, 21 -> Turn.EXIT_LEFT
        23 -> Turn.KEEP_RIGHT; 24 -> Turn.KEEP_LEFT
        25, 37, 38 -> Turn.MERGE; 26, 27 -> Turn.ROUNDABOUT; 28, 29 -> Turn.FERRY
        else -> Turn.STRAIGHT
    }

    /** Google's encoded-line format, at six decimal places as Valhalla writes it. */
    fun decode(s: String, scale: Double = 1e6): List<Fix> {
        var i = 0; var lat = 0L; var lon = 0L
        val out = ArrayList<Fix>()
        fun value(): Long { var shift = 0; var v = 0L; var b: Int; do { b = s[i++].code - 63; v = v or ((b and 0x1f).toLong() shl shift); shift += 5 } while (b >= 0x20); return if (v and 1L != 0L) (v shr 1).inv() else v shr 1 }
        while (i < s.length) { lat += value(); lon += value(); out.add(Fix(0, lat / scale, lon / scale, 0f, 0f, 0.0)) }
        return out
    }

    fun parseOsrm(body: String, stops: List<Place>, to: Place): List<Route> {
        val all = JSONObject(body).optJSONArray("routes") ?: return emptyList()
        return (0 until all.length()).mapNotNull { n ->
            val r = all.getJSONObject(n)
            val c = r.getJSONObject("geometry").getJSONArray("coordinates")
            val line = (0 until c.length()).map { val p = c.getJSONArray(it); Fix(0, p.getDouble(1), p.getDouble(0), 0f, 0f, 0.0) }
            if (line.size < 2) return@mapNotNull null
            val cum = Geo.cumulative(line)
            val steps = ArrayList<Step>(); val stopAt = ArrayList<Double>()
            val legs = r.optJSONArray("legs")
            var travelled = 0.0; var osrmTotal = 0.0
            if (legs != null) {
                for (l in 0 until legs.length()) osrmTotal += legs.getJSONObject(l).optDouble("distance", 0.0)
                val scale = if (osrmTotal > 0) cum.last() / osrmTotal else 1.0
                for (l in 0 until legs.length()) {
                    val list = legs.getJSONObject(l).optJSONArray("steps") ?: continue
                    for (i in 0 until list.length()) {
                        val x = list.getJSONObject(i); val m = x.getJSONObject("maneuver")
                        val type = m.optString("type"); val mod = m.optString("modifier"); val street = x.optString("name")
                        val turn = osrmTurn(type, mod)
                        val skip = (l > 0 && type == "depart") || ((type == "new name" || type == "continue") && turn == Turn.STRAIGHT)
                        if (!skip) steps.add(Step(turn, osrmText(turn, m.optInt("exit", 0), street, if (l == legs.length() - 1) to.name else "your stop"), street, travelled * scale, x.optDouble("duration", 0.0)))
                        else if (steps.isNotEmpty()) steps[steps.lastIndex] = steps.last().let { it.copy(seconds = it.seconds + x.optDouble("duration", 0.0)) }
                        travelled += x.optDouble("distance", 0.0)
                    }
                    if (l < legs.length() - 1) stopAt.add(travelled * scale)
                }
            }
            Route(to, line, r.getDouble("distance"), r.getDouble("duration"), steps, stops, stopAt, "OSRM · car roads")
        }
    }

    private fun osrmTurn(type: String, mod: String): Turn {
        if (type == "depart") return Turn.START
        if (type == "arrive") return Turn.ARRIVE
        if (type.startsWith("roundabout") || type == "rotary") return Turn.ROUNDABOUT
        if (type == "merge") return Turn.MERGE
        val left = mod.contains("left")
        if (type == "fork") return if (left) Turn.KEEP_LEFT else Turn.KEEP_RIGHT
        if (type == "off ramp") return if (left) Turn.EXIT_LEFT else Turn.EXIT_RIGHT
        return when (mod) {
            "left" -> Turn.LEFT; "right" -> Turn.RIGHT; "slight left" -> Turn.SLIGHT_LEFT; "slight right" -> Turn.SLIGHT_RIGHT
            "sharp left" -> Turn.SHARP_LEFT; "sharp right" -> Turn.SHARP_RIGHT; "uturn" -> Turn.UTURN; else -> Turn.STRAIGHT
        }
    }

    private fun osrmText(t: Turn, exit: Int, street: String, end: String): String {
        val onto = if (street.isBlank()) "" else " onto $street"
        return when (t) {
            Turn.START -> "Head off" + (if (street.isBlank()) "" else " on $street") + "."
            Turn.ARRIVE -> "Arrive at $end."
            Turn.ROUNDABOUT -> "At the roundabout" + (if (exit > 0) ", take the ${ordinal(exit)} exit" else "") + "$onto."
            Turn.MERGE -> "Merge$onto."
            Turn.KEEP_LEFT -> "Keep left$onto."; Turn.KEEP_RIGHT -> "Keep right$onto."
            Turn.EXIT_LEFT -> "Take the exit on the left$onto."; Turn.EXIT_RIGHT -> "Take the exit on the right$onto."
            Turn.UTURN -> "Make a U-turn$onto."
            Turn.STRAIGHT, Turn.FERRY -> "Continue$onto."
            Turn.SLIGHT_LEFT -> "Bear left$onto."; Turn.SLIGHT_RIGHT -> "Bear right$onto."
            else -> "Turn ${t.name.lowercase(Locale.US).replace('_', ' ')}$onto."
        }
    }

    fun ordinal(n: Int) = "$n" + if (n % 100 in 11..13) "th" else when (n % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }
}
