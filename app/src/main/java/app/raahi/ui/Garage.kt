package app.raahi.ui

import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.webkit.MimeTypeMap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.raahi.core.Bike
import app.raahi.core.Card
import app.raahi.core.Catalog
import app.raahi.core.Days
import app.raahi.core.DocReader
import app.raahi.core.Fill
import app.raahi.core.Fmt
import app.raahi.core.Garage
import app.raahi.core.GarageMath
import app.raahi.core.Paper
import app.raahi.core.Service
import app.raahi.core.Store
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalFoundationApi::class)
@Composable fun GarageScreen(store: Store, version: Int, onChanged: () -> Unit, onYou: () -> Unit = {}) {
    val ctx = LocalContext.current
    val garage = remember { Garage.get(ctx) }
    var rev by remember { mutableIntStateOf(0) }
    fun touch() { garage.save(); rev++; onChanged() }
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<String?>(null) }
    val bikes = remember(rev, version) { garage.bikes.toList() }

    if (adding || bikes.isEmpty()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 16.dp, bottom = 24.dp)) {
            BikePicker(store, hasBike = bikes.isNotEmpty(), title = if (bikes.isEmpty()) "AN EMPTY GARAGE" else "ADD A BIKE", onCancel = if (bikes.isEmpty()) null else ({ adding = false })) { adding = false; rev++; onChanged() }
        }
        return
    }
    bikes.firstOrNull { it.id == editing }?.let { b ->
        EditBike(ctx, b, garage, onClose = { editing = null }) { rev++; onChanged() }
        return
    }
    val pager = rememberPagerState(initialPage = bikes.indexOfFirst { it.name == store.bike }.coerceAtLeast(0)) { bikes.size }
    LaunchedEffect(pager.settledPage, bikes.size) { bikes.getOrNull(pager.settledPage)?.let { if (store.bike != it.name) { store.bike = it.name; onChanged() } } }
    val bike = bikes.getOrNull(pager.settledPage) ?: bikes.first()
    val odo = garage.odo(bike); val now = System.currentTimeMillis()
    var tab by remember { mutableIntStateOf(0) }
    val due = bike.services.count { GarageMath.dueIn(it, odo) < 0 }
    val expiring = bike.papers.count { it.expiry > 0 && GarageMath.daysLeft(it.expiry, now) < 30 }

    val undated = bike.papers.none { it.expiry > 0 }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 16.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            H("GARAGE", 30, m = Modifier.weight(1f), spacing = 0.08f); Pill("YOU", C.Dim, onClick = onYou); Spacer(Modifier.width(8.dp)); Pill("+ ADD BIKE", C.Teal) { adding = true }
        }
        HorizontalPager(pager, contentPadding = PaddingValues(horizontal = 20.dp), pageSpacing = 12.dp) { i ->
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp)).background(Brush.verticalGradient(listOf(C.Card2, C.Card))).clickable(onClickLabel = "edit ${bikes[i].name}") { editing = bikes[i].id }) { BikeFace(bikes[i], Modifier.fillMaxWidth().aspectRatio(1.5f)) }
        }
        if (bikes.size > 1) Row(Modifier.fillMaxWidth(), Arrangement.Center) { bikes.indices.forEach { i -> Box(Modifier.padding(3.dp).size(if (i == pager.settledPage) 18.dp else 7.dp, 7.dp).clip(CircleShape).background(if (i == pager.settledPage) C.Teal else C.Line)) } }

        Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("EDIT OR DELETE BIKE", C.Teal) { editing = bike.id }
            if (bike.regDate == 0L) Pill("FILL FROM MY RC", C.Amber, true) { editing = bike.id }
        }
        Panel(Modifier.padding(horizontal = 20.dp).fillMaxWidth()) {
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) { Label("Odometer"); Row(verticalAlignment = Alignment.Bottom) { Big("%,d".format(Math.round(odo)), 46); H(" km", 18, C.Dim, m = Modifier.padding(bottom = 7.dp)) } }
                garage.rangeKm(bike)?.let { r -> Column(horizontalAlignment = Alignment.End) { Label("Fuel left, roughly"); H("$r km", 26, if (r < 60) C.Red else C.Teal) } }
            }
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(if (due == 0) "SERVICE ON TIME" else "$due SERVICE DUE", if (due == 0) C.Teal else C.Red, due > 0) { tab = 0 }
                Pill(if (undated) "ADD PAPER DATES" else if (expiring == 0) "PAPERS IN ORDER" else "$expiring PAPER${if (expiring > 1) "S" else ""} EXPIRING", if (expiring == 0 && !undated) C.Teal else C.Amber, expiring > 0 || undated) { tab = 2 }
            }
        }
        Row(Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(C.Card).padding(5.dp)) {
            listOf("SERVICE", "FUEL", "PAPERS").forEachIndexed { i, t ->
                Box(Modifier.weight(1f).clip(RoundedCornerShape(17.dp)).background(if (tab == i) C.Card2 else C.Card).selectable(tab == i, role = Role.Tab) { tab = i }.padding(vertical = 11.dp), contentAlignment = Alignment.Center) { H(t, 14, if (tab == i) C.Teal else C.Dim, spacing = 0.08f) }
            }
        }
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (tab) { 0 -> ServiceTab(bike, odo, rev, ::touch); 1 -> FuelTab(bike, odo, rev, garage, ::touch); else -> PapersTab(ctx, bike, garage, rev, ::touch) }
        }
    }
}

