package app.raahi.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import app.raahi.core.Bike
import app.raahi.core.Card
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Keeps a smaller, upright copy of the picked photo in the app's own storage. The camera's location tags don't come with it. */
fun keepPhoto(ctx: Context, uri: Uri, dest: File): Boolean = runCatching {
    val raw = File(ctx.cacheDir, "picked.tmp")
    ctx.contentResolver.openInputStream(uri)!!.use { i -> raw.outputStream().use { i.copyTo(it) } }
    var b = Card.decode(raw.path, 1600)!!
    val long = maxOf(b.width, b.height)
    if (long > 1600) b = Bitmap.createScaledBitmap(b, b.width * 1600 / long, b.height * 1600 / long, true)
    dest.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    raw.delete(); true
}.getOrDefault(false)

@Composable fun photoOf(path: String?, want: Int = 1080): ImageBitmap? {
    val bmp by produceState<ImageBitmap?>(null, path) { value = path?.let { p -> withContext(Dispatchers.IO) { runCatching { Card.decode(p, want)?.asImageBitmap() }.getOrNull() } } }
    return bmp
}

/** How a bike shows up: the rider's own photo, or a plain card with its name asking for one. */
@Composable fun BikeFace(b: Bike, m: Modifier = Modifier, showName: Boolean = true) {
    val bmp = photoOf(b.photo)
    Box(m) {
        if (b.photo != null) {
            bmp?.let { Image(it, b.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(C.Bg.copy(alpha = 0.05f), C.Bg.copy(alpha = 0.05f), C.Bg.copy(alpha = 0.85f)))))
            if (showName) Column(Modifier.align(Alignment.BottomStart).padding(start = 20.dp, bottom = 14.dp, end = 20.dp)) {
                Big(b.name.uppercase(), 32)
                val sub = listOf(b.full.takeIf { !it.equals(b.name, true) }.orEmpty(), b.plate).filter { it.isNotBlank() }.joinToString("  ·  ")
                if (sub.isNotBlank()) Label(sub, C.Dim)
            }
        } else Column(Modifier.fillMaxSize().padding(22.dp), Arrangement.SpaceBetween) {
            Column {
                if (b.brand.isNotBlank()) Label(b.brand, C.Teal)
                H(b.name.ifBlank { b.model.ifBlank { "My bike" } }.uppercase(), 36, lines = 2)
                val sub = listOf(b.model.takeIf { !it.equals(b.name, true) }.orEmpty(), b.plate).filter { it.isNotBlank() }.joinToString("  ·  ")
                if (sub.isNotBlank()) Label(sub, C.Dim, Modifier.padding(top = 4.dp))
            }
            Column {
                H("ADD A PHOTO OF YOUR BIKE", 15, C.Text, spacing = 0.08f)
                T("Yours, not a brochure's. It stays on this phone.", 12, C.Dim)
            }
        }
    }
}
