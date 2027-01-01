package app.raahi.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

data class Ride(
    val id: String, var name: String, val startedAt: Long, val endedAt: Long,
    val distanceM: Double, val movingMs: Long, val maxKmh: Float, val climbM: Double,
    var tripId: String? = null, var photo: String? = null, var bike: String = "",
) {
    val km get() = distanceM / 1000.0
    val avgKmh: Float get() = if (movingMs < 1000) 0f else (distanceM / (movingMs / 1000.0) * 3.6).toFloat()
    val stoppedMs get() = (endedAt - startedAt - movingMs).coerceAtLeast(0)
}

/** The running numbers of a ride in progress, saved next to its route. */
data class Totals(val distanceM: Double, val movingMs: Long, val maxMps: Float, val climbM: Double)

data class PackItem(val id: String, var text: String, var who: String = "", var done: Boolean = false, var group: String = "")
data class Trip(val id: String, var name: String, var note: String = "", val createdAt: Long, val pack: MutableList<PackItem> = mutableListOf())

/** Everything lives in the app's own folder on the phone. No account, no server. */
class Store(private val ctx: Context) {
    private val dir = ctx.filesDir
    private val trackDir = File(dir, "tracks").apply { mkdirs() }
    val photoDir = File(dir, "photos").apply { mkdirs() }
    val rides = CopyOnWriteArrayList<Ride>()
    val trips = CopyOnWriteArrayList<Trip>()
    private val prefs = ctx.getSharedPreferences("raahi", Context.MODE_PRIVATE)

    var rider: String get() = prefs.getString("rider", "") ?: ""; set(v) = prefs.edit().putString("rider", v).apply()
    var bike: String get() = prefs.getString("bike", "") ?: ""; set(v) = prefs.edit().putString("bike", v).apply()
    var phone: String get() = prefs.getString("phone", "") ?: ""; set(v) = prefs.edit().putString("phone", v).apply()
    var email: String get() = prefs.getString("email", "") ?: ""; set(v) = prefs.edit().putString("email", v).apply()
    var birthYear: Int get() = prefs.getInt("birthYear", 0); set(v) = prefs.edit().putInt("birthYear", v).apply()
    var gender: String get() = prefs.getString("gender", "") ?: ""; set(v) = prefs.edit().putString("gender", v).apply()
    var blood: String get() = prefs.getString("blood", "") ?: ""; set(v) = prefs.edit().putString("blood", v).apply()
    var sosName: String get() = prefs.getString("sosName", "") ?: ""; set(v) = prefs.edit().putString("sosName", v).apply()
    var sosPhone: String get() = prefs.getString("sosPhone", "") ?: ""; set(v) = prefs.edit().putString("sosPhone", v).apply()
    var onboarded: Boolean get() = prefs.getBoolean("onboarded", false); set(v) = prefs.edit().putBoolean("onboarded", v).apply()
    var breakNudges: Boolean get() = prefs.getBoolean("breakNudges", true); set(v) = prefs.edit().putBoolean("breakNudges", v).apply()
    val since: Long get() = prefs.getLong("since", 0L).takeIf { it > 0 } ?: System.currentTimeMillis().also { prefs.edit().putLong("since", it).apply() }
    var autoPause: Boolean get() = prefs.getBoolean("autoPause", true); set(v) = prefs.edit().putBoolean("autoPause", v).apply()
    var speedLines: Boolean get() = prefs.getBoolean("speedLines", true); set(v) = prefs.edit().putBoolean("speedLines", v).apply()
    var activeTrip: String? get() = prefs.getString("activeTrip", null); set(v) = prefs.edit().putString("activeTrip", v).apply()
    var room: String get() = prefs.getString("room", "") ?: ""; set(v) = prefs.edit().putString("room", v).apply()
    var relay: String get() = prefs.getString("relay", null)?.takeIf { it.isNotBlank() } ?: Services.RELAY; set(v) = prefs.edit().putString("relay", v).apply()
    var farOn: Boolean get() = prefs.getBoolean("farOn", false); set(v) = prefs.edit().putBoolean("farOn", v).apply()
    val deviceId: String get() = prefs.getString("device", null) ?: newId().also { prefs.edit().putString("device", it).apply() }

    init { load() }

