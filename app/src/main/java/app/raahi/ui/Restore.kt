package app.raahi.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.raahi.core.Backup
import app.raahi.core.Days
import app.raahi.core.Garage
import app.raahi.core.Live
import app.raahi.core.Refused
import app.raahi.core.Restore
import app.raahi.core.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class Restorer(val busy: Boolean, val start: () -> Unit)

private fun n(k: Int, one: String, many: String = one + "s") = "$k ${if (k == 1) one else many}"

/**
 * Restore from a Raahi zip, for the data page and the first screen.
 * The whole file is read and checked first; the rider is told what is in it and asked; only then is anything replaced, all of it or none.
 */
@Composable fun restorer(): Restorer {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<Restore.Found?>(null) }
    var sorry by remember { mutableStateOf<String?>(null) }
    fun riding() = Live.active || app.raahi.nav.Nav.active
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { busy = true; scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openInputStream(uri)!!.use { Restore.stage(it, ctx.filesDir) } } }
            busy = false
            r.onSuccess { found = it }.onFailure { sorry = (it as? Refused)?.why ?: "Couldn't open that file. Nothing on this phone was changed." }
        } }
    }
    found?.let { f ->
        val store = remember { Store.get(ctx) }; val bikes = remember { Garage.get(ctx).bikes.size }
        val here = listOfNotNull(n(store.rides.size, "ride").takeIf { store.rides.isNotEmpty() }, n(store.trips.size, "trip").takeIf { store.trips.isNotEmpty() }, n(bikes, "bike").takeIf { bikes > 0 },
            "your profile and settings".takeIf { store.rider.isNotBlank() })
        val inside = listOfNotNull(f.rider.takeIf { it.isNotBlank() }, n(f.rides, "ride") + if (f.routes < f.rides) " (${f.routes} with the route)" else "", n(f.trips, "trip"), n(f.bikes, "bike"), n(f.papers, "paper"), n(f.photos, "photo")).joinToString(", ")
        val from = if (f.app.isBlank()) "" else " Made by Raahi ${f.app}" + (if (f.made > 0) " on ${Days.show(f.made)}" else "") + "."
        val body = "In the zip: $inside.$from" + f.notes.joinToString("") { "\n\n$it" } + "\n\n" +
            if (here.isEmpty()) "Raahi has nothing on this phone yet, so nothing is lost."
            else "It takes the place of everything Raahi has on this phone now: ${here.joinToString(", ")}. What is here now is gone after that."
        fun drop() { found = null; scope.launch(Dispatchers.IO) { Restore.discard(ctx.filesDir) } }
        Confirm(if (here.isEmpty()) "Bring this in?" else "Replace what is on this phone?", body, if (here.isEmpty()) "RESTORE" else "REPLACE", { drop() }) {
            if (riding()) { drop(); sorry = "End the ride first. Nothing was changed." } else {
                found = null; busy = true
                scope.launch {
                    val r = withContext(Dispatchers.IO) { runCatching { Backup.restore(ctx) } }
                    if (r.isSuccess) { Toast.makeText(ctx, "Restored. Raahi is starting again.", Toast.LENGTH_LONG).show(); Backup.reopen(ctx) }
                    else { busy = false; sorry = "Couldn't finish the restore, so everything was put back as it was." }
                }
            }
        }
    }
    sorry?.let { s ->
        AlertDialog(onDismissRequest = { sorry = null }, containerColor = C.Card2, title = { H("Not restored", 22) }, text = { T(s, 14, C.Dim) },
            confirmButton = { Pill("OK", C.Teal, true) { sorry = null } })
    }
    return Restorer(busy) {
        if (busy) Unit else if (riding()) Toast.makeText(ctx, "End the ride first.", Toast.LENGTH_LONG).show()
        else pick.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
    }
}
