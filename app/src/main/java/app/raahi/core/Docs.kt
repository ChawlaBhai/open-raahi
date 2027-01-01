package app.raahi.core

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone

/** What a registration certificate says about a bike. Every field is optional: cameras miss things. Owner name and address are never read. */
data class RcDetails(
    var plate: String = "", var brand: String = "", var model: String = "", var fuel: String = "", var cc: Int = 0,
    var mfg: String = "", var regDate: Long = 0, var regValid: Long = 0,
) {
    val isEmpty get() = plate.isEmpty() && brand.isEmpty() && model.isEmpty() && fuel.isEmpty() && cc == 0 && mfg.isEmpty() && regDate == 0L && regValid == 0L
}

object Days {
    /** The last second of that date where the rider is, so "valid till 11 March" still reads 11 March. */
    fun endOf(year: Int, month0: Int, day: Int, zone: TimeZone = TimeZone.getDefault()): Long =
        GregorianCalendar(zone).apply { clear(); set(year, month0, day, 23, 59, 59) }.timeInMillis

    /** The date picker speaks UTC midnight. */
    fun fromPicker(utc: Long, zone: TimeZone = TimeZone.getDefault()): Long {
        val c = GregorianCalendar(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utc }
        return endOf(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH), zone)
    }

    fun toPicker(t: Long, zone: TimeZone = TimeZone.getDefault()): Long {
        val c = GregorianCalendar(zone).apply { timeInMillis = t }
        return GregorianCalendar(TimeZone.getTimeZone("UTC")).apply { clear(); set(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)) }.timeInMillis
    }

    /** Dates saved by earlier builds were 23:59:59 UTC, which is the next morning in India. */
    fun repair(expiry: Long, zone: TimeZone = TimeZone.getDefault()): Long =
        if (expiry > 0 && expiry % 86_400_000L == 86_399_000L) fromPicker(expiry - 86_399_000L, zone) else expiry

    fun show(t: Long): String = if (t == 0L) "" else SimpleDateFormat("d MMM yyyy", Locale.ENGLISH).format(Date(t))
}

/** Picks the few things worth keeping out of the text a camera read off a paper. Plain Kotlin, unit tested. */
object DocReader {
    private val months = listOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")
    private val dateRx = Regex("""(?<![A-Z0-9])(\d{1,2})\s?[-/. ]\s?(\d{1,2}|JAN[A-Z]*|FEB[A-Z]*|MAR[A-Z]*|APR[A-Z]*|MAY|JUN[A-Z]*|JUL[A-Z]*|AUG[A-Z]*|SEP[A-Z]*|OCT[A-Z]*|NOV[A-Z]*|DEC[A-Z]*)\s?[-/., ]\s?((?:19|20)\d{2})(?!\d)""")
    private const val STATES = "AN|AP|AR|AS|BR|CG|CH|DD|DL|DN|GA|GJ|HP|HR|JH|JK|KA|KL|LA|LD|MH|ML|MN|MP|MZ|NL|OD|OR|PB|PY|RJ|SK|TN|TR|TS|TG|UK|UA|UP|WB"
    private val plateRx = Regex("""(?<![A-Z0-9])(?:(?:$STATES)[ -]?\d{1,2}[ -]?[A-Z]{0,3}[ -]?\d{4}|\d{2}[ -]?BH[ -]?\d{4}[ -]?[A-Z]{1,2})(?![A-Z0-9])""")

    /** Longest alias first, so "HERO MOTOCORP" wins over anything shorter. */
    private val makers = listOf("ROYAL ENFIELD" to "Royal Enfield", "ROYALENFIELD" to "Royal Enfield", "EICHER" to "Royal Enfield", "KTM" to "KTM", "BAJAJ" to "Bajaj", "TVS" to "TVS",
        "HERO" to "Hero", "HONDA" to "Honda", "YAMAHA" to "Yamaha", "SUZUKI" to "Suzuki", "TRIUMPH" to "Triumph", "HARLEY" to "Harley-Davidson", "CLASSIC LEGENDS" to "Jawa",
        "BMW" to "BMW", "KAWASAKI" to "Kawasaki", "DUCATI" to "Ducati", "HUSQVARNA" to "Husqvarna", "APRILIA" to "Aprilia", "PIAGGIO" to "Aprilia", "BENELLI" to "Benelli",
        "ULTRAVIOLETTE" to "Ultraviolette", "ATHER" to "Ather", "OLA ELECTRIC" to "Ola")

    fun dates(text: String): List<Long> = dateRx.findAll(text.uppercase()).mapNotNull { date(it) }.toList()

