import Foundation

/// A ride as a GPX 1.1 track, for anyone who wants it in another app.
public enum GPX {
    static func esc(_ s: String) -> String {
        s.replacingOccurrences(of: "&", with: "&amp;").replacingOccurrences(of: "<", with: "&lt;")
            .replacingOccurrences(of: ">", with: "&gt;").replacingOccurrences(of: "\"", with: "&quot;")
    }

    static func iso(_ t: Int64) -> String {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX"); f.calendar = Calendar(identifier: .gregorian)
        f.timeZone = TimeZone(secondsFromGMT: 0); f.dateFormat = "yyyy-MM-dd'T'HH:mm:ss'Z'"
        return f.string(from: Date(timeIntervalSince1970: Double(t) / 1000))
    }

    public static func export(name: String, startedAt: Int64, points: [Fix]) -> String {
        let posix = Locale(identifier: "en_US_POSIX")
        var s = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
        s += "<gpx version=\"1.1\" creator=\"Raahi\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n"
        s += "  <metadata><name>\(esc(name))</name><time>\(iso(startedAt))</time></metadata>\n"
        s += "  <trk>\n    <name>\(esc(name))</name>\n    <type>motorcycling</type>\n    <trkseg>\n"
        for p in points {
            s += String(format: "      <trkpt lat=\"%.7f\" lon=\"%.7f\">", locale: posix, p.lat, p.lon)
            if !p.alt.isNaN && p.alt != 0 { s += String(format: "<ele>%.1f</ele>", locale: posix, p.alt) }
            s += "<time>\(iso(p.t))</time></trkpt>\n"
        }
        s += "    </trkseg>\n  </trk>\n</gpx>\n"
        return s
    }

    public static func export(_ ride: Ride, points: [Fix]) -> String { export(name: ride.name, startedAt: ride.startedAt, points: points) }

    /// A file name that is safe on any phone: "raahi-morning-ride-<id>.gpx".
    public static func fileName(_ ride: Ride) -> String {
        let slug = ride.name.lowercased().map { $0.isASCII && ($0.isLetter || $0.isNumber) ? $0 : "-" }
        let clean = String(slug).split(separator: "-").joined(separator: "-")
        return "raahi-\(clean.isEmpty ? "ride" : String(clean.prefix(40)))-\(ride.id).gpx"
    }
}
