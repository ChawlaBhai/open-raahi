package app.raahi.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.contentDescription
import app.raahi.nav.Place
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.raahi.convoy.Code
import app.raahi.convoy.Convoy
import app.raahi.convoy.Group
import app.raahi.convoy.GroupStore
import app.raahi.convoy.Meet
import app.raahi.convoy.Peer
import app.raahi.convoy.Reach
import app.raahi.core.Fix
import app.raahi.core.RideEngine
import app.raahi.core.Store
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** `onNeedMic` asks for the microphone and location before running what it is given. */
@Composable fun ConvoyScreen(store: Store, onNeedMic: (() -> Unit) -> Unit) {
    val ctx = LocalContext.current
    val groups = remember { GroupStore(ctx) }
    val changed by Convoy.changed.collectAsState()
    val on by Convoy.on.collectAsState()
    val notice by Convoy.notice.collectAsState()
    val invite by Convoy.invite.collectAsState()
    val meet by Convoy.meet.collectAsState()
    var local by remember { mutableStateOf(0) }
    val group = remember(changed, local, on, meet) { groups.group }
    var name by remember { mutableStateOf(store.rider) }

    fun goOnAir() { store.rider = name.trim(); onNeedMic { Convoy.start(ctx) } }
    fun join(i: Code.Invite) {
        Convoy.invite.value = null
        if (on && group?.code != i.code) Convoy.stop(ctx)
        // the old group has to be off air before the new one starts
        store.rider = name.trim(); onNeedMic { groups.join(i); local++; android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ Convoy.start(ctx) }, 500) }
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            H("CONVOY", 30, spacing = 0.08f)
            notice?.let { n -> Panel(Modifier.fillMaxWidth(), color = C.Amber.copy(alpha = 0.14f)) { T(n, 14); Spacer(Modifier.height(10.dp)); Pill("OK") { Convoy.notice.value = null } } }
            invite?.let { i ->
                Panel(Modifier.fillMaxWidth(), color = C.Teal.copy(alpha = 0.14f)) {
                    Label("Ride group invite", C.Teal)
                    Big(i.code, 32, C.Teal, Modifier.padding(top = 6.dp))
                    T("Joining shares your live location and your voice with the riders in this group." + if (group != null && group.code != i.code) " You will leave the group you are in now." else "", 14, C.Dim, m = Modifier.padding(top = 6.dp, bottom = 10.dp))
                    Field(name, { name = it.take(24) }, "Your name, as the group sees it", Modifier.fillMaxWidth())
                    Spacer(Modifier.height(10.dp))
                    Btn("Join the ride", Modifier.fillMaxWidth()) { join(i) }
                    Spacer(Modifier.height(8.dp))
                    Btn("Not now", Modifier.fillMaxWidth(), C.Dim, ghost = true) { Convoy.invite.value = null }
                }
            }
            if (group == null) {
                if (invite == null) NoGroup(name, { name = it.take(24) }, onCreate = { store.rider = name.trim(); onNeedMic { groups.create(); local++; Convoy.start(ctx) } }, onJoin = ::join)
            } else if (!on) {
                Panel(Modifier.fillMaxWidth()) {
                    Label(if (group.isLeader) "You lead this group" else "Your ride group", C.Teal)
                    Big(group.code, 32, C.Text, Modifier.padding(top = 6.dp))
                    T("Off air. Nobody can see you or hear you.", 14, C.Dim, m = Modifier.padding(top = 4.dp, bottom = 12.dp))
                    Field(name, { name = it.take(24) }, "Your name, as the group sees it", Modifier.fillMaxWidth())
                    Spacer(Modifier.height(10.dp))
                    Btn("Go on air", Modifier.fillMaxWidth()) { goOnAir() }
                }
                Invite(ctx, store, group)
                LeaveOrEnd(group, onLeave = { Convoy.leave(ctx) }, onEnd = { onNeedMic { Convoy.end(ctx) } })
            } else OnAir(ctx, store, groups, group, meet) { local++ }
        }
        if (on && group != null) TalkBar(groups)
    }
}

