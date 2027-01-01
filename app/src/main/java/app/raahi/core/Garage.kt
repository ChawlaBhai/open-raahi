package app.raahi.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

data class Service(val id: String, var name: String, var everyKm: Int, var doneAtKm: Double)
data class Fill(val id: String, val t: Long, val odoKm: Double, val litres: Double, val cost: Double, val full: Boolean)
data class Paper(val id: String, var name: String, var expiry: Long, var file: String? = null, var mime: String = "")
data class Bike(val id: String, var name: String, var baseOdoKm: Double, val services: MutableList<Service> = mutableListOf(),
                val fills: MutableList<Fill> = mutableListOf(), val papers: MutableList<Paper> = mutableListOf(),
                var brand: String = "", var model: String = "", var kind: String = Kind.NAKED, var photo: String? = null, var plate: String = "", var tankL: Double = 0.0,
                var regDate: Long = 0, var fuel: String = "", var cc: Int = 0, var mfg: String = "") {
    /** "Royal Enfield Himalayan 450", or nothing when the rider typed only a name. */
    val full get() = listOf(brand, model).filter { it.isNotBlank() }.joinToString(" ")
}

/** Pure maths for the garage, kept apart so it can be unit tested. */
object GarageMath {
    /** Km left before a job is due. Negative means overdue. */
    fun dueIn(s: Service, odoKm: Double): Double = s.doneAtKm + s.everyKm - odoKm

    /** Tank-to-tank mileage: distance between two full fills over the fuel added to get full again. */
    fun mileage(fills: List<Fill>): Double? {
        val f = fills.sortedBy { it.odoKm }
        var km = 0.0; var litres = 0.0; var lastFull: Fill? = null; var pending = 0.0
        for (x in f) {
            if (lastFull == null) { if (x.full) lastFull = x; continue }
            pending += x.litres
            if (x.full) { val d = x.odoKm - lastFull.odoKm; if (d > 0) { km += d; litres += pending }; pending = 0.0; lastFull = x }
        }
        return if (litres > 0 && km > 0) km / litres else null
    }

    fun costPerKm(fills: List<Fill>): Double? {
        val f = fills.sortedBy { it.odoKm }; if (f.size < 2) return null
        val km = f.last().odoKm - f.first().odoKm; val cost = f.drop(1).sumOf { it.cost }
        return if (km > 0 && cost > 0) cost / km else null
    }

    /** Litres left times mileage. Never negative. */
    fun range(tankL: Double, kmpl: Double, kmSinceFull: Double, toppedUpL: Double): Int = (((tankL - kmSinceFull / kmpl + toppedUpL).coerceIn(0.0, tankL)) * kmpl).toInt()

    /** Rides find their bike by name, so no two bikes may share one. */
    fun uniqueName(want: String, taken: Collection<String>): String {
        if (taken.none { it.equals(want, true) }) return want
        return generateSequence(2) { it + 1 }.map { "$want $it" }.first { n -> taken.none { it.equals(n, true) } }
    }

    fun daysLeft(expiry: Long, now: Long): Int = Math.floorDiv(expiry - now, 86_400_000L).toInt()

    val defaults = listOf("Chain clean and lube" to 500, "Chain slack check" to 1000, "Tyre and brake check" to 2500, "Engine oil" to 5000, "Air filter" to 10000)

    fun overdueLine(name: String, by: Int): String = when {
        name.contains("chain", true) -> "$name overdue by $by km. It can hear you ignoring it."
        name.contains("oil", true) -> "$name overdue by $by km. The engine is being very patient."
        else -> "$name overdue by $by km. The bike remembers."
    }
}

class Garage(private val app: Context, private val store: Store) {
    private val ctxFiles = app.filesDir
    private val file = File(app.filesDir, "bikes.json")
    val bikes = CopyOnWriteArrayList<Bike>()

