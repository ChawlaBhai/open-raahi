package app.raahi.core

import app.raahi.nav.Geo
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipFile

/** Why a zip was turned away, in words the rider can read. */
class Refused(val why: String) : Exception(why)

/** The phone's small settings store, behind a seam so that restore can be tested on a desk. */
interface PrefsPort {
    fun all(name: String): Map<String, Any?>
    /** Swaps every value in one go. False when the phone could not write it. */
    fun replace(name: String, values: Map<String, Any?>): Boolean
}

/** A ride's route as the app keeps it: a count, then 32 bytes a point. */
object TrackFile {
    const val POINT = 32

    fun write(out: OutputStream, pts: List<Fix>) = DataOutputStream(out.buffered()).use { o ->
        o.writeInt(pts.size)
        pts.forEach { o.writeLong(it.t); o.writeDouble(it.lat); o.writeDouble(it.lon); o.writeFloat(it.speed); o.writeFloat(it.alt.toFloat()) }
    }

    /** Throws when the file is not a whole track: the count has to match the length, so a wrong count can never ask for memory. */
    fun read(f: File): List<Fix> = DataInputStream(f.inputStream().buffered()).use { i ->
        val n = i.readInt()
        require(n >= 0 && f.length() == 4L + n.toLong() * POINT) { "not a track" }
        List(n) { Fix(i.readLong(), i.readDouble(), i.readDouble(), i.readFloat(), 0f, i.readFloat().toDouble()) }
    }

    fun sound(f: File): Boolean = runCatching { read(f).all { it.lat in -90.0..90.0 && it.lon in -180.0..180.0 } }.getOrDefault(false)
}

/** Settings written with their kind beside them: JSON alone can't tell a whole number that must be a long from one that must be an int. */
object Typed {
    private val longs = setOf("since", "licenceTill")

    fun kind(v: Any?): String? = when (v) { is String -> "string"; is Boolean -> "bool"; is Int -> "int"; is Long -> "long"; is Float -> "float"; is Set<*> -> "set"; else -> null }
    fun kinds(m: Map<String, Any?>): JSONObject = JSONObject().also { o -> m.forEach { (k, v) -> kind(v)?.let { o.put(k, it) } } }
    fun plain(m: Map<String, Any?>): JSONObject = JSONObject().also { o -> m.forEach { (k, v) -> if (kind(v) != null) o.put(k, if (v is Set<*>) JSONArray(v.map { it.toString() }) else v) } }

    /** Back to what the phone stores. [kinds] comes from the zip; without it (an older zip) the kind is read off the value. */
    fun read(o: JSONObject, kinds: JSONObject?): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        for (k in o.keys()) {
            val v = o.get(k)
            val kind = kinds?.optString(k)?.takeIf { it.isNotBlank() } ?: when {
                v is String -> "string"; v is Boolean -> "bool"; v is JSONArray -> "set"
                v is Number && k in longs -> "long"
                v is Number && v.toDouble() % 1.0 != 0.0 -> "float"
                v is Number && v.toLong() in Int.MIN_VALUE..Int.MAX_VALUE -> "int"
                v is Number -> "long"
                else -> continue
            }
            runCatching {
                out[k] = when (kind) {
                    "string" -> v as String; "bool" -> v as Boolean
                    "int" -> (v as Number).toInt(); "long" -> (v as Number).toLong(); "float" -> (v as Number).toFloat()
                    "set" -> (v as JSONArray).let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }
                    else -> return@runCatching
                }
            }
        }
        return out
    }
}

/**
 * Brings back what [Backup] wrote. Two steps, so that a bad file can never leave the phone half changed:
 * [stage] reads and checks the whole zip into a folder of its own and touches nothing else;
 * [commit] swaps that folder in, and puts everything back as it was if any part of the swap fails.
 */
object Restore {
    const val NEW = ".restore-new"; const val OLD = ".restore-old"; const val TRASH = ".restore-trash"
    private const val MOVED = ".moved"; private const val BEFORE = "prefs-before.json"; private const val PREFS = "prefs.json"

