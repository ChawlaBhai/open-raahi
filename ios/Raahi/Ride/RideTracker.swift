import Foundation
import CoreLocation
import Combine
import UIKit
import RaahiCore

/// What the phone screen and the bike's screen both read, and the thing that keeps GPS running.
/// The iOS counterpart of RideService.kt plus the `Live` object. Main thread only.
///
/// iOS has no foreground service. The ride survives the pocket because the app declares the
/// `location` background mode and sets `allowsBackgroundLocationUpdates`; iOS then keeps the app
/// running for as long as location updates are on, and shows its blue location indicator.
final class RideTracker: NSObject, ObservableObject, CLLocationManagerDelegate {
    static let shared = RideTracker()

    enum Finished: Equatable { case saved(String), tooShort }
    enum StartResult { case started, asking, denied }

    @Published private(set) var state = Snapshot()
    @Published private(set) var line: String?
    @Published private(set) var trace: [Fix] = []
    @Published var finished: Finished?
    @Published private(set) var authorization: CLAuthorizationStatus = .notDetermined

    var active: Bool { state.status != .idle }

    private let manager = CLLocationManager()
    private var store: Store { AppModel.shared.store }
    private var engine: RideEngine?
    private var timer: Timer?
    private var lastFixAt: Int64 = 0
    private var commentator = SpeedCommentator()
    private var lastStatus = Status.idle
    private var ticks = 0
    private var startWhenAllowed = false
    private var lineToken = 0

    private override init() {
        super.init()
        manager.delegate = self
        authorization = manager.authorizationStatus
        NotificationCenter.default.addObserver(self, selector: #selector(appWillTerminate), name: UIApplication.willTerminateNotification, object: nil)
    }

    private var allowed: Bool { authorization == .authorizedWhenInUse || authorization == .authorizedAlways }

    // MARK: controls (phone, CarPlay)

    /// Starts a ride, asking for the location permission first if it was never asked.
    @discardableResult func start() -> StartResult {
        if engine != nil { return .started }
        if allowed { begin(); return .started }
        if authorization == .notDetermined {
            startWhenAllowed = true
            manager.requestWhenInUseAuthorization()
            return .asking
        }
        return .denied
    }

    func pause() { engine?.pause(); publish() }
    func resume() { engine?.resume(); publish() }

    func stop() {
        guard let e = engine else { return }
        let result = store.finish(e, now: Fmt.nowMs())
        teardown()
        switch result {
        case .saved(let r): finished = .saved(r.id)
        case .tooShort: finished = .tooShort
        }
        AppModel.shared.changed()
    }

    // MARK: the ride

    private func begin() {
        if engine != nil { return }
        let e = RideEngine(autoPause: store.autoPause)
        e.start(Fmt.nowMs())
        engine = e
        commentator.reset(); finished = nil; setLine(nil); lastStatus = .idle; ticks = 0; lastFixAt = 0

        manager.desiredAccuracy = kCLLocationAccuracyBestForNavigation
        manager.distanceFilter = kCLDistanceFilterNone
        manager.activityType = .automotiveNavigation
        manager.pausesLocationUpdatesAutomatically = false          // Raahi does its own auto pause; iOS must not stop the GPS at a chai stop
        // Setting this without the background mode in Info.plist is a crash, so check first.
        if let modes = Bundle.main.object(forInfoDictionaryKey: "UIBackgroundModes") as? [String], modes.contains("location") {
            manager.allowsBackgroundLocationUpdates = true
            manager.showsBackgroundLocationIndicator = true
        }
        manager.startUpdatingLocation()

        let t = Timer(timeInterval: 1, repeats: true) { [weak self] _ in self?.tick() }
        RunLoop.main.add(t, forMode: .common)
        timer = t
        publish()
    }

    private func tick() {
        publish()
        ticks += 1
        if ticks % 45 == 0 { checkpoint() }
    }

    private func publish() {
        guard let e = engine else { return }
        let s = e.snapshot(gpsOk: Fmt.nowMs() - lastFixAt < 6000)
        if s != state { state = s }
    }

    private func checkpoint() { if let e = engine { store.checkpoint(e) } }

    private func teardown() {
        timer?.invalidate(); timer = nil
        manager.stopUpdatingLocation()
        if manager.allowsBackgroundLocationUpdates { manager.allowsBackgroundLocationUpdates = false }
        engine = nil; lastStatus = .idle
        state = Snapshot(); trace = []
    }

    @objc private func appWillTerminate() { checkpoint() }

    private func setLine(_ text: String?) {
        lineToken += 1
        line = text
        guard text != nil else { return }
        let token = lineToken
        DispatchQueue.main.asyncAfter(deadline: .now() + 7) { [weak self] in
            guard let self = self, self.lineToken == token else { return }
            self.line = nil
        }
    }

    // MARK: CLLocationManagerDelegate

    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        authorization = manager.authorizationStatus
        guard startWhenAllowed, authorization != .notDetermined else { return }
        startWhenAllowed = false
        if allowed {
            begin()
            AppModel.shared.over = .ride
        } else {
            AppModel.shared.say(Lines.noPermission)
        }
    }

    func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard let e = engine else { return }
        for l in locations {
            if l.timestamp.timeIntervalSinceNow < -15 { continue }          // iOS hands over an old cached fix first; it is not part of this ride
            lastFixAt = Fmt.nowMs()
            e.onFix(Fix(t: Int64(l.timestamp.timeIntervalSince1970 * 1000), lat: l.coordinate.latitude, lon: l.coordinate.longitude,
                        speed: l.speed >= 0 ? Float(l.speed) : -1,
                        acc: l.horizontalAccuracy >= 0 ? Float(l.horizontalAccuracy) : 99,
                        alt: l.verticalAccuracy > 0 ? l.altitude : .nan))
            if e.status != lastStatus {
                if e.status == .autoPaused { setLine(Lines.autoPaused.randomElement()) }
                if e.status == .riding && lastStatus == .autoPaused { setLine(Lines.resumed.randomElement()) }
                lastStatus = e.status
            }
            if store.speedLines, let said = commentator.line(kmh: kInt(e.speedMps * 3.6)) { setLine(said) }
        }
        if e.track.count % 3 == 0 || trace.isEmpty { trace = Geo.thin(e.track) }
        publish()
    }

    func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        // No fix right now (tunnel, indoors). The screen shows "FINDING GPS" from gpsOk; nothing else to do.
    }
}
