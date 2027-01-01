package app.raahi.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.raahi.core.Fmt
import app.raahi.core.Garage
import app.raahi.core.Lines
import app.raahi.core.Store
import java.util.Calendar

/** The rider's own card: who they are, what they've ridden, and the two facts a stranger needs in an emergency. */
@Composable fun RiderScreen(store: Store, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var page by rememberSaveable { mutableStateOf("") }
    BackHandler(page.isNotEmpty()) { page = "" }
    var name by remember { mutableStateOf(store.rider) }; var phone by remember { mutableStateOf(store.phone) }; var email by remember { mutableStateOf(store.email) }
    var year by remember { mutableStateOf(store.birthYear.takeIf { it > 0 }?.toString() ?: "") }; var gender by remember { mutableStateOf(store.gender) }
    var blood by remember { mutableStateOf(store.blood) }; var sosName by remember { mutableStateOf(store.sosName) }; var sosPhone by remember { mutableStateOf(store.sosPhone) }
    val km = store.totalKm(); val bikes = remember { Garage.get(ctx).bikes.map { it.name } }; val current = remember { Garage.get(ctx).current }
    val age = store.birthYear.takeIf { it > 0 }?.let { Calendar.getInstance().get(Calendar.YEAR) - it }

    val scroll = remember(page) { ScrollState(0) }
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pill("BACK", C.Dim) { if (page.isEmpty()) onDone() else page = "" }; Spacer(Modifier.weight(1f))
            if (page.isEmpty()) Pill("EDIT", C.Teal) { page = "edit" }
        }
        if (page.isEmpty()) {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp)).background(Brush.linearGradient(listOf(C.Teal.copy(alpha = 0.30f), C.Card2, C.Card))).padding(22.dp)) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) { Label("Rider card", C.Teal, Modifier.weight(1f)); Big("RAAHI", 20, C.Teal) }
                    Big(store.rider.ifBlank { "Rider" }.uppercase(), 40, m = Modifier.padding(top = 18.dp))
                    Label(Lines.rank(km), C.Teal)
                    Row(Modifier.padding(top = 20.dp).fillMaxWidth()) {
                        Stat("On the saddle", "%,d".format(Math.round(km)), "km", Modifier.weight(1.2f), 26)
                        Stat("Rides", store.rides.size.toString(), "", Modifier.weight(0.7f), 26)
                        Stat("Since", Fmt.date(store.since).substringAfter(' '), "", Modifier.weight(1.1f), 26)
                    }
                    current?.photo?.let { path -> photoOf(path, 720)?.let { Image(it, current.name, Modifier.padding(top = 16.dp).fillMaxWidth().aspectRatio(1.9f).clip(RoundedCornerShape(20.dp)), contentScale = ContentScale.Crop) } }
                    if (bikes.isNotEmpty()) T("In the garage: ${bikes.joinToString(", ")}", 13, C.Dim, m = Modifier.padding(top = 14.dp))
                    T(listOfNotNull(age?.let { "$it years" }, store.gender.takeIf { it.isNotBlank() && it != "Rather not say" }, store.phone.takeIf { it.isNotBlank() }, store.email.takeIf { it.isNotBlank() }).joinToString("  ·  "), 13, C.Dim, m = Modifier.padding(top = 4.dp))
                }
            }
            Panel(Modifier.fillMaxWidth(), color = C.Red.copy(alpha = 0.10f)) {
                Label("In an emergency", C.Red)
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) { Label("Blood group"); Big(store.blood.ifBlank { "--" }, 40) }
                    Column(Modifier.weight(1.6f)) { Label("Call"); H(store.sosName.ifBlank { "Nobody set yet" }, 22); if (store.sosPhone.isNotBlank()) T(store.sosPhone, 14, C.Dim) }
                }
                if (store.sosPhone.isNotBlank()) Btn("Call ${store.sosName.substringBefore(' ').ifBlank { "them" }}", Modifier.fillMaxWidth().padding(top = 14.dp), C.Red) { runCatching { ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${store.sosPhone.replace(" ", "")}"))) } }
                else T("Tap Edit and add a contact. It takes ten seconds and you will never regret it.", 13, C.Dim, m = Modifier.padding(top = 10.dp))
            }
            H("YOU AND THE APP", 20, m = Modifier.padding(top = 8.dp), spacing = 0.1f)
            Door("Profile and emergency details", "Name, phone, blood group, who to call") { page = "edit" }
            Door("Settings and reminders", "Auto pause, commentary, paper and service alerts") { page = "settings" }
            Door("Your data", "Export, restore from a zip, or delete everything") { page = "data" }
            Door("Privacy policy", "What stays on the phone and what leaves it") { page = "privacy" }
            Door("Terms of use", "The fine print, kept short") { page = "terms" }
            Door("About and open source", "Version and credits") { page = "about" }
        } else if (page == "settings") {
            H("SETTINGS", 28, spacing = 0.06f); SettingsPage(store)
        } else if (page == "data") {
            H("YOUR DATA", 28, spacing = 0.06f); DataPage()
        } else if (page == "privacy") {
            H("PRIVACY", 28, spacing = 0.06f); T("Updated ${Legal.UPDATED}", 12, C.Faint); Sections(Legal.privacy)
        } else if (page == "terms") {
            H("TERMS", 28, spacing = 0.06f); T("Updated ${Legal.UPDATED}", 12, C.Faint); Sections(Legal.terms)
        } else if (page == "about") {
            val version = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "" }
            H("ABOUT", 28, spacing = 0.06f); T("Raahi $version. Built by riders.", 14, C.Dim)
            Sections(Legal.credits)
        } else {
            H("YOUR DETAILS", 28, spacing = 0.06f)
            Label("Name"); Field(name, { name = it }, "Name", Modifier.fillMaxWidth())
            Label("Phone"); Field(phone, { phone = it.filter { c -> c.isDigit() || c == '+' || c == ' ' }.take(16) }, "Optional", Modifier.fillMaxWidth(), number = true)
            Label("Email"); Field(email, { email = it.trim() }, "Optional", Modifier.fillMaxWidth())
            Label("Year of birth"); Field(year, { year = it.filter(Char::isDigit).take(4) }, "Optional", Modifier.fillMaxWidth(), number = true)
            Label("Gender"); Chips(Genders, gender) { gender = it }
            Label("Blood group", m = Modifier.padding(top = 6.dp)); Chips(Bloods, blood) { blood = it }
            Label("Emergency contact", m = Modifier.padding(top = 6.dp)); Field(sosName, { sosName = it }, "Their name", Modifier.fillMaxWidth())
            Field(sosPhone, { sosPhone = it.filter { c -> c.isDigit() || c == '+' || c == ' ' }.take(16) }, "Their phone number", Modifier.fillMaxWidth(), number = true)
            Spacer(Modifier.height(4.dp))
            Btn("Save", Modifier.fillMaxWidth()) {
                if (name.isNotBlank()) { store.rider = name.trim(); store.phone = phone.trim(); store.email = email.trim(); store.birthYear = year.toIntOrNull() ?: 0; store.gender = gender; store.blood = blood; store.sosName = sosName.trim(); store.sosPhone = sosPhone.trim(); page = "" }
                else android.widget.Toast.makeText(ctx, "A name, at least.", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }
}