@Composable private fun NoGroup(name: String, onName: (String) -> Unit, onCreate: () -> Unit, onJoin: (Code.Invite) -> Unit) {
    var pasted by remember { mutableStateOf("") }
    var bad by remember { mutableStateOf(false) }
    T("See your riders on one map and talk to all of them, through the headset or intercom you already own. No account.", 14, C.Dim)
    Field(name, onName, "Your name, as the group sees it", Modifier.fillMaxWidth())
    Panel(Modifier.fillMaxWidth(), color = C.Teal.copy(alpha = 0.10f)) {
        Label("Lead a ride", C.Teal)
        T("Make a group, send the invite on WhatsApp or show the QR, and you are the leader.", 14, C.Dim, m = Modifier.padding(top = 4.dp, bottom = 12.dp))
        Btn("Create a ride group", Modifier.fillMaxWidth(), onClick = onCreate)
    }
    Panel(Modifier.fillMaxWidth()) {
        Label("Join a ride")
        T("Tap the link your leader sent. Or paste the message or the code here.", 14, C.Dim, m = Modifier.padding(top = 4.dp, bottom = 12.dp))
        Field(pasted, { pasted = it; bad = false }, "XXXX-XXXX-XXXX", Modifier.fillMaxWidth())
        if (bad) T("That does not contain a group code. It has 12 letters and numbers.", 13, C.Amber, m = Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(10.dp))
        Btn("Join", Modifier.fillMaxWidth(), ghost = true) { Code.parse(pasted)?.let(onJoin) ?: run { bad = true } }
    }
}

