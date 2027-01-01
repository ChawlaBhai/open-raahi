package app.raahi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * The privacy policy and terms, written from what the code does.
 * A new network call, permission or kind of stored data changes this text in the same commit.
 * If you give your build to others, these become your words: read them, fill in [CONTACT] and have them checked.
 */
object Legal {
    const val UPDATED = "1 January 2027"
    /** Where your users can reach you. Empty: the pages say so, and nothing opens a mail. */
    const val CONTACT = ""
    private val reach get() = if (CONTACT.isBlank()) "This build names no contact. Ask whoever gave it to you." else "Write to $CONTACT."

    val privacy: List<Pair<String, String>> = listOf(
        "The short version" to "Raahi has no account, no ads, no analytics and no server that stores your data. What you enter and what you ride is kept in the app's own storage on this phone. Some features have to talk to other services, listed below.",
        "Kept on this phone" to "Your name and any details you add (phone, email, birth year, gender, blood group, emergency contact, licence expiry); your bikes, their photos, number plates and registration details; copies of papers you attach; fuel and service logs; rides with their GPS tracks; trips and packing lists; saved places; settings; and small log files for fixing faults, which hold no coordinates.",
        "Location" to "Used while a ride is running, and when you use the map, convoy or dash screens. Ride tracks stay on the phone.",
        "Maps, search and directions" to "Map pictures come from OpenFreeMap, which sees your IP address and which area of the map was asked for. Place search sends what you type to Photon (komoot) with your position rounded to about a kilometre, and long-pressing the map sends that exact spot to Photon to name it; if that finds nothing it asks OpenStreetMap Nominatim with a wide area around you. Directions send your start, stops and destination to the public Valhalla server, or to the public OSRM server if that one fails. Looking for fuel, food or a mechanic sends the shape of the route or your position to the public Overpass server. These are run by others under their own policies.",
        "Google Maps and sharing" to "If you switch on Google Maps on the dash, Android gives Raahi notification access; Raahi reads only Google Maps' navigation notice, shows it on the dash and keeps nothing. A route you share from Google Maps to Raahi arrives as a link, which Raahi opens with Google to read its stops. When you open a place or navigation in Google Maps, share a ride card, send your location, a packing list, a GPX file or a paper, it goes to the app you choose and that app's rules apply.",
        "Convoy on the same Wi-Fi or hotspot" to "While you are on air, your name, position, speed and voice are sent to the riders on that network, sealed with a key made from the group code. Others on the network can tell that something is being sent, and from which device, but cannot read it.",
        "Convoy over mobile data" to "If a relay is set and mobile data is on for the convoy, the same sealed messages also pass through the relay whose address is set on the convoy page. Raahi comes with none. A relay cannot read them and does not store them; like any server it sees your IP address and when you were connected. Anyone who has the group code or the invite can join, so send it only to your riders.",
        "Microphone and camera" to "The microphone is used for convoy voice while you are on air. The camera is opened only when you choose to take a photo. Raahi records no calls and does not read your contacts or call history.",
        "Reading papers" to "Text is read from your photo or PDF on the phone using Google's ML Kit; the picture and the text are not uploaded. Google Play services downloads the reader, and ML Kit sends Google technical usage and performance figures, under Google's privacy policy.",
        "Vehicle records" to "Raahi does not look up your number plate anywhere and has no access to Vahan, DigiLocker or mParivahan. It can only open those apps, or their Play Store page if they are not installed.",
        "Bike dash and Android Auto" to "Raahi talks to the Tripper Dash directly over the dash's own Wi-Fi. In a car, Raahi's screen runs inside Android Auto, which is Google's and follows Google's policy.",
        "New versions" to "Raahi does not look for updates. The map, search and routing services are told the app's name, its version and its web address with each request, as they ask of every app.",
        "Android backup" to "If backup is on in your phone's settings, Android may copy Raahi's data, including saved papers, to your Google account. Don't count on it: Android keeps at most 25 MB for an app, and once Raahi's rides, photos and papers are more than that, it stops backing Raahi up at all and does not say so. The copy you can rely on is the zip from You, Your data. Turn Android's backup off in the phone's settings if you don't want it.",
        "Your choices" to "You can see and change what you entered, export all of it as a zip, restore from such a zip, or delete all of it, under You. Restoring replaces what is on this phone with what is in the zip. Deleting removes what is on this phone; it cannot recall what you already shared, or a backup held by Google.",
        "Children" to "Raahi is meant for licensed riders aged 18 or over.",
        "Changes and contact" to "This page changes when the app does; the date at the top says when. $reach",
    )

