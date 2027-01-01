# Maps, routes and places

None of these needs a key. They are public servers, mostly run by volunteers, and each has rules. They are fine for your own phone and a few friends. If many people will use your build, run your own server or pay for one.

Checked on 1 January 2027. Rules change, so read them again before you publish.

| What | Default server | Its rules, in short |
|---|---|---|
| Map tiles | [OpenFreeMap](https://openfreemap.org/) | Free, also for commercial use, no limit on views. Credit is required. No bulk collecting. [Terms](https://openfreemap.org/tos/) |
| Routes | [Valhalla at FOSSGIS](https://github.com/valhalla/valhalla#demo-server) | Fair use, about one request a second. Published apps are asked to tell the project and to send their own `X-Client-Id` |
| Routes, fallback | [OSRM demo server](https://github.com/Project-OSRM/osrm-backend/wiki/Api-usage-policy) | No excessive use, credit, an honest User-Agent, never sold or behind a paywall. Cars only |
| Search as you type | [Photon by komoot](https://photon.komoot.io/) | Fair use. Heavy use is slowed down. No promise it stays up |
| Search, fallback | [OpenStreetMap Nominatim](https://operations.osmfoundation.org/policies/nominatim/) | One request a second **for all your users together**, never for suggestions while typing. An app must be able to switch away when asked |
| Fuel, food, mechanics | [Overpass](https://dev.overpass-api.de/overpass-doc/en/preface/commons.html) | About 10,000 requests and 1 GB a day |

The map data is © OpenStreetMap contributors under the [ODbL](https://opendatacommons.org/licenses/odbl/). Keep the credit visible on the map and on anything made from it.

## What the app does to stay within them

`nav/Http.kt` waits 1.1 seconds between requests to the same server and sends the name in `Services.AGENT`. Searches and places are cached. Nominatim is asked only after a pressed search that Photon could not answer. That keeps one phone polite. It cannot limit all your users together, which is the reason to run your own.

**Before you publish**, change `HOME` and `CLIENT` in `core/Services.kt` so the servers can tell your app from this one.

## Use another server

- **Routes:** put the address of any Valhalla `/route` in `VALHALLA`, or any OSRM `/route/v1/driving/` in `OSRM`. Both are open source and can run on your own machine with the map of one country.
- **Search:** `PHOTON` and `NOMINATIM` take any server of the same kind.
- **Places:** `OVERPASS` takes any Overpass `interpreter` address.
- A server with a different answer format needs a new parser next to the ones in `nav/Routing.kt`, `nav/Search.kt` or `nav/Poi.kt`.

If a server needs a key, do not commit it. Read it from `local.properties` in `app/build.gradle.kts` and pass it on as a `buildConfigField`. A key inside an app can be taken out of it, so limit what it may do.

## Use another map

1. The style is `app/src/main/assets/raahi_night.json`. For new colours, edit it by hand or in [Maputnik](https://maplibre.org/maputnik/).
2. For other tiles in the OpenMapTiles layout, change the `openmaptiles` address in `sources`, and `glyphs` and `sprite`.
3. For tiles in another layout, add a style made for them and name it in `Services.MAP_STYLE`.
4. Set `Services.MAP_CREDIT` to the credit the new source asks for, and update `ui/Legal.kt`.

Do not point the app at `tile.openstreetmap.org` without reading [its policy](https://operations.osmfoundation.org/policies/tiles/).

## Google Maps

Raahi uses no Google Maps API. It reads the address of a route the rider shares, and, if the rider allows notification access, the turn and arrival time in Google Maps' own notification. Nothing of it is stored. Both can break when Google changes its app. Google's terms limit what may be done with its content, so check them before you publish, or leave these out: `nav/GoogleRoute.kt`, `nav/GoogleLive.kt`, `nav/MapsListener.kt` and `ui/FromGoogle.kt`.
