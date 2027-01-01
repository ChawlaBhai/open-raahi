package app.raahi.nav

import app.raahi.core.Fix
import org.w3c.dom.Element
import java.io.InputStream
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/** Routes in and out as GPX, the format other map apps and ride groups share. */
object Gpx {
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    private fun at(lat: Double, lon: Double) = "lat=\"%.6f\" lon=\"%.6f\"".format(Locale.US, lat, lon)

    fun write(r: Route): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<gpx version=\"1.1\" creator=\"Raahi\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        (r.stops + r.to).forEach { append("<wpt ${at(it.lat, it.lon)}><name>${esc(it.name)}</name></wpt>\n") }
        append("<trk><name>${esc(r.to.name)}</name><trkseg>\n")
        r.line.forEach { append("<trkpt ${at(it.lat, it.lon)}/>\n") }
        append("</trkseg></trk>\n</gpx>\n")
    }

    /** A track to follow. It has no turn instructions, so none are invented. Null when the file holds no line. */
    fun read(input: InputStream): Route? {
        val bytes = input.readBytes()
        if (bytes.size > 8_000_000 || String(bytes, Charsets.ISO_8859_1).contains("<!DOCTYPE", true)) return null
        val doc = runCatching { DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(bytes.inputStream()) }.getOrNull() ?: return null
        fun all(tag: String): List<Element> { val n = doc.getElementsByTagName(tag); return (0 until n.length).map { n.item(it) as Element } }
        val pts = all("trkpt").ifEmpty { all("rtept") }.mapNotNull { e ->
            val lat = e.getAttribute("lat").toDoubleOrNull(); val lon = e.getAttribute("lon").toDoubleOrNull()
            if (lat != null && lon != null && lat in -90.0..90.0 && lon in -180.0..180.0) Fix(0, lat, lon, 0f, 0f, 0.0) else null
        }
        if (pts.size < 2) return null
        val name = (all("trk") + all("rte")).firstNotNullOfOrNull { t -> t.getElementsByTagName("name").item(0)?.textContent?.trim()?.ifBlank { null } } ?: "Imported route"
        val metres = Geo.cumulative(pts).last()
        return Route(Place(name, "GPX track", pts.last().lat, pts.last().lon), pts, metres, 0.0, source = "GPX file")
    }
}
