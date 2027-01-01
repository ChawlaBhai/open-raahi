import SwiftUI
import Combine
import RaahiCore

/// Which full-screen page sits over the tabs. Same idea as `Over` in the Android MainActivity.
enum Over: Equatable {
    case none
    case ride
    case profile
    case summary(id: String, fresh: Bool)
    case trip(id: String)
}

/// The store plus what the phone UI is showing. One per app; the CarPlay scene reads the same one.
/// Touched from the main thread only.
final class AppModel: ObservableObject {
    static let shared = AppModel()

    let store: Store
    /// Bumped whenever rides, trips or settings change, so screens re-read the store.
    @Published private(set) var version = 0
    @Published var tab = 0
    @Published var over: Over = .none
    @Published private(set) var toast: String?
    private var toastToken = 0

    private init() {
        let fm = FileManager.default
        let base = (try? fm.url(for: .applicationSupportDirectory, in: .userDomainMask, appropriateFor: nil, create: true))
            ?? fm.urls(for: .documentDirectory, in: .userDomainMask)[0]
        let dir = base.appendingPathComponent("Raahi", isDirectory: true)
        try? fm.createDirectory(at: dir, withIntermediateDirectories: true)
        store = Store(dir: dir)
        store.recover()                                   // a ride cut off by a dead battery comes back here
        if store.rider.trimmingCharacters(in: .whitespaces).isEmpty && store.rides.isEmpty { over = .profile }
    }

    func changed() { version += 1 }

    func say(_ text: String) {
        toastToken += 1
        let token = toastToken
        withAnimation(.easeOut(duration: 0.2)) { toast = text }
        DispatchQueue.main.asyncAfter(deadline: .now() + 3.5) { [weak self] in
            guard let self = self, self.toastToken == token else { return }
            withAnimation(.easeIn(duration: 0.25)) { self.toast = nil }
        }
    }

    /// Where "back" from a ride summary goes: to its trip when it was opened from the Trips tab.
    func closeSummary() {
        if case .summary(let id, let fresh) = over, !fresh, tab == 1, let trip = store.ride(id)?.tripId, store.trip(trip) != nil {
            over = .trip(id: trip)
        } else {
            over = .none
        }
    }
}
