import SwiftUI
import RaahiCore

struct TripsView: View {
    @EnvironmentObject var model: AppModel
    @State private var name = ""

    var body: some View {
        let store = model.store
        let trips = store.trips.sorted { $0.createdAt > $1.createdAt }
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 12) {
                VStack(alignment: .leading, spacing: 0) {
                    H("TRIPS", 30, spacing: 0.08)
                    T("A trip is many rides under one name. Ladakh in nine days, Goa over a long weekend. Every day gets its own ride, the trip adds them up.", 14, C.dim)
                        .padding(.top, 6).padding(.bottom, 6)
                }
                HStack(spacing: 10) {
                    Field($name, hint: "Name the trip, e.g. Spiti loop", onDone: add)
                    Btn("Plan", wide: false, action: add)
                }
                if trips.isEmpty { T(Lines.emptyTrips, 15, C.dim).padding(.top, 10) }
                ForEach(trips) { t in
                    let rides = store.ridesOf(t.id)
                    let active = store.activeTrip == t.id
                    Panel(color: active ? C.teal.opacity(0.10) : C.card, action: { model.over = .trip(id: t.id) }) {
                        HStack {
                            H(t.name.uppercased(), 24, spacing: 0.04).frame(maxWidth: .infinity, alignment: .leading)
                            if active { Pill("RIDING THIS", C.teal, filled: true) }
                        }
                        Spacer().frame(height: 10)
                        HStack(alignment: .top, spacing: 0) {
                            Stat("Distance", Fmt.grouped(kInt(rides.reduce(0.0) { $0 + $1.km })), "km", size: 28, color: C.teal)
                            Stat("Days", String(TripDay.days(rides).count), size: 28)
                            Stat("Packed", "\(t.packedCount)/\(t.pack.count)", size: 28)
                        }
                    }
                }
            }
            .padding(.horizontal, 20).padding(.top, 16).padding(.bottom, 24)
        }
        .scrollDismissesKeyboard(.interactively)
    }

    private func add() {
        let n = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !n.isEmpty else { return }
        let t = Trip(id: Store.newId(), name: n, createdAt: Fmt.nowMs())
        model.store.add(t)
        name = ""
        model.changed()
        model.over = .trip(id: t.id)
    }
}

struct TripView: View {
    @EnvironmentObject var model: AppModel
    let tripId: String
    @State private var text = ""
    @State private var who = ""
    @State private var confirm = false
    @State private var sharing: ShareItems?

    private var store: Store { model.store }

    var body: some View {
        if let trip = store.trip(tripId) {
            content(trip)
        } else {
            Color.clear
        }
    }

