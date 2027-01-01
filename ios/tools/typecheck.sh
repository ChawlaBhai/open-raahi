#!/bin/bash
# Type-checks the iOS app sources on a Mac that has only the Xcode Command Line Tools.
#
# How: the Command Line Tools ship the iOS frameworks (UIKit, SwiftUI, MapKit, CarPlay, AVFAudio) in their
# Mac Catalyst form, so the Swift compiler can check every call and type in Raahi/ against them with the
# target arm64-apple-ios17.0-macabi. It is a type check, not a build of the iPhone app.
#
# One workaround: the SwiftUI macro plugin behind @State is not in the Command Line Tools, so the check runs
# on a temporary copy where @State is swapped for an equivalent hand-written property wrapper.
# The real sources are never changed.
set -u
cd "$(dirname "$0")/.." || exit 1
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
SDK=$(xcrun --show-sdk-path)
FLAGS="-target arm64-apple-ios17.0-macabi -sdk $SDK -Fsystem $SDK/System/iOSSupport/System/Library/Frameworks -I $SDK/System/iOSSupport/usr/lib/swift -swift-version 5"

swiftc $FLAGS -emit-module -module-name RaahiCore -parse-as-library -emit-module-path "$TMP/RaahiCore.swiftmodule" RaahiCore/Sources/RaahiCore/*.swift || exit 1

mkdir "$TMP/src"
find Raahi -name '*.swift' | while read -r f; do sed 's/@State /@StateShim /g' "$f" > "$TMP/src/$(echo "$f" | tr '/' '_')"; done
cat > "$TMP/src/zz_shim.swift" <<'X'
import SwiftUI
@propertyWrapper struct StateShim<V>: DynamicProperty {
    private var s: SwiftUI.State<V>
    init(wrappedValue: V) { s = SwiftUI.State(initialValue: wrappedValue) }
    var wrappedValue: V { get { s.wrappedValue } nonmutating set { s.wrappedValue = newValue } }
    var projectedValue: Binding<V> { s.projectedValue }
}
X
swiftc $FLAGS -typecheck -I "$TMP" -module-name Raahi -parse-as-library "$TMP"/src/*.swift 2>&1 | sed "s|$TMP/src/||g"
status=${PIPESTATUS[0]}
if [ "$status" -eq 0 ]; then echo "TYPE CHECK PASSED: $(find Raahi -name '*.swift' | wc -l | tr -d ' ') app files"; else echo "TYPE CHECK FAILED"; fi
exit "$status"
