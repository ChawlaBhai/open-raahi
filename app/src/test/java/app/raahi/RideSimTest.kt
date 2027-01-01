package app.raahi

import app.raahi.core.Fix
import app.raahi.core.RideEngine
import app.raahi.core.Status
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Replays made-up but realistic GPS streams into the engine and compares with the truth
 * that produced them. Test data only: nothing here ever reaches the app.
 *
 * Noise model: position and altitude errors wander slowly (as real GPS errors do) plus a
 * little white jitter; Doppler speed is good to about 0.3 m/s.
 */
private class Gps(seed: Long, val posSigma: Double = 4.0, val acc: Float = 6f, val doppler: Boolean = true, val altSigma: Double = 5.0) {
    private val r = java.util.Random(seed)
    private var ex = 0.0; private var ey = 0.0; private var ez = 0.0
    var x = 0.0; var y = 0.0; var alt = 900.0; var heading = 0.6
    var t = 1_000_000L
    var trueM = 0.0; var trueMovingMs = 0L; var trueTop = 0.0; var trueClimb = 0.0
    val engine = RideEngine().also { it.start(t) }
    var silent = false

    private fun wander(e: Double, sigma: Double): Double { val a = exp(-1.0 / 30); return e * a + r.nextGaussian() * sigma * sqrt(1 - a * a) }

    /** One second of truth: the bike does `v` m/s, the road rises `rise` metres. */
    fun second(v: Double, rise: Double = 0.0, turn: Double = 0.0) {
        t += 1000; heading += turn
        x += v * sin(heading); y += v * cos(heading); alt += rise
        trueM += v; if (v > 0.9) trueMovingMs += 1000; trueTop = maxOf(trueTop, v); if (rise > 0) trueClimb += rise
        ex = wander(ex, posSigma); ey = wander(ey, posSigma); ez = wander(ez, altSigma)
        if (silent) return
        val speed = if (!doppler) -1.0 else if (v < 0.3) abs(r.nextGaussian() * 0.25) else (v + r.nextGaussian() * 0.3).coerceAtLeast(0.0)
        send(x + ex + r.nextGaussian() * 0.8, y + ey + r.nextGaussian() * 0.8, speed.toFloat(), acc, alt + ez + r.nextGaussian() * 1.5)
    }

    fun send(px: Double, py: Double, speed: Float, accuracy: Float, a: Double) =
        engine.onFix(Fix(t, LAT + py / M, LON + px / (M * cos(Math.toRadians(LAT))), speed, accuracy, a))

    fun cruise(secs: Int, v: Double, rise: Double = 0.0) = repeat(secs) { second(v + 0.4 * sin(it / 7.0), rise, if (it % 90 == 89) 0.5 else 0.0) }
    fun ramp(from: Double, to: Double, secs: Int) = repeat(secs) { second(from + (to - from) * (it + 1) / secs) }
    fun stop(secs: Int) = repeat(secs) { second(0.0) }

    companion object { const val LAT = 12.9; const val LON = 77.6; const val M = 111_195.0 }
}

class RideSimTest {
    private data class Out(val name: String, val g: Gps) {
        val e = g.engine
        val km = e.distanceM; val moving = e.movingMs
        val top = e.maxMps * 3.6; val trueTop = g.trueTop * 3.6
        val avg = e.snapshot(true).avgKmh.toDouble()
        val trueAvg = if (g.trueMovingMs == 0L) 0.0 else g.trueM / (g.trueMovingMs / 1000.0) * 3.6
    }

    private fun report(o: Out): Out {
        fun pc(a: Double, b: Double) = if (b == 0.0) "  n/a" else "%+.1f%%".format((a - b) / b * 100)
        val line = "%-22s dist %7.0f / %7.0f m %7s | moving %5d / %5d s | avg %5.1f / %5.1f | top %5.1f / %5.1f | climb %4.0f / %4.0f m".format(
            o.name, o.km, o.g.trueM, pc(o.km, o.g.trueM), o.moving / 1000, o.g.trueMovingMs / 1000, o.avg, o.trueAvg, o.top, o.trueTop, o.e.climbM, o.g.trueClimb)
        File("build").mkdirs(); File("build/ride-sim.txt").appendText(line + "\n"); println(line)
        return o
    }

    private fun near(what: String, got: Double, want: Double, slack: Double) = assertTrue("$what: got %.1f, truth %.1f, allowed %.1f".format(got, want, slack), abs(got - want) <= slack)

    private fun check(o: Out, distPc: Double = 2.0, movingPc: Double = 4.0, topKmh: Double = 3.0, climbM: Double = 20.0) {
        near("${o.name} distance", o.km, o.g.trueM, o.g.trueM * distPc / 100)
        near("${o.name} moving s", o.moving / 1000.0, o.g.trueMovingMs / 1000.0, o.g.trueMovingMs / 1000.0 * movingPc / 100)
        near("${o.name} average", o.avg, o.trueAvg, o.trueAvg * (distPc + movingPc) / 100)
        near("${o.name} top", o.top, o.trueTop, topKmh)
        near("${o.name} climb", o.e.climbM, o.g.trueClimb, climbM)
    }

    @Test fun highway() {
        val g = Gps(1); g.stop(10); g.ramp(0.0, 25.0, 20); g.cruise(1200, 25.0); g.ramp(25.0, 0.0, 12); g.stop(10)
        check(report(Out("highway", g)))
    }

