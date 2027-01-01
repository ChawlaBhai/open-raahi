import Foundation

/// Every line the app says. Dry, never preachy, never a lecture.
/// Word for word the same as the Android app's `Lines.kt`.
public enum Lines {
    public static func greeting(_ name: String, hour: Int) -> String {
        let n = name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "rider" : name
        switch hour {
        case 4...6: return "Up before the traffic, \(n). Respect."
        case 7...10: return "Morning, \(n). Roads are still half asleep."
        case 11...15: return "Helmet on, \(n). Sun's out, visor down."
        case 16...18: return "Golden hour, \(n). The bike looks its best now."
        case 19...22: return "Night ride, \(n)? High beam is not a personality."
        default: return "Late one, \(n). The dogs own the road at this hour."
        }
    }

    public static let taglines = [
        "Four wheels move the body. Two move the soul.",
        "The road doesn't ask your designation.",
        "Nobody ever took a photo of their commute by cab.",
        "Chai tastes better 80 km from home.",
        "Kilometres are the only currency that matters here.",
        "Sunday is not a day. It's a route.",
    ]

    public static func rank(_ km: Double) -> String {
        if km < 50 { return "Fresh tyres" }
        if km < 300 { return "Weekend rider" }
        if km < 1000 { return "Chai stop regular" }
        if km < 3000 { return "Highway regular" }
        if km < 8000 { return "Saddle-sore veteran" }
        if km < 20000 { return "Iron butt" }
        return "Raahi"
    }

    static let rankSteps: [(Double, String)] = [
        (50.0, "Weekend rider"), (300.0, "Chai stop regular"), (1000.0, "Highway regular"),
        (3000.0, "Saddle-sore veteran"), (8000.0, "Iron butt"), (20000.0, "Raahi"),
    ]

    /// The next rank and how many kilometres are left to it, or nil at the top.
    public static func nextRank(_ km: Double) -> (name: String, left: Double)? {
        guard let step = rankSteps.first(where: { km < $0.0 }) else { return nil }
        return (step.1, step.0 - km)
    }

    /// Both lines that can be said at a speed. Empty under 100.
    public static func speedOptions(_ kmh: Int) -> [String] {
        if kmh >= 140 { return ["\(kmh). Your guardian angel just filed for overtime.", "\(kmh). The ambulance does 90. Just saying."] }
        if kmh >= 120 { return ["\(kmh). The speedo is not a leaderboard.", "\(kmh). Nobody at the next signal is handing out trophies."] }
        if kmh >= 100 { return ["Triple digits. The view was nicer at 80.", "\(kmh). Cows don't use indicators, remember."] }
        return []
    }

    /// Said once when the speed crosses a mark. Mocking, never ordering.
    public static func speed(_ kmh: Int) -> String? { speedOptions(kmh).randomElement() }
    public static let speedMarks = [100, 120, 140]

    public static let autoPaused = ["Standing still. Clock's on hold.", "Chai break detected.", "Signal, chai or photo? Paused either way."]
    public static let resumed = ["Rolling again.", "Back on it.", "And we're moving."]

    public static func verdict(km: Double, maxKmh: Float, movingMin: Int64) -> String {
        if maxKmh >= 130 { return "Top speed \(kInt(maxKmh)). Fast is fun. Home is better." }
        if km >= 500 { return "\(kInt(km)) km in one go. Your back has filed a complaint." }
        if km >= 200 { return "\(kInt(km)) km. That's a proper ride, not an errand." }
        if km >= 60 { return "\(kInt(km)) km. A decent excuse to skip the gym." }
        if km >= 10 { return "\(kInt(km)) km. Short, but the bike got its walk." }
        if movingMin < 3 { return "That was a test start, not a ride. Still counts." }
        return "Every kilometre counts. Even the ones to the chai tapri."
    }

    public static let endHold = "Hold to put the kickstand down"
    public static let noGps = ["Looking for satellites. Step out from under the roof.", "GPS is still finding you. Give it a second."]
    public static let emptyGarage = "No rides yet. The bike is giving you that look."
    public static let emptyTrips = "No trips planned. Ladakh is not going to ride itself."
    public static let packPuns = ["Rain cover. It only rains when you forget it.", "Bungee cords. You will need one more than you packed."]

    public static let starterPack: [(group: String, items: [String])] = [
        ("Documents", ["RC, insurance, PUC", "Driving licence", "Some cash, UPI dies in the hills"]),
        ("Riding gear", ["Helmet, clear and tinted visor", "Jacket, gloves, boots", "Rain gear"]),
        ("Bike", ["Tyre pressure and chain lube", "Puncture kit and inflator", "Spare clutch and throttle cable", "Bungee cords"]),
        ("Carry", ["Power bank and charging cable", "Water", "First aid kit"]),
    ]

    // Lines that live in the Android screens rather than in Lines.kt. Kept here so both iOS
    // screens and the CarPlay scene say the same thing.
    public static let tooShort = "Under 50 metres. That was a parking adjustment, not a ride."
    public static let noPermission = "Raahi can't do that without the permission."
    public static let startOnPhoneFirst = "Start the ride on the phone first"
}

/// Decides when a speed line is due: once per mark, armed again after dropping under 70.
public struct SpeedCommentator {
    private var said = Set<Int>()
    public init() {}

    public mutating func reset() { said.removeAll() }

    /// Returns the mark just crossed (100, 120 or 140) the first time, else nil.
    public mutating func crossed(kmh: Int) -> Int? {
        var out: Int?
        if let mark = Lines.speedMarks.last(where: { kmh >= $0 }), said.insert(mark).inserted { out = mark }
        if kmh < 70 { said.removeAll() }
        return out
    }

    public mutating func line(kmh: Int) -> String? { crossed(kmh: kmh) == nil ? nil : Lines.speed(kmh) }
}
