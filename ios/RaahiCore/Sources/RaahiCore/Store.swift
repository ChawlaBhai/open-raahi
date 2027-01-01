import Foundation

/// Everything lives in the app's own folder on the phone. No account, no server.
///
/// Files, with the same field names as the Android app:
///   rides.json   [{id,name,start,end,dist,moving,max,climb,trip,photo,bike}]
///   trips.json   [{id,name,note,created,pack:[{id,text,who,done,group}]}]
///   tracks/<id>.bin   big-endian: int count, then per point long t, double lat, double lon, float speed, float alt
///   prefs.json   rider, bike, autoPause, speedLines, activeTrip, room, device
///
/// Not thread safe: the app only touches it from the main thread.
public final class Store {
    public static let liveId = "_live"

    public let dir: URL
    public let trackDir: URL
    public let photoDir: URL
    public private(set) var rides: [Ride] = []
    public private(set) var trips: [Trip] = []
    private var prefs: [String: Any] = [:]
    private let fm = FileManager.default

    public init(dir: URL) {
        self.dir = dir
        trackDir = dir.appendingPathComponent("tracks", isDirectory: true)
        photoDir = dir.appendingPathComponent("photos", isDirectory: true)
        try? fm.createDirectory(at: trackDir, withIntermediateDirectories: true)
        try? fm.createDirectory(at: photoDir, withIntermediateDirectories: true)
        load()
    }

    // MARK: settings

    public var rider: String { get { prefs["rider"] as? String ?? "" } set { setPref("rider", newValue) } }
    public var bike: String { get { prefs["bike"] as? String ?? "" } set { setPref("bike", newValue) } }
    public var autoPause: Bool { get { prefs["autoPause"] as? Bool ?? true } set { setPref("autoPause", newValue) } }
    public var speedLines: Bool { get { prefs["speedLines"] as? Bool ?? true } set { setPref("speedLines", newValue) } }
    public var activeTrip: String? { get { prefs["activeTrip"] as? String } set { setPref("activeTrip", newValue) } }
    public var room: String { get { prefs["room"] as? String ?? "" } set { setPref("room", newValue) } }
    public var deviceId: String {
        if let d = prefs["device"] as? String, !d.isEmpty { return d }
        let d = Store.newId(); setPref("device", d); return d
    }

    private func setPref(_ key: String, _ value: Any?) {
        if let value = value { prefs[key] = value } else { prefs.removeValue(forKey: key) }
        if let d = try? JSONSerialization.data(withJSONObject: prefs, options: [.sortedKeys]) { writeSafe("prefs.json", d) }
    }

    // MARK: load and save

    private func readArray(_ name: String) -> [[String: Any]] {
        guard let d = try? Data(contentsOf: dir.appendingPathComponent(name)),
              let a = try? JSONSerialization.jsonObject(with: d) as? [[String: Any]] else { return [] }
        return a
    }

    private static func str(_ o: [String: Any], _ k: String) -> String { o[k] as? String ?? "" }
    private static func num(_ o: [String: Any], _ k: String) -> NSNumber? { o[k] as? NSNumber }
    private static func blankToNil(_ s: String) -> String? { s.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil : s }

    static func ride(from o: [String: Any]) -> Ride? {
        guard let id = o["id"] as? String, let name = o["name"] as? String, let start = num(o, "start"), let end = num(o, "end"),
              let dist = num(o, "dist"), let moving = num(o, "moving"), let maxV = num(o, "max") else { return nil }
        return Ride(id: id, name: name, startedAt: start.int64Value, endedAt: end.int64Value, distanceM: dist.doubleValue,
                    movingMs: moving.int64Value, maxKmh: maxV.floatValue, climbM: num(o, "climb")?.doubleValue ?? 0,
                    tripId: blankToNil(str(o, "trip")), photo: blankToNil(str(o, "photo")), bike: str(o, "bike"))
    }

    static func json(_ r: Ride) -> [String: Any] {
        ["id": r.id, "name": r.name, "start": NSNumber(value: r.startedAt), "end": NSNumber(value: r.endedAt), "dist": r.distanceM,
         "moving": NSNumber(value: r.movingMs), "max": Double(r.maxKmh), "climb": r.climbM,
         "trip": r.tripId ?? "", "photo": r.photo ?? "", "bike": r.bike]
    }