@Composable private fun OnAir(ctx: Context, store: Store, groups: GroupStore, group: Group, meet: Meet?, onChanged: () -> Unit) {
    val peers by Convoy.peers.collectAsState()
    val reach by Convoy.reach.collectAsState()
    val here by Convoy.here.collectAsState()
    val route by Convoy.route.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(500) } }
    val me = here?.let { it.lat to it.lon }

    val (head, body, color) = when (reach) {
        Reach.ONLINE -> Triple("Connected", "Riders anywhere with mobile data can see and hear you.", C.Teal)
        Reach.CONNECTING, Reach.OFF -> Triple("Connecting", "Reaching the relay. Riders on your Wi-Fi or hotspot work already.", C.Amber)
        Reach.NO_INTERNET -> Triple("No internet", "Only riders on the same Wi-Fi or hotspot can see and hear you. Reconnects by itself.", C.Red)
        Reach.RELAY_DOWN -> Triple("Relay not answering", "Only riders on the same Wi-Fi or hotspot can see and hear you. Still trying.", C.Red)
        Reach.FULL -> Triple("Group is full", "The relay takes 16 riders in a group. Only riders on your Wi-Fi or hotspot can see you.", C.Red)
        Reach.LOCAL_ONLY -> Triple("Wi-Fi and hotspot only", if (store.relay.isBlank()) "No relay is set, so range is one phone's hotspot. Add one below to ride further apart." else "Mobile data is off for the convoy. Range is one phone's hotspot.", C.Amber)
    }
    Panel(Modifier.fillMaxWidth(), color = color.copy(alpha = 0.12f), pad = 14.dp) {
        H(head.uppercase(), 20, color, spacing = 0.06f)
        T(body, 13, C.Dim, m = Modifier.padding(top = 2.dp))
        if (here == null) T("Waiting for your position. Check that location is on.", 13, C.Amber, m = Modifier.padding(top = 4.dp))
    }

    H("RIDERS · ${peers.size + 1}", 20, m = Modifier.padding(top = 8.dp), spacing = 0.1f)
    Panel(Modifier.fillMaxWidth(), pad = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) { H(store.rider.ifBlank { "You" }, 20, m = Modifier.weight(1f)); if (group.isLeader) { Pill("LEADER", filled = true); Spacer(Modifier.width(6.dp)) }; Pill("YOU", C.Dim) }
        if (route.isNotEmpty()) T(route, 13, C.Dim)
    }
    peers.forEach { p -> RiderRow(ctx, p, me, now, group.isLeader, onChanged) }
    if (peers.isEmpty()) T(if (group.isLeader) "No one has joined yet. Send the invite below." else "Nobody heard yet. The others need to be on air in this group.", 14, C.Dim)

    val others = peers.filter { it.lat != 0.0 }.map { it.lat to it.lon }
    if (me != null || others.isNotEmpty()) {
        val line = if (meet != null && me != null) listOf(Fix(0, me.first, me.second, 0f, 0f, 0.0), Fix(0, meet.lat, meet.lon, 0f, 0f, 0.0)) else emptyList()
        RideMap(emptyList(), Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(16.dp)), others = others + listOfNotNull(meet?.takeIf { me == null }?.let { it.lat to it.lon }), me = me, gestures = false, plan = line)
        T("White dot is you, amber dots are riders" + if (line.isNotEmpty()) ", the line points straight to the meeting point." else ".", 12, C.Faint)
    }

    MeetPanel(ctx, group, meet, me, onChanged)

    Invite(ctx, store, group)

    var mobile by remember { mutableStateOf(groups.mobileData) }
    var relay by remember { mutableStateOf(store.relay) }
    var relayNote by remember { mutableStateOf("") }
    fun useRelay() {
        val want = relay.trim().trimEnd('/').let { if (it.startsWith("wss://", true)) "wss://" + it.drop(6) else it }
        if (want.isNotEmpty() && !want.startsWith("wss://")) { relayNote = "The address starts with wss://"; return }
        store.relay = want; relay = store.relay; relayNote = if (relay.isBlank()) "No relay. Wi-Fi and hotspot only." else "Saved. Every rider in the group needs the same address."; Convoy.refresh(ctx)
    }
    Panel(Modifier.fillMaxWidth(), pad = 16.dp) {
        Label("Your relay", C.Teal)
        T("A small server of your own that carries the sealed messages over mobile data. The project's relay folder has one to run.", 13, C.Dim, m = Modifier.padding(top = 4.dp, bottom = 10.dp))
        Row2 {
            Field(relay, { relay = it; relayNote = "" }, "wss://raahi-convoy.example.workers.dev", Modifier.weight(1f), size = 15, onDone = ::useRelay)
            Btn("Save", ghost = true) { useRelay() }
        }
        if (relayNote.isNotEmpty()) T(relayNote, 13, C.Dim, m = Modifier.padding(top = 6.dp))
        if (store.relay.isNotBlank()) Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Label("Use mobile data"); T("About half an MB for a minute of talking. Positions cost very little.", 13, C.Dim) }
            Pill(if (mobile) "ON" else "OFF", if (mobile) C.Teal else C.Faint, mobile) { mobile = !mobile; groups.mobileData = mobile; Convoy.refresh(ctx) }
        }
    }
    Btn("Go off air", Modifier.fillMaxWidth(), C.Dim, ghost = true) { Convoy.stop(ctx) }
    LeaveOrEnd(group, onLeave = { Convoy.leave(ctx) }, onEnd = { Convoy.end(ctx) })
}

private fun ago(ms: Long) = if (ms < 6000) "now" else if (ms < 90_000) "${ms / 1000} s ago" else "${ms / 60_000} min ago"
private fun far(m: Int) = if (m < 1000) "$m m" else "%.1f km".format(m / 1000f)

