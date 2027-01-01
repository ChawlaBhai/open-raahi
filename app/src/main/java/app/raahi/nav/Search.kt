package app.raahi.nav

import app.raahi.core.Services
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

/** Place names: Photon (made for type-as-you-go) and, only when the rider presses search and Photon has nothing, Nominatim. */
object Search {
    private val cache = object : LinkedHashMap<String, List<Place>>(32, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, List<Place>>?) = size > 40
    }

    /** "28.61, 77.22" pasted from a message. */
    fun coordinates(q: String): Place? {
        val m = Regex("""^\s*(-?\d{1,2}\.\d+)\s*,\s*(-?\d{1,3}\.\d+)\s*$""").find(q) ?: return null
        val lat = m.groupValues[1].toDouble(); val lon = m.groupValues[2].toDouble()
        return if (lat in -90.0..90.0 && lon in -180.0..180.0) Place("Dropped pin", q.trim(), lat, lon) else null
    }

    /** `typed` is false for suggestions: Nominatim's rules forbid using it for those. */
    fun find(q: String, lat: Double?, lon: Double?, typed: Boolean): List<Place> {
        coordinates(q)?.let { return listOf(it) }
        // the position is rounded to about a kilometre before it leaves the phone
        val bias = if (lat != null && lon != null) "&lat=%.2f&lon=%.2f".format(Locale.US, lat, lon) else ""
        val key = q.lowercase(Locale.US) + bias
        synchronized(cache) { cache[key] }?.let { return it }
        var found = runCatching { parsePhoton(Http.get(Services.PHOTON + "/api/?limit=12&q=" + URLEncoder.encode(q, "UTF-8") + bias)) }
        if (typed && found.getOrNull().isNullOrEmpty()) {
            val box = if (lat != null && lon != null) "&viewbox=%.1f,%.1f,%.1f,%.1f".format(Locale.US, lon - 1, lat + 1, lon + 1, lat - 1) else ""
            found = runCatching { parseNominatim(Http.get(Services.NOMINATIM + "?format=jsonv2&limit=12&q=" + URLEncoder.encode(q, "UTF-8") + box)) }
        }
        val list = found.getOrThrow()
        if (list.isNotEmpty()) synchronized(cache) { cache[key] = list }
        return list
    }

    /** A name for a long-pressed spot. */
    fun name(lat: Double, lon: Double): Place {
        val near = runCatching { parsePhoton(Http.get(Services.PHOTON + "/reverse?lat=%.5f&lon=%.5f".format(Locale.US, lat, lon))).firstOrNull() }.getOrNull()
        return Place(near?.name ?: "Dropped pin", near?.detail ?: "%.5f, %.5f".format(Locale.US, lat, lon), lat, lon)
    }

    fun parseNominatim(body: String): List<Place> {
        val a = JSONArray(body)
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i); val full = o.getString("display_name")
            val name = o.optString("name").ifBlank { full.substringBefore(',') }
            Place(name, full.split(',').drop(1).take(3).joinToString(",").trim(), o.getString("lat").toDouble(), o.getString("lon").toDouble())
        }
    }

    fun parsePhoton(body: String): List<Place> {
        val a = JSONObject(body).getJSONArray("features")
        return (0 until a.length()).mapNotNull { i ->
            val f = a.getJSONObject(i); val o = f.getJSONObject("properties"); val at = f.getJSONObject("geometry").getJSONArray("coordinates")
            val name = o.optString("name").ifBlank { o.optString("street") }.ifBlank { return@mapNotNull null }
            val detail = listOf("street", "district", "city", "state").map { o.optString(it) }.filter { it.isNotBlank() && it != name }.distinct().take(3).joinToString(", ")
            Place(name, detail, at.getDouble(1), at.getDouble(0))
        }.distinctBy { it.name + "|" + it.detail }
    }
}