    static func trip(from o: [String: Any]) -> Trip? {
        guard let id = o["id"] as? String, let name = o["name"] as? String, let created = num(o, "created") else { return nil }
        var t = Trip(id: id, name: name, note: str(o, "note"), createdAt: created.int64Value)
        for p in o["pack"] as? [[String: Any]] ?? [] {
            guard let pid = p["id"] as? String, let text = p["text"] as? String else { continue }
            t.pack.append(PackItem(id: pid, text: text, who: str(p, "who"), done: p["done"] as? Bool ?? false, group: str(p, "group")))
        }
        return t
    }

    static func json(_ t: Trip) -> [String: Any] {
        ["id": t.id, "name": t.name, "note": t.note, "created": NSNumber(value: t.createdAt),
         "pack": t.pack.map { ["id": $0.id, "text": $0.text, "who": $0.who, "done": $0.done, "group": $0.group] as [String: Any] }]
    }

    private func load() {
        if let d = try? Data(contentsOf: dir.appendingPathComponent("prefs.json")),
           let o = try? JSONSerialization.jsonObject(with: d) as? [String: Any] { prefs = o }
        rides = readArray("rides.json").compactMap(Store.ride(from:))
        trips = readArray("trips.json").compactMap(Store.trip(from:))
    }

    public func save() {
        if let d = try? JSONSerialization.data(withJSONObject: rides.map(Store.json(_:))) { writeSafe("rides.json", d) }
        if let d = try? JSONSerialization.data(withJSONObject: trips.map(Store.json(_:))) { writeSafe("trips.json", d) }
    }

    private func writeSafe(_ name: String, _ data: Data) {
        try? data.write(to: dir.appendingPathComponent(name), options: .atomic)
    }

    // MARK: rides

    public func ride(_ id: String) -> Ride? { rides.first { $0.id == id } }

    public func add(_ r: Ride) { rides.append(r); save() }

    public func update(_ r: Ride) {
        guard let i = rides.firstIndex(where: { $0.id == r.id }) else { return }
        rides[i] = r; save()
    }

    public func delete(_ r: Ride) {
        rides.removeAll { $0.id == r.id }
        try? fm.removeItem(at: trackURL(r.id))
        if let p = photoURL(r) { try? fm.removeItem(at: p) }
        save()
    }

    public func totalKm() -> Double { rides.reduce(0) { $0 + $1.km } }
    public func ridesOf(_ tripId: String) -> [Ride] { rides.filter { $0.tripId == tripId }.sorted { $0.startedAt < $1.startedAt } }

    /// "Spiti loop  ·  Ride 2 of 5", the line under the ride name on the card.
    public func tripLine(for r: Ride) -> String? {
        guard let id = r.tripId, let t = trip(id) else { return nil }
        let all = ridesOf(id)
        return "\(t.name)  ·  Ride \((all.firstIndex { $0.id == r.id } ?? -1) + 1) of \(all.count)"
    }

    // MARK: photos

    public func photoURL(_ r: Ride) -> URL? { r.photo.map { photoDir.appendingPathComponent(($0 as NSString).lastPathComponent) } }

    /// Stores JPEG data as the ride's photo, replacing the old one. Returns the updated ride.
    @discardableResult public func setPhoto(_ data: Data, for ride: Ride, now: Int64 = Fmt.nowMs()) -> Ride? {
        guard var r = self.ride(ride.id) else { return nil }
        let name = "\(r.id)_\(now).jpg"
        do { try data.write(to: photoDir.appendingPathComponent(name), options: .atomic) } catch { return nil }
        if let old = photoURL(r), old.lastPathComponent != name { try? fm.removeItem(at: old) }
        r.photo = name
        update(r)
        return r
    }

    // MARK: trips

    public func trip(_ id: String) -> Trip? { trips.first { $0.id == id } }

    public func add(_ t: Trip) { trips.append(t); save() }

    public func update(_ t: Trip) {
        guard let i = trips.firstIndex(where: { $0.id == t.id }) else { return }
        trips[i] = t; save()
    }

    /// Rides stay, the trip goes.
    public func delete(_ t: Trip) {
        for i in rides.indices where rides[i].tripId == t.id { rides[i].tripId = nil }
        if activeTrip == t.id { activeTrip = nil }
        trips.removeAll { $0.id == t.id }
        save()
    }

    // MARK: tracks

