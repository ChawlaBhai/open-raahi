import UIKit
import RaahiCore

/// Draws the ride card people post: route, numbers, the photo if there is one.
/// Same layout, proportions, fonts and colours as core/Card.kt in the Android app.
enum ShareCard {
    private static func bg(_ alpha: CGFloat) -> UIColor { UIColor(hex: 0x050908, alpha: alpha) }
    private static func white(_ alpha: CGFloat) -> UIColor { UIColor(white: 1, alpha: alpha) }
    private static let teal = UIColor(hex: 0x19F0DC)

    private static func font(_ name: String, _ size: CGFloat) -> UIFont { UIFont(name: name, size: size) ?? UIFont.boldSystemFont(ofSize: size) }

    private static func attributed(_ s: String, _ font: UIFont, _ color: UIColor, _ em: CGFloat) -> NSAttributedString {
        NSAttributedString(string: s, attributes: [.font: font, .foregroundColor: color, .kern: em * font.pointSize])
    }

    private static func width(_ s: String, _ font: UIFont, _ em: CGFloat) -> CGFloat { attributed(s, font, .white, em).size().width }

    /// Draws text with its baseline at `y`, the way Android's Canvas.drawText does.
    private static func text(_ s: String, x: CGFloat, baseline y: CGFloat, _ font: UIFont, _ color: UIColor, em: CGFloat = 0, right: Bool = false) {
        let a = attributed(s, font, color, em)
        a.draw(at: CGPoint(x: right ? x - a.size().width : x, y: y - font.ascender))
    }

    private static func ellip(_ s: String, _ font: UIFont, _ em: CGFloat, max: CGFloat) -> String {
        if width(s, font, em) <= max { return s }
        var t = s
        while t.count > 2 && width(t + "…", font, em) > max { t.removeLast() }
        return t + "…"
    }

