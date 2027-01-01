package app.raahi.nav

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Home, Work, favourites and recent destinations. Kept on the phone only. */
class Saved private constructor(ctx: Context) {
    private val p = ctx.getSharedPreferences("nav", Context.MODE_PRIVATE)

    var home: Place? get() = one("home"); set(v) = put("home", listOfNotNull(v))
    var work: Place? get() = one("work"); set(v) = put("work", listOfNotNull(v))
    val favourites: List<Place> get() = read("fav")
    val recents: List<Place> get() = read("recent")
    var voice: Boolean get() = p.getBoolean("voice", true); set(v) = p.edit().putBoolean("voice", v).apply()
    var avoidHighways: Boolean get() = p.getBoolean("avoid_hw", false); set(v) = p.edit().putBoolean("avoid_hw", v).apply()
    var record: Boolean get() = p.getBoolean("record", true); set(v) = p.edit().putBoolean("record", v).apply()

    fun used(pl: Place) = put("recent", front(recents, pl, 12))
    fun forgetRecents() = put("recent", emptyList())
    fun isFavourite(pl: Place) = favourites.any { same(it, pl) }
    fun toggleFavourite(pl: Place) = put("fav", if (isFavourite(pl)) favourites.filterNot { same(it, pl) } else front(favourites, pl, 50))

    private fun one(k: String) = read(k).firstOrNull()
    private fun read(k: String) = runCatching { decode(p.getString(k, "[]")!!) }.getOrDefault(emptyList())
    private fun put(k: String, l: List<Place>) = p.edit().putString(k, encode(l)).apply()

    companion object {
        @Volatile private var i: Saved? = null
        fun get(ctx: Context) = i ?: synchronized(this) { i ?: Saved(ctx.applicationContext).also { i = it } }

        /** Within about 30 metres counts as the same place. */
        fun same(a: Place, b: Place) = Geo.dist(a.lat, a.lon, b.lat, b.lon) < 30
        fun front(list: List<Place>, p: Place, max: Int) = (listOf(p) + list.filterNot { same(it, p) }).take(max)
        fun encode(l: List<Place>): String = JSONArray(l.map { JSONObject().put("n", it.name).put("d", it.detail).put("a", it.lat).put("o", it.lon) }).toString()
        fun decode(s: String): List<Place> { val a = JSONArray(s); return (0 until a.length()).map { val o = a.getJSONObject(it); Place(o.getString("n"), o.optString("d"), o.getDouble("a"), o.getDouble("o")) } }
    }
}