    public func trackURL(_ id: String) -> URL { trackDir.appendingPathComponent("\(id).bin") }

    public func saveTrack(_ id: String, _ pts: [Fix]) {
        try? TrackCodec.encode(pts).write(to: trackURL(id), options: .atomic)
    }

    public func track(_ id: String) -> [Fix] {
        guard let d = try? Data(contentsOf: trackURL(id)) else { return [] }
        return TrackCodec.decode(d)
    }

    // MARK: ending and recovering a ride

    public enum Finish: Equatable { case saved(Ride), tooShort }

    /// Closes a ride. Under 50 metres nothing is kept.
    public func finish(_ e: RideEngine, now: Int64, tz: TimeZone = .current) -> Finish {
        defer { saveTrack(Store.liveId, []) }
        guard e.distanceM >= 50 else { return .tooShort }
        let r = Ride(id: Store.newId(), name: Fmt.defaultName(e.startedAt, tz: tz), startedAt: e.startedAt, endedAt: now,
                     distanceM: e.distanceM, movingMs: e.movingMs, maxKmh: e.maxMps * 3.6, climbM: e.climbM,
                     tripId: activeTrip, photo: nil, bike: bike)
        saveTrack(r.id, e.track)
        add(r)
        return .saved(r)
    }

    /// Writes the ride so far to disk, so a dead battery doesn't take the ride with it.
    public func checkpoint(_ e: RideEngine) { saveTrack(Store.liveId, e.track) }

    /// A ride that was cut off (battery died, app killed) is rebuilt from its last checkpoint.
    @discardableResult public func recover(tz: TimeZone = .current) -> Ride? {
        let pts = track(Store.liveId)
        if pts.count < 10 { return nil }
        let e = RideEngine(autoPause: false)
        e.start(pts[0].t)
        for var p in pts { p.acc = 5; e.onFix(p) }
        var out: Ride?
        if e.distanceM >= 50 {
            let r = Ride(id: Store.newId(), name: Fmt.defaultName(e.startedAt, tz: tz) + " (recovered)", startedAt: e.startedAt,
                         endedAt: pts[pts.count - 1].t, distanceM: e.distanceM, movingMs: e.movingMs, maxKmh: e.maxMps * 3.6,
                         climbM: e.climbM, tripId: activeTrip, photo: nil, bike: bike)
            saveTrack(r.id, e.track)
            add(r)
            out = r
        }
        saveTrack(Store.liveId, [])
        return out
    }

    public static func newId() -> String { String(UUID().uuidString.lowercased().prefix(12)) }
}

/// The track file format, byte for byte what Java's DataOutputStream writes on Android.
public enum TrackCodec {
    static let pointSize = 8 + 8 + 8 + 4 + 4

    public static func encode(_ pts: [Fix]) -> Data {
        var d = Data(capacity: 4 + pts.count * pointSize)
        func put<T: FixedWidthInteger>(_ v: T) { withUnsafeBytes(of: v.bigEndian) { d.append(contentsOf: $0) } }
        put(Int32(pts.count))
        for p in pts {
            put(p.t); put(p.lat.bitPattern); put(p.lon.bitPattern); put(p.speed.bitPattern); put(Float(p.alt).bitPattern)
        }
        return d
    }

    public static func decode(_ d: Data) -> [Fix] {
        let b = [UInt8](d)
        var i = 0
        func get<T: FixedWidthInteger>(_ type: T.Type) -> T? {
            let n = MemoryLayout<T>.size
            guard i + n <= b.count else { return nil }
            var v: T = 0
            for k in 0..<n { v = (v << 8) | T(truncatingIfNeeded: b[i + k]) }
            i += n
            return v
        }
        guard let n = get(Int32.self), n >= 0, b.count >= 4 + Int(n) * pointSize else { return [] }
        var out: [Fix] = []
        out.reserveCapacity(Int(n))
        for _ in 0..<Int(n) {
            guard let t = get(Int64.self), let la = get(UInt64.self), let lo = get(UInt64.self),
                  let sp = get(UInt32.self), let al = get(UInt32.self) else { return [] }
            out.append(Fix(t: t, lat: Double(bitPattern: la), lon: Double(bitPattern: lo), speed: Float(bitPattern: sp),
                           acc: 0, alt: Double(Float(bitPattern: al))))
        }
        return out
    }
}
