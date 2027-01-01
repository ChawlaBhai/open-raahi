import SwiftUI
import UIKit
import RaahiCore

@main
struct RaahiApp: App {
    @StateObject private var model = AppModel.shared
    @StateObject private var tracker = RideTracker.shared

    init() {
        UITextField.appearance().keyboardAppearance = .dark
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(model)
                .environmentObject(tracker)
                .preferredColorScheme(.dark)
                .tint(C.teal)
        }
    }
}

/// Tabs at the bottom, and whichever full-screen page is open over them.
struct RootView: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var tracker: RideTracker

    var body: some View {
        ZStack {
            C.bg.ignoresSafeArea()
            page
            if let toast = model.toast {
                VStack { Spacer(); Toast(text: toast).padding(.bottom, 96) }
                    .transition(.opacity)
                    .allowsHitTesting(false)
            }
        }
        .animation(.easeInOut(duration: 0.2), value: model.over)
        .onAppear { if tracker.active { model.over = .ride }; keepAwake() }
        .onReceive(tracker.$finished) { f in
            guard let f = f else { return }
            tracker.finished = nil
            switch f {
            case .tooShort: model.say(Lines.tooShort); model.over = .none
            case .saved(let id): model.over = .summary(id: id, fresh: true)
            }
        }
        .onReceive(model.$over) { _ in DispatchQueue.main.async { keepAwake() } }
        .onReceive(tracker.$state) { _ in DispatchQueue.main.async { keepAwake() } }
    }

    /// The live screen stays lit while a ride is on, like FLAG_KEEP_SCREEN_ON on Android.
    private func keepAwake() {
        let keep = model.over == .ride && tracker.active
        if UIApplication.shared.isIdleTimerDisabled != keep { UIApplication.shared.isIdleTimerDisabled = keep }
    }

    @ViewBuilder private var page: some View {
        switch model.over {
        case .ride:
            LiveView().transition(.opacity)
        case .profile:
            ProfileView().transition(.opacity)
        case .summary(let id, let fresh):
            if model.store.ride(id) != nil {
                SummaryView(rideId: id, fresh: fresh).id(id).transition(.opacity)
            } else {
                Color.clear.onAppear { model.over = .none }
            }
        case .trip(let id):
            if model.store.trip(id) != nil {
                TripView(tripId: id).id(id).transition(.opacity)
            } else {
                Color.clear.onAppear { model.over = .none }
            }
        case .none:
            VStack(spacing: 0) {
                Group {
                    switch model.tab {
                    case 0: HomeView()
                    default: TripsView()
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                Tabs(tab: $model.tab)
            }
            .transition(.opacity)
        }
    }
}

struct Tabs: View {
    @Binding var tab: Int
    private let names = ["RIDE", "TRIPS"]

    var body: some View {
        HStack(spacing: 0) {
            ForEach(Array(names.enumerated()), id: \.offset) { i, name in
                Button { tab = i } label: {
                    H(name, 15, tab == i ? C.bg : C.dim, .bold, spacing: 0.1)
                        .frame(maxWidth: .infinity).padding(.vertical, 13)
                        .background(tab == i ? C.teal : C.card)
                        .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
        }
        .padding(6)
        .background(C.card)
        .clipShape(RoundedRectangle(cornerRadius: 26, style: .continuous))
        .padding(.horizontal, 14).padding(.vertical, 8)
        .background(C.bg)
    }
}