    private func content(_ trip: Trip) -> some View {
        let rides = store.ridesOf(trip.id)
        let days = TripDay.days(rides)
        let active = store.activeTrip == trip.id
        // not yet packed first, otherwise in the order they were added
        let pack = trip.pack.filter { !$0.done } + trip.pack.filter { $0.done }

        return ScrollView {
            LazyVStack(alignment: .leading, spacing: 10) {
                VStack(alignment: .leading, spacing: 0) {
                    HStack {
                        Pill("BACK", C.dim) { model.over = .none }
                        Spacer()
                        Pill(active ? "RIDING THIS TRIP" : "RIDE THIS TRIP", C.teal, filled: active) {
                            store.activeTrip = active ? nil : trip.id
                            model.changed()
                        }
                    }
                    H(trip.name.uppercased(), 34, lines: 2, spacing: 0.04).fixedSize(horizontal: false, vertical: true).padding(.top, 16)
                    T(active ? "New rides get added here on their own." : "Tap \"Ride this trip\" before you leave. Each day's ride then lands here.", 14, C.dim).padding(.top, 4)
                }
                Panel {
                    HStack(alignment: .lastTextBaseline, spacing: 0) { Big(Fmt.grouped(kInt(rides.reduce(0.0) { $0 + $1.km })), 60, C.teal); H("  km", 22, C.dim) }
                    Spacer().frame(height: 10)
                    HStack(alignment: .top, spacing: 0) {
                        Stat("Days", String(days.count), size: 26)
                        Stat("Saddle time", Fmt.dur(rides.reduce(Int64(0)) { $0 + $1.movingMs }), size: 26)
                        Stat("Top", String(kInt(rides.map { $0.maxKmh }.max() ?? 0)), "km/h", size: 26)
                    }
                }
                ForEach(Array(days.enumerated()), id: \.element.id) { i, day in
                    HStack(alignment: .lastTextBaseline, spacing: 0) {
                        H("DAY \(i + 1)", 20, C.teal, spacing: 0.1)
                        T("   \(day.day)  ·  \(kInt(day.km)) km", 13, C.dim)
                    }
                    .padding(.top, 10).padding(.leading, 2)
                    ForEach(day.rides) { r in
                        RideRow(ride: r) { model.over = .summary(id: r.id, fresh: false) }
                    }
                }
                VStack(alignment: .leading, spacing: 0) {
                    HStack {
                        H("PACKING AND WHO BRINGS WHAT", 20, spacing: 0.08).minimumScaleFactor(0.7).frame(maxWidth: .infinity, alignment: .leading)
                        if !trip.pack.isEmpty { Pill("SEND", C.teal) { sharing = ShareItems(items: [trip.packText]) } }
                    }
                    .padding(.top, 16)
                    T(Lines.packPuns[trip.name.count % Lines.packPuns.count], 13, C.dim).padding(.top, 4)
                }
                HStack(spacing: 8) {
                    Field($text, hint: "Add an item", size: 15, onDone: { add(trip) }).layoutPriority(1)
                    Field($who, hint: "Who", size: 15, caps: .words, onDone: { add(trip) }).frame(width: 92)
                    Btn("+", wide: false) { add(trip) }
                }
                if trip.pack.isEmpty {
                    Pill("ADD THE USUAL RIDER KIT", C.teal) {
                        var t = trip
                        for g in Lines.starterPack { for item in g.items { t.pack.append(PackItem(id: Store.newId(), text: item, group: g.group)) } }
                        save(t)
                    }
                }
                ForEach(pack) { p in
                    HStack(spacing: 0) {
                        Button { toggle(trip, p) } label: {
                            HStack(spacing: 0) {
                                ZStack {
                                    RoundedRectangle(cornerRadius: 8, style: .continuous).fill(p.done ? C.teal : C.card2)
                                    if p.done { H("✓", 16, C.bg) }
                                }
                                .frame(width: 24, height: 24)
                                Spacer().frame(width: 12)
                                VStack(alignment: .leading, spacing: 2) {
                                    T(p.text, 15, p.done ? C.faint : C.text, lines: 2)
                                    if !p.group.trimmingCharacters(in: .whitespaces).isEmpty { Tag(p.group, C.faint) }
                                }
                                .frame(maxWidth: .infinity, alignment: .leading)
                                if !p.who.trimmingCharacters(in: .whitespaces).isEmpty { Pill(p.who.uppercased(), C.amber) }
                            }
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        Spacer().frame(width: 6)
                        Button { remove(trip, p) } label: {
                            H("×", 22, C.faint, .medium).padding(.horizontal, 8).padding(.vertical, 4).contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel("Remove \(p.text)")
                    }
                    .padding(.horizontal, 14).padding(.vertical, 12)
                    .background(C.card)
                    .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
                }
                Spacer().frame(height: 16)
                if !confirm {
                    Pill("DELETE THIS TRIP", C.red) { confirm = true }
                } else {
                    HStack(spacing: 10) {
                        T("Rides stay, the trip goes.", 14, C.dim)
                        Pill("DELETE", C.red, filled: true) { store.delete(trip); model.changed(); model.over = .none }
                        Pill("KEEP", C.teal) { confirm = false }
                    }
                }
            }
            .padding(.horizontal, 20).padding(.top, 12).padding(.bottom, 30)
        }
        .scrollDismissesKeyboard(.interactively)
        .sheet(item: $sharing) { s in ShareSheet(items: s.items) }
    }

    private func save(_ t: Trip) { store.update(t); model.changed() }

    private func add(_ trip: Trip) {
        let item = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !item.isEmpty else { return }
        var t = trip
        t.pack.append(PackItem(id: Store.newId(), text: item, who: who.trimmingCharacters(in: .whitespacesAndNewlines)))
        text = ""
        save(t)
    }

    private func toggle(_ trip: Trip, _ p: PackItem) {
        var t = trip
        if let i = t.pack.firstIndex(where: { $0.id == p.id }) { t.pack[i].done.toggle(); save(t) }
    }

    private func remove(_ trip: Trip, _ p: PackItem) {
        var t = trip
        t.pack.removeAll { $0.id == p.id }
        save(t)
    }
}
