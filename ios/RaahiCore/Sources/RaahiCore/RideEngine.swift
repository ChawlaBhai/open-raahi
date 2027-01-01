import Foundation

/// One GPS reading. Speed in metres per second, or negative when the phone gave none.
/// `t` is milliseconds since 1970, the same clock the Android app uses.
public struct Fix: Equatable, Sendable {
    public var t: Int64
    public var lat: Double
    public var lon: Double
    public var speed: Float
    public var acc: Float
    public var alt: Double

    public init(t: Int64, lat: Double, lon: Double, speed: Float, acc: Float, alt: Double) {
        self.t = t; self.lat = lat; self.lon = lon; self.speed = speed; self.acc = acc; self.alt = alt
    }
}

public enum Status: String, Sendable { case idle, riding, autoPaused, paused }

public struct Snapshot: Equatable, Sendable {
    public var status: Status = .idle
    public var startedAt: Int64 = 0
    public var distanceM: Double = 0
    public var movingMs: Int64 = 0
    public var speedKmh: Float = 0
    public var maxKmh: Float = 0
    public var climbM: Double = 0
    public var points: Int = 0
    public var gpsOk: Bool = false
    public var lat: Double = 0
    public var lon: Double = 0

    public init() {}

    public init(status: Status, startedAt: Int64, distanceM: Double, movingMs: Int64, speedKmh: Float, maxKmh: Float,
                climbM: Double, points: Int, gpsOk: Bool, lat: Double, lon: Double) {
        self.status = status; self.startedAt = startedAt; self.distanceM = distanceM; self.movingMs = movingMs
        self.speedKmh = speedKmh; self.maxKmh = maxKmh; self.climbM = climbM; self.points = points
        self.gpsOk = gpsOk; self.lat = lat; self.lon = lon
    }

    public var avgKmh: Float { movingMs < 1000 ? 0 : Float(distanceM / (Double(movingMs) / 1000.0) * 3.6) }
}

/// Turns raw GPS fixes into a ride: distance, moving time, top speed, climb,
/// and auto pause when the bike stands still. No UIKit, no CoreLocation, so it is unit tested.
public final class RideEngine {
    public static let maxAcc: Float = 35
    public static let maxMps: Float = 83          // about 300 km/h
    public static let stillMps: Float = 0.9       // under ~3 km/h counts as standing
    public static let resumeMps: Float = 1.9      // ~7 km/h to wake up again
    public static let stillMs: Int64 = 8_000
    public static let gapMs: Int64 = 20_000
    public static let climbStep: Double = 4.0

    public private(set) var status: Status = .idle
    public private(set) var startedAt: Int64 = 0
    public private(set) var distanceM: Double = 0
    public private(set) var movingMs: Int64 = 0
    public private(set) var maxMps: Float = 0
    public private(set) var climbM: Double = 0
    public private(set) var speedMps: Float = 0
    public private(set) var track: [Fix] = []

    private let autoPause: Bool
    private var last: Fix?
    private var stillSince: Int64 = 0
    private var movingFixes = 0
    private var altRef = Double.nan

    public init(autoPause: Bool = true) { self.autoPause = autoPause }

    public func start(_ now: Int64) { if status == .idle { status = .riding; startedAt = now } }

    public func pause() {
        if status == .riding || status == .autoPaused { status = .paused; last = nil; speedMps = 0 }
    }

    public func resume() {
        if status == .paused || status == .autoPaused { status = .riding; stillSince = 0; last = nil }
    }

    public func onFix(_ f: Fix) {
        if status == .idle || status == .paused { return }
        if f.acc > RideEngine.maxAcc { return }
        guard let p = last else { last = f; track.append(f); speedMps = max(f.speed, 0); return }
        let dt = f.t - p.t
        if dt <= 0 { return }
        let d = RideEngine.haversine(p.lat, p.lon, f.lat, f.lon)
        let derived = Float(d / (Double(dt) / 1000.0))
        if derived > RideEngine.maxMps { return }               // GPS jump, not a superbike
        let v = f.speed >= 0 ? f.speed : derived
        speedMps = v

        if status == .autoPaused {
            if v > RideEngine.resumeMps {
                movingFixes += 1
                if movingFixes >= 2 { status = .riding; stillSince = 0; movingFixes = 0; last = f; track.append(f) }
            } else { movingFixes = 0 }
            if status == .autoPaused { var held = f; held.lat = p.lat; held.lon = p.lon; last = held }   // hold position, keep the clock
            return
        }

        let moved = v > RideEngine.stillMps && d > Double(f.acc) * 0.15
        if moved {
            distanceM += d
            movingMs += min(dt, RideEngine.gapMs)
            if v > maxMps && f.acc <= 20 { maxMps = v }
            if !f.alt.isNaN && f.alt != 0.0 {
                if altRef.isNaN { altRef = f.alt }
                let up = f.alt - altRef
                if up > RideEngine.climbStep { climbM += up; altRef = f.alt } else if up < -RideEngine.climbStep { altRef = f.alt }
            }
            track.append(f); last = f; stillSince = 0
        } else {
            if stillSince == 0 { stillSince = f.t }
            if autoPause && f.t - stillSince >= RideEngine.stillMs { status = .autoPaused; movingFixes = 0; speedMps = 0 }
            var held = f; held.lat = p.lat; held.lon = p.lon; last = held
        }
    }

