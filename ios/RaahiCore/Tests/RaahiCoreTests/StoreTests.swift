import Foundation
import Testing
@testable import RaahiCore

func tempDir() -> URL {
    let u = FileManager.default.temporaryDirectory.appendingPathComponent("raahi-test-\(UUID().uuidString)", isDirectory: true)
    try? FileManager.default.createDirectory(at: u, withIntermediateDirectories: true)
    return u
}

func sampleRide(_ id: String = "r1", start: Int64 = 1_766_548_800_000, km: Double = 42, trip: String? = nil) -> Ride {
    Ride(id: id, name: "Morning ride", startedAt: start, endedAt: start + 4_000_000, distanceM: km * 1000, movingMs: 3_000_000,
         maxKmh: 96.5, climbM: 310, tripId: trip, photo: nil, bike: "Himalayan 450")
}

@Suite struct ModelTests {
    @Test func rideNumbers() {
        let r = sampleRide()
        #expect(r.km == 42)
        #expect(near(Double(r.avgKmh), 50.4, 0.01))
        #expect(r.stoppedMs == 1_000_000)
        #expect(r.shareText == "Morning ride: 42.0 km in 50m 00s, top 96 km/h.")
        let quick = Ride(id: "q", name: "x", startedAt: 0, endedAt: 500, distanceM: 10, movingMs: 900, maxKmh: 0, climbM: 0)
        #expect(quick.avgKmh == 0)
        let odd = Ride(id: "o", name: "x", startedAt: 0, endedAt: 1000, distanceM: 10, movingMs: 5000, maxKmh: 0, climbM: 0)
        #expect(odd.stoppedMs == 0)
    }

    @Test func packListAsText() {
        var t = Trip(id: "t", name: "Spiti loop", createdAt: 0)
        t.pack = [PackItem(id: "1", text: "Rain gear"), PackItem(id: "2", text: "Puncture kit", who: "Arjun", done: true),
                  PackItem(id: "3", text: "Water"), PackItem(id: "4", text: "Stove", who: "Arjun")]
        #expect(t.packText == "Spiti loop: who brings what\n\nEveryone\n  [ ] Rain gear\n  [ ] Water\n\nArjun\n  [x] Puncture kit\n  [ ] Stove")
        #expect(t.packedCount == 1)
    }

    @Test func daysOfATrip() {
        let ist = TimeZone(identifier: "Asia/Kolkata")!
        let t0: Int64 = 1_766_548_800_000
        let rides = [sampleRide("a", start: t0, km: 100), sampleRide("b", start: t0 + 5 * 3_600_000, km: 50), sampleRide("c", start: t0 + 26 * 3_600_000, km: 80)]
        let d = TripDay.days(rides, tz: ist)
        #expect(d.map { $0.day } == ["Wed, 24 Dec", "Thu, 25 Dec"])
        #expect(d[0].rides.map { $0.id } == ["a", "b"] && d[0].km == 150 && d[1].km == 80)
    }
}

@Suite struct StoreTests {
    @Test func savesAndLoadsEverything() {
        let dir = tempDir()
        let s = Store(dir: dir)
        #expect(s.rides.isEmpty && s.trips.isEmpty)
        #expect(s.autoPause && s.speedLines && s.rider == "" && s.activeTrip == nil)
        s.rider = "Asha"; s.bike = "Himalayan 450"; s.autoPause = false; s.room = "SPITI"
        let dev = s.deviceId
        #expect(dev.count == 12)
        var trip = Trip(id: "t1", name: "Spiti loop", createdAt: 5)
        trip.pack.append(PackItem(id: "p1", text: "Rain gear", who: "Arjun", done: true, group: "Riding gear"))
        s.add(trip); s.activeTrip = "t1"
        s.add(sampleRide("r1", trip: "t1")); s.add(sampleRide("r2", start: 1_000, km: 7))

        let again = Store(dir: dir)
        #expect(again.rides == s.rides)
        #expect(again.trips == [trip])
        #expect(again.rider == "Asha" && again.bike == "Himalayan 450" && again.autoPause == false && again.speedLines == true)
        #expect(again.room == "SPITI" && again.activeTrip == "t1" && again.deviceId == dev)
        #expect(again.totalKm() == 49)
        #expect(again.ridesOf("t1").map { $0.id } == ["r1"])
        #expect(again.tripLine(for: again.ride("r1")!) == "Spiti loop  ·  Ride 1 of 1")
        #expect(again.tripLine(for: again.ride("r2")!) == nil)
        again.activeTrip = nil
        #expect(Store(dir: dir).activeTrip == nil)
    }

