package app.raahi.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.raahi.core.Card
import app.raahi.core.Fmt
import app.raahi.core.Lines
import app.raahi.core.Ride
import app.raahi.core.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable fun SummaryScreen(store: Store, ride: Ride, fresh: Boolean, onBack: () -> Unit, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    var rev by remember { mutableIntStateOf(0) }
    var img by remember { mutableStateOf<ImageBitmap?>(null) }
    var name by remember { mutableStateOf(ride.name) }
    var sharing by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    // a long ride is tens of thousands of points: read it off the screen's thread
    val loaded by produceState<List<app.raahi.core.Fix>?>(null, ride.id) { value = withContext(Dispatchers.IO) { store.track(ride.id) } }
    val pts = loaded ?: emptyList()
    val scope = rememberCoroutineScope()
    val trip = ride.tripId?.let { id -> store.trips.firstOrNull { it.id == id } }
    fun tripLine(): String? = trip?.let { t -> val all = store.ridesOf(t.id); "${t.name}  ·  Ride ${all.indexOfFirst { it.id == ride.id } + 1} of ${all.size}" }

    var shot by remember { mutableStateOf<Pair<android.graphics.Bitmap, FloatArray>?>(null) }
    LaunchedEffect(loaded) { if (loaded != null) Maps.shot(ctx, pts, 1080, 1200) { b, xy -> if (b != null && xy != null) shot = b to xy } }
    LaunchedEffect(rev, shot, loaded) { if (loaded != null) img = withContext(Dispatchers.Default) { Card.render(ctx, ride, pts, store.rider, tripLine(), 720, 1280, shot?.first, shot?.second).asImageBitmap() } }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) scope.launch { if (withContext(Dispatchers.IO) { savePhoto(ctx, store, ride, uri) }) { rev++; onChanged() } } }
    var camFile by remember { mutableStateOf<File?>(null) }
    val cam = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = camFile; if (ok && f != null && f.length() > 0) { ride.photo?.takeIf { it != f.path }?.let { File(it).delete() }; ride.photo = f.path; store.save(); rev++; onChanged() }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Pill("BACK", C.Dim, onClick = onBack); Spacer(Modifier.weight(1f))
            if (fresh) Pill("DONE", C.Teal, true, onClick = onBack)
        }
        if (fresh) T(Lines.verdict(ride.km, ride.maxKmh, ride.movingMs / 60000), 16, C.Text, m = Modifier.fillMaxWidth().padding(bottom = 14.dp))
        Box(Modifier.fillMaxWidth(0.82f).aspectRatio(9f / 16f).clip(RoundedCornerShape(30.dp)).background(C.Card)) {
            img?.let { Image(it, "Your ride card: ${ride.name}", Modifier.fillMaxSize()) }
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
            Btn("Share", Modifier.weight(1.3f)) { if (loaded != null && !sharing) { sharing = true; scope.launch { share(ctx, store, ride, pts, tripLine(), shot); sharing = false } } }
            Btn("Photo", Modifier.weight(1f), ghost = true) { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            Btn("Camera", Modifier.weight(1f), ghost = true) {
                val f = File(store.photoDir, "${ride.id}_${System.currentTimeMillis()}.jpg"); camFile = f
                runCatching { cam.launch(FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)) }
            }
        }
        Spacer(Modifier.height(14.dp))
        Field(name, { name = it }, "Name this ride", Modifier.fillMaxWidth(), onDone = { ride.name = name.trim().ifBlank { ride.name }; store.save(); rev++; onChanged() })
        T("Press done on the keyboard to put the name on the card.", 12, C.Faint, m = Modifier.fillMaxWidth().padding(top = 6.dp, start = 4.dp))
        Spacer(Modifier.height(14.dp))
        Panel(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth()) {
                Stat("Distance", Fmt.km(ride.distanceM), "km", Modifier.weight(1f), 30, C.Teal)
                Stat("Saddle time", Fmt.dur(ride.movingMs), "", Modifier.weight(1f), 30)
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth()) {
                Stat("Average", ride.avgKmh.toInt().toString(), "km/h", Modifier.weight(1f), 26)
                Stat("Top", ride.maxKmh.toInt().toString(), "km/h", Modifier.weight(1f), 26)
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth()) {
                Stat("Stopped", Fmt.dur(ride.stoppedMs), "", Modifier.weight(1f), 26)
                Stat("Climb", ride.climbM.toInt().toString(), "m", Modifier.weight(1f), 26)
            }
            T("${Fmt.day(ride.startedAt)}, ${Fmt.time(ride.startedAt)} to ${Fmt.time(ride.endedAt)}", 13, C.Dim, m = Modifier.padding(top = 14.dp))
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.fillMaxWidth().height(300.dp).clip(RoundedCornerShape(28.dp)).background(C.Card)) { RideMap(remember(loaded) { app.raahi.core.RideService.thin(pts) }, Modifier.fillMaxSize()) }
        if (store.trips.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            Label("Part of a trip", m = Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 8.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Pill("NONE", if (ride.tripId == null) C.Teal else C.Dim, ride.tripId == null) { ride.tripId = null; store.save(); rev++; onChanged() }
                store.trips.forEach { t -> Pill(t.name.uppercase(), if (ride.tripId == t.id) C.Teal else C.Dim, ride.tripId == t.id) { ride.tripId = t.id; store.save(); rev++; onChanged() } }
            }
        }
        Spacer(Modifier.height(16.dp))
        Pill("EXPORT GPX FILE", C.Dim) {
            if (loaded != null) scope.launch {
            val f = withContext(Dispatchers.IO) { File(File(ctx.cacheDir, "share").apply { mkdirs() }, "raahi-${ride.id}.gpx").apply { writeText(app.raahi.core.Gpx.build(ride.name, pts)) } }
            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/gpx+xml").putExtra(Intent.EXTRA_STREAM, FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Export route"))
            }
        }
        Spacer(Modifier.height(22.dp))
        if (!confirmDelete) Pill("DELETE THIS RIDE", C.Red) { confirmDelete = true }
        else Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            T("Gone for good. Sure?", 14, C.Dim); Pill("YES, DELETE", C.Red, true) { store.delete(ride); onChanged(); onBack() }; Pill("KEEP", C.Teal) { confirmDelete = false }
        }
        Spacer(Modifier.height(30.dp))
    }
}

private fun savePhoto(ctx: Context, store: Store, ride: Ride, uri: Uri): Boolean = runCatching {
    val f = File(store.photoDir, "${ride.id}_${System.currentTimeMillis()}.jpg")
    ctx.contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { i.copyTo(it) } }
    ride.photo?.let { File(it).delete() }; ride.photo = f.path; store.save(); true
}.getOrDefault(false)

private suspend fun share(ctx: Context, store: Store, ride: Ride, pts: List<app.raahi.core.Fix>, tripLine: String?, shot: Pair<android.graphics.Bitmap, FloatArray>?) {
    // drawing the full size card takes a good part of a second
    val f = withContext(Dispatchers.Default) { Card.toFile(ctx, Card.render(ctx, ride, pts, store.rider, tripLine, map = shot?.first, mapXy = shot?.second), "raahi-${ride.id}.jpg") }
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
    val text = "${ride.name}: ${Fmt.km(ride.distanceM)} km in ${Fmt.dur(ride.movingMs)}, top ${ride.maxKmh.toInt()} km/h."
    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_TEXT, text).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share ride"))
}
