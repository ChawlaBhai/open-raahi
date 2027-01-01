package app.raahi.core

import app.raahi.BuildConfig

/**
 * Every outside address the app talks to, in one place. None needs a key.
 *
 * The defaults are public servers run by volunteers, fine for your own phone and a few friends.
 * Before you give a build to many people, run your own or pay for one, and change [HOME] and
 * [CLIENT] so the people who run these servers can tell your app from this one.
 * docs/SERVICES.md has the rules of each server and how to replace it.
 */
object Services {
    /** Where the people running a server can read about your app. Sent in the User-Agent. */
    const val HOME = "https://github.com/ChawlaBhai/open-raahi"
    /** The public Valhalla server asks every published app for a name of its own. */
    const val CLIENT = "open-raahi"
    val AGENT = "$CLIENT/${BuildConfig.VERSION_NAME} (+$HOME)"

    /** The map's style, in app/src/main/assets. The tile, font and icon addresses are inside that file. */
    const val MAP_STYLE = "raahi_night.json"
    /** Shown on every still map the app draws. Change it together with the map source. */
    const val MAP_CREDIT = "OpenFreeMap © OpenMapTiles · Data © OpenStreetMap"

    /** What the map shows before the phone knows where it is: latitude and longitude. India, zoomed out. */
    val MAP_START = 22.5 to 79.0

    /** Motorcycle routes (Valhalla), and the car-only fallback (OSRM) for when it does not answer. */
    const val VALHALLA = "https://valhalla1.openstreetmap.de/route"
    const val OSRM = "https://router.project-osrm.org/route/v1/driving/"

    /** Place names: Photon as you type, Nominatim only after a pressed search that Photon could not answer. */
    const val PHOTON = "https://photon.komoot.io"
    const val NOMINATIM = "https://nominatim.openstreetmap.org/search"

    /** Fuel, food and mechanics along the way. */
    const val OVERPASS = "https://overpass-api.de/api/interpreter"

    /**
     * Your own convoy relay, such as "wss://raahi-convoy.example.workers.dev". See relay/README.md.
     * Empty: a convoy works over a shared Wi-Fi or hotspot only, until a rider types an address on the Convoy page.
     */
    const val RELAY = ""
}