    @Test fun cityStopAndGo() {
        val g = Gps(2); g.stop(10)
        repeat(15) { g.ramp(0.0, 11.0, 7); g.cruise(30, 11.0); g.ramp(11.0, 0.0, 5); g.stop(40) }
        check(report(Out("city stop-and-go", g)), distPc = 3.0, movingPc = 5.0)
    }

    @Test fun crawlInTrafficWithPoorAccuracy() {
        val g = Gps(3, posSigma = 8.0, acc = 28f); g.stop(5); g.cruise(600, 3.0)
        check(report(Out("crawl, 28 m accuracy", g)), distPc = 4.0, movingPc = 5.0)
    }

    @Test fun tunnelAndDropouts() {
        val g = Gps(4); g.ramp(0.0, 20.0, 15); g.cruise(300, 20.0)
        g.silent = true; g.cruise(150, 20.0); g.silent = false            // 3 km with no sky
        repeat(3) { g.send(g.x + 400, g.y - 300, 3f, 80f, 900.0) }        // junk on the way out
        g.cruise(300, 20.0)
        g.silent = true; g.cruise(25, 20.0); g.silent = false             // under a flyover
        g.cruise(200, 20.0)
        check(report(Out("tunnel + dropouts", g)))
    }

    @Test fun standingStillWithDrift() {
        val g = Gps(5, posSigma = 12.0, acc = 18f, altSigma = 10.0)
        repeat(600) { i ->
            g.second(0.0)
            if (i % 47 == 0) { g.t += 500; g.send(g.x + 9, g.y + 7, 1.6f, 22f, 900.0) }     // a reflection off a wall
        }
        val o = report(Out("standing, drifting", g))
        assertTrue("distance while parked: ${o.km}", o.km < 30); assertTrue("moving while parked: ${o.moving}", o.moving < 15_000)
        assertTrue("climb while parked: ${o.e.climbM}", o.e.climbM < 5)
        assertTrue("shown speed while parked", g.engine.snapshot(true).speedKmh == 0f)
        assertTrue(o.e.status == Status.AUTO_PAUSED)
    }

    @Test fun badFirstFix() {
        val g = Gps(6); g.send(70.0, -60.0, 0f, 30f, 960.0); g.stop(15); g.ramp(0.0, 14.0, 10); g.cruise(300, 14.0)
        check(report(Out("bad first fix", g)))
    }

    @Test fun altitudeNoiseOnAFlatRoad() {
        val g = Gps(7, altSigma = 9.0); g.ramp(0.0, 16.0, 10); g.cruise(1800, 16.0)
        check(report(Out("flat road, noisy alt", g)), climbM = 30.0)
    }

    @Test fun ghatClimb() {
        val g = Gps(8); g.ramp(0.0, 10.0, 10); g.cruise(900, 10.0, rise = 0.5); g.cruise(600, 12.0, rise = -0.4); g.cruise(300, 10.0, rise = 0.4)
        check(report(Out("ghat, 570 m climb", g)), climbM = 60.0)
    }

    @Test fun oneSpeedGlitch() {
        val g = Gps(9); g.ramp(0.0, 12.0, 10); g.cruise(100, 12.0)
        g.t += 1000; g.x += 12 * sin(g.heading); g.y += 12 * cos(g.heading); g.trueM += 12; g.trueMovingMs += 1000
        g.send(g.x, g.y, 48f, 6f, 900.0)                                   // 173 km/h out of nowhere, once
        g.cruise(100, 12.0)
        check(report(Out("one speed glitch", g)))
    }

    @Test fun phoneWithoutDopplerSpeed() {
        val g = Gps(10, posSigma = 3.0, doppler = false); g.stop(10)
        repeat(6) { g.ramp(0.0, 12.0, 8); g.cruise(60, 12.0); g.ramp(12.0, 0.0, 6); g.stop(30) }
        check(report(Out("no speed from chip", g)), distPc = 5.0, movingPc = 8.0, topKmh = 9.0)
    }

    @Test fun creepingAwayFromASignalStillCounts() {
        val g = Gps(12); g.ramp(0.0, 12.0, 10); g.cruise(60, 12.0); g.stop(60); g.cruise(120, 1.6); g.ramp(1.6, 12.0, 8); g.cruise(60, 12.0)
        check(report(Out("creep after a signal", g)), distPc = 3.0, movingPc = 12.0)
    }

    @Test fun aStopOutOfSightIsNotRidingTime() {
        val g = Gps(13); g.ramp(0.0, 15.0, 10); g.cruise(120, 15.0); g.stop(20)
        g.silent = true; g.stop(600); g.silent = false                    // bike in a basement, then off again
        g.stop(10); g.ramp(0.0, 15.0, 10); g.cruise(120, 15.0)
        check(report(Out("10 min out of sight", g)))
    }

    @Test fun lostGpsNeverShowsAStaleSpeed() {
        val g = Gps(11); g.ramp(0.0, 20.0, 10); g.cruise(30, 20.0)
        assertTrue(g.engine.snapshot(true).speedKmh in 68f..78f)
        assertTrue("stale speed ${g.engine.snapshot(false).speedKmh}", g.engine.snapshot(false).speedKmh == 0f)
    }
}
