package app.raahi.car

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import androidx.core.content.res.ResourcesCompat
import app.raahi.R
import app.raahi.convoy.Convoy
import app.raahi.core.Diag
import app.raahi.core.Fmt
import app.raahi.core.Live
import app.raahi.core.Status
import app.raahi.ui.Maps
import app.raahi.ui.Plan
import app.raahi.ui.lastKnown
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.snapshotter.MapSnapshotter

/** Draws Raahi's three screens onto the car's surface. Sizes follow the space it is given. */
class CarBoard(private val ctx: Context) {
    private val bold = ResourcesCompat.getFont(ctx, R.font.barlowc_bold) ?: Typeface.DEFAULT_BOLD
    private val semi = ResourcesCompat.getFont(ctx, R.font.barlowc_semibold) ?: Typeface.DEFAULT
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val accent = 0xFFFF9D1F.toInt(); private val ink = 0xFFF2EFE6.toInt(); private val dim = 0xFF8D8A80.toInt(); private val bg = 0xFF08090A.toInt()

    private val main = Handler(Looper.getMainLooper())
    private var snap: MapSnapshotter? = null
    @Volatile private var map: Bitmap? = null; @Volatile private var road: FloatArray? = null; @Volatile private var me: FloatArray? = null
    private var mapAt = 0L; @Volatile private var busySince = 0L; @Volatile private var mapError = ""

    fun draw(c: Canvas, a: Rect, view: Int, redraw: () -> Unit) {
        c.drawColor(bg)
        when (view) { MAP -> map(c, a, redraw); CONVOY -> convoy(c, a); else -> trip(c, a) }
    }

    private fun trip(c: Canvas, a: Rect) {
        val s = Live.state.value
        val w = a.width().toFloat(); val h = a.height().toFloat(); val u = minOf(w / 800f, h / 400f)
        val x = a.exactCenterX(); val y = a.top + h * 0.5f
        val word = when (s.status) { Status.IDLE -> "NO RIDE RUNNING"; Status.PAUSED -> "PAUSED"; Status.AUTO_PAUSED -> "STANDING"; else -> if (s.gpsOk) "THIS RIDE" else "FINDING GPS" }
        text(c, word, x, y - 120f * u, 26f * u, accent, semi)
        text(c, Fmt.km(s.distanceM), x, y + 14f * u, 150f * u, ink, bold)
        text(c, "km", x, y + 46f * u, 26f * u, dim, semi)
        val cells = listOf("RIDING" to Fmt.dur(s.movingMs), "AVG km/h" to s.avgKmh.toInt().toString(), "TOP km/h" to s.maxKmh.toInt().toString(),
            "SINCE START" to (if (s.status == Status.IDLE) "--" else Fmt.dur(System.currentTimeMillis() - s.startedAt)), "CLIMB m" to s.climbM.toInt().toString())
        cells.forEachIndexed { i, (k, v) ->
            val cx = a.left + w * (i + 0.5f) / cells.size
            text(c, k, cx, y + 96f * u, 19f * u, dim, semi); text(c, v, cx, y + 142f * u, 44f * u, ink, bold)
        }
    }

    private fun convoy(c: Canvas, a: Rect) {
        val u = minOf(a.width() / 800f, a.height() / 400f); val x = a.exactCenterX(); val peers = Convoy.peers.value
        if (!Convoy.on.value) { text(c, "CONVOY IS OFF AIR", x, a.exactCenterY(), 48f * u, ink, bold); text(c, "Go on air from Raahi on the phone", x, a.exactCenterY() + 40f * u, 24f * u, dim, semi); return }
        text(c, if (Convoy.muted.value) "CONVOY · MIC MUTED" else "CONVOY · MIC LIVE", x, a.top + 60f * u, 30f * u, accent, bold)
        if (peers.isEmpty()) text(c, "Nobody else on air yet", x, a.exactCenterY(), 30f * u, dim, semi)
        val s = Live.state.value; val now = System.currentTimeMillis()
        peers.take(4).forEachIndexed { i, pr ->
            val d = pr.metresFrom(s.lat, s.lon)?.let { if (it < 1000) "$it m" else "%.1f km".format(it / 1000f) }
            text(c, listOfNotNull(pr.name.uppercase(), d).joinToString("   "), x, a.top + (130f + i * 58f) * u, 42f * u, if (now - pr.talkedAt < 900) accent else ink, bold)
        }
    }

