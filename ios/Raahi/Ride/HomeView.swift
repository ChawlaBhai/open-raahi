import SwiftUI
import RaahiCore

struct HomeView: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var tracker: RideTracker
    @State private var tag = Lines.taglines.randomElement() ?? ""

    var body: some View {
        let store = model.store
        let rides = store.rides.sorted { $0.startedAt > $1.startedAt }
        let total = rides.reduce(0.0) { $0 + $1.km }
        let s = tracker.state
        let trip = store.activeTrip.flatMap { store.trip($0) }

        ScrollView {
            LazyVStack(alignment: .leading, spacing: 0) {
                VStack(alignment: .leading, spacing: 0) {
                    HStack(spacing: 0) {
                        Image("Logo").resizable().frame(width: 38, height: 38).clipShape(RoundedRectangle(cornerRadius: 11, style: .continuous))
                        Big("  RAAHI", 26, C.teal)
                        Spacer()
                        Pill(Lines.rank(total).uppercased(), C.teal) { model.over = .profile }
                    }
                    Spacer().frame(height: 26)
                    H(Lines.greeting(store.rider, hour: Calendar.current.component(.hour, from: Date())), 30, lines: 3)
                        .fixedSize(horizontal: false, vertical: true)
                    T(tag, 15, C.dim).padding(.top, 8)
                    Spacer().frame(height: 22)
                }
                .padding(.horizontal, 22).padding(.top, 14)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(LinearGradient(colors: [C.teal.opacity(0.13), C.bg], startPoint: .top, endPoint: .bottom).ignoresSafeArea(edges: .top))

                VStack(spacing: 0) {
                    if s.status == .idle {
                        KickStart { start() }
                        T(trip != nil ? "Counts towards \(trip?.name ?? "")" : "One tap. Phone goes in the pocket.", 13, C.faint).padding(.top, 4)
                    } else {
                        Panel(color: C.teal.opacity(0.12), action: { model.over = .ride }) {
                            Tag("Ride in progress", C.teal)
                            HStack(alignment: .lastTextBaseline, spacing: 0) {
                                Big(Fmt.km(s.distanceM), 64); H("  km", 22, C.dim)
                                Spacer()
                                Pill("OPEN", C.teal, filled: true)
                            }
                        }
                        .padding(.horizontal, 20)
                    }
                }
                .frame(maxWidth: .infinity).padding(.vertical, 6)

                Panel {
                    Tag("Lifetime on the saddle")
                    HStack(alignment: .lastTextBaseline, spacing: 0) { Big(Fmt.grouped(kInt(total)), 62); H("  km", 22, C.dim) }.padding(.top, 2)
                    Spacer().frame(height: 12)
                    HStack(alignment: .top, spacing: 0) {
                        Stat("Rides", String(rides.count), size: 26)
                        Stat("Saddle time", Fmt.dur(rides.reduce(Int64(0)) { $0 + $1.movingMs }), size: 26)
                        Stat("Fastest", String(kInt(rides.map { $0.maxKmh }.max() ?? 0)), "km/h", size: 26)
                    }
                    if let next = Lines.nextRank(total) {
                        Spacer().frame(height: 16)
                        let span = next.left + total
                        GeometryReader { g in
                            ZStack(alignment: .leading) {
                                Capsule().fill(C.card2)
                                Capsule().fill(C.teal).frame(width: g.size.width * CGFloat(min(max(total / span, 0.02), 1)))
                            }
                        }
                        .frame(height: 6)
                        T("\(kInt(next.left) + 1) km to \"\(next.name)\"", 13, C.dim).padding(.top, 8)
                    }
                }
                .padding(.horizontal, 20).padding(.top, 18)

                H("RIDES", 20, spacing: 0.1).padding(.horizontal, 22).padding(.top, 26).padding(.bottom, 10)
                if rides.isEmpty { T(Lines.emptyGarage, 15, C.dim).padding(.horizontal, 22) }
                ForEach(rides) { r in
                    RideRow(ride: r) { model.over = .summary(id: r.id, fresh: false) }.padding(.horizontal, 20).padding(.vertical, 5)
                }
            }
            .padding(.bottom, 24)
        }
    }

    private func start() {
        switch tracker.start() {
        case .started: model.over = .ride
        case .asking: break                                   // the tracker opens the live screen once the rider allows location
        case .denied: model.say(Lines.noPermission)
        }
    }
}

