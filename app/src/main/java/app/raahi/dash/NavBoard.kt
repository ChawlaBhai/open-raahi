package app.raahi.dash

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import androidx.core.content.res.ResourcesCompat
import app.raahi.R
import app.raahi.core.Diag
import app.raahi.core.Live
import app.raahi.nav.GoogleLive
import app.raahi.nav.GoogleStep
import app.raahi.nav.Guide
import app.raahi.nav.Nav
import app.raahi.nav.NavState
import app.raahi.nav.Turn
import app.raahi.ui.Maps
import app.raahi.ui.Plan
import app.raahi.ui.lastKnown
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.snapshotter.MapSnapshotter

/**
 * Raahi's own guidance on the round dash: the map turned the way the bike is heading, the route, the next
 * turn across the top and the arrival time bottom right. The bottom left belongs to the dash's own ring,
 * and speed is left to the dash, which already shows it.
 */
class NavBoard(private val ctx: Context) {
    private val bold = ResourcesCompat.getFont(ctx, R.font.barlowc_bold) ?: Typeface.DEFAULT_BOLD
    private val semi = ResourcesCompat.getFont(ctx, R.font.barlowc_semibold) ?: Typeface.DEFAULT
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val amber = 0xFFFF9D1F.toInt(); private val ink = 0xFFF2EFE6.toInt(); private val dim = 0xFFA5A297.toInt(); private val bg = 0xFF08090A.toInt()

    /** A still of the map and where it was taken from, so it can be slid and turned under the rider between stills. */
    private class Still(val bitmap: Bitmap, val lat: Double, val lon: Double, val zoom: Double, val bearing: Double, val scale: Float)

