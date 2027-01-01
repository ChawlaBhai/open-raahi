package app.raahi.nav

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder

/**
 * Reads what Google Maps hands over when a rider shares directions or a place. Google shares the stops,
 * not the line it drew, so Raahi works the road out again through those same stops.
 * No Android classes, so it is unit tested.
 */
object GoogleRoute {
    /** One point of the shared route. `lat` is null when Google gave only a name. `via` is a point the rider dragged the line through. */
    data class Point(val name: String, val lat: Double?, val lon: Double?, val via: Boolean = false)

    /** What the share text itself says about Google's line, for choosing the closest one. */
    data class Shared(val url: String?, val km: Double?, val minutes: Int?)

    private val link = Regex("""(https?://[^\s]*(?:maps\.app\.goo\.gl|goo\.gl/maps|google\.[a-z.]+/maps|maps\.google\.[a-z.]+)[^\s]*|geo:[^\s]+)""")
    private val coords = Regex("""^\s*\(?\s*(-?\d{1,2}\.\d+)\s*,\s*\+?(-?\d{1,3}\.\d+)\s*\)?\s*$""")

    fun looksShared(text: String) = link.containsMatchIn(text)

    fun read(text: String): Shared {
        @Suppress("NAME_SHADOWING") val text = text.replace('\u00a0', ' ').replace('\u202f', ' ')   // Google puts unbreakable spaces before km
        val km = Regex("""\((\d+(?:[.,]\d+)?)\s*km\)""").find(text)?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()
        val time = Regex("""(?:(\d+)\s*(?:h|hr|hrs|hour|hours)\b\s*)?(?:(\d+)\s*min)?\s*\(\d""").find(text)
        val minutes = time?.let { (it.groupValues[1].toIntOrNull() ?: 0) * 60 + (it.groupValues[2].toIntOrNull() ?: 0) }?.takeIf { it > 0 }
        return Shared(link.find(text)?.value?.trimEnd('.', ',', ')'), km, minutes)
    }

    private fun short(url: String) = url.contains("goo.gl")

    /** Follows a short link to the full address. Blocking. Only Google's own addresses are ever opened. */
    fun expand(url: String): String {
        var at = url
        repeat(4) {
            if (!short(at)) return at
            val u = URL(at)
            if (u.host != "maps.app.goo.gl" && u.host != "goo.gl") return at
            var next: String? = null
            var error: Exception? = null
            for (attempt in 0..1) {
                try {
                    val c = u.openConnection() as HttpURLConnection
                    c.instanceFollowRedirects = false; c.connectTimeout = 10_000; c.readTimeout = 10_000
                    c.setRequestProperty("User-Agent", app.raahi.core.Services.AGENT)
                    try { next = c.getHeaderField("Location") } finally { c.disconnect() }
                    error = null
                    if (next != null) break
                    Thread.sleep(700)                 // now and then Google answers without the address: ask once more
                } catch (e: Exception) { error = e; Thread.sleep(700) }
            }
            error?.let { throw it }
            at = next ?: throw java.io.IOException("short link did not open")
        }
        return at
    }

    /** The points of a full (not short) Google Maps or geo: address, in riding order. */
    fun points(url: String): List<Point> {
        if (url.startsWith("geo:")) return geo(url)
        val query = url.substringAfter('?', "").substringBefore('#').split('&').filter { it.contains('=') }
            .associate { it.substringBefore('=') to dec(it.substringAfter('=')) }
        val path = url.substringBefore('?')

        if (path.contains("/maps/dir/")) {
            val segments = path.substringAfter("/maps/dir/").split('/')
            val data = segments.firstOrNull { it.startsWith("data=") }?.removePrefix("data=")
            val names = segments.takeWhile { !it.startsWith("data=") && !it.startsWith("@") }.map { dec(it) }.toMutableList()
            if (names.lastOrNull() == "") names.removeAt(names.lastIndex)          // the address ends with a slash
            if (names.size >= 2) return directions(names, data)
        }
        val wayOrigin = query["origin"]; val wayTo = query["destination"]
        if (wayTo != null) return (listOfNotNull(wayOrigin) + (query["waypoints"]?.split('|') ?: emptyList()) + wayTo).map { named(it) }
        query["daddr"]?.let { d -> return (listOfNotNull(query["saddr"]) + d.split(Regex("""\s+to:\s*"""))).filter { it.isNotBlank() }.map { named(it) } }

        // a single place
        val at = Regex("""!3d(-?\d+\.\d+)!4d(-?\d+\.\d+)""").find(url)
        val name = if (path.contains("/maps/place/")) dec(path.substringAfter("/maps/place/").substringBefore('/')) else ""
        if (at != null) return listOf(Point(name, at.groupValues[1].toDouble(), at.groupValues[2].toDouble()))
        (query["q"] ?: query["query"] ?: query["ll"])?.let { return listOf(named(it)) }
        if (path.contains("/maps/search/")) return listOf(named(dec(path.substringAfter("/maps/search/").substringBefore('/'))))
        Regex("""/@(-?\d+\.\d+),(-?\d+\.\d+)""").find(path)?.let { return listOf(Point(name, it.groupValues[1].toDouble(), it.groupValues[2].toDouble())) }
        return if (name.isNotBlank()) listOf(named(name)) else emptyList()
    }

