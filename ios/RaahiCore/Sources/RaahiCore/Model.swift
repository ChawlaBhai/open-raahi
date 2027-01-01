import Foundation

public struct Ride: Identifiable, Equatable, Sendable {
    public let id: String
    public var name: String
    public let startedAt: Int64
    public let endedAt: Int64
    public let distanceM: Double
    public let movingMs: Int64
    public let maxKmh: Float
    public let climbM: Double
    public var tripId: String?
    /// File name of the photo inside the store's `photos` folder. (Android keeps a full path;
    /// on iOS the app's folder moves between installs, so only the name is stored.)
    public var photo: String?
    public var bike: String

    public init(id: String, name: String, startedAt: Int64, endedAt: Int64, distanceM: Double, movingMs: Int64,
                maxKmh: Float, climbM: Double, tripId: String? = nil, photo: String? = nil, bike: String = "") {
        self.id = id; self.name = name; self.startedAt = startedAt; self.endedAt = endedAt; self.distanceM = distanceM
        self.movingMs = movingMs; self.maxKmh = maxKmh; self.climbM = climbM; self.tripId = tripId; self.photo = photo; self.bike = bike
    }

    public var km: Double { distanceM / 1000.0 }
    public var avgKmh: Float { movingMs < 1000 ? 0 : Float(distanceM / (Double(movingMs) / 1000.0) * 3.6) }
    public var stoppedMs: Int64 { max(endedAt - startedAt - movingMs, 0) }

    /// The line of text that goes out next to the shared card.
    public var shareText: String { "\(name): \(Fmt.km(distanceM)) km in \(Fmt.dur(movingMs)), top \(kInt(maxKmh)) km/h." }
}

public struct PackItem: Identifiable, Equatable, Sendable {
    public let id: String
    public var text: String
    public var who: String
    public var done: Bool
    public var group: String

    public init(id: String, text: String, who: String = "", done: Bool = false, group: String = "") {
        self.id = id; self.text = text; self.who = who; self.done = done; self.group = group
    }
}

public struct Trip: Identifiable, Equatable, Sendable {
    public let id: String
    public var name: String
    public var note: String
    public let createdAt: Int64
    public var pack: [PackItem]

    public init(id: String, name: String, note: String = "", createdAt: Int64, pack: [PackItem] = []) {
        self.id = id; self.name = name; self.note = note; self.createdAt = createdAt; self.pack = pack
    }

    public var packedCount: Int { pack.filter { $0.done }.count }

    /// The packing list as plain text for the group chat, grouped by who brings what.
    public var packText: String {
        var order: [String] = []
        var groups: [String: [PackItem]] = [:]
        for p in pack {
            let w = p.who.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "Everyone" : p.who
            if groups[w] == nil { order.append(w) }
            groups[w, default: []].append(p)
        }
        var s = "\(name): who brings what\n"
        for w in order {
            s += "\n\(w)\n"
            for p in groups[w] ?? [] { s += (p.done ? "  [x] " : "  [ ] ") + p.text + "\n" }
        }
        return s.trimmingCharacters(in: .whitespacesAndNewlines)
    }
}

public struct TripDay: Identifiable, Equatable, Sendable {
    public let day: String
    public let rides: [Ride]
    public var id: String { day }
    public var km: Double { rides.reduce(0) { $0 + $1.km } }

    /// Rides grouped by calendar day, in the order they were ridden.
    public static func days(_ rides: [Ride], tz: TimeZone = .current) -> [TripDay] {
        var order: [String] = []
        var groups: [String: [Ride]] = [:]
        for r in rides {
            let d = Fmt.day(r.startedAt, tz: tz)
            if groups[d] == nil { order.append(d) }
            groups[d, default: []].append(r)
        }
        return order.map { TripDay(day: $0, rides: groups[$0] ?? []) }
    }
}
