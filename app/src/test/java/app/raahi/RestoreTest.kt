package app.raahi

import app.raahi.core.Backup
import app.raahi.core.Fix
import app.raahi.core.Gpx
import app.raahi.core.PrefsPort
import app.raahi.core.Refused
import app.raahi.core.Restore
import app.raahi.core.TrackFile
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Export, then restore, on plain folders: what comes back, what an older zip gives, and that a bad zip changes nothing. */
class RestoreTest {
    private class Prefs(vararg start: Pair<String, Map<String, Any?>>) : PrefsPort {
        val held = HashMap<String, Map<String, Any?>>().apply { start.forEach { put(it.first, it.second) } }
        var refuse = false; var die = false
        override fun all(name: String) = held[name] ?: emptyMap()
        override fun replace(name: String, values: Map<String, Any?>): Boolean {
            if (die) throw OutOfMemoryError("the phone dies here")
            if (refuse) return false
            held[name] = LinkedHashMap(values); return true
        }
    }

    private lateinit var root: File
    @Before fun up() { root = Files.createTempDirectory("raahi-restore").toFile() }
    @After fun down() { root.deleteRecursively() }

    private fun route(n: Int, t0: Long = 1_760_000_000_000L) = List(n) { Fix(t0 + it * 1000L, 12.9 + it * 0.0001, 77.5 + it * 0.00012, 10f + it % 7, 0f, 900.0 + it) }
    private fun ride(id: String, name: String, photo: String = "") = JSONObject().put("id", id).put("name", name).put("start", 1_760_000_000_000L).put("end", 1_760_000_600_000L)
        .put("dist", 5200.5).put("moving", 540_000L).put("max", 71.5).put("climb", 40.0).put("trip", "t1").put("photo", photo).put("bike", "Bijli")

    /** A phone with two rides, a trip, a bike with a photo and a paper. The paths inside are the phone's own, as the app writes them. */
    private fun phone(name: String, rider: String = "Asha"): Pair<File, Prefs> {
        val home = File(root, "$name/files").apply { mkdirs() }
        listOf("tracks", "photos", "bikes", "docs").forEach { File(home, it).mkdirs() }
        File(home, "photos/r1_1.jpg").writeBytes(ByteArray(3000) { (it % 251).toByte() })
        File(home, "bikes/b1.jpg").writeBytes(ByteArray(2000) { (it % 13).toByte() })
        File(home, "docs/p1_9.pdf").writeBytes("%PDF-1.4 insurance".toByteArray())
        File(home, "rides.json").writeText(JSONArray().put(ride("r1", "Nandi <dawn> & back", File(home, "photos/r1_1.jpg").path)).put(ride("r2", "Office")).toString())
        File(home, "trips.json").writeText(JSONArray().put(JSONObject().put("id", "t1").put("name", "Coorg").put("note", "").put("created", 5L)
            .put("pack", JSONArray().put(JSONObject().put("id", "k1").put("text", "Rain liner").put("who", "Asha").put("done", true).put("group", "")))).toString())
        File(home, "bikes.json").writeText(JSONArray().put(JSONObject().put("id", "b1").put("name", "Bijli").put("odo", 1200.0).put("photo", File(home, "bikes/b1.jpg").path)
            .put("services", JSONArray().put(JSONObject().put("id", "s1").put("name", "Chain lube").put("every", 500).put("done", 1000.0)))
            .put("fills", JSONArray().put(JSONObject().put("id", "f1").put("t", 9L).put("odo", 1100.0).put("l", 11.2).put("cost", 1200.0).put("full", true)))
            .put("papers", JSONArray().put(JSONObject().put("id", "p1").put("name", "Insurance").put("exp", 1_800_000_000_000L).put("file", File(home, "docs/p1_9.pdf").path).put("mime", "application/pdf")))).toString())
        TrackFile.write(File(home, "tracks/r1.bin").outputStream(), route(300)); TrackFile.write(File(home, "tracks/r2.bin").outputStream(), route(40))
        File(home, "aa_self.key").writeText("stays where it is")
        val prefs = Prefs("raahi" to mapOf("rider" to rider, "birthYear" to 1994, "since" to 1_700_000_000_000L, "licenceTill" to 5L, "autoPause" to false, "onboarded" to true,
            "device" to "dev-$name", "sentReminders" to setOf("a:1:7", "b:2:3"), "blood" to "O+"), "nav" to mapOf("home" to "[{\"n\":\"Home\",\"d\":\"\",\"a\":12.9,\"o\":77.5}]", "voice" to false))
        return home to prefs
    }