@Composable private fun RiderRow(ctx: Context, p: Peer, me: Pair<Double, Double>?, now: Long, iLead: Boolean, onChanged: () -> Unit) {
    var sure by remember(p.id) { mutableStateOf(false) }
    val silent = now - p.heard
    val lost = silent > 20_000
    val talking = now - p.talkedAt < 700
    Panel(Modifier.fillMaxWidth(), color = if (talking) C.Teal.copy(alpha = 0.16f) else C.Card, pad = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                H(p.name, 20, if (lost) C.Dim else C.Text)
                val dist = if (me != null) p.metresFrom(me.first, me.second)?.let { far(it) + " away" } else null
                T(listOfNotNull(
                    dist ?: if (p.lat == 0.0) "no position yet" else null,
                    if (!lost && p.kmh > 2) "${p.kmh} km/h" else null,
                    if (p.fixAgeS > 30 && p.lat != 0.0) "position ${ago(p.fixAgeS * 1000L)}" else null,
                ).joinToString("  ·  "), 14, C.Text)
                T((if (lost) "No signal · last heard " else "Heard ") + ago(silent) + if (!lost) (if (p.far(now)) " · mobile data" else " · Wi-Fi") else "", 12, if (lost) C.Amber else C.Faint)
            }
            if (p.leader) Pill("LEADER", filled = true)
            if (talking) { Spacer(Modifier.width(6.dp)); Pill("TALKING", C.Teal) }
            if (iLead) { Spacer(Modifier.width(6.dp)); Pill("REMOVE", C.Red) { sure = !sure } }
        }
        if (sure) {
            T("They drop out of the group on every phone running Raahi. They still know the code, so to shut someone out for certain, end the group and start a new one.", 13, C.Dim, m = Modifier.padding(vertical = 8.dp))
            Btn("Remove ${p.name}", Modifier.fillMaxWidth(), C.Red) { Convoy.remove(ctx, p.id); onChanged() }
        }
    }
}

@Composable private fun MeetPanel(ctx: Context, group: Group, meet: Meet?, me: Pair<Double, Double>?, onChanged: () -> Unit) {
    if (meet == null && !group.isLeader) return
    var q by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Place>>(emptyList()) }
    var say by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    fun set(m: Meet?) { Convoy.setMeet(ctx, m); found = emptyList(); q = ""; say = ""; onChanged() }
    fun search() {
        if (q.isBlank()) return
        say = "Searching…"
        scope.launch {
            found = withContext(Dispatchers.IO) { runCatching { val at = lastKnown(ctx); app.raahi.nav.Search.find(q.trim(), at?.latitude, at?.longitude, false).take(4) }.getOrNull() } ?: run { say = "Search needs internet."; return@launch }
            say = if (found.isEmpty()) "Nothing found by that name." else ""
        }
    }
    Panel(Modifier.fillMaxWidth(), pad = 16.dp) {
        Label("Meeting point", C.Teal)
        if (meet != null) {
            H(meet.label, 22, m = Modifier.padding(top = 4.dp), lines = 2)
            if (me != null) T(far(RideEngine.haversine(me.first, me.second, meet.lat, meet.lon).toInt()) + " from you, in a straight line", 13, C.Dim)
            Spacer(Modifier.height(10.dp))
            Btn("Directions", Modifier.fillMaxWidth(), ghost = true) {
                if (app.raahi.nav.Nav.active) app.raahi.nav.NavService.stop(ctx)   // the meeting point replaces the old destination
                Plan.clear(); Plan.to = Place(meet.label, "", meet.lat, meet.lon); Plan.open = true }
        } else T("Not set.", 14, C.Dim, m = Modifier.padding(top = 4.dp))
        if (group.isLeader) {
            Spacer(Modifier.height(10.dp))
            Field(q, { q = it }, "Search a dhaba, fuel pump, town", Modifier.fillMaxWidth(), onDone = ::search)
            if (say.isNotEmpty()) T(say, 13, C.Dim, m = Modifier.padding(top = 6.dp))
            found.forEach { p -> Column(Modifier.fillMaxWidth().padding(top = 8.dp)) { Pill(p.name, C.Text) { set(Meet(p.lat, p.lon, p.name)) }; if (p.detail.isNotBlank()) T(p.detail, 12, C.Faint, lines = 1) } }
            Spacer(Modifier.height(10.dp))
            Row2 {
                Btn("Where I am", Modifier.weight(1f), ghost = true) { if (me != null) set(Meet(me.first, me.second, "Where the leader stopped")) else say = "No position yet." }
                if (meet != null) Btn("Clear", Modifier.weight(1f), C.Dim, ghost = true) { set(null) }
            }
        }
    }
}