    private static func gradient(_ ctx: CGContext, _ colors: [UIColor], _ stops: [CGFloat]?, from a: CGPoint, to b: CGPoint) {
        let cg = colors.map { $0.cgColor } as CFArray
        guard let g = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: cg, locations: stops) else { return }
        ctx.drawLinearGradient(g, start: a, end: b, options: [.drawsBeforeStartLocation, .drawsAfterEndLocation])
    }

    /// `map` is a snapshot as wide as the card's top part; `mapXY` are the route's positions on it.
    static func render(ride r: Ride, points pts: [Fix], rider: String, tripLine: String? = nil,
                       W: CGFloat = 1080, H: CGFloat = 1920, photo: UIImage? = nil, map: UIImage? = nil, mapXY: [CGPoint]? = nil) -> UIImage {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        return UIGraphicsImageRenderer(size: CGSize(width: W, height: H), format: format).image { rc in
            let c = rc.cgContext
            let full = CGRect(x: 0, y: 0, width: W, height: H)
            let ital = Face.speed, cond = Face.bold, med = Face.medium
            bg(1).setFill(); c.fill(full)

            if let photo = photo, photo.size.width > 0, photo.size.height > 0 {
                let s = max(W / photo.size.width, H / photo.size.height)
                photo.draw(in: CGRect(x: (W - photo.size.width * s) / 2, y: (H - photo.size.height * s) / 2, width: photo.size.width * s, height: photo.size.height * s))
                gradient(c, [bg(0.8), bg(0.133), bg(0.2), bg(0.949)], [0, 0.28, 0.5, 0.86], from: .zero, to: CGPoint(x: 0, y: H))
            } else if let map = map, map.size.width > 0 {
                let k = W / map.size.width, mh = map.size.height * k
                map.draw(in: CGRect(x: 0, y: 0, width: W, height: mh))
                c.saveGState(); c.clip(to: CGRect(x: 0, y: 0, width: W, height: mh + 2))
                gradient(c, [bg(0.85), bg(0.2), bg(0), bg(1), bg(1)], [0, 0.2, 0.6, 0.9, 1], from: .zero, to: CGPoint(x: 0, y: mh))
                c.restoreGState()
            } else {
                gradient(c, [UIColor(hex: 0x07201E), bg(1), bg(1)], nil, from: .zero, to: CGPoint(x: W, y: H))
                white(0.047).setFill()                                     // faint grid, like a paper map
                var g: CGFloat = 0
                while g < H { c.fill(CGRect(x: 0, y: g - 1, width: W, height: 2)); g += 120 }
                g = 0
                while g < W { c.fill(CGRect(x: g - 1, y: 0, width: 2, height: H)); g += 120 }
            }

            let m = W * 0.075
            // top: brand and date
            let brand = font(ital, W * 0.062)
            text("RAAHI", x: m, baseline: m + brand.pointSize, brand, teal, em: 0.06)
            text(Fmt.date(r.startedAt).uppercased(), x: W - m, baseline: m + W * 0.056, font(med, W * 0.034), white(0.8), em: 0.04, right: true)

            // route
            let boxTop = H * 0.13, boxH = photo != nil ? H * 0.36 : H * 0.42
            let onMap = photo == nil && map != nil && mapXY != nil
            var xy: [CGPoint] = []
            if onMap, let map = map, let mapXY = mapXY {
                let k = W / map.size.width
                xy = mapXY.map { CGPoint(x: $0.x * k, y: $0.y * k) }
            } else {
                let flat = Geo.project(pts, w: Double(W), h: Double(boxH), pad: Double(W * 0.14))
                var i = 0
                while i + 1 < flat.count { xy.append(CGPoint(x: flat[i], y: flat[i + 1] + Double(boxTop))); i += 2 }
            }
            if xy.count >= 2 {
                let path = CGMutablePath()
                path.addLines(between: xy)
                // glow
                c.saveGState()
                c.setLineCap(.round); c.setLineJoin(.round)
                c.setShadow(offset: .zero, blur: 34, color: teal.withAlphaComponent(0.6).cgColor)
                c.setStrokeColor(teal.withAlphaComponent(0.47).cgColor); c.setLineWidth(30)
                c.addPath(path); c.strokePath()
                c.restoreGState()
                // the line itself, white running into teal
                c.saveGState()
                c.setLineCap(.round); c.setLineJoin(.round); c.setLineWidth(11)
                c.addPath(path); c.replacePathWithStrokedPath(); c.clip()
                gradient(c, [.white, teal], nil, from: CGPoint(x: 0, y: boxTop), to: CGPoint(x: W, y: boxTop + boxH))
                c.restoreGState()
                func dot(_ p: CGPoint, _ radius: CGFloat, _ color: UIColor) {
                    color.setFill(); c.fillEllipse(in: CGRect(x: p.x - radius, y: p.y - radius, width: radius * 2, height: radius * 2))
                }
                dot(xy[0], 15, .white); dot(xy[0], 7, bg(1)); dot(xy[xy.count - 1], 19, teal)
            }

            // the number
            var y = H * 0.665
            let big = font(ital, W * 0.30)
            let km = Fmt.km(r.distanceM)
            text(km, x: m - 6, baseline: y, big, .white, em: -0.01)
            let kw = width(km, big, -0.01)
            text("KM", x: m + kw + 22, baseline: y, font(ital, W * 0.075), teal, em: 0.04)
            y += W * 0.075
            let nameFont = font(cond, W * 0.058)
            text(ellip(r.name.uppercased(), nameFont, 0.01, max: W - 2 * m), x: m, baseline: y, nameFont, .white, em: 0.01)
            if let tripLine = tripLine, !tripLine.trimmingCharacters(in: .whitespaces).isEmpty {
                y += W * 0.05
                let f = font(med, W * 0.036)
                text(ellip(tripLine.uppercased(), f, 0.05, max: W - 2 * m), x: m, baseline: y, f, teal, em: 0.05)
            }

            // stats
            y += W * 0.075
            let stats: [(String, String)] = [("SADDLE TIME", Fmt.dur(r.movingMs)), ("AVG", "\(kInt(r.avgKmh)) km/h"),
                                             ("TOP", "\(kInt(r.maxKmh)) km/h"), ("CLIMB", "\(kInt(r.climbM)) m")]
            let cw = (W - 2 * m) / CGFloat(stats.count)
            white(0.2).setFill(); c.fill(CGRect(x: m, y: y, width: W - 2 * m, height: 2))
            y += W * 0.055
            for (i, s) in stats.enumerated() {
                let x = m + cw * CGFloat(i)
                text(s.0, x: x, baseline: y, font(med, W * 0.026), white(0.6), em: 0.1)
                text(s.1, x: x, baseline: y + W * 0.06, font(cond, W * 0.052), .white)
            }

            // foot
            let footFont = font(med, W * 0.032)
            let who = [rider, r.bike].filter { !$0.trimmingCharacters(in: .whitespaces).isEmpty }.joined(separator: "  ·  ")
            text(ellip(who, footFont, 0.03, max: W - 2 * m - (onMap ? W * 0.2 : 0)), x: m, baseline: H - m, footFont, white(0.7), em: 0.03)
            if onMap { text(Maps.credit, x: W - m, baseline: H - m, font(med, W * 0.02), white(0.4), right: true) }
        }
    }

    /// Reads a photo from disk no larger than it needs to be for the card.
    static func decode(_ url: URL, want: CGFloat) -> UIImage? {
        guard let img = UIImage(contentsOfFile: url.path) else { return nil }
        return shrink(img, maxSide: want * 2)
    }

    /// Scales a picture down (never up) and bakes in its orientation.
    static func shrink(_ img: UIImage, maxSide: CGFloat) -> UIImage {
        let big = max(img.size.width, img.size.height)
        if big <= maxSide && img.imageOrientation == .up { return img }
        let k = min(1, maxSide / max(big, 1))
        let size = CGSize(width: (img.size.width * k).rounded(), height: (img.size.height * k).rounded())
        let f = UIGraphicsImageRendererFormat(); f.scale = 1; f.opaque = true
        return UIGraphicsImageRenderer(size: size, format: f).image { _ in img.draw(in: CGRect(origin: .zero, size: size)) }
    }

    /// Writes the card as a JPEG into the temporary folder, ready for the share sheet.
    static func toFile(_ image: UIImage, name: String) -> URL? {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("share", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let url = dir.appendingPathComponent(name)
        guard let data = image.jpegData(compressionQuality: 0.93) else { return nil }
        do { try data.write(to: url, options: .atomic); return url } catch { return nil }
    }
}
