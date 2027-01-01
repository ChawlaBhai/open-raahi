import Foundation

/// How numbers, times and dates are written. Same output as the Android `Fmt` object.
public enum Fmt {
    private static let posix = Locale(identifier: "en_US_POSIX")

    public static func dur(_ ms: Int64) -> String {
        let s = ms / 1000, h = s / 3600, m = (s % 3600) / 60
        return h > 0 ? String(format: "%lldh %02lldm", locale: posix, h, m) : String(format: "%lldm %02llds", locale: posix, m, s % 60)
    }

    public static func clock(_ ms: Int64) -> String {
        let s = ms / 1000
        return String(format: "%lld:%02lld:%02lld", locale: posix, s / 3600, (s % 3600) / 60, s % 60)
    }

    public static func km(_ m: Double) -> String {
        m < 100_000 ? String(format: "%.1f", locale: posix, m / 1000) : String(format: "%.0f", locale: posix, m / 1000)
    }

    /// 12345 -> "12,345".
    public static func grouped(_ n: Int) -> String {
        let digits = Array(String(abs(n)))
        var out = ""
        for (i, c) in digits.enumerated() {
            if i > 0 && (digits.count - i) % 3 == 0 { out.append(",") }
            out.append(c)
        }
        return n < 0 ? "-" + out : out
    }

    public static func away(metres: Int) -> String {
        metres < 1000 ? "\(metres) m away" : String(format: "%.1f km away", locale: posix, Double(metres) / 1000)
    }

    private static func formatter(_ pattern: String, _ tz: TimeZone) -> DateFormatter {
        let f = DateFormatter()
        f.locale = posix; f.calendar = Calendar(identifier: .gregorian); f.timeZone = tz; f.dateFormat = pattern
        return f
    }

    private static func at(_ t: Int64) -> Date { Date(timeIntervalSince1970: Double(t) / 1000) }

    public static func date(_ t: Int64, tz: TimeZone = .current) -> String { formatter("d MMM yyyy", tz).string(from: at(t)) }
    public static func day(_ t: Int64, tz: TimeZone = .current) -> String { formatter("EEE, d MMM", tz).string(from: at(t)) }
    public static func time(_ t: Int64, tz: TimeZone = .current) -> String { formatter("h:mm a", tz).string(from: at(t)) }

    public static func hour(_ t: Int64, tz: TimeZone = .current) -> Int {
        var c = Calendar(identifier: .gregorian); c.timeZone = tz
        return c.component(.hour, from: at(t))
    }

    public static func nowMs() -> Int64 { Int64(Date().timeIntervalSince1970 * 1000) }

    /// "Morning ride", "Afternoon ride", "Evening ride" or "Night ride", by the hour the ride began.
    public static func defaultName(_ t: Int64, tz: TimeZone = .current) -> String {
        let part: String
        switch hour(t, tz: tz) {
        case 4...10: part = "Morning"
        case 11...15: part = "Afternoon"
        case 16...18: part = "Evening"
        default: part = "Night"
        }
        return "\(part) ride"
    }
}
