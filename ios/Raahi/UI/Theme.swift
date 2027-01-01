import SwiftUI
import UIKit
import RaahiCore

// Colours, type and the small building blocks every screen uses.
// Mirrors ui/Kit.kt in the Android app: near-black, teal accent, Barlow Condensed, 28 pt rounded cards.

extension Color {
    init(hex: UInt32, alpha: Double = 1) {
        self.init(.sRGB, red: Double((hex >> 16) & 0xFF) / 255, green: Double((hex >> 8) & 0xFF) / 255, blue: Double(hex & 0xFF) / 255, opacity: alpha)
    }
}

extension UIColor {
    convenience init(hex: UInt32, alpha: CGFloat = 1) {
        self.init(red: CGFloat((hex >> 16) & 0xFF) / 255, green: CGFloat((hex >> 8) & 0xFF) / 255, blue: CGFloat(hex & 0xFF) / 255, alpha: alpha)
    }
}

enum C {
    static let bg = Color(hex: 0x050908)
    static let card = Color(hex: 0x0D1514)
    static let card2 = Color(hex: 0x14201E)
    static let line = Color(hex: 0x1E2E2C)
    static let teal = Color(hex: 0x19F0DC)
    static let tealDeep = Color(hex: 0x0A7F78)
    static let amber = Color(hex: 0xFFB23E)
    static let red = Color(hex: 0xFF4D5E)
    static let text = Color(hex: 0xEAF6F4)
    static let dim = Color(hex: 0x86A09D)
    static let faint = Color(hex: 0x4F6663)
}

/// PostScript names of the bundled Barlow Condensed faces (listed under UIAppFonts in Info.plist).
enum Face {
    static let medium = "BarlowCondensed-Medium"
    static let semibold = "BarlowCondensed-SemiBold"
    static let bold = "BarlowCondensed-Bold"
    static let speed = "BarlowCondensed-ExtraBoldItalic"
}

enum Weight {
    case medium, semibold, bold
    var face: String {
        switch self {
        case .medium: return Face.medium
        case .semibold: return Face.semibold
        case .bold: return Face.bold
        }
    }
}

/// Body text in the system face.
struct T: View {
    let s: String
    var size: CGFloat = 15
    var color: Color = C.text
    var lines: Int? = nil
    var align: TextAlignment = .leading
    var spacing: CGFloat = 0

    init(_ s: String, _ size: CGFloat = 15, _ color: Color = C.text, lines: Int? = nil, align: TextAlignment = .leading, spacing: CGFloat = 0) {
        self.s = s; self.size = size; self.color = color; self.lines = lines; self.align = align; self.spacing = spacing
    }

    var body: some View {
        Text(s).font(.system(size: size)).foregroundColor(color).lineLimit(lines).multilineTextAlignment(align)
            .lineSpacing(spacing).fixedSize(horizontal: false, vertical: true)
    }
}

/// Condensed heading / number face.
struct H: View {
    let s: String
    var size: CGFloat = 22
    var color: Color = C.text
    var weight: Weight = .bold
    var lines: Int = 1
    var spacing: CGFloat = 0.01

    init(_ s: String, _ size: CGFloat = 22, _ color: Color = C.text, _ weight: Weight = .bold, lines: Int = 1, spacing: CGFloat = 0.01) {
        self.s = s; self.size = size; self.color = color; self.weight = weight; self.lines = lines; self.spacing = spacing
    }

    var body: some View {
        Text(s).font(.custom(weight.face, fixedSize: size)).tracking(spacing * size).foregroundColor(color)
            .lineLimit(lines).multilineTextAlignment(.leading)
    }
}

/// Small upper-case label above a number.
struct Tag: View {
    let s: String
    var color: Color = C.dim

    init(_ s: String, _ color: Color = C.dim) { self.s = s; self.color = color }

    var body: some View {
        Text(s.uppercased()).font(.custom(Face.semibold, fixedSize: 12)).tracking(0.14 * 12).foregroundColor(color).lineLimit(1)
    }
}

/// The big italic numbers.
struct Big: View {
    let s: String
    let size: CGFloat
    var color: Color = C.text

    init(_ s: String, _ size: CGFloat, _ color: Color = C.text) { self.s = s; self.size = size; self.color = color }

    var body: some View {
        Text(s).font(.custom(Face.speed, fixedSize: size)).tracking(-0.01 * size).foregroundColor(color)
            .lineLimit(1).minimumScaleFactor(0.5)
    }
}

struct PressStyle: ButtonStyle {
    var scale: CGFloat = 0.96
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.scaleEffect(configuration.isPressed ? scale : 1)
            .animation(.easeOut(duration: 0.12), value: configuration.isPressed)
    }
}

/// A rounded card. Tappable when it has an action.
struct Panel<Content: View>: View {
    var color: Color
    var radius: CGFloat
    var pad: CGFloat
    var action: (() -> Void)?
    let content: Content

    init(color: Color = C.card, radius: CGFloat = 28, pad: CGFloat = 20, action: (() -> Void)? = nil, @ViewBuilder content: () -> Content) {
        self.color = color; self.radius = radius; self.pad = pad; self.action = action; self.content = content()
    }

    private var box: some View {
        VStack(alignment: .leading, spacing: 0) { content }
            .padding(pad)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(color)
            .clipShape(RoundedRectangle(cornerRadius: radius, style: .continuous))
    }

    var body: some View {
        if let action = action {
            Button(action: action) { box }.buttonStyle(PressStyle(scale: 0.975))
        } else {
            box
        }
    }
}

struct Pill: View {
    let text: String
    var color: Color = C.teal
    var filled: Bool = false
    var action: (() -> Void)? = nil

