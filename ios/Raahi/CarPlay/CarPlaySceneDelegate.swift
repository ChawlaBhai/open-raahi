import CarPlay
import UIKit
import RaahiCore

/// Raahi on any CarPlay screen. Offers what the Android Auto screen (car/RaahiCarService.kt) offers:
/// speed, distance, saddle time, average and top, and Kick start / Pause / Resume / End ride.
///
/// APPLE APPROVAL NEEDED: a CarPlay app only appears on a real screen once Apple has granted the
/// account a CarPlay entitlement. Raahi asks for the Driving Task category
/// (`com.apple.developer.carplay-driving-task`), requested at https://developer.apple.com/contact/carplay/ .
/// That category allows the information template used here. Until Apple approves it, this scene
/// runs only in the CarPlay window of the iOS Simulator.
///
/// The scene is declared in Info.plist under UIApplicationSceneManifest
/// (role CPTemplateApplicationSceneSessionRoleApplication).
final class CarPlaySceneDelegate: UIResponder, CPTemplateApplicationSceneDelegate {
    private var interface: CPInterfaceController?
    private var template: CPInformationTemplate?
    private var timer: Timer?
    private var shown = ""

    private var tracker: RideTracker { RideTracker.shared }

    func templateApplicationScene(_ templateApplicationScene: CPTemplateApplicationScene, didConnect interfaceController: CPInterfaceController) {
        interface = interfaceController
        let t = CPInformationTemplate(title: "Raahi", layout: .leading, items: items(), actions: actions())
        template = t
        shown = signature()
        interfaceController.setRootTemplate(t, animated: false, completion: nil)
        let timer = Timer(timeInterval: 2, repeats: true) { [weak self] _ in self?.refresh() }
        RunLoop.main.add(timer, forMode: .common)
        self.timer = timer
    }

    func templateApplicationScene(_ templateApplicationScene: CPTemplateApplicationScene, didDisconnectInterfaceController interfaceController: CPInterfaceController) {
        timer?.invalidate(); timer = nil
        interface = nil; template = nil
    }

    // MARK: what is on the screen

    private func items() -> [CPInformationItem] {
        let s = tracker.state
        var out: [CPInformationItem] = []
        if s.status == .idle {
            out.append(CPInformationItem(title: "Ready when you are", detail: "Kick start to begin tracking this ride."))
        } else {
            let state: String
            switch s.status {
            case .paused: state = "Paused"
            case .autoPaused: state = "Standing, clock on hold"
            default: state = "Riding"
            }
            out.append(CPInformationItem(title: "\(kInt(s.speedKmh)) km/h", detail: state))
            out.append(CPInformationItem(title: "\(Fmt.km(s.distanceM)) km", detail: "Saddle time \(Fmt.dur(s.movingMs))"))
            out.append(CPInformationItem(title: "Average \(kInt(s.avgKmh))  ·  Top \(kInt(s.maxKmh)) km/h", detail: nil))
        }
        return out
    }

    private func actions() -> [CPTextButton] {
        let s = tracker.state
        var out: [CPTextButton] = []
        if s.status == .idle {
            out.append(CPTextButton(title: "Kick start", textStyle: .confirm) { [weak self] _ in self?.kickStart() })
        } else {
            let paused = s.status != .riding
            out.append(CPTextButton(title: paused ? "Resume" : "Pause", textStyle: .confirm) { [weak self] _ in
                guard let self = self else { return }
                if paused { self.tracker.resume() } else { self.tracker.pause() }
                self.refresh()
            })
            out.append(CPTextButton(title: "End ride", textStyle: .cancel) { [weak self] _ in
                self?.tracker.stop()
                self?.refresh()
            })
        }
        return out
    }

    /// Everything that decides which buttons are showing. Buttons are only rebuilt when this changes,
    /// so the highlighted button does not jump while the rider is reaching for it.
    private func signature() -> String { "\(tracker.state.status.rawValue)" }

    private func refresh() {
        guard let t = template else { return }
        t.items = items()
        let sig = signature()
        if sig != shown { shown = sig; t.actions = actions() }
    }

    private func kickStart() {
        switch tracker.start() {
        case .started:
            refresh()
        case .asking, .denied:
            // The location permission sheet can only be answered on the phone.
            let alert = CPAlertTemplate(titleVariants: [Lines.startOnPhoneFirst], actions: [
                CPAlertAction(title: "OK", style: .cancel) { [weak self] _ in self?.interface?.dismissTemplate(animated: true, completion: nil) },
            ])
            interface?.presentTemplate(alert, animated: true, completion: nil)
        }
    }
}