    @Test func readsFilesWrittenByTheAndroidApp() throws {
        let dir = tempDir()
        // exactly what org.json writes on Android, including "" for no trip and no photo
        let rides = #"[{"id":"1a2b3c4d-5e6","name":"Evening ride","start":1766548800000,"end":1766552400000,"dist":41234.5,"moving":3000000,"max":96.30000305175781,"climb":310,"trip":"","photo":"","bike":"Himalayan 450"},{"id":"x","name":"Old one","start":1,"end":2,"dist":100,"moving":50,"max":12}]"#
        let trips = #"[{"id":"t1","name":"Spiti loop","note":"","created":1766000000000,"pack":[{"id":"p1","text":"Rain gear","who":"","done":false,"group":"Riding gear"},{"id":"p2","text":"Stove","who":"Arjun","done":true,"group":""}]}]"#
        try rides.write(to: dir.appendingPathComponent("rides.json"), atomically: true, encoding: .utf8)
        try trips.write(to: dir.appendingPathComponent("trips.json"), atomically: true, encoding: .utf8)
        let s = Store(dir: dir)
        #expect(s.rides.count == 2)
        let r = s.rides[0]
        #expect(r.id == "1a2b3c4d-5e6" && r.name == "Evening ride" && r.startedAt == 1_766_548_800_000 && r.endedAt == 1_766_552_400_000)
        #expect(r.distanceM == 41234.5 && r.movingMs == 3_000_000 && r.maxKmh == Float(96.3) && r.climbM == 310)
        #expect(r.tripId == nil && r.photo == nil && r.bike == "Himalayan 450")
        #expect(s.rides[1].climbM == 0 && s.rides[1].bike == "")
        #expect(s.trips.count == 1 && s.trips[0].pack.count == 2)
        #expect(s.trips[0].pack[1] == PackItem(id: "p2", text: "Stove", who: "Arjun", done: true, group: ""))
        #expect(s.trips[0].createdAt == 1_766_000_000_000)
    }

    @Test func writesTheSameFieldNamesAsAndroid() throws {
        let dir = tempDir()
        let s = Store(dir: dir)
        s.add(Trip(id: "t", name: "Goa", createdAt: 9, pack: [PackItem(id: "p", text: "Water")]))
        s.add(sampleRide())
        let r = try #require(try JSONSerialization.jsonObject(with: Data(contentsOf: dir.appendingPathComponent("rides.json"))) as? [[String: Any]])
        #expect(Set(r[0].keys) == ["id", "name", "start", "end", "dist", "moving", "max", "climb", "trip", "photo", "bike"])
        #expect(r[0]["trip"] as? String == "" && r[0]["photo"] as? String == "")
        #expect((r[0]["start"] as? NSNumber)?.int64Value == 1_766_548_800_000)
        let t = try #require(try JSONSerialization.jsonObject(with: Data(contentsOf: dir.appendingPathComponent("trips.json"))) as? [[String: Any]])
        #expect(Set(t[0].keys) == ["id", "name", "note", "created", "pack"])
        let p = try #require(t[0]["pack"] as? [[String: Any]])
        #expect(Set(p[0].keys) == ["id", "text", "who", "done", "group"])
    }

    @Test func brokenFilesDoNotCrash() throws {
        let dir = tempDir()
        try "not json at all".write(to: dir.appendingPathComponent("rides.json"), atomically: true, encoding: .utf8)
        try "{\"a\":1}".write(to: dir.appendingPathComponent("trips.json"), atomically: true, encoding: .utf8)
        let s = Store(dir: dir)
        #expect(s.rides.isEmpty && s.trips.isEmpty)
        try Data([0, 0, 0, 9, 1, 2, 3]).write(to: s.trackURL("bad"))
        #expect(s.track("bad").isEmpty)
        #expect(s.track("missing").isEmpty)
    }