    init {
        if (file.exists()) runCatching {
            val a = JSONArray(file.readText())
            for (i in 0 until a.length()) a.getJSONObject(i).let { o ->
                val b = Bike(o.getString("id"), o.getString("name"), o.optDouble("odo", 0.0), brand = o.optString("brand"), model = o.optString("model"), kind = o.optString("kind", Kind.NAKED), photo = o.optString("photo").ifBlank { null }, plate = o.optString("plate"), tankL = o.optDouble("tank", 0.0),
                    regDate = o.optLong("regDate"), fuel = o.optString("fuel"), cc = o.optInt("cc"), mfg = o.optString("mfg"))
                o.optJSONArray("services")?.let { s -> for (j in 0 until s.length()) s.getJSONObject(j).let { b.services.add(Service(it.getString("id"), it.getString("name"), it.getInt("every"), it.getDouble("done"))) } }
                o.optJSONArray("fills")?.let { s -> for (j in 0 until s.length()) s.getJSONObject(j).let { b.fills.add(Fill(it.getString("id"), it.getLong("t"), it.getDouble("odo"), it.getDouble("l"), it.optDouble("cost", 0.0), it.optBoolean("full", true))) } }
                o.optJSONArray("papers")?.let { s -> for (j in 0 until s.length()) s.getJSONObject(j).let { b.papers.add(Paper(it.getString("id"), it.getString("name"), Days.repair(it.getLong("exp")), it.optString("file").ifBlank { null }, it.optString("mime"))) } }
                bikes.add(b)
            }
        }
        // photos picked for a bike that was never saved
        File(ctxFiles, "bikes").listFiles()?.filter { it.name.startsWith("new_") }?.forEach { it.delete() }
        // A bike named in the rider profile before the garage existed gets a card of its own.
        if (bikes.isEmpty() && store.bike.isNotBlank()) add(store.bike, 0.0)
        bikes.forEach { b -> b.papers.removeAll { it.name in listOf("Insurance", "PUC") && it.expiry == 0L && it.file == null && b.papers.any { o -> o !== it && o.name.startsWith(it.name.take(3)) } } }
    }

    @Synchronized fun save() {
        val a = JSONArray()
        bikes.forEach { b ->
            val s = JSONArray(); b.services.forEach { s.put(JSONObject().put("id", it.id).put("name", it.name).put("every", it.everyKm).put("done", it.doneAtKm)) }
            val f = JSONArray(); b.fills.forEach { f.put(JSONObject().put("id", it.id).put("t", it.t).put("odo", it.odoKm).put("l", it.litres).put("cost", it.cost).put("full", it.full)) }
            val p = JSONArray(); b.papers.forEach { p.put(JSONObject().put("id", it.id).put("name", it.name).put("exp", it.expiry).put("file", it.file ?: "").put("mime", it.mime)) }
            a.put(JSONObject().put("id", b.id).put("name", b.name).put("odo", b.baseOdoKm).put("services", s).put("fills", f).put("papers", p)
                .put("brand", b.brand).put("model", b.model).put("kind", b.kind).put("photo", b.photo ?: "").put("plate", b.plate).put("tank", b.tankL)
                .put("regDate", b.regDate).put("fuel", b.fuel).put("cc", b.cc).put("mfg", b.mfg))
        }
        val tmp = File(file.path + ".tmp"); tmp.writeText(a.toString()); tmp.renameTo(file)
    }

