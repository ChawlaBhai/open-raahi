import SwiftUI
import MapKit
import UIKit
import RaahiCore

/// Apple Maps in its dark style. No key, no account, nothing to host.
/// (The Android app draws OpenStreetMap tiles with MapLibre; on iOS MapKit is the built-in equivalent.)
enum Maps {
    static let credit = "Map: Apple Maps"
    static let teal = UIColor(hex: 0x19F0DC)

    static func coords(_ pts: [Fix]) -> [CLLocationCoordinate2D] { pts.map { CLLocationCoordinate2D(latitude: $0.lat, longitude: $0.lon) } }

    /// The box around a set of points, or nil for fewer than two.
    static func bounds(_ c: [CLLocationCoordinate2D]) -> (minLat: Double, maxLat: Double, minLon: Double, maxLon: Double)? {
        guard c.count >= 2 else { return nil }
        var a = (c[0].latitude, c[0].latitude, c[0].longitude, c[0].longitude)
        for p in c { a.0 = min(a.0, p.latitude); a.1 = max(a.1, p.latitude); a.2 = min(a.2, p.longitude); a.3 = max(a.3, p.longitude) }
        return (a.0, a.1, a.2, a.3)
    }

    /// A still picture of the map under a ride, with the route's pixel positions, for the share card.
    /// Calls back on the main queue, with nils if the map could not be drawn within nine seconds.
    static func shot(_ pts: [Fix], width: CGFloat, height: CGFloat, done: @escaping (UIImage?, [CGPoint]?) -> Void) {
        let c = coords(pts)
        guard let b = bounds(c) else { done(nil, nil); return }
        // widen the box so the route keeps clear of the card edges
        let dLat = max(b.maxLat - b.minLat, 0.002) * 0.28
        let dLon = max(b.maxLon - b.minLon, 0.002) * 0.28
        let o = MKMapSnapshotter.Options()
        o.region = MKCoordinateRegion(center: CLLocationCoordinate2D(latitude: (b.minLat + b.maxLat) / 2, longitude: (b.minLon + b.maxLon) / 2),
                                      span: MKCoordinateSpan(latitudeDelta: min((b.maxLat - b.minLat) + 2 * dLat, 170),
                                                             longitudeDelta: min((b.maxLon - b.minLon) + 2 * dLon, 350)))
        o.size = CGSize(width: width, height: height)
        o.mapType = .mutedStandard
        o.pointOfInterestFilter = .excludingAll
        o.traitCollection = UITraitCollection { traits in
            traits.userInterfaceStyle = .dark
            traits.displayScale = 1                         // one pixel per point, so the card maths is in pixels
        }
        let snap = MKMapSnapshotter(options: o)
        var finished = false
        snap.start(with: .main) { s, _ in
            if finished { return }
            finished = true
            guard let s = s else { done(nil, nil); return }
            done(s.image, c.map { s.point(for: $0) })
        }
        DispatchQueue.main.asyncAfter(deadline: .now() + 9) {
            if finished { return }
            finished = true
            snap.cancel()
            done(nil, nil)
        }
    }
}

final class RouteLine: MKPolyline {
    var glow = false
}

final class Dot: MKPointAnnotation {
    var isMe = false
}

/// The map with the ride drawn on it. `follow` keeps the camera behind the rider;
/// otherwise the whole route is fitted..
struct RideMap: UIViewRepresentable {
    var points: [Fix]
    var follow: Bool = false
    var me: CLLocationCoordinate2D? = nil
    var gestures: Bool = true

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIView(context: Context) -> MKMapView {
        let v = MKMapView(frame: .zero)
        v.delegate = context.coordinator
        v.overrideUserInterfaceStyle = .dark
        v.mapType = .mutedStandard
        v.pointOfInterestFilter = .excludingAll
        v.showsCompass = false
        v.showsTraffic = false
        v.isRotateEnabled = gestures
        v.isScrollEnabled = gestures
        v.isZoomEnabled = gestures
        v.isPitchEnabled = false
        return v
    }

    func updateUIView(_ v: MKMapView, context: Context) { context.coordinator.apply(self, to: v) }

    final class Coordinator: NSObject, MKMapViewDelegate {
        private var lines: [RouteLine] = []
        private var meDot: Dot?
        private var signature = ""
        private var fitted = ""