    private fun map(c: Canvas, a: Rect, redraw: () -> Unit) {
        refresh(c.width, c.height, redraw)
        val m = map
        if (m == null) {
            text(c, if (mapError.isEmpty()) "Loading the map…" else mapError, a.exactCenterX(), a.exactCenterY(), 30f, dim, semi); return
        }
        c.drawBitmap(m, Rect(0, 0, m.width, m.height), RectF(0f, 0f, c.width.toFloat(), c.height.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
        val kx = c.width / m.width.toFloat(); val ky = c.height / m.height.toFloat()
        road?.takeIf { it.size >= 4 }?.let { xy ->
            val path = Path().apply { moveTo(xy[0] * kx, xy[1] * ky); var i = 2; while (i < xy.size) { lineTo(xy[i] * kx, xy[i + 1] * ky); i += 2 } }
            p.style = Paint.Style.STROKE; p.strokeWidth = 9f; p.color = accent; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
            c.drawPath(path, p); p.style = Paint.Style.FILL; p.strokeCap = Paint.Cap.BUTT
        }
        me?.let { q -> p.style = Paint.Style.FILL; p.color = bg; c.drawCircle(q[0] * kx, q[1] * ky, 20f, p); p.color = accent; c.drawCircle(q[0] * kx, q[1] * ky, 12f, p) }
        val s = Live.state.value
        val label = "${Fmt.km(s.distanceM)} km · ${Fmt.dur(s.movingMs)}" + (Plan.route?.let { " · to ${it.to.name.take(24)}" } ?: "")
        p.typeface = semi; p.textSize = 26f; val w = p.measureText(label) + 36f
        p.color = 0xE608090A.toInt(); c.drawRoundRect(RectF(a.left + 16f, a.bottom - 62f, a.left + 16f + w, a.bottom - 14f), 24f, 24f, p)
        text(c, label, a.left + 16f + w / 2, a.bottom - 29f, 26f, ink, semi)
    }

    /** A new still of the map every few seconds, centred on the rider. */
    private fun refresh(w: Int, h: Int, redraw: () -> Unit) {
        val now = System.currentTimeMillis()
        if (busySince != 0L && now - busySince < 30_000) return
        if (now - mapAt < 4000) return
        val s = Live.state.value
        val here = if (s.lat != 0.0) s.lat to s.lon else lastKnown(ctx)?.let { it.latitude to it.longitude }
        if (here == null) { mapError = "Waiting for your position. Is Location on?"; return }
        busySince = now; mapAt = now
        main.post { runCatching {
            snap?.cancel()
            MapLibre.getInstance(ctx)
            val shot = MapSnapshotter(ctx, MapSnapshotter.Options(w, h).withStyleBuilder(Maps.style(ctx)).withLogo(false)
                .withPixelRatio(1f).withCameraPosition(CameraPosition.Builder().target(LatLng(here.first, here.second)).zoom(14.5).build()))
            snap = shot
            shot.start({ r ->
                val at = r.pixelForLatLng(LatLng(here.first, here.second)); me = floatArrayOf(at.x, at.y)
                road = Plan.route?.line?.let { line -> FloatArray(line.size * 2).also { xy -> line.forEachIndexed { i, f -> val q = r.pixelForLatLng(LatLng(f.lat, f.lon)); xy[i * 2] = q.x; xy[i * 2 + 1] = q.y } } }
                map = r.bitmap; mapError = ""; busySince = 0; redraw()
            }, { err -> Diag.log(ctx, "map picture failed: $err"); mapError = "The map couldn't load. Check mobile data."; busySince = 0 })
        }.onFailure { Diag.log(ctx, "map picture failed: ${it.message}"); mapError = "The map couldn't load."; busySince = 0 } }
    }

    private fun text(c: Canvas, s: String, x: Float, y: Float, size: Float, col: Int, face: Typeface) {
        p.style = Paint.Style.FILL; p.typeface = face; p.textSize = size; p.color = col; p.textAlign = Paint.Align.CENTER
        c.drawText(s, x, y, p); p.textAlign = Paint.Align.LEFT
    }

    companion object {
        const val TRIP = 0; const val MAP = 1; const val CONVOY = 2
        val NAMES = listOf("Trip", "Map", "Convoy")
    }
}
