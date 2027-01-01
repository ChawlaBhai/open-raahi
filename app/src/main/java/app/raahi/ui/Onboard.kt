package app.raahi.ui

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.raahi.R
import app.raahi.core.Bike
import app.raahi.core.Catalog
import app.raahi.core.Days
import app.raahi.core.DocReader
import app.raahi.core.RcDetails
import app.raahi.core.Garage
import app.raahi.core.Kind
import app.raahi.core.Make
import app.raahi.core.Store
import java.io.File
import java.util.Calendar

val Bloods = listOf("A+", "A-", "B+", "B-", "O+", "O-", "AB+", "AB-")
val Genders = listOf("Male", "Female", "Non-binary", "Rather not say")

@Composable fun StepBar(step: Int, of: Int, m: Modifier = Modifier) {
    Row(m.fillMaxWidth().semantics { contentDescription = "Step ${step + 1} of $of" }, Arrangement.spacedBy(6.dp)) {
        repeat(of) { i -> val w by animateFloatAsState(if (i <= step) 1f else 0f, label = "s")
            Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(C.Card2)) { Box(Modifier.fillMaxWidth(w).height(4.dp).background(C.Teal)) } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable fun Chips(options: List<String>, picked: String, m: Modifier = Modifier, onPick: (String) -> Unit) {
    FlowRow(m, Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) { options.forEach { o -> Pill(o.uppercase(), if (o == picked) C.Teal else C.Dim, o == picked, Modifier.semantics { selected = o == picked }) { onPick(if (o == picked) "" else o) } } }
}

/** First run. Six short steps, each one screen, each skippable except the rider's name. */
@Composable fun Onboarding(store: Store, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var step by remember { mutableIntStateOf(0) }
    var name by remember { mutableStateOf(store.rider) }; var phone by remember { mutableStateOf(store.phone) }; var email by remember { mutableStateOf(store.email) }
    var year by remember { mutableStateOf(store.birthYear.takeIf { it > 0 }?.toString() ?: "") }; var gender by remember { mutableStateOf(store.gender) }
    var blood by remember { mutableStateOf(store.blood) }; var sosName by remember { mutableStateOf(store.sosName) }; var sosPhone by remember { mutableStateOf(store.sosPhone) }
    var error by remember { mutableStateOf("") }
    val exempt = batteryExempt(); var askedBattery by remember { mutableStateOf(false) }
    val hasBike = remember { Garage.get(ctx).bikes.isNotEmpty() }
    BackHandler(step > 0) { step--; error = "" }

    fun saveRider(): Boolean {
        if (name.isBlank()) { error = "A name, at least. The road is on first-name terms."; return false }
        if (email.isNotBlank() && !Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$").matches(email.trim())) { error = "That email looks off. Fix it or leave it empty."; return false }
        val y = year.toIntOrNull(); val thisYear = Calendar.getInstance().get(Calendar.YEAR)
        if (year.isNotBlank() && (y == null || y < 1930 || y > thisYear - 14)) { error = "Birth year looks off. Four digits, like 1999."; return false }
        store.rider = name.trim(); store.phone = phone.trim(); store.email = email.trim(); store.birthYear = y ?: 0; store.gender = gender; error = ""; return true
    }

    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(C.Teal.copy(alpha = 0.10f), C.Bg, C.Bg))).padding(horizontal = 22.dp)) {
        if (step in 1..4) StepBar(step - 1, 4, Modifier.padding(top = 14.dp))
        AnimatedContent(step, Modifier.weight(1f), transitionSpec = { (slideInHorizontally { if (targetState > initialState) it / 3 else -it / 3 } + fadeIn()) togetherWith (slideOutHorizontally { if (targetState > initialState) -it / 3 else it / 3 } + fadeOut()) }, label = "ob") { s ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 22.dp, bottom = 16.dp)) {
                when (s) {
                    0 -> {
                        Spacer(Modifier.height(28.dp))
                        Image(painterResource(R.drawable.logo), null, Modifier.size(84.dp).clip(RoundedCornerShape(24.dp)), colorFilter = androidx.compose.ui.graphics.ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix().apply { setToSaturation(0f) }))
                        Big("RAAHI", 64, C.Teal, Modifier.padding(top = 18.dp))
                        H("Built by riders, for the ones who take the long way home.", 26, lines = 3, m = Modifier.padding(top = 6.dp))
                        Spacer(Modifier.height(26.dp))
                        listOf("Track every ride" to "Map, distance, saddle time and a card worth posting.",
                            "Keep the bike honest" to "Service by kilometre, real mileage, papers before they expire.",
                            "Ride as a group" to "Talk through the helmets you already own. Trips, packing, who brings what.",
                            "On the handlebar" to "Your ride on a Tripper Dash, phone in the pocket.").forEach { (t, d) ->
                            Row(Modifier.padding(vertical = 9.dp), verticalAlignment = Alignment.Top) {
                                Box(Modifier.padding(top = 7.dp).size(9.dp).clip(RoundedCornerShape(5.dp)).background(C.Teal)); Spacer(Modifier.width(14.dp))
                                Column { H(t, 20); T(d, 14, C.Dim) }
                            }
                        }
                        val restore = restorer()
                        Panel(Modifier.padding(top = 12.dp).fillMaxWidth(), pad = 16.dp, radius = 20.dp, onClick = { restore.start() }) {
                            H(if (restore.busy) "WORKING…" else "RESTORE FROM A RAAHI ZIP", 18, C.Teal); T("Had Raahi before? Bring back your rides, garage and papers from the zip you exported.", 13, C.Dim)
                        }
                        var legal by remember { mutableStateOf(0) }
                        Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(8.dp)) { Pill("PRIVACY", C.Dim) { legal = 1 }; Pill("TERMS", C.Dim) { legal = 2 } }
                        T("By setting up Raahi you agree to the terms.", 12, C.Faint, m = Modifier.padding(top = 8.dp))
                        if (legal != 0) LegalDialog(if (legal == 1) Legal.privacy else Legal.terms, if (legal == 1) "PRIVACY" else "TERMS") { legal = 0 }
                    }
                    1 -> {
                        H("WHO'S RIDING?", 34, spacing = 0.04f); T("This goes on your ride cards and your rider card. No account, and Raahi does not collect it. It leaves the phone only if you share it or join a convoy, or in your phone's own Android backup if that is on.", 14, C.Dim, m = Modifier.padding(top = 6.dp, bottom = 18.dp))
                        Label("Name"); Field(name, { name = it }, "What the group calls you", Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 14.dp))
                        Label("Phone"); Field(phone, { phone = it.filter { c -> c.isDigit() || c == '+' || c == ' ' }.take(16) }, "Optional", Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 14.dp), number = true)
                        Label("Email"); Field(email, { email = it.trim() }, "Optional", Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 14.dp))
                        Label("Year of birth"); Field(year, { year = it.filter(Char::isDigit).take(4) }, "Optional, e.g. 1999", Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 14.dp), number = true)
                        Label("Gender"); Chips(Genders, gender, Modifier.padding(top = 8.dp)) { gender = it }
                    }
                    2 -> {
                        H("IF THINGS GO SIDEWAYS", 34, lines = 2, spacing = 0.04f)
                        T("Nobody plans a bad day. If one happens, the person helping you needs two things fast: your blood group and who to call. Both sit on your rider card, one tap from the ride screen.", 14, C.Dim, m = Modifier.padding(top = 6.dp, bottom = 18.dp))
                        Label("Blood group"); Chips(Bloods, blood, Modifier.padding(top = 8.dp, bottom = 18.dp)) { blood = it }
                        Label("Emergency contact"); Field(sosName, { sosName = it }, "Their name", Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 10.dp))
                        Field(sosPhone, { sosPhone = it.filter { c -> c.isDigit() || c == '+' || c == ' ' }.take(16) }, "Their phone number", Modifier.fillMaxWidth(), number = true)
                        T("Optional, but future you will be grateful.", 13, C.Faint, m = Modifier.padding(top = 12.dp))
                    }
                    3 -> BikePicker(store, hasBike = hasBike, title = "WHAT DO YOU RIDE?", onAdded = { store.onboarded = true; step = 4 })
                    4 -> {
                        H("LET IT RIDE WITH YOU", 34, lines = 2, spacing = 0.04f)
                        T(Battery.WHY, 14, C.Dim, m = Modifier.padding(top = 6.dp, bottom = 16.dp))
                        Panel(Modifier.fillMaxWidth(), color = if (exempt) C.Teal.copy(alpha = 0.12f) else C.Red.copy(alpha = 0.10f), pad = 16.dp, radius = 20.dp) {
                            Label("On this phone, now", if (exempt) C.Teal else C.Red)
                            H(if (exempt) "Raahi is left alone" else "Battery saving can stop a ride", 22, lines = 2, m = Modifier.padding(top = 4.dp))
                            T(if (exempt) "Android won't shut Raahi down to save battery." else Battery.HOW, 14, C.Dim, m = Modifier.padding(top = 4.dp))
                        }
                        MakerLines(Modifier.padding(top = 16.dp))
                        T("You can change this later under You, Settings.", 13, C.Faint, m = Modifier.padding(top = 12.dp))
                    }
                    else -> {
                        val b = remember { Garage.get(ctx).current }
                        Spacer(Modifier.height(20.dp))
                        Label("You're in", C.Teal)
                        H("Welcome, ${store.rider.substringBefore(' ')}.", 40, lines = 2)
                        if (b != null) {
                            Box(Modifier.padding(top = 18.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Brush.verticalGradient(listOf(C.Card2, C.Card)))) { BikeFace(b, Modifier.fillMaxWidth().aspectRatio(1.7f)) }
                            T("${b.name} is parked in your garage. Service, fuel and papers are waiting there whenever you are.", 15, C.Dim, m = Modifier.padding(top = 14.dp))
                        } else T("No bike yet. Add one from the Garage whenever you like.", 15, C.Dim, m = Modifier.padding(top = 14.dp))
                        T("Next: Kick Start. Raahi will ask for location while you ride, so it can draw your road.", 15, C.Text, m = Modifier.padding(top = 18.dp))
                    }
                }
                if (error.isNotBlank()) T(error, 14, C.Red, m = Modifier.padding(top = 14.dp))
            }
        }
        if (step != 3) Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            if (step == 2 || (step == 4 && !exempt && !askedBattery)) Btn("Skip", ghost = true, color = C.Dim) { step++ }
            Btn(when (step) { 0 -> "Let's set you up"; 4 -> if (exempt || askedBattery) "Next" else "Open the phone's list"; 5 -> "Open the garage door"; else -> "Next" }, Modifier.weight(1f)) {
                when (step) {
                    0 -> step = 1
                    1 -> if (saveRider()) step = 2
                    2 -> { store.blood = blood; store.sosName = sosName.trim(); store.sosPhone = sosPhone.trim(); step = 3 }
                    4 -> if (exempt || askedBattery) step = 5 else { askedBattery = true; Battery.open(ctx) }
                    else -> { store.onboarded = true; onDone() }
                }
            }
        }
    }
}