    const val MAX_ENTRIES = 20_000
    const val MAX_ZIP = 2L shl 30
    const val MAX_TOTAL = 3L shl 30
    const val MAX_JSON = 16L shl 20
    const val MAX_TRACK = 32L shl 20
    const val MAX_GPX = 96L shl 20
    const val MAX_FILE = 64L shl 20
    private const val HEADROOM = 32L shl 20

    private val safe = Regex("[A-Za-z0-9_][A-Za-z0-9._-]{0,119}")
    /** Everything a restore replaces. Nothing else in the app's folder is touched. */
    private val managed = Backup.lists + "tracks" + Backup.folders

    /** What a checked zip holds, for the question "replace what is on this phone?". */
    data class Found(val format: Int, val app: String, val made: Long, val rider: String, val rides: Int, val routes: Int, val trips: Int, val bikes: Int,
                     val papers: Int, val photos: Int, val notes: List<String>)

    private const val NOTHING = "Nothing on this phone was changed."

    /** Reads all of the zip and checks all of it. Throws [Refused] and leaves no trace when anything is off. Blocking. */
    fun stage(zip: InputStream, home: File, room: Long = home.usableSpace): Found {
        val stage = File(home, NEW); stage.deleteRecursively()
        try {
            if (!stage.mkdirs()) throw Refused("Couldn't make room to read the file. $NOTHING")
            return read(zip, stage, home, room)
        } catch (e: Refused) { stage.deleteRecursively(); throw e
        } catch (e: Throwable) { stage.deleteRecursively(); throw Refused("That file is damaged, or it is not a Raahi zip. $NOTHING") }
    }

    fun discard(home: File) { File(home, NEW).deleteRecursively() }

    private fun copyCapped(src: InputStream, to: File?, cap: Long, spend: (Long) -> Unit): Long {
        val buf = ByteArray(64 * 1024); var n = 0L
        val out = to?.also { it.parentFile?.mkdirs() }?.outputStream()
        try {
            while (true) {
                val r = src.read(buf); if (r < 0) break
                n += r; if (n > cap) throw Refused("A file inside the zip is far larger than anything Raahi writes. $NOTHING")
                spend(r.toLong()); out?.write(buf, 0, r)
            }
        } finally { out?.close() }
        return n
    }