    private fun load() {
        File(dir, "rides.json").takeIf { it.exists() }?.let { f ->
            runCatching {
                val a = JSONArray(f.readText())
                for (i in 0 until a.length()) a.getJSONObject(i).let { o ->
                    rides.add(Ride(o.getString("id"), o.getString("name"), o.getLong("start"), o.getLong("end"),
                        o.getDouble("dist"), o.getLong("moving"), o.getDouble("max").toFloat(), o.optDouble("climb", 0.0),
                        o.optString("trip").ifBlank { null }, o.optString("photo").ifBlank { null }, o.optString("bike")))
                }
            }
        }
        File(dir, "trips.json").takeIf { it.exists() }?.let { f ->
            runCatching {
                val a = JSONArray(f.readText())
                for (i in 0 until a.length()) a.getJSONObject(i).let { o ->
                    val t = Trip(o.getString("id"), o.getString("name"), o.optString("note"), o.getLong("created"))
                    val p = o.optJSONArray("pack") ?: JSONArray()
                    for (j in 0 until p.length()) p.getJSONObject(j).let { t.pack.add(PackItem(it.getString("id"), it.getString("text"), it.optString("who"), it.optBoolean("done"), it.optString("group"))) }
                    trips.add(t)
                }
            }
        }
    }

    @Synchronized fun save() {
        val a = JSONArray()
        rides.forEach { r -> a.put(JSONObject().put("id", r.id).put("name", r.name).put("start", r.startedAt).put("end", r.endedAt)
            .put("dist", r.distanceM).put("moving", r.movingMs).put("max", r.maxKmh.toDouble()).put("climb", r.climbM)
            .put("trip", r.tripId ?: "").put("photo", r.photo ?: "").put("bike", r.bike)) }
        writeSafe(File(dir, "rides.json"), a.toString())
        val t = JSONArray()
        trips.forEach { tr ->
            val p = JSONArray(); tr.pack.forEach { p.put(JSONObject().put("id", it.id).put("text", it.text).put("who", it.who).put("done", it.done).put("group", it.group)) }
            t.put(JSONObject().put("id", tr.id).put("name", tr.name).put("note", tr.note).put("created", tr.createdAt).put("pack", p))
        }
        writeSafe(File(dir, "trips.json"), t.toString())
    }

    private fun writeSafe(f: File, s: String) { val tmp = File(f.path + ".tmp"); tmp.writeText(s); tmp.renameTo(f) }

    fun saveTrack(id: String, pts: List<Fix>) {
        // written beside the old one and swapped in: a phone that dies halfway through a checkpoint still has the last whole one
        val f = File(trackDir, "$id.bin"); val tmp = File(trackDir, "$id.tmp")
        TrackFile.write(tmp.outputStream(), pts)
        tmp.renameTo(f)
    }

    fun track(id: String): List<Fix> {
        val f = File(trackDir, "$id.bin"); if (!f.exists()) return emptyList()
        return runCatching { TrackFile.read(f) }.getOrDefault(emptyList())
    }

    fun saveTotals(t: Totals?) {
        val f = File(trackDir, "_live.totals")
        if (t == null) f.delete() else writeSafe(f, "${t.distanceM} ${t.movingMs} ${t.maxMps} ${t.climbM}")
    }
    fun totals(): Totals? = runCatching { File(trackDir, "_live.totals").readText().split(' ').let { Totals(it[0].toDouble(), it[1].toLong(), it[2].toFloat(), it[3].toDouble()) } }.getOrNull()

    private val thumbs = java.util.concurrent.ConcurrentHashMap<String, List<Fix>>()
    /** The route thinned to a few dozen points, read once. Call off the screen's thread. */
    fun thumb(id: String): List<Fix> = thumbs[id] ?: track(id).let { t -> val step = (t.size / 60).coerceAtLeast(1); t.filterIndexed { i, _ -> i % step == 0 || i == t.size - 1 } }.also { thumbs[id] = it }
    fun thumbReady(id: String): List<Fix>? = thumbs[id]

    fun delete(r: Ride) { thumbs.remove(r.id); rides.remove(r); File(trackDir, "${r.id}.bin").delete(); r.photo?.let { File(it).delete() }; save() }
    fun totalKm() = rides.sumOf { it.km }
    fun ridesOf(tripId: String) = rides.filter { it.tripId == tripId }.sortedBy { it.startedAt }

    companion object {
        fun newId() = java.util.UUID.randomUUID().toString().take(12)
        @Volatile private var inst: Store? = null
        fun get(ctx: Context): Store = inst ?: synchronized(this) { inst ?: run {
            // a restore that the phone cut short is undone before anything is read
            runCatching { Restore.recover(ctx.applicationContext.filesDir, AndroidPrefs(ctx.applicationContext)) }
            Store(ctx.applicationContext).also { inst = it }
        } }
    }
}