    private fun date(m: MatchResult): Long? {
        val d = m.groupValues[1].toInt(); val y = m.groupValues[3].toInt()
        val mo = m.groupValues[2].toIntOrNull() ?: (months.indexOf(m.groupValues[2].take(3)) + 1)
        if (mo !in 1..12 || d !in 1..GregorianCalendar(y, mo - 1, 1).getActualMaximum(Calendar.DAY_OF_MONTH)) return null
        return Days.endOf(y, mo - 1, d)
    }

    private fun year(t: Long) = GregorianCalendar().apply { timeInMillis = t }.get(Calendar.YEAR)

    /** The date a paper runs out: the latest believable one on it. Insurance, PUC and licences all print the end last in time. */
    fun expiry(text: String, now: Long): Long? {
        val y = year(now)
        return dates(text).filter { year(it) in (y - 2)..(y + 21) }.maxOrNull()
    }

    fun plate(text: String): String = plateRx.find(text.uppercase())?.value?.replace(Regex("[ -]"), "") ?: ""

    /** The value printed after a label, on the same line or the one below. */
    private fun after(lines: List<String>, label: Regex): String {
        for ((i, l) in lines.withIndex()) {
            val m = label.find(l) ?: continue
            val rest = l.substring(m.range.last + 1).trim(' ', ':', '-', '.', '/')
            if (rest.length > 1) return rest
            return lines.getOrNull(i + 1)?.trim(' ', ':', '-') ?: ""
        }
        return ""
    }

    fun rc(text: String, models: Map<String, List<String>> = Catalog.makes.associate { mk -> mk.name to mk.models.map { it.first } }): RcDetails {
        val up = text.uppercase()
        val lines = up.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val out = RcDetails(plate = plate(up))
        val flat = " " + up.replace(Regex("[^A-Z0-9]+"), " ") + " "
        out.brand = makers.firstOrNull { flat.contains(" ${it.first} ") }?.second ?: ""

        // a model we already know, printed anywhere, beats guessing from the label; the longest name wins
        val squashed = up.replace(Regex("[^A-Z0-9]"), "")
        val known = models[out.brand].orEmpty().filter { squashed.contains(it.uppercase().replace(Regex("[^A-Z0-9]"), "")) }.maxByOrNull { it.length }
        out.model = known ?: after(lines, Regex("""(MAKER'?S?\s+)?MODEL(\s+NAME)?(?!\s*(NO|YEAR))""")).takeIf { v -> v.any { it.isLetter() } && v.length <= 30 && !v.contains("NAME") }.orEmpty()
            .split(' ').joinToString(" ") { w -> if (w.length <= 3 || w.any { it.isDigit() }) w else w.lowercase().replaceFirstChar { it.uppercase() } }

        out.fuel = listOf("PETROL", "DIESEL", "ELECTRIC", "CNG").firstOrNull { flat.contains(" $it ") }?.lowercase()?.replaceFirstChar { it.uppercase() } ?: ""
        out.cc = Regex("""\d{2,4}(\.\d{1,2})?""").find(after(lines, Regex("""CUBIC\s*CAP[A-Z.]*(\s*\(?\s*CC\s*\)?)?""")))?.value?.toDoubleOrNull()?.toInt()?.takeIf { it in 49..2600 } ?: 0
        out.mfg = lines.indexOfFirst { it.contains("MFG") || it.contains("MANUFACTUR") && it.contains("YEAR") }.takeIf { it >= 0 }
            ?.let { i -> Regex("""(?<!\d[-/])(?<!\d)(0?[1-9]|1[0-2])\s?[-/]\s?((?:19|20)\d{2})(?!\d)""").find(lines.drop(i).take(2).joinToString(" "))?.value?.replace(" ", "") } ?: ""

        fun labelled(label: Regex) = dates(after(lines, label)).firstOrNull() ?: 0L
        out.regDate = labelled(Regex("""(DATE\s+OF\s+REG[A-Z.]*|REG[A-Z.]*\s*DATE|REGISTRATION\s+DATE)"""))
        out.regValid = labelled(Regex("""(REG[A-Z.]*\s*VALIDITY|REGISTRATION\s+VALID(ITY)?(\s+UP\s?TO)?|VALID\s*(UP\s?TO|TILL))"""))
        // two-column cards can come out of order: a private two-wheeler's registration runs fifteen years, so look for that pair
        if (out.regDate == 0L || out.regValid == 0L || out.regValid <= out.regDate) {
            val all = dates(up).sorted()
            all.firstNotNullOfOrNull { a -> all.firstOrNull { b -> year(b) - year(a) in 14..15 && b - a > 14L * 365 * 86_400_000L }?.let { a to it } }
                ?.let { out.regDate = it.first; out.regValid = it.second }
        }
        if (out.regValid != 0L && out.regValid <= out.regDate) out.regValid = 0
        return out
    }
}