struct RideRow: View {
    @EnvironmentObject var model: AppModel
    let ride: Ride
    let action: () -> Void
    @State private var pts: [Fix] = []

    var body: some View {
        Panel(radius: 24, pad: 16, action: action) {
            HStack(spacing: 0) {
                Trace(pts: pts, stroke: 1.8, dot: false).padding(6).frame(width: 62, height: 62)
                    .background(C.card2).clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
                Spacer().frame(width: 14)
                VStack(alignment: .leading, spacing: 2) {
                    H(ride.name, 20)
                    T("\(Fmt.day(ride.startedAt))  ·  \(Fmt.dur(ride.movingMs))  ·  top \(kInt(ride.maxKmh))", 13, C.dim, lines: 1)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                VStack(alignment: .trailing, spacing: 0) { Big(Fmt.km(ride.distanceM), 30, C.teal); Tag("km") }
            }
        }
        .onAppear { if pts.isEmpty { pts = Geo.thumb(model.store.track(ride.id)) } }
    }
}

/// The big round start button on the home screen.
struct KickStart: View {
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            ZStack {
                TimelineView(.animation) { time in
                    Canvas { ctx, size in
                        let r = min(size.width, size.height) / 2
                        let c = CGPoint(x: size.width / 2, y: size.height / 2)
                        let pulse = CGFloat(time.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 2.2) / 2.2)
                        func circle(_ radius: CGFloat) -> Path { Path(ellipseIn: CGRect(x: c.x - radius, y: c.y - radius, width: radius * 2, height: radius * 2)) }
                        ctx.fill(circle(r * (0.74 + 0.26 * pulse)), with: .color(C.teal.opacity(0.22 * Double(1 - pulse))))
                        ctx.fill(circle(r * 0.74), with: .radialGradient(Gradient(colors: [Color(hex: 0x7CFFF2), C.teal, C.tealDeep]),
                                                                         center: CGPoint(x: r * 0.8, y: r * 0.6), startRadius: 0, endRadius: r * 1.2))
                        var arc = Path()
                        arc.addArc(center: c, radius: r * 0.66, startAngle: .degrees(200), endAngle: .degrees(270), clockwise: false)
                        ctx.stroke(arc, with: .color(.white.opacity(0.5)), style: StrokeStyle(lineWidth: 3, lineCap: .round))
                    }
                }
                VStack(spacing: -6) { Big("KICK", 40, C.bg); Big("START", 40, C.bg) }
            }
            .frame(width: 196, height: 196)
            .contentShape(Circle())
        }
        .buttonStyle(PressStyle(scale: 0.97))
        .accessibilityLabel("Kick start")
    }
}

struct ProfileView: View {
    @EnvironmentObject var model: AppModel
    @State private var name = ""
    @State private var bike = ""
    @State private var auto = true
    @State private var lines = true

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                H("RIDER", 26, spacing: 0.08)
                T("Goes on your ride cards. Stays on this phone.", 14, C.dim)
                Field($name, hint: "Your name", caps: .words)
                Field($bike, hint: "Your bike, e.g. Himalayan 450", caps: .words)
                Toggle2(text: "Auto pause at signals and chai stops", on: $auto)
                Toggle2(text: "Speed commentary", on: $lines)
                Spacer().frame(height: 6)
                Btn("Save") {
                    let s = model.store
                    s.rider = name.trimmingCharacters(in: .whitespacesAndNewlines)
                    s.bike = bike.trimmingCharacters(in: .whitespacesAndNewlines)
                    s.autoPause = auto; s.speedLines = lines
                    model.changed(); model.over = .none
                }
            }
            .padding(22)
        }
        .scrollDismissesKeyboard(.interactively)
        .onAppear { let s = model.store; name = s.rider; bike = s.bike; auto = s.autoPause; lines = s.speedLines }
    }
}

struct Toggle2: View {
    let text: String
    @Binding var on: Bool

    var body: some View {
        Panel(radius: 20, pad: 16, action: { on.toggle() }) {
            HStack {
                T(text, 15).frame(maxWidth: .infinity, alignment: .leading)
                Pill(on ? "ON" : "OFF", on ? C.teal : C.faint, filled: on)
            }
        }
    }
}