/** Brand, then model, then the name the rider actually calls the bike. Used at first run and from the garage. */
@Composable fun BikePicker(store: Store, hasBike: Boolean, title: String, onCancel: (() -> Unit)? = null, onAdded: (Bike) -> Unit) {
    val ctx = LocalContext.current; val garage = remember { Garage.get(ctx) }
    var make by remember { mutableStateOf<Make?>(null) }; var other by remember { mutableStateOf(false) }
    var brand by remember { mutableStateOf("") }; var model by remember { mutableStateOf("") }; var kind by remember { mutableStateOf(Kind.NAKED) }
    var nick by remember { mutableStateOf("") }; var plate by remember { mutableStateOf("") }; var odo by remember { mutableStateOf("") }; var tank by remember { mutableStateOf("") }
    var photo by remember { mutableStateOf<String?>(null) }
    var scanning by remember { mutableStateOf(false) }
    var rc by remember { mutableStateOf<RcDetails?>(null) }; var rcFile by remember { mutableStateOf<File?>(null) }; var keepRc by remember { mutableStateOf(true) }
    var q by remember { mutableStateOf("") }
    var naming by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) runCatching {
        val f = File(garage.bikePhotoDir, "new_${System.currentTimeMillis()}.jpg"); if (keepPhoto(ctx, uri, f)) { photo?.let { File(it).delete() }; photo = f.path } } }
    BackHandler(make != null || other || naming || scanning) { if (scanning) scanning = false else if (naming) naming = false else { make = null; other = false; model = ""; brand = ""; rc = null; rcFile = null } }

    Column {
        H(if (scanning) "FROM YOUR RC" else if (naming) "WHAT DO YOU CALL IT?" else if (make != null) make!!.name.uppercase() else if (other) "YOUR BIKE" else title, 34, lines = 2, spacing = 0.04f)
        when {
            scanning -> {
                T("Photograph your registration certificate, front then back if you can, or pick the PDF from DigiLocker. It is read on this phone. Owner name and address are not kept in the bike's details.", 14, C.Dim, m = Modifier.padding(top = 6.dp, bottom = 14.dp))
                ScanButtons { text, file ->
                    // a second side adds to the first
                    val read = DocReader.rc(text); val was = rc
                    if (read.isEmpty && was == null) android.widget.Toast.makeText(ctx, "Couldn't make out an RC there. Try again, or go back and pick the bike.", android.widget.Toast.LENGTH_LONG).show()
                    else {
                        rc = if (was == null) read else RcDetails(was.plate.ifBlank { read.plate }, was.brand.ifBlank { read.brand }, was.model.ifBlank { read.model }, was.fuel.ifBlank { read.fuel },
                            if (was.cc > 0) was.cc else read.cc, was.mfg.ifBlank { read.mfg }, if (was.regDate > 0) was.regDate else read.regDate, if (was.regValid > 0) was.regValid else read.regValid)
                        if (rcFile == null) rcFile = File(ctx.cacheDir, "scan/rc").also { file.copyTo(it, true) }   // the first side, the one with the plate
                    }
                }
                Spacer(Modifier.height(12.dp)); GovApps()
                rc?.let { r ->
                    Spacer(Modifier.height(16.dp)); Label("What was read. Check it, you can edit it later.", C.Teal)
                    listOf("Number plate" to r.plate, "Brand" to r.brand, "Model" to r.model, "Fuel" to r.fuel, "Engine" to (if (r.cc > 0) "${r.cc} cc" else ""),
                        "Made" to r.mfg, "Registered" to Days.show(r.regDate), "Registration valid till" to Days.show(r.regValid)).forEach { (k, v) -> Line(k, v.ifBlank { "not read" }, 18) }
                }
                Spacer(Modifier.height(14.dp))
                Row2 {
                    Btn("Back", ghost = true, color = C.Dim) { scanning = false; rc = null; rcFile = null }
                    if (rc != null) Btn("Use these", Modifier.weight(1f)) {
                        val r = rc!!; scanning = false; plate = r.plate; brand = r.brand; model = r.model
                        kind = Catalog.kindOf(r.brand, r.model) ?: kind
                        if (r.brand.isBlank() || r.model.isBlank()) other = true else naming = true
                    }
                }
            }
            naming -> {
                T("Every bike has a name. Not the one on the brochure, the one you say when it starts on the first kick.", 14, C.Dim, m = Modifier.padding(top = 6.dp, bottom = 14.dp))
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Brush.verticalGradient(listOf(C.Card2, C.Card))).clickable(onClickLabel = "choose a photo of the bike") { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                    BikeFace(Bike("", nick.ifBlank { model.ifBlank { brand } }, 0.0, brand = brand, model = model, kind = kind, photo = photo), Modifier.fillMaxWidth().aspectRatio(1.7f))
                    Pill(if (photo == null) "ADD A PHOTO" else "CHANGE PHOTO", C.Text, m = Modifier.align(Alignment.TopEnd).padding(12.dp)) { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                }
                Spacer(Modifier.height(16.dp))
                Label("Its name"); Field(nick, { nick = it.take(22) }, "e.g. Bijli, Kaali, Old Faithful", Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 14.dp))
                Row2 {
                    Column(Modifier.weight(1.2f)) { Label("Number plate"); Field(plate, { plate = it.uppercase().take(13) }, "Optional", Modifier.fillMaxWidth().padding(top = 6.dp), size = 15) }
                    Column(Modifier.weight(1f)) { Label("Odometer, km"); Field(odo, { odo = it.filter(Char::isDigit).take(6) }, "0", Modifier.fillMaxWidth().padding(top = 6.dp), size = 15, number = true) }
                }
                Spacer(Modifier.height(14.dp)); Label("Tank size, litres"); Field(tank, { tank = it.filter { c -> c.isDigit() || c == '.' }.take(5) }, "Optional", Modifier.fillMaxWidth().padding(top = 6.dp), size = 15, number = true)
                T("With the tank size, Raahi can guess how far the fuel will go.", 12, C.Faint, m = Modifier.padding(top = 6.dp))
                if (rcFile != null) { Spacer(Modifier.height(14.dp)); Toggle("Keep the RC copy with this bike's papers", keepRc) { keepRc = it } }
                Spacer(Modifier.height(20.dp))
                Row2 {
                    Btn("Back", ghost = true, color = C.Dim) { naming = false }
                    Btn("Park it in the garage", Modifier.weight(1f)) {
                        val b = garage.add(nick.ifBlank { model.ifBlank { brand } }, odo.toDoubleOrNull() ?: 0.0, brand, model, kind, plate)
                        b.tankL = tank.toDoubleOrNull() ?: 0.0
                        photo?.let { p -> val dst = File(garage.bikePhotoDir, "${b.id}.jpg"); File(p).renameTo(dst); b.photo = dst.path }
                        rc?.let { r -> garage.apply(b, r.copy(plate = plate, brand = brand, model = model)) }
                        rcFile?.takeIf { keepRc && it.exists() }?.let { src ->
                            val paper = garage.rcPaper(b)
                            val pdf = src.inputStream().use { i -> ByteArray(4).also { i.read(it) } }.decodeToString() == "%PDF"
                            val dst = File(garage.docDir, "${paper.id}_${System.currentTimeMillis()}.${if (pdf) "pdf" else "jpg"}")
                            src.copyTo(dst, true); paper.file = dst.path; paper.mime = if (pdf) "application/pdf" else "image/jpeg"
                        }
                        rcFile?.delete()
                        garage.save(); onAdded(b)
                    }
                }
            }
            other -> {
                T("Not in the list? Type it in. Rare bikes get extra respect.", 14, C.Dim, m = Modifier.padding(top = 6.dp, bottom = 14.dp))
                Label("Brand"); Field(brand, { brand = it }, "e.g. Moto Guzzi", Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 14.dp))
                Label("Model"); Field(model, { model = it }, "e.g. V85 TT", Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 14.dp))
                Label("What kind of bike"); Chips(Kind.all.map { it.second }, Kind.label(kind), Modifier.padding(top = 8.dp)) { l -> Kind.all.firstOrNull { it.second == l }?.let { kind = it.first } }
                Row2(Modifier.padding(top = 10.dp)) { Btn("Back", ghost = true, color = C.Dim) { other = false; brand = ""; model = "" }; Btn("Next", Modifier.weight(1f)) { if (brand.isNotBlank() || model.isNotBlank()) naming = true } }
            }
            make != null -> {
                T("Pick the one in your parking.", 14, C.Dim, m = Modifier.padding(top = 6.dp, bottom = 12.dp))
                make!!.models.forEach { (mName, k) ->
                    Row(Modifier.padding(vertical = 5.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.Card).clickable { brand = make!!.name; model = mName; kind = k; naming = true }.padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { H(mName, 21); Label(Kind.label(k), C.Faint) }
                    }
                }
                Spacer(Modifier.height(8.dp)); Pill("MINE ISN'T HERE", C.Teal) { brand = make!!.name; make = null; other = true }
                Spacer(Modifier.height(8.dp)); Pill("BACK TO BRANDS", C.Dim) { make = null }
            }
            else -> {
                T(if (hasBike) "Another one? The garage has room." else "Start with the brand. Your bike gets its own bay in the garage: odometer, service, fuel, papers.", 14, C.Dim, m = Modifier.padding(top = 6.dp, bottom = 12.dp))
                Box(Modifier.fillMaxWidth().padding(bottom = 12.dp).clip(RoundedCornerShape(22.dp)).background(C.Teal.copy(alpha = 0.12f)).clickable { scanning = true }.padding(horizontal = 18.dp, vertical = 14.dp)) {
                    Column { H("READ IT FROM YOUR RC", 18, C.Teal); T("Photo or PDF of the registration certificate fills in plate, model and dates.", 13, C.Dim) }
                }
                Field(q, { q = it }, "Search brands", Modifier.fillMaxWidth().padding(bottom = 12.dp), size = 15)
                val list = Catalog.makes.filter { q.isBlank() || it.name.contains(q.trim(), true) }
                list.chunked(2).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), Arrangement.spacedBy(10.dp)) {
                        row.forEach { mk -> Box(Modifier.weight(1f).height(74.dp).clip(RoundedCornerShape(22.dp)).background(C.Card).clickable { make = mk }.padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
                            Column { H(mk.name, 20, lines = 1); Label("${mk.models.size} models", C.Faint) } } }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Pill("MY BRAND ISN'T HERE", C.Teal) { other = true }
                    if (onCancel != null) Pill("CANCEL", C.Dim, onClick = onCancel) else Pill("I'LL ADD IT LATER", C.Dim) { store.onboarded = true; onAdded(Bike("", "", 0.0)) }
                }
            }
        }
    }
}
