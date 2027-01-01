<p align="center"><img src="assets/icon.png" width="96" alt="Raahi icon"></p>

<h1 align="center">Raahi, open edition</h1>

<p align="center">An Android app for motorcycle riders. Record the ride, find the way, look after the bike, keep the group together.</p>

<p align="center">
  <a href="https://github.com/ChawlaBhai/open-raahi/actions/workflows/build.yml"><img src="https://github.com/ChawlaBhai/open-raahi/actions/workflows/build.yml/badge.svg?branch=main" alt="Build status"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/licence-Apache--2.0-FF9D1F" alt="Licence: Apache 2.0"></a>
  <img src="https://img.shields.io/badge/Android-10%2B-3DDC84?logo=android&logoColor=white" alt="Android 10 or newer">
</p>

![Guidance up the hairpins towards Khardung La, on the phone and, at the same moment, as the app draws it for a round dash](docs/media/hero.webp)

<p align="center"><sub>Every picture here is the app on an emulator, with simulated GPS and an invented rider and group. This one runs at one and a half times the speed. The round frames are plain drawings, not the real instrument.<br>Map © OpenStreetMap contributors, OpenFreeMap, OpenMapTiles.</sub></p>

Raahi means traveller. I ride, and I wanted one app that does what four or five do today, keeps the data on the phone and still records the ride when there is no signal. No account, no ads, no API keys. This is the version to read, change and build on.

## The ride

One tap starts a GPS recording that runs with the screen off. It pauses itself when you stop, survives a killed app, and ends in a card you can share. Rides add up into trips with a packing list. GPX goes out.

![A running ride with its speed dial, the card of a finished ride of 12.6 km, and the trip it belongs to](docs/media/ride.webp)

## The road

Search, motorcycle routes with stops, turn by turn with voice, rerouting, fuel and food on the way. A route shared from Google Maps opens too. The film at the top is this part at work.

## The group

See and talk to your riders over a shared Wi-Fi or hotspot, or further apart through a relay you run. Messages are encrypted on the phones either way.

![A convoy of four moving up the same road: the list with distances on the phone, and its map enlarged](docs/media/convoy.webp)

## The dash

Raahi can draw its own pages on Royal Enfield's round Tripper Dash: trip, map, directions and convoy, changed with the joystick on the bar. Set it up while parked and never operate it while riding. [Read this first](#the-tripper-dash-before-you-use-it).

![Three dash pages side by side: the running trip, the map, and the distance to each rider](docs/media/dash.webp)

## The bike

Service reminders by distance, mileage from one full tank to the next, papers with expiry dates. It can read an Indian registration certificate from a photo, on the phone.

![The garage: a bike with its odometer and range, fuel fills with real mileage, and service jobs with the distance left](docs/media/garage.webp)

There is also a small screen for **Android Auto**, built with Google's Car App Library.

## Try it