/** A delete that asks once: the first tap arms it, the second does it, and it disarms by itself. */
@Composable private fun Remove(onRemove: () -> Unit) {
    var armed by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(armed) { if (armed) { kotlinx.coroutines.delay(3000); armed = false } }
    H(if (armed) "DELETE?" else "×", if (armed) 15 else 22, if (armed) C.Red else C.Faint, FontWeight.Medium,
        Modifier.clickable { if (armed) onRemove() else armed = true }.then(if (armed) Modifier else Modifier.says("Delete")).padding(horizontal = 12.dp, vertical = 8.dp))
}

@Composable private fun ServiceTab(bike: Bike, odo: Double, rev: Int, touch: () -> Unit) {
    remember(rev, bike.id) { bike.services.sortedBy { GarageMath.dueIn(it, odo) } }.forEach { s ->
        val left = GarageMath.dueIn(s, odo); val over = left < 0; val frac = (1 - left / s.everyKm).toFloat().coerceIn(0.03f, 1f)
        Panel(Modifier.fillMaxWidth(), pad = 16.dp, radius = 22.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { H(s.name, 19); T(if (over) "Overdue by ${"%,d".format((-left).toInt())} km" else "Due in ${"%,d".format(left.toInt())} km", 14, if (over) C.Red else C.Text, lines = 1); T("Every ${"%,d".format(s.everyKm)} km", 12, C.Faint, lines = 1) }
                Pill("DONE", if (over) C.Red else C.Teal, over) { s.doneAtKm = odo; touch() }
                Remove { bike.services.remove(s); touch() }
            }
            Box(Modifier.padding(top = 10.dp).fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(C.Card2)) { Box(Modifier.fillMaxWidth(frac).height(5.dp).background(if (over) C.Red else if (frac > 0.8f) C.Amber else C.Teal)) }
        }
    }
    var sName by remember { mutableStateOf("") }; var sEvery by remember { mutableStateOf("") }
    Row2 {
        Field(sName, { sName = it }, "Add a job", Modifier.weight(1.4f), size = 15); Field(sEvery, { sEvery = it.filter(Char::isDigit).take(6) }, "Every km", Modifier.weight(0.8f), number = true, size = 15)
        Btn("+", says = "Add the job") { val e = sEvery.toIntOrNull() ?: 0; if (sName.isNotBlank() && e > 0) { bike.services.add(Service(Store.newId(), sName.trim(), e, odo)); sName = ""; sEvery = ""; touch() } }
    }
    T("Tap Done when the job is done. The counter starts again from this odometer reading.", 12, C.Faint)
}

