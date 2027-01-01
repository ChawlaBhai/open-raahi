# Raahi for iPhone

A starting point for Raahi on iOS: ride recording, the ride card, trips and a CarPlay screen in SwiftUI, on top of a tested core package. It follows the Android app (`../app`) for behaviour, wording and look. Navigation, the garage, the convoy and the Tripper Dash are not in it.

## Read this first: what has and has not been tested

This was written on a Mac with only the Xcode Command Line Tools. An iPhone app cannot be built or run without Xcode.

| Part | State |
|---|---|
| `RaahiCore` (ride engine, data, copy, formats, GPX) | **Built and tested.** `swift test` passes: 45 tests in 8 suites. |
| App sources in `Raahi/` (11 Swift files) | **Type-checked, never built or run as an app.** Every file passes `swiftc -parse`, and the whole app type-checks against the Mac Catalyst copy of the iOS 17 frameworks with `tools/typecheck.sh`. That catches wrong API names and types. It does not prove the screens look right or behave right on an iPhone. |
| GPS tracking, the live map, the share card, CarPlay, camera, photo picker | **Never run.** |
| `project.yml` | **Never run** through XcodeGen. |

Expect to fix small things the first time it is built in Xcode.

## What is here

```
ios/
  project.yml              XcodeGen spec: app target, RaahiCore package, bundle id app.openraahi
  RaahiCore/               Swift package, Foundation only
    Sources/RaahiCore/
      RideEngine.swift     GPS fixes to distance, moving time, top speed, climb, auto pause (same constants as Android)
      Lines.swift          Every line the app says, word for word from Lines.kt
      Model.swift          Ride, Trip, PackItem, trip days, packing list text
      Store.swift          rides.json, trips.json, track files, settings; finish and recover a ride
      Fmt.swift            Durations, distances, dates
      GPX.swift            GPX 1.1 export
    Tests/RaahiCoreTests/  The Android unit tests ported, plus more
  Raahi/
    App/                   App entry, tab bar, app model
    Ride/                  Home, live screen, tracker (CoreLocation), summary, share card
    Trips/                 Trips list, trip page, packing list
    CarPlay/               CarPlay scene
    UI/                    Theme, map view
    Resources/             Barlow Condensed fonts, app icon, logo
    Info.plist             Usage strings, background modes, CarPlay scene
    Raahi.entitlements         CarPlay (Simulator, and devices after Apple approves)
    Raahi-Device.entitlements  Empty (real iPhone before approval)
  tools/typecheck.sh       The type check described above
```

## Build it (once Xcode is installed)

1. Install Xcode 15 or newer from the App Store and open it once so it finishes installing.
2. Install XcodeGen: `brew install xcodegen`.
3. Generate and open the project:
   ```bash
   cd ios
   xcodegen generate
   open Raahi.xcodeproj
   ```
4. In Xcode, select the **Raahi** target, open **Signing & Capabilities**, and pick your team.
5. Simulator: choose an iPhone simulator and press Run. To see the CarPlay screen, use the Simulator menu **I/O > External Displays > CarPlay**.
6. Real iPhone: plug it in, choose it as the destination, press Run. Device builds use `Raahi-Device.entitlements`, which is empty, so they sign with an ordinary Apple developer account.

Without XcodeGen: create a new iOS App project named Raahi (SwiftUI, bundle id `app.openraahi`, iOS 17), delete its generated Swift files, drag in the `Raahi/` folder, add `RaahiCore` under **Package Dependencies > Add Local**, and set the target's Info.plist and entitlements files to the ones in `Raahi/`.

Run the core tests any time, with or without Xcode:

```bash
cd ios/RaahiCore
swift build
swift test
```

## What needs Apple's approval

**CarPlay** uses an entitlement that Apple grants per developer account on request. The category here is **Driving Task** (`com.apple.developer.carplay-driving-task`). Request it at https://developer.apple.com/contact/carplay/ . Apple decides case by case and may refuse. Until then the CarPlay screen runs only in the Simulator.

After Apple approves it, change this line in `project.yml` and generate the project again:

```yaml
"CODE_SIGN_ENTITLEMENTS[sdk=iphoneos*]": Raahi/Raahi.entitlements
```

The rider is asked on the phone for location when a ride starts, and for the camera when taking a card photo.

## Where it differs from the Android app

- **Map.** Android draws OpenStreetMap data with MapLibre. iOS uses Apple's MapKit in its dark style, which needs no key. The card credit reads "Map: Apple Maps".
- **Tracking in the background.** iOS has no foreground service. The app uses the location background mode, and iOS shows its own blue indicator. There is no Pause button on the lock screen.
- **Photos.** A ride's photo is stored by file name, not by full path, because the app's folder moves between installs on iOS.
- **Convoy.** To add it, port `convoy/Wire.kt` first. The messages are encrypted and both sides must agree on every byte. Finding phones on a Wi-Fi also needs Apple's multicast entitlement.

Fonts: Barlow Condensed, SIL Open Font License.
