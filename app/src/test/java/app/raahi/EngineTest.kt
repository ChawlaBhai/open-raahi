package app.raahi

import app.raahi.core.Fix
import app.raahi.core.RideEngine
import app.raahi.core.Status
import org.junit.Assert.*
import org.junit.Test

class EngineTest {
    /** Straight north at a steady speed: one fix a second. */
    private fun ride(e: RideEngine, t0: Long, secs: Int, mps: Float, lat0: Double): Pair<Long, Double> {
        var lat = lat0; var t = t0
        repeat(secs) { t += 1000; lat += mps / 111_320.0; e.onFix(Fix(t, lat, 77.0, mps, 5f, 900.0)) }
        return t to lat
    }

    @Test fun distanceAndSpeed() {
        val e = RideEngine(); e.start(0)
        ride(e, 0, 601, 20f, 12.0)                     // 20 m/s = 72 km/h for 10 minutes
        assertEquals(12_000.0, e.distanceM, 150.0)
        assertEquals(72f, e.maxMps * 3.6f, 0.5f)
        assertEquals(72f, e.snapshot(true).avgKmh, 1.5f)
    }

    @Test fun autoPauseStopsTheClockAndResumes() {
        val e = RideEngine(); e.start(0)
        var (t, lat) = ride(e, 0, 60, 15f, 12.0)
        val movingBefore = e.movingMs; val distBefore = e.distanceM
        repeat(120) { t += 1000; e.onFix(Fix(t, lat + (it % 2) * 0.000005, 77.0, 0.1f, 6f, 900.0)) }   // two minutes at a signal, GPS drifting
        assertEquals(Status.AUTO_PAUSED, e.status)
        assertEquals(distBefore, e.distanceM, 5.0)
        assertTrue(e.movingMs - movingBefore < 2000)
        ride(e, t, 30, 15f, lat)
        assertEquals(Status.RIDING, e.status)
        assertTrue(e.distanceM > distBefore + 350)
    }

    @Test fun gpsJumpIsIgnored() {
        val e = RideEngine(); e.start(0)
        val (t, lat) = ride(e, 0, 30, 10f, 12.0)
        val d = e.distanceM
        e.onFix(Fix(t + 1000, lat + 0.5, 77.0, 10f, 5f, 900.0))       // 55 km in one second
        assertEquals(d, e.distanceM, 0.1)
        e.onFix(Fix(t + 1000, lat, 77.0, 10f, 80f, 900.0))            // junk accuracy
        assertEquals(d, e.distanceM, 0.1)
    }

    @Test fun manualPauseIgnoresMovement() {
        val e = RideEngine(); e.start(0)
        val (t, lat) = ride(e, 0, 30, 10f, 12.0)
        e.pause(); val d = e.distanceM
        val (t2, lat2) = ride(e, t, 60, 10f, lat)                     // bike on a truck
        assertEquals(d, e.distanceM, 0.1)
        e.resume(); ride(e, t2, 10, 10f, lat2)
        assertEquals(d + 90.0, e.distanceM, 15.0)                     // no jump across the paused stretch
    }

    @Test fun autoPauseOff() {
        val e = RideEngine(autoPause = false); e.start(0)
        var t = 0L
        repeat(60) { t += 1000; e.onFix(Fix(t, 12.0, 77.0, 0f, 5f, 900.0)) }
        assertEquals(Status.RIDING, e.status)
    }
}

class MuLawTest {
    @Test fun roundTripKeepsSpeechIntact() {
        val pcm = ShortArray(320) { (kotlin.math.sin(it * 0.2) * 12000).toInt().toShort() }
        val enc = ByteArray(320); val dec = ShortArray(320)
        app.raahi.convoy.MuLaw.encode(pcm, 320, enc, 0); app.raahi.convoy.MuLaw.decode(enc, 0, 320, dec)
        for (i in 0 until 320) assertTrue("sample $i: ${pcm[i]} vs ${dec[i]}", kotlin.math.abs(pcm[i] - dec[i]) < 600)
        val quiet = shortArrayOf(0, 40, -40, 300, -300); val e2 = ByteArray(5); val d2 = ShortArray(5)
        app.raahi.convoy.MuLaw.encode(quiet, 5, e2, 0); app.raahi.convoy.MuLaw.decode(e2, 0, 5, d2)
        for (i in 0 until 5) assertTrue(kotlin.math.abs(quiet[i] - d2[i]) < 24)
    }
}

class GarageTest {
    private fun fill(odo: Double, l: Double, full: Boolean = true, cost: Double = l * 100) = app.raahi.core.Fill("x$odo", 0, odo, l, cost, full)

    @Test fun mileageIsTankToTank() {
        // full at 1000, top-up 5 L at 1150 (not full), full again at 1300 with 5 L more: 300 km on 10 L
        val m = app.raahi.core.GarageMath.mileage(listOf(fill(1000.0, 12.0), fill(1150.0, 5.0, false), fill(1300.0, 5.0)))
        assertEquals(30.0, m!!, 0.01)
        assertNull(app.raahi.core.GarageMath.mileage(listOf(fill(1000.0, 12.0))))
    }