    public func snapshot(gpsOk: Bool) -> Snapshot {
        Snapshot(status: status, startedAt: startedAt, distanceM: distanceM, movingMs: movingMs,
                 speedKmh: speedMps * 3.6, maxKmh: maxMps * 3.6, climbM: climbM, points: track.count, gpsOk: gpsOk,
                 lat: track.last?.lat ?? 0, lon: track.last?.lon ?? 0)
    }

    public static func haversine(_ lat1: Double, _ lon1: Double, _ lat2: Double, _ lon2: Double) -> Double {
        let r = 6_371_000.0
        let dLat = Geo.rad(lat2 - lat1), dLon = Geo.rad(lon2 - lon1)
        let a = pow(sin(dLat / 2), 2) + cos(Geo.rad(lat1)) * cos(Geo.rad(lat2)) * pow(sin(dLon / 2), 2)
        return 2 * r * asin(sqrt(a))
    }
}

public enum Geo {
    public static func rad(_ deg: Double) -> Double { deg * .pi / 180 }
    public static func deg(_ rad: Double) -> Double { rad * 180 / .pi }

    /// Compass heading from a to b, 0..360.
    public static func bearing(_ a: Fix, _ b: Fix) -> Double {
        let la1 = rad(a.lat), la2 = rad(b.lat), dl = rad(b.lon - a.lon)
        let y = sin(dl) * cos(la2), x = cos(la1) * sin(la2) - sin(la1) * cos(la2) * cos(dl)
        return (deg(atan2(y, x)) + 360).truncatingRemainder(dividingBy: 360)
    }

    /// Fits a GPS track into a box, keeping its true shape. Returns x,y pairs, y down.
    public static func project(_ pts: [Fix], w: Double, h: Double, pad: Double) -> [Double] {
        if pts.count < 2 { return [] }
        var minLat = pts[0].lat, maxLat = pts[0].lat, minLon = pts[0].lon, maxLon = pts[0].lon
        for p in pts { minLat = min(minLat, p.lat); maxLat = max(maxLat, p.lat); minLon = min(minLon, p.lon); maxLon = max(maxLon, p.lon) }
        let k = cos(rad((minLat + maxLat) / 2))
        let gw = max((maxLon - minLon) * k, 1e-6), gh = max(maxLat - minLat, 1e-6)
        let s = min((w - 2 * pad) / gw, (h - 2 * pad) / gh)
        let ox = (w - gw * s) / 2, oy = (h - gh * s) / 2
        var out = [Double](repeating: 0, count: pts.count * 2)
        for (i, p) in pts.enumerated() {
            out[i * 2] = ox + (p.lon - minLon) * k * s
            out[i * 2 + 1] = h - oy - (p.lat - minLat) * s
        }
        return out
    }

    /// Keep the live trace light: at most ~400 points on screen.
    public static func thin(_ t: [Fix], target: Int = 400) -> [Fix] {
        let step = max(t.count / target, 1)
        if step == 1 { return t }
        var out: [Fix] = []
        out.reserveCapacity(t.count / step + 2)
        for (i, f) in t.enumerated() where i % step == 0 || i == t.count - 1 { out.append(f) }
        return out
    }

    /// The tiny route thumbnail in a ride row: thin to ~400, then every n-th so about 60 remain.
    public static func thumb(_ t: [Fix]) -> [Fix] {
        let a = thin(t)
        let step = max(a.count / 60, 1)
        return a.enumerated().filter { $0.offset % step == 0 }.map { $0.element }
    }
}

/// Kotlin's `toInt()` on a float: truncates, never traps on NaN or infinity.
public func kInt(_ v: Double) -> Int {
    if v.isNaN { return 0 }
    if v >= Double(Int.max) { return Int.max }
    if v <= Double(Int.min) { return Int.min }
    return Int(v)
}
public func kInt(_ v: Float) -> Int { kInt(Double(v)) }