@Composable private fun Invite(ctx: Context, store: Store, group: Group) {
    var qr by remember(group.code) { mutableStateOf(false) }
    val link = Code.webLink(store.relay, group.code, group.inviteFp)
    Panel(Modifier.fillMaxWidth()) {
        Label("Invite riders", C.Teal)
        Big(group.code, 30, C.Text, Modifier.padding(top = 6.dp))
        T("Anyone with this code can see where the group is. Send it only to your riders.", 13, C.Dim, m = Modifier.padding(top = 4.dp, bottom = 12.dp))
        Btn("Send invite", Modifier.fillMaxWidth()) {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, Code.message(store.relay, group.code, group.inviteFp, if (group.isLeader) store.rider else ""))
            ctx.startActivity(Intent.createChooser(send, "Invite riders"))
        }
        Spacer(Modifier.height(8.dp))
        Btn(if (qr) "Hide QR" else "Show QR", Modifier.fillMaxWidth(), ghost = true) { qr = !qr }
        if (qr) {
            Spacer(Modifier.height(12.dp)); Qr(link, Modifier.fillMaxWidth().aspectRatio(1f))
            T("Scan with the phone camera.", 13, C.Dim, m = Modifier.fillMaxWidth().padding(top = 8.dp), align = TextAlign.Center)
        }
    }
}

@Composable private fun Qr(text: String, m: Modifier) {
    val bits = remember(text) { QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0) }   // smallest grid, quiet zone included
    Canvas(m.clip(RoundedCornerShape(12.dp)).background(Color.White).semantics { contentDescription = "QR code of the invite, for another rider to scan" }) {
        val s = size.width / bits.width
        for (y in 0 until bits.height) for (x in 0 until bits.width) if (bits[x, y]) drawRect(Color.Black, Offset(x * s, y * s), Size(s + 0.5f, s + 0.5f))
    }
}

@Composable private fun LeaveOrEnd(group: Group, onLeave: () -> Unit, onEnd: () -> Unit) {
    var sure by remember { mutableStateOf(false) }
    Btn(if (group.isLeader) "End the group" else "Leave the group", Modifier.fillMaxWidth(), C.Red, ghost = true) { sure = !sure }
    if (sure) Panel(Modifier.fillMaxWidth(), color = C.Red.copy(alpha = 0.12f)) {
        T(if (group.isLeader) "This closes the group for every rider who is connected right now." else "You will need the invite again to come back.", 14, m = Modifier.padding(bottom = 10.dp))
        Btn(if (group.isLeader) "End for everyone" else "Leave", Modifier.fillMaxWidth(), C.Red) { sure = false; if (group.isLeader) onEnd() else onLeave() }
    }
}

/** Fixed under the thumb, big enough for gloves. */
@Composable private fun TalkBar(groups: GroupStore) {
    val ptt by Convoy.ptt.collectAsState()
    val muted by Convoy.muted.collectAsState()
    val talking by Convoy.talking.collectAsState()
    var handsFree by remember { mutableStateOf(groups.handsFree) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("HANDS-FREE", filled = handsFree) { handsFree = true; groups.handsFree = true }
            Pill("PUSH TO TALK", filled = !handsFree) { handsFree = false; groups.handsFree = false }
            Spacer(Modifier.weight(1f))
            if (handsFree) Pill(if (muted) "UNMUTE" else "MUTE", if (muted) C.Amber else C.Dim, muted) { Convoy.muted.value = !muted }
        }
        Box(Modifier.fillMaxWidth().height(76.dp).clip(RoundedCornerShape(18.dp)).background(if (talking) C.Teal else C.Card2)
            .pointerInput(Unit) { detectTapGestures(onPress = { Convoy.ptt.value = true; try { tryAwaitRelease() } finally { Convoy.ptt.value = false } }) }
            // holding can't be done through a screen reader, so there a double tap starts talking and another stops
            .semantics(mergeDescendants = true) { role = Role.Button; onClick(if (Convoy.ptt.value) "stop talking" else "talk") { Convoy.ptt.value = !Convoy.ptt.value; true } }, contentAlignment = Alignment.Center) {
            H(when { talking -> "ON AIR"; ptt -> "NOBODY TO HEAR YOU YET"; !handsFree -> "HOLD TO TALK"; muted -> "MUTED · HOLD TO TALK"; else -> "JUST SPEAK · OR HOLD" }, 24, if (talking) C.Bg else C.Text, spacing = 0.08f)
        }
    }
}