    private val main = Handler(Looper.getMainLooper())
    private var snap: MapSnapshotter? = null
    @Volatile private var still: Still? = null
    @Volatile private var busySince = 0L
    private var askedAt = 0L
    // the phone's night map is too faint for a small screen in the sun
    private val daylight = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix().apply { setScale(2.1f, 2.1f, 2.1f, 1f) }) }
    private var lat = 0.0; private var lon = 0.0; private var bearing = 0.0
    private var fromLat = 0.0; private var fromLon = 0.0; private var course = 0.0
    private var lookedAt = 0L; private var seen: Pair<Double, Double>? = null
    private val tint = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = android.graphics.PorterDuffColorFilter(0xFFFF9D1F.toInt(), android.graphics.PorterDuff.Mode.SRC_IN) }

    fun draw(c: Canvas, zoomStep: Int, now: Long) {
        c.drawColor(bg)
        val s = Nav.state.value
        val google = GoogleLive.state.value
        if (s == null && google == null) {
            text(c, "NO ROUTE", 263f, 130f, 44f, ink, bold)
            text(c, "Start one in Google Maps or Raahi", 263f, 166f, 18f, dim, semi)
            text(c, "DOWN FOR THE TRIP", 300f, 266f, 13f, dim, semi)
            return
        }
        val line = if (s != null) Plan.route?.line.orEmpty() else emptyList()
        // where the bike is: Raahi's guidance, else the ride being recorded, else wherever the phone last was
        val ride = Live.state.value
        var toLat = s?.lat?.takeIf { it != 0.0 } ?: ride.lat
        var toLon = s?.lon?.takeIf { it != 0.0 } ?: ride.lon
        var heading = s?.bearing ?: bearing
        if (toLat == 0.0) {
            if (now - lookedAt > 2000) { lookedAt = now; lastKnown(ctx)?.let { seen = it.latitude to it.longitude } }
            toLat = seen?.first ?: line.firstOrNull()?.lat ?: 0.0; toLon = seen?.second ?: line.firstOrNull()?.lon ?: 0.0
        }
        if (s == null && lat != 0.0 && metres(toLat, toLon, fromLat, fromLon) > 8) { heading = Math.toDegrees(kotlin.math.atan2((toLon - fromLon) * kotlin.math.cos(Math.toRadians(toLat)), toLat - fromLat)); fromLat = toLat; fromLon = toLon; course = heading }
        else if (s == null) heading = course
        if (lat == 0.0 || kotlin.math.abs(toLat - lat) > 0.01) { lat = toLat; lon = toLon; bearing = heading; fromLat = toLat; fromLon = toLon }
        else { lat += (toLat - lat) * 0.45; lon += (toLon - lon) * 0.45; bearing += wrap(heading - bearing) * 0.35 }
        val zoom = (when { s != null && s.toTurnM < 200 -> 16.4; (s?.speedKmh ?: ride.speedKmh.toFloat()) > 60 -> 14.6; else -> 15.6 }) + zoomStep * 0.7

        refresh(zoom, now)
        val m = still
        if (m != null && m.zoom == zoom) {
            val at = pixel(lat, lon, m.lat, m.lon, m.zoom, m.bearing)
            val matrix = Matrix().apply {
                postTranslate(-(m.bitmap.width / 2f + at.first * m.scale), -(m.bitmap.height / 2f + at.second * m.scale))
                postScale(SCALE / m.scale, SCALE / m.scale)
                postRotate(-wrap(bearing - m.bearing).toFloat())
                postTranslate(AX, AY)
            }
            c.drawBitmap(m.bitmap, matrix, daylight)
        }

        // the route is drawn by us, so it is there even while the map is still loading
        val path = Path(); var pen = false
        for (f in line) {
            if (kotlin.math.abs(f.lat - lat) > 0.05 || kotlin.math.abs(f.lon - lon) > 0.05) { pen = false; continue }
            val q = pixel(f.lat, f.lon, lat, lon, zoom, bearing)
            val x = AX + q.first * SCALE; val y = AY + q.second * SCALE
            if (pen) path.lineTo(x, y) else { path.moveTo(x, y); pen = true }
        }
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
        p.color = bg; p.strokeWidth = 17f; c.drawPath(path, p)
        p.color = amber; p.strokeWidth = 10f; c.drawPath(path, p)
        p.strokeCap = Paint.Cap.BUTT; p.style = Paint.Style.FILL

        // the rider
        val me = Path().apply { moveTo(AX, AY - 17f); lineTo(AX + 13f, AY + 14f); lineTo(AX, AY + 7f); lineTo(AX - 13f, AY + 14f); close() }
        p.style = Paint.Style.STROKE; p.strokeWidth = 6f; p.color = bg; c.drawPath(me, p)
        p.style = Paint.Style.FILL; p.color = ink; c.drawPath(me, p)

        if (google != null) { googleBanner(c, google); googleCorner(c, google) }
        else if (s != null) { banner(c, s); corner(c, s) }
    }

    /** Google's turn, road and arrow, drawn our way. */
    private fun googleBanner(c: Canvas, g: GoogleStep) {
        p.style = Paint.Style.FILL; p.color = 0xF208090A.toInt(); c.drawRoundRect(RectF(122f, 20f, 404f, 98f), 22f, 22f, p)
        g.arrow?.let { c.drawBitmap(it, null, RectF(134f, 29f, 194f, 89f), tint) } ?: arrow(c, Turn.STRAIGHT, 164f, 59f)
        if (g.distance.isNotEmpty()) { text(c, g.distance, 297f, 62f, 42f, ink, bold, 184f); text(c, g.road, 297f, 86f, 17f, dim, semi, 190f) }
        else text(c, g.road, 297f, 67f, 22f, ink, bold, 196f)
    }

    private fun googleCorner(c: Canvas, g: GoogleStep) {
        val box = RectF(372f, 202f, 512f, 290f)
        p.style = Paint.Style.FILL; p.color = 0xF208090A.toInt(); c.drawRoundRect(box, 18f, 18f, p)
        text(c, "LIVE TRAFFIC", box.centerX(), 222f, 12f, 0xFF46C46A.toInt(), semi)
        text(c, g.eta, box.centerX(), 252f, 30f, amber, bold, 130f)
        text(c, listOf(g.left, g.minutes).filter { it.isNotBlank() }.joinToString(" · "), box.centerX(), 278f, 17f, ink, semi, 132f)
    }

    private fun banner(c: Canvas, s: NavState) {
        val box = RectF(122f, 20f, 404f, 98f)
        p.style = Paint.Style.FILL; p.color = 0xF208090A.toInt(); c.drawRoundRect(box, 22f, 22f, p)
        if (s.offRoute || s.rerouting) { p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = 0xFFFF4D5E.toInt(); c.drawRoundRect(box, 22f, 22f, p); p.style = Paint.Style.FILL }
        arrow(c, if (s.arrived) Turn.ARRIVE else s.turn, 164f, 59f)
        val big = when { s.arrived -> "Arrived"; s.rerouting -> "New route"; !s.gps && !s.simulated -> "GPS…"; else -> Guide.short(s.toTurnM) }
        text(c, big, 297f, 62f, 42f, ink, bold, 184f)
        text(c, s.street.ifBlank { s.instruction.ifBlank { "To ${s.destination}" } }, 297f, 86f, 17f, dim, semi, 190f)
        s.thenTurn?.takeIf { !s.arrived }?.let { t ->
            p.style = Paint.Style.FILL; p.color = 0xF208090A.toInt(); c.drawRoundRect(RectF(214f, 102f, 312f, 134f), 16f, 16f, p)
            text(c, "THEN", 243f, 123f, 14f, dim, semi)
            c.save(); c.translate(286f, 118f); c.scale(0.5f, 0.5f); arrow(c, t, 0f, 0f); c.restore()
        }
    }

    private fun corner(c: Canvas, s: NavState) {
        val box = RectF(372f, 214f, 512f, 288f)
        p.style = Paint.Style.FILL; p.color = 0xF208090A.toInt(); c.drawRoundRect(box, 18f, 18f, p)
        val mins = ((s.remainingS + 59) / 60).toInt()
        text(c, s.eta() ?: "--", box.centerX(), 249f, 30f, amber, bold, 130f)
        text(c, Guide.short(s.remainingM) + if (s.remainingS > 0) " · " + (if (mins < 60) "$mins min" else "%dh %02dm".format(mins / 60, mins % 60)) else "", box.centerX(), 275f, 17f, ink, semi, 132f)
    }

    /** A turn arrow in a box about sixty across, centred on the point given. */
    private fun arrow(c: Canvas, t: Turn, x: Float, y: Float) {
        p.style = Paint.Style.STROKE; p.strokeWidth = 9f; p.color = amber; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
        if (t == Turn.ARRIVE) { c.drawCircle(x, y, 18f, p); p.style = Paint.Style.FILL; c.drawCircle(x, y, 7f, p) }
        else if (t == Turn.UTURN) {
            val path = Path().apply { moveTo(x - 14f, y + 26f); lineTo(x - 14f, y - 8f); arcTo(RectF(x - 14f, y - 24f, x + 16f, y + 8f), 180f, 180f); lineTo(x + 16f, y + 10f) }
            c.drawPath(path, p); head(c, x + 16f, y + 16f, 180.0)
        } else {
            if (t == Turn.ROUNDABOUT) c.drawCircle(x, y + 4f, 11f, p)
            val deg = when (t) {
                Turn.SLIGHT_LEFT, Turn.KEEP_LEFT, Turn.EXIT_LEFT -> -42.0; Turn.LEFT -> -90.0; Turn.SHARP_LEFT -> -132.0
                Turn.SLIGHT_RIGHT, Turn.KEEP_RIGHT, Turn.EXIT_RIGHT -> 42.0; Turn.RIGHT -> 90.0; Turn.SHARP_RIGHT -> 132.0
                else -> 0.0
            }
            val bx = if (deg < 0) x + 8f else if (deg > 0) x - 8f else x
            val by = y + 2f
            val ex = bx + (kotlin.math.sin(Math.toRadians(deg)) * 24).toFloat(); val ey = by - (kotlin.math.cos(Math.toRadians(deg)) * 24).toFloat()
            c.drawPath(Path().apply { moveTo(bx, y + 28f); lineTo(bx, by); lineTo(ex, ey) }, p)
            head(c, ex, ey, deg)
        }
        p.strokeCap = Paint.Cap.BUTT; p.style = Paint.Style.FILL
    }

    private fun head(c: Canvas, x: Float, y: Float, deg: Double) {
        fun at(a: Double, r: Double) = (x + kotlin.math.sin(Math.toRadians(deg + a)) * r).toFloat() to (y - kotlin.math.cos(Math.toRadians(deg + a)) * r).toFloat()
        val tip = at(0.0, 9.0); val l = at(-125.0, 14.0); val r = at(125.0, 14.0)
        p.style = Paint.Style.FILL; c.drawPath(Path().apply { moveTo(tip.first, tip.second); lineTo(r.first, r.second); lineTo(l.first, l.second); close() }, p); p.style = Paint.Style.STROKE
    }

    /** A new still when the rider has moved or turned enough that the old one would run out. */
    private fun refresh(zoom: Double, now: Long) {
        if (lat == 0.0 || (busySince != 0L && now - busySince < 20_000) || now - askedAt < 700) return
        val m = still
        if (m != null && m.zoom == zoom && kotlin.math.abs(wrap(bearing - m.bearing)) < 15) {
            val moved = pixel(lat, lon, m.lat, m.lon, zoom, 0.0)
            if (kotlin.math.hypot(moved.first, moved.second) < 30f && now - askedAt < 20_000) return
        }
        busySince = now; askedAt = now
        val la = lat; val lo = lon; val br = bearing
        main.post { runCatching {
            MapLibre.getInstance(ctx)
            val camera = CameraPosition.Builder().target(LatLng(la, lo)).zoom(zoom).bearing(br).build()
            val shot = snap ?: MapSnapshotter(ctx, MapSnapshotter.Options(SIDE, SIDE).withStyleBuilder(Maps.style(ctx)).withLogo(false).withPixelRatio(1f).withCameraPosition(camera)).also { snap = it }
            shot.setCameraPosition(camera)
            shot.start({ r -> still = Still(r.bitmap, la, lo, zoom, br, r.bitmap.width / SIDE.toFloat()); busySince = 0 },
                { err -> Diag.log(ctx, "dash map failed: $err"); busySince = 0; snap = null })
        }.onFailure { Diag.log(ctx, "dash map failed: ${it.message}"); busySince = 0; snap = null } }
    }

    fun close() { main.post { runCatching { snap?.cancel() }; snap = null; still = null } }

    private fun text(c: Canvas, s: String, x: Float, y: Float, size: Float, col: Int, face: Typeface, max: Float = 0f) {
        p.style = Paint.Style.FILL; p.typeface = face; p.textSize = size; p.color = col; p.textAlign = Paint.Align.CENTER
        var t = s
        if (max > 0 && p.measureText(t) > max) { while (t.length > 2 && p.measureText("$t…") > max) t = t.dropLast(1); t = "$t…" }
        c.drawText(t, x, y, p); p.textAlign = Paint.Align.LEFT
    }

    private companion object {
        fun metres(a: Double, b: Double, c: Double, d: Double) = kotlin.math.hypot((a - c) * 111_000, (b - d) * 111_000 * kotlin.math.cos(Math.toRadians(a)))
        const val AX = 270f; const val AY = 222f          // where the rider sits on the glass
        const val SIDE = 560                              // the still is square, with room to turn inside it
        const val SCALE = 1.4f                            // the map drawn bigger, to be read from the saddle
        fun wrap(d: Double) = ((d % 360) + 540) % 360 - 180

        /** Screen offset, in map pixels, of one position from another on a map turned to `bearing`. */
        fun pixel(lat: Double, lon: Double, fromLat: Double, fromLon: Double, zoom: Double, bearing: Double): Pair<Float, Float> {
            val world = 512 * Math.pow(2.0, zoom)
            fun x(lo: Double) = (lo + 180) / 360 * world
            fun y(la: Double) = (1 - kotlin.math.ln(kotlin.math.tan(Math.toRadians(45 + la / 2))) / Math.PI) / 2 * world
            val dx = x(lon) - x(fromLon); val dy = y(lat) - y(fromLat)
            val a = Math.toRadians(bearing)
            return (dx * kotlin.math.cos(a) + dy * kotlin.math.sin(a)).toFloat() to (dy * kotlin.math.cos(a) - dx * kotlin.math.sin(a)).toFloat()
        }
    }
}
