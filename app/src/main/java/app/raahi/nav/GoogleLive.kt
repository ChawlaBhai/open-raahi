package app.raahi.nav

import android.graphics.Bitmap
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * What Google Maps is saying while it navigates, read from its own navigation notification: the distance
 * to the next turn, the road, the arrow, and an arrival time that knows the traffic.
 */
data class GoogleStep(val distance: String, val road: String, val minutes: String, val left: String, val eta: String, val arrow: Bitmap? = null, val at: Long = 0)

object GoogleLive {
    val state = MutableStateFlow<GoogleStep?>(null)
    val active get() = state.value != null

    private val clock = Regex("""\d{1,2}[:.]\d{2}(\s*[ap]\.?m\.?)?""", RegexOption.IGNORE_CASE)
    private val length = Regex("""^\d+([.,]\d+)?\s*(m|km|mi|ft)$""", RegexOption.IGNORE_CASE)

    /** Title, text and subtext as Google writes them, e.g. "900 m", "Janpath Rd", "22 min · 14 km · 1:59 AM ETA". Null when it is not guidance. */
    fun parse(title: String, text: String, sub: String): GoogleStep? {
        fun clean(s: String) = s.replace('\u00a0', ' ').replace('\u202f', ' ').trim()
        val parts = clean(sub).split('·', '•').map { it.trim() }.filter { it.isNotEmpty() }
        val eta = parts.firstOrNull { clock.containsMatchIn(it) }?.let { clock.find(it)!!.value.uppercase() } ?: return null
        val left = parts.firstOrNull { length.matches(it) }.orEmpty()
        val minutes = parts.firstOrNull { it.contains("min", true) || Regex("""\d\s*(h|hr|hrs)\b""").containsMatchIn(it) }.orEmpty()
        // newer layouts put the distance and the road in one line: "200 m - Turn left onto X"
        var distance = clean(title); var road = clean(text)
        val joined = Regex("""^(\d+(?:[.,]\d+)?\s*(?:m|km|mi|ft))\s*[-–·•]\s*(.+)$""", RegexOption.IGNORE_CASE).find(distance)
        if (joined != null) { distance = joined.groupValues[1]; road = joined.groupValues[2] + if (road.isBlank()) "" else " $road" }
        if (distance.isNotEmpty() && !length.matches(distance)) { road = listOf(distance, road).filter { it.isNotBlank() }.joinToString(" "); distance = "" }
        return GoogleStep(distance, road, minutes, left, eta)
    }
}