@Composable private fun FuelTab(bike: Bike, odo: Double, rev: Int, garage: Garage, touch: () -> Unit) {
    val fills = remember(rev, bike.id) { bike.fills.sortedByDescending { it.odoKm } }
    Panel(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth()) {
            Stat("Mileage", GarageMath.mileage(fills)?.let { "%.1f".format(it) } ?: "--", "km/l", Modifier.weight(1f), 28, C.Teal)
            Stat("Cost", GarageMath.costPerKm(fills)?.let { "%.2f".format(it) } ?: "--", "₹/km", Modifier.weight(1f), 28)
            Stat("Spent", "%,d".format(fills.sumOf { it.cost }.toInt()), "₹", Modifier.weight(1f), 28)
        }
        if (GarageMath.mileage(fills) == null) T("Log two full tanks and the real mileage shows up. The brochure number doesn't count.", 13, C.Dim, m = Modifier.padding(top = 10.dp))
        else if (bike.tankL <= 0) T("Add the tank size under Bike and Raahi will estimate how far the fuel goes.", 13, C.Dim, m = Modifier.padding(top = 10.dp))
    }
    Panel(Modifier.fillMaxWidth()) {
        Label("Log a fill")
        var l by remember { mutableStateOf("") }; var c by remember { mutableStateOf("") }; var o by remember(odo.toInt(), bike.id) { mutableStateOf(odo.toInt().toString()) }; var full by remember { mutableStateOf(true) }
        Row2(Modifier.padding(top = 8.dp)) {
            Field(l, { l = it.filter { ch -> ch.isDigit() || ch == '.' }.take(5) }, "Litres", Modifier.weight(1f), number = true, size = 15)
            Field(c, { c = it.filter { ch -> ch.isDigit() || ch == '.' }.take(7) }, "₹ paid", Modifier.weight(1f), number = true, size = 15)
            Field(o, { o = it.filter(Char::isDigit).take(6) }, "Odo km", Modifier.weight(1.1f), number = true, size = 15)
        }
        Row2(Modifier.padding(top = 10.dp)) {
            Pill(if (full) "TANK FULL" else "PARTIAL FILL", if (full) C.Teal else C.Amber, full) { full = !full }; Spacer(Modifier.weight(1f))
            Btn("Log it") { val lit = l.toDoubleOrNull(); val od = o.toDoubleOrNull(); if (lit != null && lit > 0 && od != null) { bike.fills.add(Fill(Store.newId(), System.currentTimeMillis(), od, lit, c.toDoubleOrNull() ?: 0.0, full)); l = ""; c = ""; touch() } }
        }
    }
    fills.take(8).forEach { f ->
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(C.Card).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { T("%.1f L  ·  ₹%,d".format(f.litres, f.cost.toInt()), 15); T("${Fmt.date(f.t)}  ·  ${"%,d".format(f.odoKm.toInt())} km${if (f.full) "" else "  ·  partial"}", 12, C.Dim) }
            Remove { bike.fills.remove(f); touch() }
        }
    }
}

/** First page of a PDF, or the photo itself, small. */
private fun thumb(p: Paper): Bitmap? = runCatching {
    val f = File(p.file ?: return null)
    if (p.mime == "application/pdf" || f.extension.equals("pdf", true)) ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd -> PdfRenderer(fd).use { r -> r.openPage(0).use { pg ->
        val w = 240; val h = (w * pg.height / pg.width.toFloat()).toInt().coerceIn(120, 480); Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { it.eraseColor(android.graphics.Color.WHITE); pg.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) } } } }
    else Card.decode(f.path, 240)
}.getOrNull()