        func apply(_ m: RideMap, to v: MKMapView) {
            let pts = m.points
            let here = m.me ?? pts.last.map { CLLocationCoordinate2D(latitude: $0.lat, longitude: $0.lon) }
            let sig = "\(pts.count)|\(pts.last?.t ?? 0)|\(here?.latitude ?? 0),\(here?.longitude ?? 0)"
            if sig == signature { return }
            signature = sig

            // route: a wide soft line under a sharp one
            v.removeOverlays(lines)
            lines = []
            if pts.count >= 2 {
                var c = Maps.coords(pts)
                let glow = RouteLine(coordinates: &c, count: c.count); glow.glow = true
                let line = RouteLine(coordinates: &c, count: c.count)
                lines = [glow, line]
                v.addOverlays(lines, level: .aboveRoads)
            }

            // the rider
            if let here = here {
                if let d = meDot { d.coordinate = here } else {
                    let d = Dot(); d.isMe = true; d.coordinate = here
                    meDot = d; v.addAnnotation(d)
                }
            } else if let d = meDot { v.removeAnnotation(d); meDot = nil }

            if m.follow {
                guard let here = here else { return }
                let heading = pts.count >= 4 ? Geo.bearing(pts[pts.count - 4], pts[pts.count - 1]) : v.camera.heading
                let cam = MKMapCamera(lookingAtCenter: here, fromDistance: 1100, pitch: 50, heading: heading)
                v.setCamera(cam, animated: v.bounds.width > 0)
            } else {
                // fit once per route, so the rider's own pinching is not undone on every refresh
                let key = "\(pts.count)|\(m.me != nil)"
                if key == fitted { return }
                fitted = key
                var all = Maps.coords(pts)
                if let me = m.me { all.append(me) }
                if all.count >= 2 {
                    var rect = MKMapRect.null
                    for c in all { let p = MKMapPoint(c); rect = rect.union(MKMapRect(x: p.x, y: p.y, width: 0, height: 0)) }
                    if rect.width < 200 && rect.height < 200 { rect = rect.insetBy(dx: -800, dy: -800) }
                    v.setVisibleMapRect(rect, edgePadding: UIEdgeInsets(top: 48, left: 48, bottom: 48, right: 48), animated: false)
                } else if let here = here {
                    v.setRegion(MKCoordinateRegion(center: here, latitudinalMeters: 5000, longitudinalMeters: 5000), animated: false)
                }
            }
        }

        func mapView(_ mapView: MKMapView, rendererFor overlay: MKOverlay) -> MKOverlayRenderer {
            guard let line = overlay as? RouteLine else { return MKOverlayRenderer(overlay: overlay) }
            let r = MKPolylineRenderer(polyline: line)
            r.strokeColor = line.glow ? Maps.teal.withAlphaComponent(0.28) : Maps.teal
            r.lineWidth = line.glow ? 13 : 4.5
            r.lineCap = .round
            r.lineJoin = .round
            return r
        }

        func mapView(_ mapView: MKMapView, viewFor annotation: MKAnnotation) -> MKAnnotationView? {
            guard let dot = annotation as? Dot else { return nil }
            let id = dot.isMe ? "me" : "other"
            let view = mapView.dequeueReusableAnnotationView(withIdentifier: id) ?? MKAnnotationView(annotation: annotation, reuseIdentifier: id)
            view.annotation = annotation
            view.image = dot.isMe ? Coordinator.meImage : Coordinator.otherImage
            view.displayPriority = .required
            view.zPriority = dot.isMe ? .max : .defaultUnselected
            view.isEnabled = false
            return view
        }

        private static func circle(fill: UIColor, stroke: UIColor, radius: CGFloat, width: CGFloat) -> UIImage {
            let side = (radius + width) * 2
            return UIGraphicsImageRenderer(size: CGSize(width: side, height: side)).image { ctx in
                let rect = CGRect(x: width / 2, y: width / 2, width: side - width, height: side - width)
                fill.setFill(); stroke.setStroke()
                let p = UIBezierPath(ovalIn: rect); p.lineWidth = width
                p.fill(); p.stroke()
                _ = ctx
            }
        }
        private static let meImage = circle(fill: .white, stroke: Maps.teal, radius: 8, width: 4)
        private static let otherImage = circle(fill: UIColor(hex: 0xFFB23E), stroke: UIColor(hex: 0x050908), radius: 8, width: 3)
    }
}
