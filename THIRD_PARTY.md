# Other people's work

## In this repository

| What | Where | Origin | Licence |
|---|---|---|---|
| Barlow Condensed, four weights | `app/src/main/res/font/`, `ios/Raahi/Resources/Fonts/` | [The Barlow Project Authors](https://github.com/jpt/barlow) | SIL Open Font License 1.1, [text](licenses/Barlow-OFL.txt) |
| Night map style, recoloured | `app/src/main/assets/raahi_night.json` | [Dark Matter](https://github.com/openmaptiles/dark-matter-gl-style) by MapTiler, OpenMapTiles and CartoDB, in the [OpenFreeMap](https://github.com/hyperknot/openfreemap-styles) version | BSD 3-Clause for the code, CC BY 4.0 for the design, [text](licenses/dark-matter-gl-style.md) |
| Gradle wrapper | `gradlew`, `gradlew.bat`, `gradle/wrapper/` | [Gradle](https://gradle.org/) | Apache-2.0 |

The Raahi icon and logo were made for Raahi. They are not covered by this repository's licence.

## Fetched when you build

| Library | Licence |
|---|---|
| AndroidX, Jetpack Compose, Material Icons, Car App Library | Apache-2.0 |
| Kotlin and kotlinx.coroutines | Apache-2.0 |
| MapLibre Native | BSD 2-Clause |
| OkHttp and Okio | Apache-2.0 |
| ZXing core | Apache-2.0 |
| ML Kit text recognition, through Google Play services | Not open source: [ML Kit terms](https://developers.google.com/ml-kit/terms) |
| JUnit 4, tests only | EPL-1.0 |
| org.json, tests only | Public domain |

ML Kit is used only to read a paper from a photo (`ui/Scan.kt`). Leave it out if you want a build with open-source parts only. The rest of the app does not need it.

## Learned from, not copied

The messages of the Tripper Dash were learned from [REau](https://github.com/Murkiriel/reau) (AGPL-3.0) and [better-dash](https://github.com/OpenMotoDash/better-dash) (Apache-2.0). See [docs/DASH.md](docs/DASH.md).

## Services

Map tiles, routes, search and places come from public servers while the app runs. Their rules are in [docs/SERVICES.md](docs/SERVICES.md). Map data © OpenStreetMap contributors, ODbL.

Royal Enfield and Tripper, Google Maps and Android Auto, CarPlay and the other product names belong to their owners. None of them is involved in this project.