    private fun tree(home: File): Map<String, String> = home.walkTopDown().filter { it.isFile }.associate { it.relativeTo(home).path to it.readBytes().contentHashCode().toString() + ":" + it.length() }
    private fun export(home: File, p: Prefs): ByteArray = ByteArrayOutputStream().also { Backup.write(it, home, p.all("raahi"), p.all("nav"), "2.2", 1_767_000_000_000L) }.toByteArray()
    private fun zip(vararg files: Pair<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { z -> files.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } } }.toByteArray()
    private fun noTrace(home: File) = assertTrue(home.list()!!.none { it.startsWith(".restore") })

    @Test fun whatWasExportedComesBackOnAnotherPhone() {
        val (a, pa) = phone("old"); val (b, pb) = phone("new", rider = "Someone else")
        File(b, "rides.json").writeText(JSONArray().put(ride("zz", "A ride only the new phone had")).toString()); File(b, "tracks/zz.bin").writeBytes(File(b, "tracks/r2.bin").readBytes())
        File(b, "photos/only-here.jpg").writeText("x")

        val found = Restore.stage(export(a, pa).inputStream(), b)
        assertEquals(2, found.format); assertEquals("2.2", found.app); assertEquals("Asha", found.rider)
        assertEquals(2, found.rides); assertEquals(2, found.routes); assertEquals(1, found.trips); assertEquals(1, found.bikes); assertEquals(1, found.papers); assertEquals(2, found.photos)
        assertTrue(found.notes.toString(), found.notes.isEmpty())
        // reading the zip has changed nothing yet
        assertTrue(File(b, "tracks/zz.bin").exists()); assertEquals("Someone else", pb.all("raahi")["rider"])

        Restore.commit(b, pb); noTrace(b)
        // routes byte for byte, so speed and height along the ride are what was recorded
        assertArrayEquals(File(a, "tracks/r1.bin").readBytes(), File(b, "tracks/r1.bin").readBytes()); assertEquals(route(40), TrackFile.read(File(b, "tracks/r2.bin")))
        assertFalse(File(b, "tracks/zz.bin").exists()); assertFalse(File(b, "photos/only-here.jpg").exists())
        assertEquals("stays where it is", File(b, "aa_self.key").readText())
        // the files, and the paths to them now on this phone
        val rides = JSONArray(File(b, "rides.json").readText()); assertEquals(2, rides.length())
        assertEquals("Nandi <dawn> & back", rides.getJSONObject(0).getString("name")); assertEquals(File(b, "photos/r1_1.jpg").path, rides.getJSONObject(0).getString("photo"))
        assertArrayEquals(File(a, "photos/r1_1.jpg").readBytes(), File(b, "photos/r1_1.jpg").readBytes())
        val bike = JSONArray(File(b, "bikes.json").readText()).getJSONObject(0)
        assertEquals(File(b, "bikes/b1.jpg").path, bike.getString("photo")); assertEquals(File(b, "docs/p1_9.pdf").path, bike.getJSONArray("papers").getJSONObject(0).getString("file"))
        assertEquals("%PDF-1.4 insurance", File(b, "docs/p1_9.pdf").readText()); assertEquals(11.2, bike.getJSONArray("fills").getJSONObject(0).getDouble("l"), 0.0)
        assertEquals(File(a, "trips.json").readText(), File(b, "trips.json").readText())
        // settings with their kinds, and this phone keeps its own convoy name
        val r = pb.all("raahi")
        assertEquals("Asha", r["rider"]); assertEquals(1994, r["birthYear"]); assertEquals(1_700_000_000_000L, r["since"]); assertEquals(5L, r["licenceTill"]); assertEquals(false, r["autoPause"])
        assertEquals(setOf("a:1:7", "b:2:3"), r["sentReminders"]); assertEquals("dev-new", r["device"]); assertEquals(true, r["onboarded"])
        assertEquals(pa.all("nav"), pb.all("nav"))
    }

    @Test fun aFreshPhoneTakesAZip() {
        val (a, pa) = phone("old"); val b = File(root, "fresh/files").apply { mkdirs() }; val pb = Prefs()
        Restore.stage(export(a, pa).inputStream(), b); Restore.commit(b, pb); noTrace(b)
        assertEquals(route(300), TrackFile.read(File(b, "tracks/r1.bin"))); assertEquals("Asha", pb.all("raahi")["rider"]); assertEquals(true, pb.all("raahi")["onboarded"])
        assertFalse(pb.all("raahi").containsKey("device"))
    }

    /** A zip as early versions wrote it: no label, routes as GPX, settings without their kinds. */
    private fun oldZip(a: File, pa: Prefs, vararg more: Pair<String, ByteArray>): ByteArray {
        val profile = JSONObject(); pa.all("raahi").forEach { (k, v) -> profile.put(k, if (v is Set<*>) JSONArray(v) else v) }
        val files = arrayListOf("profile-and-settings.json" to profile.toString(2).toByteArray())
        listOf("rides.json", "trips.json", "bikes.json").forEach { files.add(it to File(a, it).readBytes()) }
        files.add("tracks/r1.gpx" to Gpx.build("Nandi <dawn> & back", TrackFile.read(File(a, "tracks/r1.bin"))).toByteArray())
        listOf("photos", "bikes", "docs").forEach { d -> File(a, d).listFiles()!!.forEach { files.add("$d/${it.name}" to it.readBytes()) } }
        return zip(*(files + more).toTypedArray())
    }

    @Test fun aZipFromTheReleasedVersionBringsBackWhatItHolds() {
        val (a, pa) = phone("old"); val (b, pb) = phone("new", rider = "Someone else")
        val found = Restore.stage(oldZip(a, pa, "__MACOSX/._rides.json" to ByteArray(10), "notes.txt" to "mine".toByteArray()).inputStream(), b)
        assertEquals(1, found.format); assertEquals(2, found.rides); assertEquals(1, found.routes)
        // it says what it could not bring back: one ride has no route, and routes from GPX have no recorded speed
        assertTrue(found.notes.any { it.contains("older Raahi") }); assertTrue(found.notes.any { it.startsWith("1 route read back from GPX") }); assertTrue(found.notes.any { it.startsWith("1 ride had no route") })
        Restore.commit(b, pb); noTrace(b)
        val was = route(300); val now = TrackFile.read(File(b, "tracks/r1.bin")); assertEquals(300, now.size)
        now.zip(was).forEach { (n, w) -> assertEquals(w.lat, n.lat, 1e-6); assertEquals(w.lon, n.lon, 1e-6); assertEquals(w.t, n.t); assertEquals(w.alt, n.alt, 0.06) }
        assertTrue(now.drop(1).all { it.speed > 5f && it.speed < 30f })
        assertFalse(File(b, "tracks/r2.bin").exists()); assertFalse(File(b, "notes.txt").exists()); assertFalse(File(b, "__MACOSX").exists())
        assertEquals(2, JSONArray(File(b, "rides.json").readText()).length()); assertEquals(File(b, "bikes/b1.jpg").path, JSONArray(File(b, "bikes.json").readText()).getJSONObject(0).getString("photo"))
        // a long stays a long and an int an int, or the app would crash reading them
        val r = pb.all("raahi"); assertEquals(1_700_000_000_000L, r["since"]); assertEquals(5L, r["licenceTill"]); assertEquals(1994, r["birthYear"]); assertEquals(setOf("a:1:7", "b:2:3"), r["sentReminders"])
        // an old zip has no saved places in it, so the ones on the phone are left alone
        assertEquals(false, pb.all("nav")["voice"])
    }

    private fun refused(home: File, p: Prefs, bytes: ByteArray, room: Long = Long.MAX_VALUE): String {
        val before = tree(home); val prefsBefore = HashMap(p.held)
        try { Restore.stage(bytes.inputStream(), home, room); fail("should have been refused") }
        catch (e: Refused) { assertEquals(before, tree(home)); assertEquals(prefsBefore, p.held); noTrace(home); assertTrue(e.why, e.why.endsWith("Nothing on this phone was changed.")); return e.why }
        return ""
    }

    @Test fun aZipThatPointsOutsideTheFolderIsRefusedWhole() {
        val (a, pa) = phone("old"); val (b, pb) = phone("new"); val good = File(a, "rides.json").readBytes()
        listOf("../evil.txt", "photos/../../evil.txt", "/data/evil.txt", "photos\\..\\evil.txt", "tracks/../../../shared_prefs/raahi.xml", "C:/evil.txt").forEach { bad ->
            assertTrue(bad, refused(b, pb, zip("rides.json" to good, bad to "x".toByteArray())).contains("outside"))
            assertTrue(bad, refused(b, pb, oldZip(a, pa, bad to "x".toByteArray())).contains("outside"))
        }
        assertFalse(File(root, "evil.txt").exists()); assertFalse(File(root, "new/evil.txt").exists())
    }

    @Test fun oversizeFilesAreRefused() {
        val (a, pa) = phone("old"); val (b, pb) = phone("new")
        refused(b, pb, zip("rides.json" to ByteArray((Restore.MAX_JSON + 1).toInt()) { ' '.code.toByte() }))
        refused(b, pb, oldZip(a, pa, "photos/huge.jpg" to ByteArray((Restore.MAX_FILE + 1).toInt())))
        refused(b, pb, oldZip(a, pa, "tracks/r2.bin" to ByteArray((Restore.MAX_TRACK + 1).toInt())))
        // and a zip that would not fit on the phone
        assertTrue(refused(b, pb, export(a, pa), room = 32L shl 20).contains("free space"))
    }

    @Test fun damagedZipsAreRefused() {
        val (a, pa) = phone("old"); val (b, pb) = phone("new"); val good = export(a, pa)
        refused(b, pb, good.copyOf(good.size / 2))
        refused(b, pb, good.copyOf(good.size - 30))
        refused(b, pb, ByteArray(5000) { (it * 31).toByte() })
        refused(b, pb, ByteArray(0))
        refused(b, pb, good.copyOf().also { for (i in 200 until 260) it[i] = (it[i] + 1).toByte() })
        assertTrue(refused(b, pb, zip("readme.txt" to "hello".toByteArray())).contains("not a Raahi zip"))
    }

    @Test fun contentsThatAreNotWhatRaahiWritesAreRefused() {
        val (a, pa) = phone("old"); val (b, pb) = phone("new")
        refused(b, pb, oldZip(a, pa, "tracks/r2.bin" to ByteArrayOutputStream().also { java.io.DataOutputStream(it).writeInt(Int.MAX_VALUE) }.toByteArray()))   // a count that asks for 64 GB
        refused(b, pb, oldZip(a, pa, "tracks/r2.bin" to ByteArray(4 + 32 + 5)))
        refused(b, pb, zip("rides.json" to "{\"not\":\"a list\"}".toByteArray()))
        refused(b, pb, zip("rides.json" to JSONArray().put(ride("../../x", "bad id")).toString().toByteArray()))
        refused(b, pb, zip("rides.json" to JSONArray().put(ride("r1", "one")).put(ride("r1", "same id again")).toString().toByteArray()))
        refused(b, pb, zip("rides.json" to JSONArray().put(JSONObject().put("id", "r1")).toString().toByteArray()))
        refused(b, pb, zip("bikes.json" to JSONArray().put(JSONObject().put("id", "b1").put("name", "x").put("papers", JSONArray().put(JSONObject().put("id", "p")))).toString().toByteArray()))
        refused(b, pb, zip("profile-and-settings.json" to "not json".toByteArray()))
        assertTrue(refused(b, pb, zip("rides.json" to "[]".toByteArray(), "raahi-backup.json" to "{\"format\":3}".toByteArray())).contains("newer Raahi"))
    }

    @Test fun aPathInTheListsCanOnlyPointAtAFileThatCameInTheZip() {
        val (b, pb) = phone("new")
        val found = Restore.stage(zip("rides.json" to JSONArray().put(ride("r1", "x", "/data/data/other.app/files/secret.jpg")).put(ride("r2", "y", "/data/user/0/app.raahi/files/photos/gone.jpg")).toString().toByteArray()).inputStream(), b)
        assertTrue(found.notes.any { it.startsWith("2 photos or papers") })
        Restore.commit(b, pb)
        JSONArray(File(b, "rides.json").readText()).let { a -> assertEquals("", a.getJSONObject(0).getString("photo")); assertEquals("", a.getJSONObject(1).getString("photo")) }
    }

    @Test fun ifTheSwapFailsEverythingGoesBack() {
        val (a, pa) = phone("old", rider = "From the zip"); val (b, pb) = phone("new", rider = "Stays")
        File(b, "photos/only-here.jpg").writeText("x"); val before = tree(b); val prefsBefore = HashMap(pb.held)
        Restore.stage(export(a, pa).inputStream(), b); pb.refuse = true
        try { Restore.commit(b, pb); fail("should have thrown") } catch (e: IllegalStateException) { }
        assertEquals(before, tree(b)); assertEquals(prefsBefore, pb.held); noTrace(b)
    }

    @Test fun aPhoneThatDiesHalfwayIsPutBackAtTheNextStart() {
        val (a, pa) = phone("old", rider = "From the zip"); val (b, pb) = phone("new", rider = "Stays")
        File(a, "photos/only-in-the-zip.jpg").writeText("z"); val before = tree(b); val prefsBefore = HashMap(pb.held)
        Restore.stage(export(a, pa).inputStream(), b); pb.die = true
        try { Restore.commit(b, pb); fail("should have died") } catch (e: OutOfMemoryError) { }
        // files were already swapped when it died
        assertTrue(File(b, "photos/only-in-the-zip.jpg").exists()); assertTrue(File(b, Restore.OLD).exists())
        pb.die = false; pb.held["raahi"] = mapOf("rider" to "Half written")
        Restore.recover(b, pb)
        assertEquals(before, tree(b)); assertEquals(prefsBefore, pb.held); noTrace(b)
        // and nothing left over stops the next restore
        Restore.stage(export(a, pa).inputStream(), b); Restore.commit(b, pb); assertEquals("From the zip", pb.all("raahi")["rider"]); noTrace(b)
    }
}
