package app.raahi.core

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import app.raahi.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** The rider's copy of everything, the way back from it, and the way to erase it. */
object Backup {
    /** 1: what early versions wrote: no label, routes as GPX only. 2: adds the label below and the routes in the app's own form, so rides come back whole. */
    const val FORMAT = 2
    const val MANIFEST = "raahi-backup.json"
    const val PROFILE = "profile-and-settings.json"
    const val PLACES = "saved-places.json"
    val lists = listOf("rides.json", "trips.json", "bikes.json")
    val folders = listOf("photos", "bikes", "docs")

    /** One zip, written wherever the rider chose. Blocking; call off the main thread. */
    fun export(ctx: Context, to: Uri) {
        val prefs = AndroidPrefs(ctx)
        ctx.contentResolver.openOutputStream(to, "wt")!!.use { write(it, ctx.filesDir, prefs.all("raahi"), prefs.all("nav"), BuildConfig.VERSION_NAME, System.currentTimeMillis()) }
    }

    /** The zip itself. Plain files in, bytes out: no Android in here, so it is tested together with [Restore]. */
    fun write(out: OutputStream, home: File, profile: Map<String, Any?>, places: Map<String, Any?>, app: String, now: Long) {
        ZipOutputStream(out.buffered()).use { zip ->
            fun put(name: String, bytes: () -> ByteArray) { zip.putNextEntry(ZipEntry(name)); zip.write(bytes()); zip.closeEntry() }
            fun put(name: String, f: File) { zip.putNextEntry(ZipEntry(name)); f.inputStream().use { it.copyTo(zip) }; zip.closeEntry() }
            put(PROFILE) { Typed.plain(profile).toString(2).toByteArray() }
            if (places.isNotEmpty()) put(PLACES) { Typed.plain(places).toString(2).toByteArray() }
            lists.map { File(home, it) }.filter { it.exists() }.forEach { put(it.name, it) }
            val rides = runCatching { JSONArray(File(home, "rides.json").readText()).let { a -> (0 until a.length()).map { a.getJSONObject(it) } } }.getOrDefault(emptyList())
            var routes = 0
            rides.forEach { r ->
                val f = File(home, "tracks/${r.optString("id")}.bin"); if (!f.exists()) return@forEach
                val pts = runCatching { TrackFile.read(f) }.getOrNull() ?: return@forEach
                // the app's own form brings the ride back exactly; GPX is there for every other map app
                put("tracks/${f.name}", f); routes++
                if (pts.isNotEmpty()) put("tracks/${f.name.removeSuffix(".bin")}.gpx") { Gpx.build(r.optString("name"), pts).toByteArray() }
            }
            folders.forEach { d -> File(home, d).listFiles()?.filter { it.isFile }?.forEach { put("$d/${it.name}", it) } }
            put(MANIFEST) { JSONObject().put("format", FORMAT).put("app", app).put("made", now).put("rides", rides.size).put("routes", routes)
                .put("types", JSONObject().put("raahi", Typed.kinds(profile)).put("nav", Typed.kinds(places))).toString(2).toByteArray() }
        }
    }

    private val services = listOf("app.raahi.core.RideService", "app.raahi.nav.NavService", "app.raahi.convoy.ConvoyService", "app.raahi.dash.DashService")
    private fun stopAll(ctx: Context) = services.forEach { runCatching { ctx.stopService(Intent().setClassName(ctx, it)) } }

    /** Puts a checked zip (see [Restore.stage]) in place of what the phone has. Throws, with nothing changed, if it could not. Blocking. */
    fun restore(ctx: Context) {
        stopAll(ctx)
        Restore.commit(ctx.filesDir, AndroidPrefs(ctx))
    }

    /** Starts the app afresh, so that every screen reads what is on the phone now. */
    fun reopen(ctx: Context) {
        ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.component?.let { ctx.startActivity(Intent.makeRestartActivityTask(it)) }
        Runtime.getRuntime().exit(0)
    }

    /** Same as "Clear data" in the phone's settings. The app closes itself. Returns false if Android refused. */
    fun eraseEverything(ctx: Context): Boolean {
        stopAll(ctx)
        ctx.getExternalFilesDir(null)?.listFiles()?.forEach { it.deleteRecursively() }
        return ctx.getSystemService(ActivityManager::class.java).clearApplicationUserData()
    }
}

class AndroidPrefs(private val ctx: Context) : PrefsPort {
    override fun all(name: String): Map<String, Any?> = ctx.getSharedPreferences(name, Context.MODE_PRIVATE).all
    override fun replace(name: String, values: Map<String, Any?>): Boolean {
        val e = ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear()
        values.forEach { (k, v) ->
            when (v) {
                is String -> e.putString(k, v); is Boolean -> e.putBoolean(k, v); is Int -> e.putInt(k, v); is Long -> e.putLong(k, v); is Float -> e.putFloat(k, v)
                is Set<*> -> e.putStringSet(k, v.map { it.toString() }.toSet())
            }
        }
        return e.commit()
    }
}