    @Test fun serviceDueAndOverdue() {
        val s = app.raahi.core.Service("a", "Chain clean and lube", 500, 2000.0)
        assertEquals(120.0, app.raahi.core.GarageMath.dueIn(s, 2380.0), 0.01)
        assertEquals(-140.0, app.raahi.core.GarageMath.dueIn(s, 2640.0), 0.01)
    }

    @Test fun paperDaysLeft() {
        val day = 86_400_000L
        assertEquals(10, app.raahi.core.GarageMath.daysLeft(10 * day + 5, 0))
        assertEquals(-1, app.raahi.core.GarageMath.daysLeft(0, 5))
    }

    @Test fun gpxHasEveryPoint() {
        val g = app.raahi.core.Gpx.build("Manali & back", listOf(Fix(0, 32.1, 77.1, 1f, 5f, 2000.0), Fix(1000, 32.2, 77.2, 1f, 5f, 2010.0)))
        assertEquals(2, Regex("<trkpt").findAll(g).count()); assertTrue(g.contains("Manali &amp; back")); assertTrue(g.contains("lat=\"32.100000\""))
    }
}

class JumpTest {
    @Test fun aWrongFirstSpotDoesNotStopTheRide() {
        val e = RideEngine(); e.start(0); e.onFix(Fix(0, 37.42, -122.08, 0f, 5f, 0.0))      // the phone's last known place, far away
        for (i in 1..60) e.onFix(Fix(i * 1000L, 12.97 + i * 0.0001, 77.59, 11f, 5f, 900.0))
        assertTrue("${e.distanceM}", e.distanceM in 560.0..640.0); assertTrue(e.track.all { it.lat < 14 })
    }
    @Test fun oneStrayReadingIsStillIgnored() {
        val e = RideEngine(); e.start(0)
        for (i in 0..60) e.onFix(if (i == 30) Fix(30_000, 13.5, 77.59, 11f, 5f, 900.0) else Fix(i * 1000L, 12.97 + i * 0.0001, 77.59, 11f, 5f, 900.0))
        assertTrue("${e.distanceM}", e.distanceM in 640.0..700.0); assertTrue(e.track.none { it.lat > 13 })
    }
}

class SealTest {
    @Test fun sealedMessagesOpenOnlyWithTheSameGroupCode() {
        val k = app.raahi.convoy.Seal.key("spiti "); val nonce = ByteArray(12) { it.toByte() }
        val msg = app.raahi.convoy.Seal.seal(k, nonce, "hello".toByteArray())
        assertEquals("hello", String(app.raahi.convoy.Seal.open(app.raahi.convoy.Seal.key("SPITI"), msg)!!))        // case and stray spaces don't matter
        assertNull(app.raahi.convoy.Seal.open(app.raahi.convoy.Seal.key("LADAKH"), msg))
        msg[msg.size - 1] = (msg[msg.size - 1] + 1).toByte(); assertNull(app.raahi.convoy.Seal.open(k, msg))        // tampered
        assertEquals(24, app.raahi.convoy.Seal.roomPath("SPITI").length); assertFalse(app.raahi.convoy.Seal.roomPath("SPITI").contains("SPITI", true))
    }
    @Test fun halfRateAudioKeepsItsShape() {
        val a = ShortArray(320) { (kotlin.math.sin(it * 0.1) * 10000).toInt().toShort() }; val h = ShortArray(320); val u = ShortArray(640)
        val n = app.raahi.convoy.Seal.down(a, 320, h); assertEquals(160, n); assertEquals(320, app.raahi.convoy.Seal.up(h, n, u))
        for (i in 4 until 316) assertTrue(kotlin.math.abs(a[i] - u[i]) < 1500)
    }
}

class CatalogTest {
    @Test fun catalogIsClean() {
        val names = app.raahi.core.Catalog.makes.map { it.name }; assertEquals(names.size, names.toSet().size)
        val kinds = app.raahi.core.Kind.all.map { it.first }.toSet()
        app.raahi.core.Catalog.makes.forEach { mk -> assertTrue(mk.models.isNotEmpty()); assertEquals(mk.name, mk.models.size, mk.models.map { it.first }.toSet().size); mk.models.forEach { assertTrue(it.second in kinds) } }
        assertEquals(app.raahi.core.Kind.ADV, app.raahi.core.Catalog.kindOf("Royal Enfield", "Himalayan 450"))
    }
    @Test fun fuelRange() {
        assertEquals(270, app.raahi.core.GarageMath.range(17.0, 30.0, 240.0, 0.0))      // 8 L used of 17, 9 left at 30 km/l
        assertEquals(0, app.raahi.core.GarageMath.range(17.0, 30.0, 900.0, 0.0))
        assertEquals(510, app.raahi.core.GarageMath.range(17.0, 30.0, 30.0, 5.0))       // a top-up can't overfill the tank
    }
}
