package app.raahi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.raahi.core.Store

/** Blood group, the emergency contact, 112 and "here I am", from wherever the rider is. */
@Composable fun SosSheet(lat: Double, lon: Double, onClose: () -> Unit) {
    val ctx = LocalContext.current; val store = Store.get(ctx)
    androidx.activity.compose.BackHandler(onBack = onClose)
    Box(Modifier.fillMaxSize().background(C.Bg.copy(alpha = 0.92f)).systemBarsPadding().padding(22.dp), contentAlignment = Alignment.Center) {
            Panel(Modifier.fillMaxWidth(), color = C.Card2) {
                Label("Need help?", C.Red)
                Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) { Label("Blood group"); Big(store.blood.ifBlank { "--" }, 38) }
                    Column(Modifier.weight(1.6f)) { Label("Emergency contact"); H(store.sosName.ifBlank { "Not set" }, 22); if (store.sosPhone.isNotBlank()) T(store.sosPhone, 14, C.Dim) }
                }
                if (store.sosPhone.isNotBlank()) Btn("Call ${store.sosName.substringBefore(' ').ifBlank { "contact" }}", Modifier.fillMaxWidth().padding(top = 14.dp), C.Red) { runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_DIAL, android.net.Uri.parse("tel:" + store.sosPhone.replace(" ", "")))) } }
                Btn("Call 112", Modifier.fillMaxWidth().padding(top = 10.dp), C.Red, ghost = store.sosPhone.isNotBlank()) { runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_DIAL, android.net.Uri.parse("tel:112"))) } }
                Btn("Send my location", Modifier.fillMaxWidth().padding(top = 10.dp), ghost = true) {
                    val t = if (lat != 0.0) "I need help. I'm here: https://maps.google.com/?q=%.6f,%.6f".format(java.util.Locale.US, lat, lon) else "I need help. My phone has no GPS fix yet, call me."
                    ctx.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, t), "Send location"))
                }
                Btn("I'm fine", Modifier.fillMaxWidth().padding(top = 10.dp), C.Dim, ghost = true) { onClose() }
            }
        }
}
