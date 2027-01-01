// swift-tools-version:5.9
import PackageDescription

// The part of Raahi that has no screen: ride engine, data, copy, formats.
// Foundation only, so it builds and tests on a Mac without Xcode.
let package = Package(
    name: "RaahiCore",
    platforms: [.iOS(.v17), .macOS(.v13)],
    products: [.library(name: "RaahiCore", targets: ["RaahiCore"])],
    targets: [
        .target(name: "RaahiCore"),
        .testTarget(name: "RaahiCoreTests", dependencies: ["RaahiCore"]),
    ]
)