The finished app, with its download, is at [getraahi.vercel.app](https://getraahi.vercel.app). This edition you build yourself, in the next step.

## Run it

You need JDK 17 and the Android SDK with API 35. Set `ANDROID_HOME` to the SDK, or write `sdk.dir=/path/to/sdk` in a file called `local.properties`.

```bash
git clone https://github.com/ChawlaBhai/open-raahi.git
cd open-raahi
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

Then put it on a phone with Android 10 or newer, or on an emulator:

```bash
adb install app/build/outputs/apk/debug/app-debug.apk
```

No bike at hand? In an emulator, start a ride and run `python3 tools/ride_sim.py emulator-5554`. It rides an invented route.

## How it is built

Paths are under `app/src/main/java/app/raahi/` unless they start with a folder of their own.

| Path | What is in it |
|---|---|
| `core/RideEngine.kt` | GPS fixes to distance, moving time and auto pause. Plain Kotlin |
| `core/RideService.kt` | The background recorder |
| `core/Store.kt`, `core/Garage.kt` | Everything saved, as files on the phone |
| `core/Backup.kt`, `core/Restore.kt` | Export to a zip, and back from it |
| `core/Services.kt` | Every outside address |
| `nav/` | Routes, search, guidance, GPX |
| `convoy/` | `Wire.kt` is the messages and encryption, `Convoy.kt` the network and sound |
| `dash/` | The Tripper Dash |
| `car/` | The Android Auto screen |
| `ui/` | The screens, in Jetpack Compose |
| `app/src/test/` | Unit tests, with a stand-in dash and several riders in one group |
| `relay/` | The convoy relay |
| `tools/` | A ride simulator, a stand-in dash for the desk, and what makes the pictures on this page |
| `ios/` | An iPhone starting point, see below |

## Make it yours

**Add your own bike.** Open `app/src/main/java/app/raahi/core/Bikes.kt` and add a model to a make, or a new make. One line each:

```kotlin
m("Moto Guzzi", "GUZZI", "V85 TT" to Kind.ADV, "V7" to Kind.RETRO),
```

Service jobs and their distances are `GarageMath.defaults` in `core/Garage.kt`. `CatalogTest` checks the list.

**Change the map source.** Addresses for routes, search and places are in `core/Services.kt`. The map's colours and tile address are in `app/src/main/assets/raahi_night.json`, a normal MapLibre style. [docs/SERVICES.md](docs/SERVICES.md) has the steps, and the rules of each public server.

**Run your own convoy relay.** `relay/` is one Cloudflare Worker file with no packages. Deploy it, then set `Services.RELAY` or type the address on the Convoy page. [relay/README.md](relay/README.md) has the steps. Without a relay, a convoy works over Wi-Fi and hotspot.

**Support another dash.** `dash/DashSession.kt` is the link and `dash/DashRenderer.kt` is the picture. [docs/DASH.md](docs/DASH.md) explains both.

**Name, id and contact.** Change `applicationId` in `app/build.gradle.kts`, the label in `AndroidManifest.xml`, `HOME` and `CLIENT` in `core/Services.kt`, and the privacy text and `CONTACT` in `ui/Legal.kt`. The Raahi name and logo are not part of the licence.

## The Tripper Dash, before you use it

This is independent work. It is **not affiliated with, approved or supported by Royal Enfield**. It talks to the dash in a way the maker has not published and may change, so use it at your own risk, on your own bike. Set it up while parked and **never operate it while riding**. The code holds no key, certificate or file from the maker's app. [docs/DASH.md](docs/DASH.md) says where the knowledge came from.

## What was tested

- All 89 unit tests pass and the debug app builds. One of them needs a running relay: it passed against `relay/` on the same computer, and is skipped when there is none.
- It was used on an Android 15 emulator: first set-up, rides of up to 12.6 km with simulated GPS, the ride card, a trip, search, guidance along a mountain road, fuel fills, and a convoy with three simulated riders on the local network. After the app was killed in the middle of a ride, the ride up to then was saved.
- The dash link ran from the emulator against the stand-in in `tools/`: handshake, picture, and changing between all four pages with the joystick.
- This edition has not been run on a phone, on a bike or against a real dash.
- Voice between phones, the helmet headset and the Android Auto screen need more testing on real devices.

## The iOS project

`ios/` is a starting point, not a finished app. It has ride recording, the ride card, trips and a CarPlay screen in SwiftUI. Its core package is built and tested with 45 tests. The app itself has only been type-checked: it was written without Xcode and has never run on an iPhone or in the Simulator. It has no garage, navigation, convoy or dash. [ios/README.md](ios/README.md) has the details.

## What it does not do

- It does not detect a crash or call for help. The SOS button writes a message for you to send.
- It has no offline maps. Rides are recorded without signal, but the map needs it.
- It does not put Google's Android Auto on the Tripper Dash.
- Android Auto does not list an app that was not installed from Google Play. Use Google's Desktop Head Unit to try that screen.
- It has no payments. If you want to charge for your version, that part is yours to add.

## Taking part

[CONTRIBUTING.md](CONTRIBUTING.md) has the few rules, [docs/GOOD-FIRST-ISSUES.md](docs/GOOD-FIRST-ISSUES.md) has small tasks to start with, and [AGENTS.md](AGENTS.md) is the short map of the code for people and coding agents. Report security problems as [SECURITY.md](SECURITY.md) says.

## Licence

[Apache-2.0](LICENSE). Fonts, map style and libraries keep their own licences, listed in [THIRD_PARTY.md](THIRD_PARTY.md).