    private fun read(input: InputStream, stage: File, home: File, room: Long): Found {
        val tooBig = Refused("There isn't enough free space on this phone to read that zip. $NOTHING")
        // the zip itself is copied in first: a whole file can be checked from its index, so one that was cut short is caught
        val zipCopy = File(stage, "in.zip"); var used = 0L
        copyCapped(input, zipCopy, MAX_ZIP) { used += it; if (used > room - HEADROOM) throw tooBig }
        var total = 0L
        val spend = { n: Long -> total += n; if (total > MAX_TOTAL || used + total > room - HEADROOM) throw tooBig }

        val notes = ArrayList<String>()
        ZipFile(zipCopy).use { z ->
            val entries = z.entries().toList()
            if (entries.size > MAX_ENTRIES) throw Refused("That zip holds more files than Raahi ever writes. $NOTHING")
            // every name is judged before a single byte is unpacked
            val seen = HashSet<String>(); val wanted = ArrayList<Triple<java.util.zip.ZipEntry, String, Long>>()
            for (e in entries) {
                val n = e.name
                if (n.startsWith("/") || n.contains('\\') || n.contains('\u0000') || n.contains(':') || n.split('/').any { it == ".." })
                    throw Refused("That zip has a file that points outside the app's own folder, so it was refused. $NOTHING")
                if (e.isDirectory) continue
                if (!seen.add(n)) throw Refused("That zip names the same file twice, which Raahi never does. $NOTHING")
                val dir = n.substringBeforeLast('/', ""); val name = n.substringAfterLast('/')
                val cap = when {
                    dir.isEmpty() && (n == Backup.MANIFEST || n == Backup.PROFILE || n == Backup.PLACES || n in Backup.lists) -> MAX_JSON
                    dir == "tracks" && name.endsWith(".bin") && safe.matches(name) -> MAX_TRACK
                    dir == "tracks" && name.endsWith(".gpx") && safe.matches(name) -> MAX_GPX
                    dir in Backup.folders && safe.matches(name) -> MAX_FILE
                    else -> -1L   // a stranger, such as the notes a computer adds when a zip is repacked: left out
                }
                if (cap > 0) wanted.add(Triple(e, n, cap))
            }
            if (wanted.none { it.second == Backup.PROFILE || it.second in Backup.lists }) throw Refused("That is not a Raahi zip: it has no profile, rides or bikes in it. $NOTHING")
            for ((e, n, cap) in wanted) {
                val to = when {
                    n.endsWith(".gpx") -> File(stage, "gpx/" + n.substringAfterLast('/'))
                    n == Backup.MANIFEST || n == Backup.PROFILE || n == Backup.PLACES -> File(stage, "meta/$n")
                    else -> File(stage, n)
                }
                // the names were judged above; this holds even if that ever misses one
                if (!to.canonicalFile.toPath().startsWith(stage.canonicalFile.toPath())) throw Refused("That zip has a file that points outside the app's own folder, so it was refused. $NOTHING")
                z.getInputStream(e).use { copyCapped(it, to, cap, spend) }
            }
        }
        zipCopy.delete()
        (listOf("tracks") + Backup.folders).forEach { File(stage, it).mkdirs() }

        val manifest = File(stage, "meta/${Backup.MANIFEST}").takeIf { it.exists() }?.let { JSONObject(it.readText()) }
        val format = manifest?.getInt("format") ?: 1
        if (format > Backup.FORMAT) throw Refused("That zip was made by a newer Raahi than this one. Update the app, then restore. $NOTHING")
        if (format < 1) throw Refused("That file is damaged, or it is not a Raahi zip. $NOTHING")

        // the three lists, checked as strictly as the app reads them, with the paths inside pointed at this phone
        var missing = 0
        fun here(path: String): String {
            if (path.isBlank()) return ""
            val name = path.substringAfterLast('/'); val dir = path.substringBeforeLast('/', "").substringAfterLast('/')
            return if (dir in Backup.folders && safe.matches(name) && File(stage, "$dir/$name").isFile) File(home, "$dir/$name").path else { missing++; "" }
        }
        fun id(o: JSONObject): String = o.getString("id").also { require(safe.matches(it)) { "id" } }
        fun list(name: String, each: (JSONObject) -> Unit): JSONArray? {
            val f = File(stage, name); if (!f.exists()) return null
            val a = runCatching { JSONArray(f.readText()).also { a -> val ids = HashSet<String>(); for (i in 0 until a.length()) a.getJSONObject(i).let { o -> require(ids.add(id(o))) { "twice" }; each(o) } } }
                .getOrElse { throw Refused("The list of ${name.removeSuffix(".json")} inside that zip can't be read. $NOTHING") }
            f.writeText(a.toString()); return a
        }
        val rides = list("rides.json") { o ->
            o.getString("name"); o.getLong("start"); o.getLong("end"); o.getLong("moving")
            require(o.getDouble("dist").isFinite() && o.getDouble("max").isFinite()) { "number" }
            o.put("photo", here(o.optString("photo")))
        }
        val trips = list("trips.json") { o ->
            o.getString("name"); o.getLong("created")
            o.optJSONArray("pack")?.let { p -> for (j in 0 until p.length()) p.getJSONObject(j).let { it.getString("id"); it.getString("text") } }
        }
        var papers = 0
        val bikes = list("bikes.json") { o ->
            o.getString("name"); o.put("photo", here(o.optString("photo")))
            o.optJSONArray("services")?.let { s -> for (j in 0 until s.length()) s.getJSONObject(j).let { it.getString("id"); it.getString("name"); it.getInt("every"); it.getDouble("done") } }
            o.optJSONArray("fills")?.let { s -> for (j in 0 until s.length()) s.getJSONObject(j).let { it.getString("id"); it.getLong("t"); it.getDouble("odo"); it.getDouble("l") } }
            o.optJSONArray("papers")?.let { s -> for (j in 0 until s.length()) s.getJSONObject(j).let { it.getString("id"); it.getString("name"); it.getLong("exp"); val at = here(it.optString("file")); it.put("file", at); if (at.isNotEmpty()) papers++ } }
        }

        // routes: the app's own form when the zip has it, else read back from GPX, the only form older zips carry
        val rideIds = (0 until (rides?.length() ?: 0)).map { rides!!.getJSONObject(it).getString("id") }
        val tracks = File(stage, "tracks"); var fromGpx = 0; var unread = 0; var without = 0
        tracks.listFiles()?.forEach { f ->
            if (f.name.removeSuffix(".bin") !in rideIds) f.delete()
            else if (!TrackFile.sound(f)) throw Refused("A route inside that zip is not a whole Raahi track. $NOTHING")
        }
        for (rid in rideIds) {
            if (File(tracks, "$rid.bin").exists()) continue
            val gpx = File(stage, "gpx/$rid.gpx")
            if (!gpx.exists()) { without++; continue }
            val pts = runCatching { GpxTrack.read(gpx.readText()) }.getOrDefault(emptyList())
            if (pts.isEmpty()) { unread++; continue }
            TrackFile.write(File(tracks, "$rid.bin").outputStream(), pts); fromGpx++
        }
        File(stage, "gpx").deleteRecursively()
        if (format == 1) notes.add("This zip was made by an older Raahi, which kept routes only as GPX.")
        if (fromGpx > 0) notes.add("${count(fromGpx, "route")} read back from GPX: the line, heights and times are there, and speed along the way is worked out from them.")
        if (unread > 0) notes.add("${count(unread, "route")} could not be read. Those rides keep their distance and time, without the line on the map.")
        if (without > 0) notes.add("${count(without, "ride")} had no route in the zip. Distance and time are kept, without the line on the map.")
        if (missing > 0) notes.add("${count(missing, "photo or paper", "photos or papers")} named in the zip ${if (missing == 1) "was" else "were"} not in it.")

        // settings, with their kinds, in one file that commit reads
        val kinds = manifest?.optJSONObject("types")
        val staged = JSONObject()
        fun settings(file: String, key: String): Map<String, Any?>? {
            val f = File(stage, "meta/$file"); if (!f.exists()) return null
            val m = runCatching { Typed.read(JSONObject(f.readText()), kinds?.optJSONObject(key)) }.getOrElse { throw Refused("The settings inside that zip can't be read. $NOTHING") }
            staged.put(key, JSONObject().put("values", Typed.plain(m)).put("kinds", Typed.kinds(m))); return m
        }
        val profile = settings(Backup.PROFILE, "raahi"); settings(Backup.PLACES, "nav")
        File(stage, "meta").deleteRecursively()
        File(stage, PREFS).writeText(staged.toString())

        val photos = Backup.folders.filter { it != "docs" }.sumOf { File(stage, it).listFiles()?.size ?: 0 }
        return Found(format, manifest?.optString("app").orEmpty(), manifest?.optLong("made") ?: 0L, (profile?.get("rider") as? String).orEmpty(),
            rideIds.size, tracks.listFiles()?.size ?: 0, trips?.length() ?: 0, bikes?.length() ?: 0, papers, photos, notes)
    }

