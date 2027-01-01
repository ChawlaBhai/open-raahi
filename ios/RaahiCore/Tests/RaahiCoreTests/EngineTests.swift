import Foundation
import Testing
@testable import RaahiCore

/// Straight north at a steady speed: one fix a second. Returns the last time and latitude.
@discardableResult
func ride(_ e: RideEngine, _ t0: Int64, _ secs: Int, _ mps: Float, _ lat0: Double, alt: Double = 900) -> (Int64, Double) {
    var lat = lat0, t = t0
    for _ in 0..<secs { t += 1000; lat += Double(mps) / 111_320.0; e.onFix(Fix(t: t, lat: lat, lon: 77.0, speed: mps, acc: 5, alt: alt)) }
    return (t, lat)
}

func near(_ a: Double, _ b: Double, _ tol: Double) -> Bool { abs(a - b) <= tol }

// The five tests from the Android EngineTest.kt, same numbers.
@Suite struct EnginePortedTests {
    @Test func distanceAndSpeed() {
        let e = RideEngine(); e.start(0)
        ride(e, 0, 601, 20, 12.0)                              // 20 m/s = 72 km/h for 10 minutes
        #expect(near(e.distanceM, 12_000, 150))
        #expect(near(Double(e.maxMps * 3.6), 72, 0.5))
        #expect(near(Double(e.snapshot(gpsOk: true).avgKmh), 72, 1.5))
    }

    @Test func autoPauseStopsTheClockAndResumes() {
        let e = RideEngine(); e.start(0)
        var (t, lat) = ride(e, 0, 60, 15, 12.0)
        let movingBefore = e.movingMs, distBefore = e.distanceM
        for i in 0..<120 { t += 1000; e.onFix(Fix(t: t, lat: lat + Double(i % 2) * 0.000005, lon: 77.0, speed: 0.1, acc: 6, alt: 900)) }   // two minutes at a signal, GPS drifting
        #expect(e.status == .autoPaused)
        #expect(near(e.distanceM, distBefore, 5))
        #expect(e.movingMs - movingBefore < 2000)
        (t, lat) = ride(e, t, 30, 15, lat)
        #expect(e.status == .riding)
        #expect(e.distanceM > distBefore + 350)
    }

    @Test func gpsJumpIsIgnored() {
        let e = RideEngine(); e.start(0)
        let (t, lat) = ride(e, 0, 30, 10, 12.0)
        let d = e.distanceM
        e.onFix(Fix(t: t + 1000, lat: lat + 0.5, lon: 77.0, speed: 10, acc: 5, alt: 900))       // 55 km in one second
        #expect(near(e.distanceM, d, 0.1))
        e.onFix(Fix(t: t + 1000, lat: lat, lon: 77.0, speed: 10, acc: 80, alt: 900))            // junk accuracy
        #expect(near(e.distanceM, d, 0.1))
    }

    @Test func manualPauseIgnoresMovement() {
        let e = RideEngine(); e.start(0)
        let (t, lat) = ride(e, 0, 30, 10, 12.0)
        e.pause(); let d = e.distanceM
        let (t2, lat2) = ride(e, t, 60, 10, lat)                                                // bike on a truck
        #expect(near(e.distanceM, d, 0.1))
        e.resume(); ride(e, t2, 10, 10, lat2)
        #expect(near(e.distanceM, d + 90, 15))                                                  // no jump across the paused stretch
    }

    @Test func autoPauseOff() {
        let e = RideEngine(autoPause: false); e.start(0)
        var t: Int64 = 0
        for _ in 0..<60 { t += 1000; e.onFix(Fix(t: t, lat: 12.0, lon: 77.0, speed: 0, acc: 5, alt: 900)) }
        #expect(e.status == .riding)
    }
}

@Suite struct EngineMoreTests {
    @Test func nothingCountsBeforeStart() {
        let e = RideEngine()
        ride(e, 0, 30, 10, 12.0)
        #expect(e.status == .idle)
        #expect(e.distanceM == 0)
        #expect(e.track.isEmpty)
        let s = e.snapshot(gpsOk: false)
        #expect(s.status == .idle && s.avgKmh == 0 && s.lat == 0 && s.points == 0)
    }

    @Test func climbCountsOnlyRealGain() {
        let e = RideEngine(); e.start(0)
        var t: Int64 = 0, lat = 12.0
        // up 100 m over 100 s, then down 100 m: only the way up is climb
        for i in 0..<100 { t += 1000; lat += 10.0 / 111_320.0; e.onFix(Fix(t: t, lat: lat, lon: 77, speed: 10, acc: 5, alt: 900 + Double(i))) }
        let up = e.climbM
        #expect(up > 85 && up <= 100)
        for i in 0..<100 { t += 1000; lat += 10.0 / 111_320.0; e.onFix(Fix(t: t, lat: lat, lon: 77, speed: 10, acc: 5, alt: 999 - Double(i))) }
        #expect(e.climbM == up)
    }

    @Test func altitudeJitterIsNotClimb() {
        let e = RideEngine(); e.start(0)
        var t: Int64 = 0, lat = 12.0
        for i in 0..<200 { t += 1000; lat += 10.0 / 111_320.0; e.onFix(Fix(t: t, lat: lat, lon: 77, speed: 10, acc: 5, alt: 900 + Double(i % 2) * 3)) }
        #expect(e.climbM == 0)
    }

