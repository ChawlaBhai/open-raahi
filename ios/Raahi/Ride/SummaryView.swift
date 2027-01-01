import SwiftUI
import PhotosUI
import UIKit
import RaahiCore

struct SummaryView: View {
    @EnvironmentObject var model: AppModel
    let rideId: String
    let fresh: Bool

    @State private var card: UIImage?
    @State private var name = ""
    @State private var confirmDelete = false
    @State private var pts: [Fix] = []
    @State private var thinPts: [Fix] = []
    @State private var shot: (image: UIImage, xy: [CGPoint])?
    @State private var picking = false
    @State private var picked: PhotosPickerItem?
    @State private var camera = false
    @State private var sharing: ShareItems?
    @State private var renderToken = 0

    private var store: Store { model.store }
    private var ride: Ride? { store.ride(rideId) }

    var body: some View {
        if let ride = ride {
            content(ride)
        } else {
            Color.clear
        }
    }

    private func content(_ ride: Ride) -> some View {
        ScrollView {
            VStack(spacing: 0) {
                HStack {
                    Pill("BACK", C.dim) { model.closeSummary() }
                    Spacer()
                    if fresh { Pill("KICKSTAND DOWN", C.teal) }
                }
                .padding(.vertical, 12)
                if fresh {
                    T(Lines.verdict(km: ride.km, maxKmh: ride.maxKmh, movingMin: ride.movingMs / 60000), 16, C.text)
                        .frame(maxWidth: .infinity, alignment: .leading).padding(.bottom, 14)
                }
                GeometryReader { g in
                    ZStack {
                        C.card
                        if let card = card { Image(uiImage: card).resizable().scaledToFill() }
                    }
                    .frame(width: g.size.width, height: g.size.height)
                    .clipShape(RoundedRectangle(cornerRadius: 30, style: .continuous))
                }
                .aspectRatio(9.0 / 16.0, contentMode: .fit)
                .padding(.horizontal, 32)
                Spacer().frame(height: 16)
                HStack(spacing: 10) {
                    Btn("Share") { share(ride) }
                    Btn("Photo", ghost: true) { picking = true }
                    Btn("Camera", ghost: true) {
                        if UIImagePickerController.isSourceTypeAvailable(.camera) { camera = true } else { model.say("No camera on this device.") }
                    }
                }
                Spacer().frame(height: 14)
                Field($name, hint: "Name this ride", onDone: { rename(ride) })
                T("Press done on the keyboard to put the name on the card.", 12, C.faint)
                    .frame(maxWidth: .infinity, alignment: .leading).padding(.top, 6).padding(.leading, 4)
                Spacer().frame(height: 14)
                Panel {
                    HStack(alignment: .top, spacing: 0) {
                        Stat("Distance", Fmt.km(ride.distanceM), "km", size: 30, color: C.teal)
                        Stat("Saddle time", Fmt.dur(ride.movingMs), size: 30)
                    }
                    Spacer().frame(height: 14)
                    HStack(alignment: .top, spacing: 0) {
                        Stat("Average", String(kInt(ride.avgKmh)), "km/h", size: 26)
                        Stat("Top", String(kInt(ride.maxKmh)), "km/h", size: 26)
                    }
                    Spacer().frame(height: 14)
                    HStack(alignment: .top, spacing: 0) {
                        Stat("Stopped", Fmt.dur(ride.stoppedMs), size: 26)
                        Stat("Climb", String(kInt(ride.climbM)), "m", size: 26)
                    }
                    T("\(Fmt.day(ride.startedAt)), \(Fmt.time(ride.startedAt)) to \(Fmt.time(ride.endedAt))", 13, C.dim).padding(.top, 14)
                }
                Spacer().frame(height: 14)
                RideMap(points: thinPts)
                    .frame(height: 300).frame(maxWidth: .infinity)
                    .background(C.card)
                    .clipShape(RoundedRectangle(cornerRadius: 28, style: .continuous))
                if !store.trips.isEmpty {
                    Spacer().frame(height: 14)
                    Tag("Part of a trip").frame(maxWidth: .infinity, alignment: .leading).padding(.leading, 4).padding(.bottom, 8)
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            Pill("NONE", ride.tripId == nil ? C.teal : C.dim, filled: ride.tripId == nil) { assign(ride, nil) }
                            ForEach(store.trips) { t in
                                Pill(t.name.uppercased(), ride.tripId == t.id ? C.teal : C.dim, filled: ride.tripId == t.id) { assign(ride, t.id) }
                            }
                        }
                    }
                }
                Spacer().frame(height: 18)
                Pill("EXPORT GPX", C.dim) { exportGpx(ride) }
                Spacer().frame(height: 14)
                if !confirmDelete {
                    Pill("DELETE THIS RIDE", C.red) { confirmDelete = true }
                } else {
                    HStack(spacing: 10) {
                        T("Gone for good. Sure?", 14, C.dim)
                        Pill("YES, DELETE", C.red, filled: true) { store.delete(ride); model.changed(); model.closeSummary() }
                        Pill("KEEP", C.teal) { confirmDelete = false }
                    }
                }
                Spacer().frame(height: 30)
            }
            .padding(.horizontal, 20)
        }
        .scrollDismissesKeyboard(.interactively)
        .onAppear {
            name = ride.name
            pts = store.track(ride.id)
            thinPts = Geo.thin(pts)
            render()
            Maps.shot(pts, width: 1080, height: 1200) { image, xy in
                if let image = image, let xy = xy { shot = (image, xy); render() }
            }
        }
        .photosPicker(isPresented: $picking, selection: $picked, matching: .images)
        .onChange(of: picked) { _, item in
            guard let item = item else { return }
            picked = nil
            Task {
                let data = try? await item.loadTransferable(type: Data.self)
                await MainActor.run {
                    if let data = data, let image = UIImage(data: data) { setPhoto(image) } else { model.say("Couldn't read that photo.") }
                }
            }
        }
        .fullScreenCover(isPresented: $camera) {
            CameraPicker { image in if let image = image { setPhoto(image) } }.ignoresSafeArea()
        }
        .sheet(item: $sharing) { s in ShareSheet(items: s.items) }
    }

    // MARK: actions

    /// Draws the preview card off the main thread; the newest request wins.
    private func render() {
        guard let ride = ride else { return }
        renderToken += 1
        let token = renderToken
        let pts = self.pts, rider = store.rider, tripLine = store.tripLine(for: ride), shot = self.shot
        let photoURL = store.photoURL(ride)
        DispatchQueue.global(qos: .userInitiated).async {
            let photo = photoURL.flatMap { ShareCard.decode($0, want: 720) }
            let img = ShareCard.render(ride: ride, points: pts, rider: rider, tripLine: tripLine, W: 720, H: 1280, photo: photo, map: shot?.image, mapXY: shot?.xy)
            DispatchQueue.main.async { if token == renderToken { card = img } }
        }
    }

    private func rename(_ ride: Ride) {
        let n = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !n.isEmpty else { name = ride.name; return }
        var r = ride; r.name = n
        store.update(r); model.changed(); render()
    }

    private func assign(_ ride: Ride, _ tripId: String?) {
        var r = ride; r.tripId = tripId
        store.update(r); model.changed(); render()
    }

    private func setPhoto(_ image: UIImage) {
        guard let ride = ride, let data = ShareCard.shrink(image, maxSide: 2160).jpegData(compressionQuality: 0.9),
              store.setPhoto(data, for: ride) != nil else { model.say("Couldn't save that photo."); return }
        model.changed(); render()
    }

    private func share(_ ride: Ride) {
        let photo = store.photoURL(ride).flatMap { ShareCard.decode($0, want: 1080) }
        let img = ShareCard.render(ride: ride, points: pts, rider: store.rider, tripLine: store.tripLine(for: ride), photo: photo, map: shot?.image, mapXY: shot?.xy)
        guard let url = ShareCard.toFile(img, name: "raahi-\(ride.id).jpg") else { model.say("Couldn't make the card."); return }
        sharing = ShareItems(items: [url, ride.shareText])
    }

    private func exportGpx(_ ride: Ride) {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("share", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let url = dir.appendingPathComponent(GPX.fileName(ride))
        do {
            try GPX.export(ride, points: pts).write(to: url, atomically: true, encoding: .utf8)
            sharing = ShareItems(items: [url])
        } catch { model.say("Couldn't write the GPX file.") }
    }
}

/// The system camera, for a photo straight onto the card.
struct CameraPicker: UIViewControllerRepresentable {
    let onDone: (UIImage?) -> Void
    @Environment(\.dismiss) private var dismiss

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    func makeUIViewController(context: Context) -> UIImagePickerController {
        let p = UIImagePickerController()
        p.sourceType = .camera
        p.delegate = context.coordinator
        return p
    }

    func updateUIViewController(_ vc: UIImagePickerController, context: Context) {}

    final class Coordinator: NSObject, UIImagePickerControllerDelegate, UINavigationControllerDelegate {
        let parent: CameraPicker
        init(_ parent: CameraPicker) { self.parent = parent }

        func imagePickerController(_ picker: UIImagePickerController, didFinishPickingMediaWithInfo info: [UIImagePickerController.InfoKey: Any]) {
            parent.onDone(info[.originalImage] as? UIImage)
            parent.dismiss()
        }

        func imagePickerControllerDidCancel(_ picker: UIImagePickerController) {
            parent.onDone(nil)
            parent.dismiss()
        }
    }
}