    @Test func trackFileMatchesJavaDataOutputStream() {
        let pts = [Fix(t: 1_766_548_800_000, lat: 12.5, lon: 77.25, speed: 20, acc: 5, alt: 900.5)]
        let d = [UInt8](TrackCodec.encode(pts))
        // writeInt(1), writeLong(t), writeDouble(12.5), writeDouble(77.25), writeFloat(20), writeFloat(900.5): all big-endian
        let want: [UInt8] = [0, 0, 0, 1,
                             0x00, 0x00, 0x01, 0x9B, 0x4E, 0x83, 0x82, 0x00,
                             0x40, 0x29, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
                             0x40, 0x53, 0x50, 0x00, 0x00, 0x00, 0x00, 0x00,
                             0x41, 0xA0, 0x00, 0x00,
                             0x44, 0x61, 0x20, 0x00]
        #expect(d == want)
        let back = TrackCodec.decode(Data(d))
        #expect(back.count == 1)
        #expect(back[0].t == pts[0].t && back[0].lat == 12.5 && back[0].lon == 77.25 && back[0].speed == 20 && back[0].alt == 900.5 && back[0].acc == 0)
        #expect(TrackCodec.decode(TrackCodec.encode([])).isEmpty)
    }

    @Test func tracksRoundTripThroughTheStore() {
        let s = Store(dir: tempDir())
        let e = RideEngine(); e.start(0); ride(e, 0, 120, 14, 12.0)
        s.saveTrack("abc", e.track)
        let back = s.track("abc")
        #expect(back.count == e.track.count)
        #expect(back.last?.lat == e.track.last?.lat && back.last?.t == e.track.last?.t)
    }

    @Test func deletingARideTakesItsTrackAndPhoto() {
        let s = Store(dir: tempDir())
        s.add(sampleRide("r1")); s.saveTrack("r1", [Fix(t: 1, lat: 1, lon: 1, speed: 1, acc: 1, alt: 1)])
        let withPhoto = s.setPhoto(Data([1, 2, 3]), for: s.ride("r1")!, now: 10)
        #expect(withPhoto?.photo == "r1_10.jpg")
        let first = s.photoURL(s.ride("r1")!)!
        #expect(FileManager.default.fileExists(atPath: first.path))
        s.setPhoto(Data([4]), for: s.ride("r1")!, now: 11)                 // a new photo replaces the old file
        #expect(!FileManager.default.fileExists(atPath: first.path))
        let second = s.photoURL(s.ride("r1")!)!
        #expect(FileManager.default.fileExists(atPath: second.path))
        s.delete(s.ride("r1")!)
        #expect(s.rides.isEmpty)
        #expect(!FileManager.default.fileExists(atPath: second.path))
        #expect(!FileManager.default.fileExists(atPath: s.trackURL("r1").path))
    }

    @Test func deletingATripKeepsItsRides() {
        let s = Store(dir: tempDir())
        let t = Trip(id: "t1", name: "Goa", createdAt: 1)
        s.add(t); s.activeTrip = "t1"; s.add(sampleRide("r1", trip: "t1")); s.add(sampleRide("r2"))
        s.delete(t)
        #expect(s.trips.isEmpty && s.rides.count == 2 && s.ride("r1")?.tripId == nil && s.activeTrip == nil)
    }

    @Test func updatesStick() {
        let dir = tempDir()
        let s = Store(dir: dir)
        s.add(sampleRide("r1")); s.add(Trip(id: "t1", name: "Goa", createdAt: 1))
        var r = s.ride("r1")!; r.name = "Coast road"; r.tripId = "t1"; s.update(r)
        var t = s.trip("t1")!; t.pack.append(PackItem(id: "p", text: "Sunscreen", who: "Me")); s.update(t)
        let again = Store(dir: dir)
        #expect(again.ride("r1")?.name == "Coast road" && again.ride("r1")?.tripId == "t1")
        #expect(again.trip("t1")?.pack.first?.text == "Sunscreen")
    }