    private fun count(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"

    private fun snapshot(prefs: PrefsPort): JSONObject = JSONObject().also { o ->
        listOf("raahi", "nav").forEach { n -> val m = prefs.all(n); o.put(n, JSONObject().put("values", Typed.plain(m)).put("kinds", Typed.kinds(m))) }
    }
    private fun settingsIn(o: JSONObject, key: String): Map<String, Any?>? = o.optJSONObject(key)?.let { Typed.read(it.getJSONObject("values"), it.getJSONObject("kinds")) }

    /**
     * Swaps the staged copy in for what the phone has. All of it or none of it: if a step fails, files and settings go back as they were and this throws.
     * If the phone dies halfway, [recover] undoes it at the next start. Blocking.
     */
    fun commit(home: File, prefs: PrefsPort) {
        val stage = File(home, NEW); val old = File(home, OLD)
        recover(home, prefs)
        check(File(stage, PREFS).isFile) { "nothing staged" }
        val staged = JSONObject(File(stage, PREFS).readText())
        // what is here now is written down first, whole, under a name that only exists once it is whole
        val making = File(home, "$OLD.tmp"); making.deleteRecursively(); check(making.mkdirs())
        File(making, BEFORE).writeText(snapshot(prefs).toString())
        check(making.renameTo(old))
        try {
            managed.forEach { n -> val f = File(home, n); if (f.exists()) check(f.renameTo(File(old, n))) { "could not set $n aside" } }
            check(File(old, MOVED).createNewFile())
            managed.forEach { n -> val f = File(stage, n); if (f.exists()) check(f.renameTo(File(home, n))) { "could not place $n" } }
            settingsIn(staged, "raahi")?.let { m ->
                val now = prefs.all("raahi"); val next = LinkedHashMap(m)
                // this phone keeps its own name on the convoy network, and a zip with a rider in it is a phone already set up
                next.remove("device"); now["device"]?.let { next["device"] = it }
                if ((next["rider"] as? String).orEmpty().isNotBlank()) next["onboarded"] = true
                check(prefs.replace("raahi", next)) { "settings" }
            }
            settingsIn(staged, "nav")?.let { check(prefs.replace("nav", it)) { "places" } }
        } catch (e: Exception) { undo(home, prefs); stage.deleteRecursively(); throw e }
        // from this rename on, the restore stands
        val trash = File(home, TRASH); trash.deleteRecursively()
        if (old.renameTo(trash)) trash.deleteRecursively() else old.deleteRecursively()
        stage.deleteRecursively()
    }

    private fun undo(home: File, prefs: PrefsPort) {
        val old = File(home, OLD); if (!old.isDirectory) return
        val moved = File(old, MOVED).exists()
        managed.forEach { n ->
            val was = File(old, n); val f = File(home, n)
            if (was.exists()) { f.deleteRecursively(); was.renameTo(f) } else if (moved) f.deleteRecursively()
        }
        runCatching {
            val before = JSONObject(File(old, BEFORE).readText())
            listOf("raahi", "nav").forEach { n -> settingsIn(before, n)?.let { prefs.replace(n, it) } }
        }
        old.deleteRecursively()
    }

    /** Called before anything is loaded at start: finishes the undoing of a restore that the phone cut short, and sweeps up. */
    fun recover(home: File, prefs: PrefsPort) {
        if (File(home, OLD).exists()) { undo(home, prefs); File(home, NEW).deleteRecursively() }
        File(home, "$OLD.tmp").let { if (it.exists()) it.deleteRecursively() }
        File(home, TRASH).let { if (it.exists()) it.deleteRecursively() }
    }
}

/** A ride's route out of GPX. Text only, no XML parser, so nothing in the file can make the phone fetch or expand anything. */
object GpxTrack {
    private val point = Regex("""<trkpt\b([^>]*?)(?:/>|>(.*?)</trkpt>)""", RegexOption.DOT_MATCHES_ALL)
    private fun attr(s: String, name: String) = Regex("""\b$name\s*=\s*["']([^"']*)["']""").find(s)?.groupValues?.get(1)?.trim()?.toDoubleOrNull()
    private fun tag(s: String, name: String) = Regex("""<$name>\s*([^<]*?)\s*</$name>""").find(s)?.groupValues?.get(1)

    fun read(text: String): List<Fix> {
        val iso = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
        val raw = point.findAll(text).mapNotNull { m ->
            val lat = attr(m.groupValues[1], "lat"); val lon = attr(m.groupValues[1], "lon")
            if (lat == null || lon == null || lat !in -90.0..90.0 || lon !in -180.0..180.0) return@mapNotNull null
            val inner = m.groupValues[2]
            val t = tag(inner, "time")?.let { runCatching { iso.parse(it)?.time }.getOrNull() } ?: 0L
            Fix(t, lat, lon, 0f, 0f, tag(inner, "ele")?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: 0.0)
        }.toList()
        // GPX as Raahi writes it has no speed: it is worked out from each pair of points
        return raw.mapIndexed { i, f ->
            val p = raw.getOrNull(i - 1); val dt = if (p == null) 0L else f.t - p.t
            if (p == null || dt <= 0) f else f.copy(speed = (Geo.dist(p.lat, p.lon, f.lat, f.lon) / (dt / 1000.0)).toFloat().coerceIn(0f, 90f))
        }
    }
}
