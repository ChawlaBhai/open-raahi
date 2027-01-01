package app.raahi.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.raahi.core.Card
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Reads the printed words off a photo or a PDF, on the phone. Blocking; call off the main thread. */
fun readText(file: File): String {
    val pdf = file.inputStream().use { i -> ByteArray(4).also { i.read(it) } }.decodeToString() == "%PDF"
    val pages: List<Bitmap> = if (pdf) ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd -> PdfRenderer(fd).use { r ->
        (0 until minOf(r.pageCount, 3)).map { n -> r.openPage(n).use { pg ->
            val w = 1800; val h = (w * pg.height / pg.width.toFloat()).toInt().coerceIn(200, 3200)
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { it.eraseColor(android.graphics.Color.WHITE); pg.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
        } }
    } } else listOfNotNull(Card.decode(file.path, 1600))
    val reader = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    return try { pages.joinToString("\n") { Tasks.await(reader.process(InputImage.fromBitmap(it, 0))).text } } finally { reader.close() }
}

fun copyIn(ctx: Context, uri: Uri, to: File) { ctx.contentResolver.openInputStream(uri)!!.use { i -> to.outputStream().use { i.copyTo(it) } } }

/** "Take a photo" or "pick a file", then the text on it. [onRead] gets the text and the file it came from, which sits in the cache. */
@Composable fun ScanButtons(onRead: (String, File) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val dir = remember { File(ctx.cacheDir, "scan").apply { mkdirs() } }
    var shot by rememberSaveable { mutableStateOf("") }
    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_LONG).show()
    fun read(f: File) {
        busy = true
        scope.launch {
            val text = withContext(Dispatchers.IO) { runCatching { readText(f) } }
            busy = false
            text.onSuccess { if (it.isBlank()) toast("No text found. Try again in better light, filling the frame.") else onRead(it, f) }
                // the reader is fetched by Google Play services the first time, so it can be missing for a minute
                .onFailure { toast("The text reader isn't ready. Connect to the internet for a minute and try again, or type it in.") }
            f.delete()                    // a copy of a personal document has no business lying in the cache
        }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok && shot.isNotEmpty()) read(File(shot)) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching { File(dir, "picked").also { copyIn(ctx, uri, it) } }.onSuccess { read(it) }.onFailure { toast("Couldn't open that file.") }
    }
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("TAKE A PHOTO", C.Teal, true) {
                if (!busy) {
                    val f = File(dir, "shot.jpg"); f.delete(); shot = f.path
                    try { camera.launch(FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)) } catch (e: ActivityNotFoundException) { toast("No camera app found.") }
                }
            }
            Pill("PICK PHOTO OR PDF", C.Teal) { if (!busy) picker.launch(arrayOf("image/*", "application/pdf")) }
        }
        if (busy) T("Reading…", 13, C.Dim)
    }
}

/** DigiLocker and mParivahan hold the official copies. Raahi can't read them; it opens the app so the rider can download their own. */
fun openGovApp(ctx: Context, pkg: String) {
    val i = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$pkg"))
    runCatching { ctx.startActivity(i) }.onFailure { Toast.makeText(ctx, "Couldn't open it on this phone.", Toast.LENGTH_LONG).show() }
}

@Composable fun GovApps() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    T("The official copies live in DigiLocker and mParivahan. Download yours there as a PDF, come back and pick it here.", 12, C.Faint)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier) {
        Pill("OPEN DIGILOCKER", C.Dim) { openGovApp(ctx, "com.digilocker.android") }
        Pill("OPEN MPARIVAHAN", C.Dim) { openGovApp(ctx, "com.nic.mparivahan") }
    }
}