    @Test func finishingARide() {
        let ist = TimeZone(identifier: "Asia/Kolkata")!
        let s = Store(dir: tempDir())
        s.bike = "Himalayan 450"; s.add(Trip(id: "t1", name: "Goa", createdAt: 1)); s.activeTrip = "t1"
        let t0: Int64 = 1_766_548_800_000
        let e = RideEngine(); e.start(t0)
        let (t, _) = ride(e, t0, 300, 20, 12.0)
        s.checkpoint(e)
        #expect(s.track(Store.liveId).count == e.track.count)
        guard case .saved(let r) = s.finish(e, now: t + 5000, tz: ist) else { Issue.record("ride was not saved"); return }
        #expect(r.name == "Morning ride" && r.tripId == "t1" && r.bike == "Himalayan 450" && r.endedAt == t + 5000)
        #expect(near(r.distanceM, 5980, 80) && near(Double(r.maxKmh), 72, 0.5))
        #expect(s.track(r.id).count == e.track.count)
        #expect(s.track(Store.liveId).isEmpty)                             // the checkpoint is cleared

        let short = RideEngine(); short.start(t0); ride(short, t0, 2, 10, 12.0)
        #expect(s.finish(short, now: t0 + 3000) == .tooShort)
        #expect(s.rides.count == 1)
    }

    @Test func aCutOffRideIsRecovered() {
        let ist = TimeZone(identifier: "Asia/Kolkata")!
        let dir = tempDir()
        let s = Store(dir: dir)
        let t0: Int64 = 1_766_548_800_000 + 9 * 3_600_000                  // 18:30 IST
        let e = RideEngine(); e.start(t0); let (t, _) = ride(e, t0, 200, 15, 12.0)
        s.checkpoint(e)
        // the app dies here; next launch:
        let next = Store(dir: dir)
        let r = next.recover(tz: ist)
        #expect(r?.name == "Evening ride (recovered)")
        #expect(r?.endedAt == t)
        #expect(near(r?.distanceM ?? 0, 199 * 15, 40))
        #expect(next.rides.count == 1)
        #expect(next.recover(tz: ist) == nil)                              // only once
        #expect(next.rides.count == 1)
    }

    @Test func nothingToRecoverFromAFewPoints() {
        let s = Store(dir: tempDir())
        let e = RideEngine(); e.start(0); ride(e, 0, 5, 15, 12.0)
        s.checkpoint(e)
        #expect(s.recover() == nil && s.rides.isEmpty)
    }

    @Test func idsAreTwelveCharacters() {
        let a = Store.newId(), b = Store.newId()
        #expect(a.count == 12 && b.count == 12 && a != b)
    }
}

@Suite struct GPXTests {
    @Test func exportsATrack() {
        let pts = [Fix(t: 1_766_548_800_000, lat: 12.9715987, lon: 77.5945627, speed: 10, acc: 5, alt: 920.4),
                   Fix(t: 1_766_548_801_000, lat: 12.9716987, lon: 77.5945627, speed: 10, acc: 5, alt: .nan)]
        var r = sampleRide(); r.name = "Chai & <back>"
        let g = GPX.export(r, points: pts)
        #expect(g.hasPrefix("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<gpx version=\"1.1\" creator=\"Raahi\""))
        #expect(g.contains("<name>Chai &amp; &lt;back&gt;</name>"))
        #expect(g.contains("<trkpt lat=\"12.9715987\" lon=\"77.5945627\"><ele>920.4</ele><time>2025-12-24T04:00:00Z</time></trkpt>"))
        #expect(g.contains("<trkpt lat=\"12.9716987\" lon=\"77.5945627\"><time>2025-12-24T04:00:01Z</time></trkpt>"))
        #expect(g.components(separatedBy: "<trkpt").count == 3)
        #expect(g.hasSuffix("</trkseg>\n  </trk>\n</gpx>\n"))
        #expect(GPX.fileName(r) == "raahi-chai-back-r1.gpx")
    }

    @Test func theExportIsWellFormedXml() throws {
        let e = RideEngine(); e.start(0); ride(e, 0, 50, 12, 12.0)
        let g = GPX.export(name: "Test \"ride\"", startedAt: 0, points: e.track)
        let doc = try XMLDocument(data: Data(g.utf8))
        #expect(try doc.nodes(forXPath: "//*[local-name()='trkpt']").count == e.track.count)
    }
}