    fun add(name: String, odoKm: Double, brand: String = "", model: String = "", kind: String = Kind.NAKED, plate: String = ""): Bike {
        val wanted = name.trim().ifBlank { listOf(brand, model).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "My bike" } }
        val unique = GarageMath.uniqueName(wanted, bikes.map { it.name })
        // rides left behind by a removed bike of the same name are already in the reading the rider typed
        val ridden = store.rides.filter { it.bike == unique }.sumOf { it.km }
        val b = Bike(Store.newId(), unique, odoKm - ridden, brand = brand, model = model, kind = kind, plate = plate.trim().uppercase())
        GarageMath.defaults.forEach { (n, every) -> b.services.add(Service(Store.newId(), n, every, odoKm)) }
        listOf("Registration (RC)", "Insurance", "Pollution (PUC)").forEach { b.papers.add(Paper(Store.newId(), it, 0)) }
        bikes.add(b); store.bike = b.name; save(); return b
    }

    /** Renaming a bike carries its rides along, since rides remember the bike by name. */
    fun rename(b: Bike, name: String) {
        val n = name.trim(); if (n.isBlank() || n == b.name) return
        val unique = GarageMath.uniqueName(n, bikes.filter { it !== b }.map { it.name })
        val odo = odo(b)
        store.rides.filter { it.bike == b.name }.forEach { it.bike = unique }; if (store.bike == b.name) store.bike = unique; b.name = unique; store.save()
        b.baseOdoKm += odo - odo(b); save()
    }

    /** The bike, its photo, papers, service jobs and fuel log. Rides stay in the ride list. */
    fun remove(b: Bike) { b.photo?.let { File(it).delete() }; b.papers.forEach { p -> p.file?.let { File(it).delete() } }; bikes.remove(b); if (store.bike == b.name) store.bike = bikes.firstOrNull()?.name ?: ""; save() }

    /** The registration paper carries the date the registration runs out. */
    fun rcPaper(b: Bike): Paper = b.papers.firstOrNull { it.name.contains("(RC)") || it.name.equals("RC", true) }
        ?: Paper(Store.newId(), "Registration (RC)", 0).also { b.papers.add(it) }

    /** Fills in whatever the certificate gave; blanks leave what was there. */
    fun apply(b: Bike, rc: RcDetails) {
        if (rc.plate.isNotBlank()) b.plate = rc.plate
        if (rc.brand.isNotBlank()) b.brand = rc.brand
        if (rc.model.isNotBlank()) { b.model = rc.model; b.kind = Catalog.kindOf(b.brand, rc.model) ?: b.kind }
        if (rc.fuel.isNotBlank()) b.fuel = rc.fuel
        if (rc.cc > 0) b.cc = rc.cc
        if (rc.mfg.isNotBlank()) b.mfg = rc.mfg
        if (rc.regDate > 0) b.regDate = rc.regDate
        if (rc.regValid > 0) rcPaper(b).expiry = rc.regValid
        save()
    }

    val docDir: File get() = File(ctxFiles, "docs").apply { mkdirs() }
    val bikePhotoDir: File get() = File(ctxFiles, "bikes").apply { mkdirs() }

    /** Rough distance left in the tank, once the rider has told us the tank size and logged a full fill. */
    fun rangeKm(b: Bike): Int? {
        val kmpl = GarageMath.mileage(b.fills) ?: return null; if (b.tankL <= 0) return null
        val lastFull = b.fills.filter { it.full }.maxByOrNull { it.odoKm } ?: return null
        val topUps = b.fills.filter { !it.full && it.odoKm > lastFull.odoKm }.sumOf { it.litres }
        return GarageMath.range(b.tankL, kmpl, odo(b) - lastFull.odoKm, topUps)
    }

    /** What the bike's own odometer should read: the reading typed in, plus every ride tracked on it since. */
    fun odo(b: Bike): Double = b.baseOdoKm + store.rides.filter { it.bike == b.name }.sumOf { it.km }
    val current: Bike? get() = bikes.firstOrNull { it.name == store.bike } ?: bikes.firstOrNull()

    /** The most urgent thing on the current bike, for the home screen. */
    fun nudge(now: Long): String? {
        val b = current ?: return null; val o = odo(b)
        b.services.map { it to GarageMath.dueIn(it, o) }.filter { it.second < 0 }.minByOrNull { it.second }?.let { return GarageMath.overdueLine(it.first.name, (-it.second).toInt()) }
        rangeKm(b)?.takeIf { it < 60 }?.let { return "Roughly $it km of fuel left. Petrol pumps don't appear on demand." }
        val dated = b.papers.map { it.name to it.expiry } + ("Driving licence" to Reminders.licenceTill(app))
        dated.filter { it.second > 0 }.map { it.first to GarageMath.daysLeft(it.second, now) }.filter { it.second < 15 }.minByOrNull { it.second }?.let { (n, d) ->
            return if (d < 0) "$n expired ${-d} days ago. Traffic police love this one." else "$n runs out in $d days."
        }
        return null
    }

    companion object {
        @Volatile private var inst: Garage? = null
        fun get(ctx: Context): Garage = inst ?: synchronized(this) { inst ?: Garage(ctx.applicationContext, Store.get(ctx)).also { inst = it } }
    }
}

object Gpx {
    fun build(name: String, pts: List<Fix>): String {
        val iso = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
        val safe = name.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        val sb = StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<gpx version=\"1.1\" creator=\"Raahi\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n<trk><name>$safe</name><trkseg>\n")
        pts.forEach { sb.append("<trkpt lat=\"%.6f\" lon=\"%.6f\"><ele>%.1f</ele><time>%s</time></trkpt>\n".format(java.util.Locale.US, it.lat, it.lon, if (it.alt.isNaN()) 0.0 else it.alt, iso.format(java.util.Date(it.t)))) }
        return sb.append("</trkseg></trk>\n</gpx>\n").toString()
    }
}

object Stats {
    /** Km per day for the last `days` days, oldest first. */
    fun daily(rides: List<Ride>, now: Long, days: Int = 7): List<Pair<String, Double>> {
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = now; set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0) }
        val start0 = cal.timeInMillis - (days - 1) * 86_400_000L
        val fmt = java.text.SimpleDateFormat("EEEEE", java.util.Locale.ENGLISH)
        return (0 until days).map { i -> val a = start0 + i * 86_400_000L; fmt.format(java.util.Date(a)) to rides.filter { it.startedAt >= a && it.startedAt < a + 86_400_000L }.sumOf { it.km } }
    }
    fun monthKm(rides: List<Ride>, now: Long): Double {
        val c = java.util.Calendar.getInstance().apply { timeInMillis = now }; val m = c.get(java.util.Calendar.MONTH); val y = c.get(java.util.Calendar.YEAR)
        return rides.filter { c.timeInMillis = it.startedAt; c.get(java.util.Calendar.MONTH) == m && c.get(java.util.Calendar.YEAR) == y }.sumOf { it.km }
    }
}