private fun openDoc(ctx: Context, p: Paper, share: Boolean) {
    val f = File(p.file ?: return); val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f); val mime = p.mime.ifBlank { "*/*" }
    val i = if (share) Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Send ${p.name}")
        else Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { ctx.startActivity(i) }.onFailure { android.widget.Toast.makeText(ctx, "No app on this phone can open that file.", android.widget.Toast.LENGTH_LONG).show() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun PapersTab(ctx: Context, bike: Bike, garage: Garage, rev: Int, touch: () -> Unit) {
    val now = System.currentTimeMillis()
    var target by remember { mutableStateOf<Paper?>(null) }; var picking by remember { mutableStateOf<Paper?>(null) }
    var removing by remember { mutableStateOf<Paper?>(null) }
    var found by remember { mutableStateOf<Pair<Paper, Long>?>(null) }
    val scope = rememberCoroutineScope()
    val attach = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val p = target; if (uri != null && p != null) runCatching {
            val mime = ctx.contentResolver.getType(uri) ?: "application/octet-stream"
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: if (mime.contains("pdf")) "pdf" else "jpg"
            val f = File(garage.docDir, "${p.id}_${System.currentTimeMillis()}.$ext")
            ctx.contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { i.copyTo(it) } }
            p.file?.let { File(it).delete() }; p.file = f.path; p.mime = mime; touch()
            // offer the date printed on it; nothing is saved until the rider says yes
            scope.launch { val d = withContext(Dispatchers.IO) { runCatching { DocReader.expiry(readText(f), System.currentTimeMillis()) }.getOrNull() }
                if (d != null && d != p.expiry) found = p to d }
        }.onFailure { android.widget.Toast.makeText(ctx, "Couldn't copy that file.", android.widget.Toast.LENGTH_LONG).show() }
        target = null
    }
    T("Keep the papers a checkpost asks for in one place. Files are copied into Raahi and stay on this phone, so they open with no signal.", 13, C.Dim)
    remember(rev, bike.id) { bike.papers.toList() }.forEach { p ->
        val d = if (p.expiry == 0L) null else GarageMath.daysLeft(p.expiry, now)
        val th = remember(p.file) { thumb(p)?.asImageBitmap() }
        Panel(Modifier.fillMaxWidth(), pad = 14.dp, radius = 24.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(58.dp, 74.dp).clip(RoundedCornerShape(12.dp)).background(C.Card2).clickable { if (p.file != null) openDoc(ctx, p, false) else { target = p; attach.launch(arrayOf("application/pdf", "image/*")) } }.says(if (p.file != null) "Open ${p.name}" else "Attach a PDF or photo to ${p.name}"), contentAlignment = Alignment.Center) {
                    if (th != null) Image(th, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else H("+", 30, C.Teal)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    H(p.name, 20)
                    T(when { d == null -> "No expiry date set"; d < 0 -> "Expired ${-d} days ago"; else -> "Valid till ${Fmt.date(p.expiry)}" }, 13, if (d != null && d < 15) C.Red else C.Dim)
                    T(if (p.file == null) "No file attached" else if (p.mime.contains("pdf")) "PDF saved on this phone" else "Photo saved on this phone", 12, C.Faint)
                }
                if (d != null) Pill(if (d < 0) "EXPIRED" else "$d DAYS", if (d < 15) C.Red else if (d < 45) C.Amber else C.Teal, d < 15)
            }
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (p.file != null) { Pill("OPEN", C.Teal) { openDoc(ctx, p, false) }; Pill("SEND", C.Teal) { openDoc(ctx, p, true) } }
                Pill(if (p.file == null) "ATTACH PDF OR PHOTO" else "REPLACE", if (p.file == null) C.Teal else C.Dim, p.file == null) { target = p; attach.launch(arrayOf("application/pdf", "image/*")) }
                Pill(if (d == null) "SET EXPIRY" else "EXPIRY", C.Dim) { picking = p }
                Spacer(Modifier.weight(1f))
                H("×", 22, C.Faint, FontWeight.Medium, Modifier.clickable { if (p.file == null && p.expiry == 0L) { bike.papers.remove(p); touch() } else removing = p }.says("Remove ${p.name}").padding(horizontal = 6.dp))
            }
        }
    }
    var pName by remember { mutableStateOf("") }
    Row2 { Field(pName, { pName = it }, "Add another paper", Modifier.weight(1f), size = 15); Btn("+", says = "Add the paper") { if (pName.isNotBlank()) { bike.papers.add(Paper(Store.newId(), pName.trim(), 0)); pName = ""; touch() } } }
    val missing = listOf("Registration (RC)", "Insurance", "Pollution (PUC)", "Extended warranty", "Service book").filter { n -> bike.papers.none { it.name.equals(n, true) } }
    if (missing.isNotEmpty()) Chips(missing.take(4), "", Modifier.padding(top = 2.dp)) { n -> if (n.isNotBlank()) { bike.papers.add(Paper(Store.newId(), n, 0)); touch() } }
    picking?.let { p ->
        val st = rememberDatePickerState(initialSelectedDateMillis = Days.toPicker(if (p.expiry == 0L) now else p.expiry))
        DatePickerDialog(onDismissRequest = { picking = null }, confirmButton = { Pill("SAVE", C.Teal, true, Modifier.padding(12.dp)) { st.selectedDateMillis?.let { p.expiry = Days.fromPicker(it) }; picking = null; touch() } },
            dismissButton = { if (p.expiry != 0L) Pill("NO EXPIRY", C.Dim, m = Modifier.padding(12.dp)) { p.expiry = 0; picking = null; touch() } }) { DatePicker(st) }
    }
    removing?.let { p -> Confirm("Remove ${p.name}?", if (p.file != null) "The saved copy is deleted from Raahi, along with its expiry date." else "Its expiry date and reminder go with it.", "REMOVE", { removing = null }) { p.file?.let { File(it).delete() }; bike.papers.remove(p); removing = null; touch() } }
    found?.let { (p, d) -> Confirm("${p.name}: ${Days.show(d)}?", "That is the latest date read off the copy you attached. Check it against the paper before using it as the expiry.", "USE IT", { found = null }) { p.expiry = d; found = null; touch() } }
}

