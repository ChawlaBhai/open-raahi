import Foundation
import Testing
@testable import RaahiCore

@Suite struct LinesTests {
    @Test func greetingsByHour() {
        #expect(Lines.greeting("Sam", hour: 5) == "Up before the traffic, Sam. Respect.")
        #expect(Lines.greeting("Sam", hour: 8) == "Morning, Sam. Roads are still half asleep.")
        #expect(Lines.greeting("Sam", hour: 13) == "Helmet on, Sam. Sun's out, visor down.")
        #expect(Lines.greeting("Sam", hour: 17) == "Golden hour, Sam. The bike looks its best now.")
        #expect(Lines.greeting("Sam", hour: 21) == "Night ride, Sam? High beam is not a personality.")
        #expect(Lines.greeting("Sam", hour: 2) == "Late one, Sam. The dogs own the road at this hour.")
        #expect(Lines.greeting("Sam", hour: 23) == "Late one, Sam. The dogs own the road at this hour.")
        #expect(Lines.greeting("  ", hour: 8) == "Morning, rider. Roads are still half asleep.")
    }

    @Test func ranks() {
        #expect(Lines.rank(0) == "Fresh tyres")
        #expect(Lines.rank(50) == "Weekend rider")
        #expect(Lines.rank(299.9) == "Weekend rider")
        #expect(Lines.rank(300) == "Chai stop regular")
        #expect(Lines.rank(1000) == "Highway regular")
        #expect(Lines.rank(3000) == "Saddle-sore veteran")
        #expect(Lines.rank(8000) == "Iron butt")
        #expect(Lines.rank(20000) == "Raahi")
    }

    @Test func nextRankAndWhatIsLeft() {
        let n = Lines.nextRank(40)
        #expect(n?.name == "Weekend rider" && n?.left == 10)
        #expect(Lines.nextRank(2999)?.name == "Saddle-sore veteran")
        #expect(Lines.nextRank(20000) == nil)
        // every rank a rider can hold is the name the step before promised
        for (km, name) in Lines.rankSteps { #expect(Lines.rank(km) == name) }
    }

    @Test func speedLines() {
        #expect(Lines.speed(99) == nil)
        #expect(Lines.speedOptions(104) == ["Triple digits. The view was nicer at 80.", "104. Cows don't use indicators, remember."])
        #expect(Lines.speedOptions(125) == ["125. The speedo is not a leaderboard.", "125. Nobody at the next signal is handing out trophies."])
        #expect(Lines.speedOptions(150) == ["150. Your guardian angel just filed for overtime.", "150. The ambulance does 90. Just saying."])
        #expect(Lines.speedOptions(150).contains(Lines.speed(150)!))
        #expect(Lines.speedMarks == [100, 120, 140])
    }

    @Test func speedCommentarySaysEachMarkOnce() {
        var c = SpeedCommentator()
        #expect(c.crossed(kmh: 90) == nil)
        #expect(c.crossed(kmh: 101) == 100)
        #expect(c.crossed(kmh: 110) == nil)
        #expect(c.crossed(kmh: 121) == 120)
        #expect(c.crossed(kmh: 105) == nil)          // dropping back to the 100s does not repeat the line
        #expect(c.crossed(kmh: 145) == 140)
        #expect(c.crossed(kmh: 60) == nil)           // under 70 arms it again
        #expect(c.crossed(kmh: 102) == 100)
        #expect(c.line(kmh: 103) == nil)
        c.reset()
        #expect(c.line(kmh: 103) != nil)
    }

    @Test func verdicts() {
        #expect(Lines.verdict(km: 20, maxKmh: 131.9, movingMin: 30) == "Top speed 131. Fast is fun. Home is better.")
        #expect(Lines.verdict(km: 512.7, maxKmh: 110, movingMin: 600) == "512 km in one go. Your back has filed a complaint.")
        #expect(Lines.verdict(km: 200, maxKmh: 90, movingMin: 300) == "200 km. That's a proper ride, not an errand.")
        #expect(Lines.verdict(km: 61, maxKmh: 90, movingMin: 80) == "61 km. A decent excuse to skip the gym.")
        #expect(Lines.verdict(km: 12.9, maxKmh: 60, movingMin: 25) == "12 km. Short, but the bike got its walk.")
        #expect(Lines.verdict(km: 0.4, maxKmh: 20, movingMin: 2) == "That was a test start, not a ride. Still counts.")
        #expect(Lines.verdict(km: 4, maxKmh: 40, movingMin: 12) == "Every kilometre counts. Even the ones to the chai tapri.")
    }

    @Test func fixedLines() {
        #expect(Lines.taglines.count == 6)
        #expect(Lines.taglines[3] == "Chai tastes better 80 km from home.")
        #expect(Lines.autoPaused.count == 3 && Lines.resumed.count == 3 && Lines.noGps.count == 2 && Lines.packPuns.count == 2)
        #expect(Lines.endHold == "Hold to put the kickstand down")
        #expect(Lines.emptyGarage == "No rides yet. The bike is giving you that look.")
        #expect(Lines.emptyTrips == "No trips planned. Ladakh is not going to ride itself.")
        #expect(Lines.starterPack.map { $0.group } == ["Documents", "Riding gear", "Bike", "Carry"])
        #expect(Lines.starterPack.reduce(0) { $0 + $1.items.count } == 13)
    }
}

@Suite struct FmtTests {
    let ist = TimeZone(identifier: "Asia/Kolkata")!

    @Test func durations() {
        #expect(Fmt.dur(0) == "0m 00s")
        #expect(Fmt.dur(65_000) == "1m 05s")
        #expect(Fmt.dur(3_599_999) == "59m 59s")
        #expect(Fmt.dur(3_600_000) == "1h 00m")
        #expect(Fmt.dur(9_000_000) == "2h 30m")
        #expect(Fmt.clock(0) == "0:00:00")
        #expect(Fmt.clock(3_725_000) == "1:02:05")
        #expect(Fmt.clock(36_000_000) == "10:00:00")
    }

    @Test func distances() {
        #expect(Fmt.km(0) == "0.0")
        #expect(Fmt.km(1234) == "1.2")
        #expect(Fmt.km(99_949) == "99.9")
        #expect(Fmt.km(100_000) == "100")
        #expect(Fmt.km(123_456) == "123")
        #expect(Fmt.grouped(0) == "0")
        #expect(Fmt.grouped(999) == "999")
        #expect(Fmt.grouped(1000) == "1,000")
        #expect(Fmt.grouped(1234567) == "1,234,567")
        #expect(Fmt.away(metres: 120) == "120 m away")
        #expect(Fmt.away(metres: 2340) == "2.3 km away")
    }

    @Test func datesInIndia() {
        let t: Int64 = 1_766_548_800_000          // 24 Dec 2025 04:00 UTC = 09:30 IST, a Wednesday
        #expect(Fmt.date(t, tz: ist) == "24 Dec 2025")
        #expect(Fmt.day(t, tz: ist) == "Wed, 24 Dec")
        #expect(Fmt.time(t, tz: ist) == "9:30 AM")
        #expect(Fmt.hour(t, tz: ist) == 9)
        #expect(Fmt.defaultName(t, tz: ist) == "Morning ride")
        #expect(Fmt.defaultName(t + 4 * 3_600_000, tz: ist) == "Afternoon ride")
        #expect(Fmt.defaultName(t + 8 * 3_600_000, tz: ist) == "Evening ride")
        #expect(Fmt.defaultName(t + 12 * 3_600_000, tz: ist) == "Night ride")
        #expect(Fmt.time(t + 8 * 3_600_000, tz: ist) == "5:30 PM")
    }
}
