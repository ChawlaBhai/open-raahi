import SwiftUI
import CoreLocation
import RaahiCore

struct LiveView: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var tracker: RideTracker

    var body: some View {
        let s = tracker.state
        let paused = s.status == .paused || s.status == .autoPaused
        let accent: Color = paused ? C.amber : (s.speedKmh >= 100 ? C.red : C.teal)
        let status: String = {
            switch s.status {
            case .paused: return "PAUSED"
            case .autoPaused: return "STANDING · CLOCK ON HOLD"
            default: return s.gpsOk ? "RIDING" : "FINDING GPS"
            }
        }()
        let said = tracker.line ?? ((!s.gpsOk && !paused) ? Lines.noGps[0] : "")

        ZStack {
            LinearGradient(colors: [accent.opacity(0.16), C.bg, C.bg], startPoint: .top, endPoint: .bottom).ignoresSafeArea()
            VStack(spacing: 0) {
                HStack {
                    Pill(status, accent)
                    Spacer()
                    Pill("HIDE", C.dim) { model.over = .none }
                }
                .padding(.top, 10)
                Spacer().frame(height: 4)
                Big(String(kInt(s.speedKmh)), 150, paused ? C.dim : C.text).frame(height: 150)
                Tag("km / h", accent)
                T(said, 15, C.dim, lines: 2, align: .center)
                    .frame(maxWidth: .infinity).frame(height: 40)
                    .animation(.easeInOut(duration: 0.25), value: said)
                RideMap(points: tracker.trace, follow: true,
                        me: s.lat != 0 ? CLLocationCoordinate2D(latitude: s.lat, longitude: s.lon) : nil, gestures: false)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(C.card)
                    .clipShape(RoundedRectangle(cornerRadius: 28, style: .continuous))
                Spacer().frame(height: 12)
                Panel(pad: 22) {
                    HStack(alignment: .top, spacing: 0) {
                        Stat("Distance", Fmt.km(s.distanceM), "km", size: 44, color: accent)
                        Stat("Saddle time", Fmt.clock(s.movingMs), size: 44)
                    }
                    Spacer().frame(height: 16)
                    HStack(alignment: .top, spacing: 0) {
                        Stat("Average", String(kInt(s.avgKmh)), "km/h", size: 30)
                        Stat("Top", String(kInt(s.maxKmh)), "km/h", size: 30)
                        Stat("Climb", String(kInt(s.climbM)), "m", size: 30)
                    }
                }
                Spacer().frame(height: 18)
                HStack(spacing: 14) {
                    Btn(paused ? "Resume" : "Pause", color: paused ? C.teal : C.amber, ghost: !paused, height: 68) {
                        if paused { tracker.resume() } else { tracker.pause() }
                    }
                    HoldButton { tracker.stop() }.frame(height: 68)
                }
                T(Lines.endHold, 12, C.faint).padding(.top, 10).padding(.bottom, 14)
            }
            .padding(.horizontal, 22)
        }
        .onAppear {
            // Only give up if nothing is riding after a few seconds (the permission sheet may still be up).
            DispatchQueue.main.asyncAfter(deadline: .now() + 3.5) {
                if !tracker.active && model.over == .ride { model.over = .none }
            }
        }
    }
}

/// Ending a ride needs a held press, so a glove brushing the screen can't do it.
struct HoldButton: View {
    let onDone: () -> Void
    @State private var progress: CGFloat = 0

    var body: some View {
        GeometryReader { g in
            ZStack(alignment: .leading) {
                C.red.opacity(0.14)
                C.red.opacity(0.85).frame(width: g.size.width * progress)
                H("END RIDE", 17, progress > 0.5 ? C.bg : C.red, .bold, spacing: 0.08).frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
        .contentShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
        .onLongPressGesture(minimumDuration: 1.1, maximumDistance: 80, perform: {
            onDone()
        }, onPressingChanged: { pressing in
            if pressing {
                withAnimation(.linear(duration: 1.1)) { progress = 1 }
            } else {
                withAnimation(.linear(duration: 0.18)) { progress = 0 }
            }
        })
        .accessibilityLabel("End ride")
        .accessibilityHint(Lines.endHold)
        .accessibilityAddTraits(.isButton)
    }
}