@Composable fun Confirm(title: String, body: String, yes: String, onNo: () -> Unit, onYes: () -> Unit) {
    AlertDialog(onDismissRequest = onNo, containerColor = C.Card2,
        title = { H(title, 22, lines = 3) }, text = { T(body, 14, C.Dim) },
        confirmButton = { Pill(yes, C.Red, true, onClick = onYes) }, dismissButton = { Pill("CANCEL", C.Dim, onClick = onNo) })
}

@Composable private fun Entry(label: String, value: String, onChange: (String) -> Unit, hint: String, m: Modifier = Modifier.fillMaxWidth(), number: Boolean = false) {
    Column(m) { Label(label); Field(value, onChange, hint, Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 12.dp), size = 15, number = number) }
}

/** Everything about one bike that can be changed, and the way to delete it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun EditBike(ctx: Context, bike: Bike, garage: Garage, onClose: () -> Unit, changed: () -> Unit) {
    var photo by remember { mutableStateOf(bike.photo) }          // Bike is a plain object, so the screen is told when its photo changes
    val odo = garage.odo(bike)
    val rc = remember { bike.papers.firstOrNull { it.name.contains("(RC)") }?.expiry ?: 0L }
    var name by remember { mutableStateOf(bike.name) }; var brand by remember { mutableStateOf(bike.brand) }; var model by remember { mutableStateOf(bike.model) }
    var plate by remember { mutableStateOf(bike.plate) }; var tank by remember { mutableStateOf(if (bike.tankL > 0) bike.tankL.toString().removeSuffix(".0") else "") }
    var reading by remember { mutableStateOf(odo.toInt().toString()) }
    var cc by remember { mutableStateOf(if (bike.cc > 0) bike.cc.toString() else "") }; var fuel by remember { mutableStateOf(bike.fuel) }; var mfg by remember { mutableStateOf(bike.mfg) }
    var regDate by remember { mutableStateOf(bike.regDate) }; var regValid by remember { mutableStateOf(rc) }
    var dating by remember { mutableStateOf(0) }
    var deleting by remember { mutableStateOf(false) }
    BackHandler(onBack = onClose)
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) {
        val f = File(garage.bikePhotoDir, "${bike.id}_${System.currentTimeMillis()}.jpg")
        if (keepPhoto(ctx, uri, f)) { bike.photo?.let { File(it).delete() }; bike.photo = f.path; photo = f.path; garage.save(); changed() }
        else android.widget.Toast.makeText(ctx, "Couldn't open that photo.", android.widget.Toast.LENGTH_LONG).show()
    } }
    fun save() {
        garage.rename(bike, name); bike.brand = brand.trim(); bike.model = model.trim(); bike.kind = Catalog.kindOf(bike.brand, bike.model) ?: bike.kind
        bike.plate = plate.trim(); bike.tankL = tank.toDoubleOrNull() ?: 0.0; bike.cc = cc.toIntOrNull() ?: 0; bike.fuel = fuel.trim(); bike.mfg = mfg.trim(); bike.regDate = regDate
        if (regValid != rc) garage.rcPaper(bike).expiry = regValid
        reading.toDoubleOrNull()?.let { if (it.toInt() != odo.toInt()) bike.baseOdoKm += it - garage.odo(bike) }
        garage.save(); changed(); onClose()
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Pill("BACK", C.Dim, onClick = onClose); Spacer(Modifier.weight(1f)); Pill("SAVE", C.Teal, true) { save() } }
        H("EDIT BIKE", 30, spacing = 0.06f)
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(C.Card).clickable(onClickLabel = "choose a photo of the bike") { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { key(photo) { BikeFace(bike, Modifier.fillMaxWidth().aspectRatio(1.5f)) } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill(if (photo == null) "ADD PHOTO" else "CHANGE PHOTO", C.Teal, photo == null) { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            if (photo != null) Pill("REMOVE PHOTO", C.Dim) { bike.photo?.let { File(it).delete() }; bike.photo = null; photo = null; garage.save(); changed() }
        }
        Panel(Modifier.fillMaxWidth()) {
            Label("Fill it all from your RC", C.Teal)
            T("No free service gives RC records by number, so Raahi reads yours. Download the RC PDF from DigiLocker or mParivahan, or screenshot your bike there, then pick it. Read on this phone, never uploaded.", 13, C.Dim, m = Modifier.padding(top = 4.dp, bottom = 10.dp))
            ScanButtons { text, _ ->
                val r = DocReader.rc(text)
                if (r.isEmpty) android.widget.Toast.makeText(ctx, "Couldn't make out an RC there.", android.widget.Toast.LENGTH_LONG).show()
                else {
                    if (r.plate.isNotBlank()) plate = r.plate; if (r.brand.isNotBlank()) brand = r.brand; if (r.model.isNotBlank()) model = r.model
                    if (r.fuel.isNotBlank()) fuel = r.fuel; if (r.cc > 0) cc = r.cc.toString(); if (r.mfg.isNotBlank()) mfg = r.mfg
                    if (r.regDate > 0) regDate = r.regDate; if (r.regValid > 0) regValid = r.regValid
                    android.widget.Toast.makeText(ctx, "Filled in what could be read. Check it, then Save.", android.widget.Toast.LENGTH_LONG).show()
                }
            }
            Spacer(Modifier.height(10.dp)); GovApps(); Spacer(Modifier.height(14.dp))
            Row2 { Entry("Fuel", fuel, { fuel = it.take(12) }, "Petrol", Modifier.weight(1f)); Entry("Engine, cc", cc, { cc = it.filter(Char::isDigit).take(4) }, "cc", Modifier.weight(1f), true); Entry("Made (mm/yyyy)", mfg, { mfg = it.take(7) }, "mm/yyyy", Modifier.weight(1.1f)) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(if (regDate == 0L) "REGISTERED ON" else "REGISTERED ${Days.show(regDate).uppercase()}", C.Dim) { dating = 1 }
                Pill(if (regValid == 0L) "VALID TILL" else "VALID TILL ${Days.show(regValid).uppercase()}", C.Dim) { dating = 2 }
            }
        }
        Panel(Modifier.fillMaxWidth()) {
            Entry("Its name", name, { name = it.take(22) }, "Name")
            Row2 { Entry("Brand", brand, { brand = it }, "Brand", Modifier.weight(1f)); Entry("Model", model, { model = it }, "Model", Modifier.weight(1f)) }
            Row2 { Entry("Number plate", plate, { plate = it.uppercase().take(13) }, "Optional", Modifier.weight(1.2f)); Entry("Tank, litres", tank, { tank = it.filter { c -> c.isDigit() || c == '.' }.take(5) }, "e.g. 17", Modifier.weight(1f), true) }
            Entry("Odometer, km (what the bike's dial shows now)", reading, { reading = it.filter(Char::isDigit).take(6) }, "0", number = true)
        }
        Btn("Save", Modifier.fillMaxWidth()) { save() }
        Btn("Delete this bike", Modifier.fillMaxWidth(), C.Red, ghost = true) { deleting = true }
    }
    if (dating != 0) {
        val st = rememberDatePickerState(initialSelectedDateMillis = (if (dating == 1) regDate else regValid).takeIf { it > 0 }?.let { Days.toPicker(it) })
        DatePickerDialog(onDismissRequest = { dating = 0 }, confirmButton = { Pill("OK", C.Teal, true, Modifier.padding(12.dp)) { st.selectedDateMillis?.let { if (dating == 1) regDate = Days.fromPicker(it) else regValid = Days.fromPicker(it) }; dating = 0 } }) { DatePicker(st) }
    }
    if (deleting) {
        val files = bike.papers.count { it.file != null }
        val goes = listOfNotNull(if (bike.photo != null) "its photo" else null, "${bike.papers.size} papers ($files with saved copies)", "${bike.fills.size} fuel entries", "${bike.services.size} service jobs", "its odometer").joinToString(", ")
        Confirm("Delete ${bike.name}?", "This removes $goes. It can't be undone. Your rides stay in the ride list.", "DELETE", { deleting = false }) { deleting = false; garage.remove(bike); changed(); onClose() }
    }
}