    val terms: List<Pair<String, String>> = listOf(
        "Using Raahi" to "Raahi is free and provided as it is, without any warranty. By using it you accept these terms.",
        "Ride first" to "Set things up while parked. Don't handle the phone while riding, and follow traffic law. You are responsible for how you ride.",
        "Not an emergency service" to "The SOS message and emergency contact only help you reach people. Raahi cannot detect a crash or call for help on its own. In an emergency, call your local emergency number (112 in India and the EU).",
        "Numbers and directions" to "Distance, speed, range and mileage are estimates from GPS and what you enter. A phone that saves battery by stopping apps can cut a recording short; You, Settings shows whether yours may. Maps and routes come from free services and can be wrong or unavailable.",
        "Papers and reminders" to "Reminders are a convenience and can be late or missed, for example if notifications are off or the phone restricts the app. Check dates read from a photo. A copy in Raahi is not a legal substitute for your documents; show the originals from DigiLocker or mParivahan when asked.",
        "Convoy" to "Voice depends on your network and can drop. Don't rely on it for safety. Treat other riders with respect and only share a group code with people you want to hear you and see where you are.",
        "Your data" to "It is yours. You are responsible for keeping your phone secure and for keeping your own copy of anything important: export the zip now and then, and keep it somewhere other than this phone.",
        "Others' names" to "Raahi is independent and not affiliated with or endorsed by Royal Enfield, Google, or any government body. Product names belong to their owners.",
        "Liability" to "To the extent the law allows, the makers of Raahi are not liable for loss or damage from using it.",
        "Contact" to reach,
    )

    val credits: List<Pair<String, String>> = listOf(
        "Map data" to "© OpenStreetMap contributors (Open Database Licence). Tiles by OpenFreeMap, using the OpenMapTiles schema. The night style is adapted from OpenMapTiles Dark Matter by MapTiler and CartoDB (BSD 3-Clause; design CC BY 4.0).",
        "Search and routing" to "Photon by komoot, OpenStreetMap Nominatim, Valhalla, Project OSRM, Overpass.",
        "MapLibre Native" to "BSD 2-Clause licence.",
        "OkHttp and Okio" to "Square, Apache Licence 2.0.",
        "Jetpack, Compose, Car App Library" to "Google and the Android Open Source Project, Apache Licence 2.0.",
        "Kotlin and kotlinx.coroutines" to "JetBrains, Apache Licence 2.0.",
        "ZXing" to "The ZXing authors, Apache Licence 2.0.",
        "ML Kit text recognition" to "Google, under the ML Kit terms of service.",
        "Barlow Condensed" to "Jeremy Tribby, SIL Open Font Licence 1.1.",
    )
}

@Composable fun Sections(list: List<Pair<String, String>>) = list.forEach { (h, body) -> Column {
    H(h, 18, C.Teal, lines = 2)
    T(body, 14, C.Text, m = Modifier.padding(top = 4.dp))
} }

@Composable fun LegalDialog(list: List<Pair<String, String>>, title: String, onClose: () -> Unit) {
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(C.Bg).systemBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Pill("CLOSE", C.Dim, onClick = onClose); H(title, 30, spacing = 0.06f); T("Updated ${Legal.UPDATED}", 12, C.Faint); Sections(list)
        }
    }
}
