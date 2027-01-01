# Notes for anyone, person or agent, working on this code

Raahi is a native Android app for motorcycle riders: ride recording, navigation, garage, trips, convoy, and pages for Royal Enfield's Tripper Dash. Kotlin and Jetpack Compose, one module, no account, no API keys. `README.md` is the tour. This page is the short version.

## Commands

JDK 17 and the Android SDK (API 35) must be there. Set `ANDROID_HOME`, or write `sdk.dir=` into `local.properties`.

```bash
./gradlew :app:testDebugUnitTest    # all unit tests, no phone needed
./gradlew :app:assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
python3 tools/ride_sim.py emulator-5554    # a pretend ride on an emulator, after starting a ride in the app
cp relay/worker.js relay/worker.mjs && node --check relay/worker.mjs && rm relay/worker.mjs    # relay syntax
cd ios/RaahiCore && swift test      # the iPhone core package, on a Mac
```

One test needs a running relay and is skipped without one. `relay/README.md` says how to start it.

## Where things are

Under `app/src/main/java/app/raahi/`: `core/` rides, garage, backup and every outside address (`Services.kt`). `nav/` routes and guidance. `convoy/` the group link and its encryption. `dash/` the Tripper Dash. `car/` Android Auto. `ui/` the screens. Tests are in `app/src/test/`. `docs/DASH.md` explains the dash link, `docs/SERVICES.md` the map, route and search servers.

`core/RideEngine.kt`, `nav/Guide.kt`, `convoy/Wire.kt` and `dash/DashSession.kt` hold the logic with the most tests. Start there, and start with the test.

## Rules that must hold

- **Safety first.** Nothing may ask a rider to touch or read the phone while moving. The dash page and the SOS text keep their warnings.
- **No keys and no accounts.** The app works with public map servers and their limits, listed in `docs/SERVICES.md`. Keep the map credit on screen.
- **The privacy page stays true.** A new network call, permission or kind of stored data changes `ui/Legal.kt` in the same commit.
- **Old files keep opening.** Rides, trips, garage and backups are plain files on people's phones. Read old shapes, never drop them. `RestoreTest` guards this.
- **The convoy message format is shared** by the app, `relay/` and older installs. A change that older phones cannot read needs a new name in place of `raahi-convoy-v2`, so that the two never mix.
- **Nothing from a maker's app** goes into `dash/`: no keys, certificates, pictures or decompiled code. Say how you learned what you add.
- **Invented data only** in tests, examples and pictures: no real rides, plates, names or numbers.

## Leave alone

`gradle/wrapper/`, `licenses/`, the fonts in `res/font/` and the texts in `LICENSE` and `NOTICE`. The Raahi name and logo are not part of the licence. Don't commit signing keys or `local.properties`.

## Before you send it

Run the unit tests and the debug build. Say what you tried it on. Commit messages are one plain sentence about what changed for the rider.