    @Test func aLongGapAddsAtMostTwentySeconds() {
        let e = RideEngine(); e.start(0)
        let (t, lat) = ride(e, 0, 10, 10, 12.0)
        let before = e.movingMs
        // a tunnel: next fix five minutes later, 3 km on
        e.onFix(Fix(t: t + 300_000, lat: lat + 3000.0 / 111_320.0, lon: 77, speed: 10, acc: 5, alt: 900))
        #expect(e.movingMs - before == RideEngine.gapMs)
        #expect(e.distanceM > 3000)
    }

    @Test func missingSpeedIsDerivedFromDistance() {
        let e2 = RideEngine(); e2.start(0)
        var t: Int64 = 0, lat = 12.0
        for _ in 0..<60 { t += 1000; lat += 20.0 / 111_320.0; e2.onFix(Fix(t: t, lat: lat, lon: 77, speed: -1, acc: 5, alt: 900)) }
        #expect(near(e2.distanceM, 59 * 20, 15))
        #expect(near(Double(e2.maxMps), 20, 0.5))
    }

    @Test func poorAccuracyDoesNotSetTopSpeed() {
        let e = RideEngine(); e.start(0)
        var t: Int64 = 0, lat = 12.0
        for _ in 0..<20 { t += 1000; lat += 30.0 / 111_320.0; e.onFix(Fix(t: t, lat: lat, lon: 77, speed: 30, acc: 30, alt: 900)) }
        #expect(e.distanceM > 400)
        #expect(e.maxMps == 0)
    }

    @Test func manualResumeFromAutoPause() {
        let e = RideEngine(); e.start(0)
        var (t, lat) = ride(e, 0, 30, 15, 12.0)
        for _ in 0..<20 { t += 1000; e.onFix(Fix(t: t, lat: lat, lon: 77, speed: 0, acc: 5, alt: 900)) }
        #expect(e.status == .autoPaused)
        #expect(e.speedMps == 0)
        e.resume()
        #expect(e.status == .riding)
        e.pause()
        #expect(e.status == .paused)
        (t, lat) = ride(e, t, 5, 15, lat)
        #expect(e.status == .paused)
    }

    @Test func haversineKnownDistance() {
        // one degree of latitude is about 111.2 km
        #expect(near(RideEngine.haversine(12, 77, 13, 77), 111_195, 100))
        #expect(RideEngine.haversine(12, 77, 12, 77) == 0)
    }

    @Test func kotlinStyleIntNeverTraps() {
        #expect(kInt(Float.nan) == 0)
        #expect(kInt(Double.infinity) == Int.max)
        #expect(kInt(-Double.infinity) == Int.min)
        #expect(kInt(71.99) == 71)
        #expect(kInt(Float(-3.7)) == -3)
    }
}

@Suite struct GeoTests {
    @Test func projectKeepsShapeInsideTheBox() {
        let pts = [Fix(t: 0, lat: 12.0, lon: 77.0, speed: 0, acc: 0, alt: 0), Fix(t: 1, lat: 12.1, lon: 77.0, speed: 0, acc: 0, alt: 0),
                   Fix(t: 2, lat: 12.1, lon: 77.05, speed: 0, acc: 0, alt: 0)]
        let xy = Geo.project(pts, w: 200, h: 100, pad: 10)
        #expect(xy.count == 6)
        for i in stride(from: 0, to: xy.count, by: 2) {
            #expect(xy[i] >= 10 - 1e-9 && xy[i] <= 190 + 1e-9)
            #expect(xy[i + 1] >= 10 - 1e-9 && xy[i + 1] <= 90 + 1e-9)
        }
        #expect(xy[1] > xy[3])                 // north is up: the first point is lower on screen
        #expect(near(xy[0], xy[2], 1e-9))      // same longitude, same x
        #expect(xy[4] > xy[2])                 // east is right
        #expect(Geo.project([pts[0]], w: 10, h: 10, pad: 1).isEmpty)
    }

    @Test func thinKeepsEndsAndCapsTheCount() {
        let pts = (0..<5000).map { Fix(t: Int64($0), lat: 12 + Double($0) * 1e-5, lon: 77, speed: 0, acc: 0, alt: 0) }
        let t = Geo.thin(pts)
        #expect(t.count <= 420 && t.count >= 400)
        #expect(t.first == pts.first && t.last == pts.last)
        #expect(Geo.thin(Array(pts.prefix(100))).count == 100)
        #expect(Geo.thumb(pts).count <= 80)
    }

    @Test func bearings() {
        let a = Fix(t: 0, lat: 12, lon: 77, speed: 0, acc: 0, alt: 0)
        #expect(near(Geo.bearing(a, Fix(t: 0, lat: 13, lon: 77, speed: 0, acc: 0, alt: 0)), 0, 0.01))
        #expect(near(Geo.bearing(a, Fix(t: 0, lat: 12, lon: 78, speed: 0, acc: 0, alt: 0)), 90, 0.2))
        #expect(near(Geo.bearing(a, Fix(t: 0, lat: 11, lon: 77, speed: 0, acc: 0, alt: 0)), 180, 0.01))
        #expect(near(Geo.bearing(a, Fix(t: 0, lat: 12, lon: 76, speed: 0, acc: 0, alt: 0)), 270, 0.2))
    }
}