    private fun geo(url: String): List<Point> {
        val q = url.substringAfter("q=", "").substringBefore('&')
        val label = dec(q.substringAfter('(', "").substringBefore(')'))
        val body = if (q.isNotEmpty() && coords.matches(dec(q.substringBefore('(')))) dec(q.substringBefore('(')) else url.removePrefix("geo:").substringBefore('?')
        val m = coords.find(body)
        if (m != null && !(m.groupValues[1].toDouble() == 0.0 && m.groupValues[2].toDouble() == 0.0)) return listOf(Point(label, m.groupValues[1].toDouble(), m.groupValues[2].toDouble()))
        return if (q.isNotBlank()) listOf(named(dec(q))) else emptyList()
    }

    private fun dec(s: String) = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)

    private fun named(s: String): Point {
        val m = coords.find(s)
        return when {
            m != null -> Point("", m.groupValues[1].toDouble(), m.groupValues[2].toDouble())
            s.equals("My Location", true) || s.equals("Your location", true) -> Point("", null, null)
            else -> Point(s.trim(), null, null)
        }
    }

    // ---- the data= part: "!4m20!4m19!1m5..." where a token like 1m5 is a group made of the next five tokens

    private class Node(val field: Int, val type: Char, val value: String, val kids: List<Node>)

    private fun tree(data: String): List<Node> {
        val t = data.split('!').filter { it.isNotEmpty() }
        var i = 0
        fun take(end: Int): List<Node> {
            val out = ArrayList<Node>()
            while (i < end) {
                val tok = t[i++]
                val m = Regex("""^(\d+)([a-z])(.*)$""").find(tok) ?: continue
                val field = m.groupValues[1].toInt(); val type = m.groupValues[2][0]; val value = m.groupValues[3]
                if (type == 'm') { val n = value.toIntOrNull() ?: 0; out.add(Node(field, type, value, take(minOf(end, i + n)))) }
                else out.add(Node(field, type, value, emptyList()))
            }
            return out
        }
        return take(t.size)
    }

    /** `!3d<lat>!4d<lon>` for a named place, or `!1d<lon>!2d<lat>` as the desktop writes it. */
    private fun pair(n: Node): Pair<Double, Double>? {
        fun d(f: Int) = n.kids.firstOrNull { it.field == f && it.type == 'd' }?.value?.toDoubleOrNull()
        val a = d(3); val b = d(4); if (a != null && b != null) return a to b
        val lon = d(1); val lat = d(2); if (lon != null && lat != null) return lat to lon
        return null
    }

    private fun find(n: Node): Pair<Double, Double>? = pair(n) ?: n.kids.filterNot { it.field == 3 && it.type == 'm' }.firstNotNullOfOrNull { find(it) }

    /** The group with one `1m` child per stop. */
    private fun block(nodes: List<Node>, stops: Int): Node? {
        for (n in nodes) {
            if (n.type != 'm') continue
            if (n.kids.count { it.field == 1 && it.type == 'm' } == stops) return n
            block(n.kids, stops)?.let { return it }
        }
        return null
    }

    private fun directions(names: List<String>, data: String?): List<Point> {
        val legs = data?.let { block(tree(it), names.size) }?.kids?.filter { it.field == 1 && it.type == 'm' }
        val out = ArrayList<Point>()
        names.forEachIndexed { i, name ->
            var p = named(name)
            val leg = legs?.getOrNull(i)
            if (leg != null && p.lat == null) find(leg)?.let { p = p.copy(lat = it.first, lon = it.second) }
            out.add(p)
            // points the line was dragged through sit after the stop they follow
            leg?.kids?.filter { it.field == 3 && it.type == 'm' }?.forEach { via -> find(Node(0, 'm', "", via.kids))?.let { out.add(Point("", it.first, it.second, via = true)) } }
        }
        return out
    }
}