    init(_ text: String, _ color: Color = C.teal, filled: Bool = false, action: (() -> Void)? = nil) {
        self.text = text; self.color = color; self.filled = filled; self.action = action
    }

    private var label: some View {
        Text(text).font(.custom(Face.semibold, fixedSize: 14)).tracking(0.04 * 14).foregroundColor(filled ? C.bg : color).lineLimit(1)
            .padding(.horizontal, 14).padding(.vertical, 8)
            .background(filled ? color : color.opacity(0.12))
            .clipShape(Capsule())
    }

    var body: some View {
        if let action = action {
            Button(action: action) { label }.buttonStyle(PressStyle())
        } else {
            label
        }
    }
}

struct Btn: View {
    let text: String
    var color: Color = C.teal
    var ghost: Bool = false
    var wide: Bool = true
    var height: CGFloat? = nil
    let action: () -> Void

    init(_ text: String, color: Color = C.teal, ghost: Bool = false, wide: Bool = true, height: CGFloat? = nil, action: @escaping () -> Void) {
        self.text = text; self.color = color; self.ghost = ghost; self.wide = wide; self.height = height; self.action = action
    }

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: 22, style: .continuous)
        Button(action: action) {
            Text(text.uppercased()).font(.custom(Face.bold, fixedSize: 17)).tracking(0.08 * 17).foregroundColor(ghost ? color : C.bg).lineLimit(1)
                .minimumScaleFactor(0.7)
                .padding(.horizontal, 22).padding(.vertical, 16)
                .frame(maxWidth: wide ? .infinity : nil)
                .frame(height: height)
                .background(ghost ? Color.clear : color)
                .clipShape(shape)
                .overlay(shape.strokeBorder(color.opacity(ghost ? 0.5 : 0), lineWidth: 1.5))
                .contentShape(shape)
        }
        .buttonStyle(PressStyle())
    }
}

struct Stat: View {
    let label: String
    let value: String
    var unit: String = ""
    var size: CGFloat = 30
    var color: Color = C.text

    init(_ label: String, _ value: String, _ unit: String = "", size: CGFloat = 30, color: Color = C.text) {
        self.label = label; self.value = value; self.unit = unit; self.size = size; self.color = color
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Tag(label)
            HStack(alignment: .lastTextBaseline, spacing: 0) {
                H(value, size, color)
                if !unit.isEmpty { H(" \(unit)", (size * 0.5).rounded(.down), C.dim, .semibold) }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

struct Field: View {
    @Binding var value: String
    let hint: String
    var size: CGFloat = 17
    var caps: TextInputAutocapitalization = .sentences
    var onDone: (() -> Void)? = nil

    init(_ value: Binding<String>, hint: String, size: CGFloat = 17, caps: TextInputAutocapitalization = .sentences, onDone: (() -> Void)? = nil) {
        self._value = value; self.hint = hint; self.size = size; self.caps = caps; self.onDone = onDone
    }

    var body: some View {
        TextField("", text: $value, prompt: Text(hint).foregroundColor(C.faint))
            .font(.system(size: size)).foregroundColor(C.text).tint(C.teal)
            .textInputAutocapitalization(caps).autocorrectionDisabled(true)
            .submitLabel(.done).onSubmit { onDone?() }
            .padding(.horizontal, 16).padding(.vertical, 14)
            .background(C.card2)
            .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
    }
}

/// The ride drawn as a glowing line. No map tiles: the shape of the road is the picture.
struct Trace: View {
    let pts: [Fix]
    var stroke: CGFloat = 3
    var color: Color = C.teal
    var dot: Bool = true

    var body: some View {
        Canvas { ctx, size in
            let xy = Geo.project(pts, w: Double(size.width), h: Double(size.height), pad: Double(stroke * 3))
            if xy.count < 4 { return }
            var p = Path()
            p.move(to: CGPoint(x: xy[0], y: xy[1]))
            var i = 2
            while i < xy.count { p.addLine(to: CGPoint(x: xy[i], y: xy[i + 1])); i += 2 }
            ctx.stroke(p, with: .color(color.opacity(0.18)), style: StrokeStyle(lineWidth: stroke * 3.2, lineCap: .round, lineJoin: .round))
            ctx.stroke(p, with: .linearGradient(Gradient(colors: [.white, color]), startPoint: .zero, endPoint: CGPoint(x: size.width, y: size.height)),
                       style: StrokeStyle(lineWidth: stroke, lineCap: .round, lineJoin: .round))
            if dot {
                let a = CGPoint(x: xy[0], y: xy[1]), b = CGPoint(x: xy[xy.count - 2], y: xy[xy.count - 1])
                let ra = stroke * 1.3, rb = stroke * 1.9
                ctx.fill(Path(ellipseIn: CGRect(x: a.x - ra, y: a.y - ra, width: ra * 2, height: ra * 2)), with: .color(.white))
                ctx.fill(Path(ellipseIn: CGRect(x: b.x - rb, y: b.y - rb, width: rb * 2, height: rb * 2)), with: .color(color))
            }
        }
    }
}

/// A line that fades in at the bottom of the screen and leaves by itself.
struct Toast: View {
    let text: String
    var body: some View {
        T(text, 14, C.text, align: .center)
            .padding(.horizontal, 18).padding(.vertical, 12)
            .background(C.card2)
            .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(C.line, lineWidth: 1))
            .padding(.horizontal, 24)
    }
}

/// The system share sheet.
struct ShareSheet: UIViewControllerRepresentable {
    let items: [Any]
    func makeUIViewController(context: Context) -> UIActivityViewController { UIActivityViewController(activityItems: items, applicationActivities: nil) }
    func updateUIViewController(_ vc: UIActivityViewController, context: Context) {}
}

struct ShareItems: Identifiable {
    let id = UUID()
    let items: [Any]
}
