package app.raahi.dash

import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import app.raahi.R
import app.raahi.car.CarBoard
import app.raahi.convoy.Peer
import app.raahi.core.Fmt
import app.raahi.core.Snapshot
import app.raahi.core.Status

/** Everything one dash frame needs. */
class DashFrame(val ride: Snapshot, val peers: List<Peer>, val page: Int, val now: Long)

/**
 * Raahi's screens for the round Tripper Dash: 526 x 300 visible, the top two corners cut by the
 * glass, and the dash's own turn ring sitting bottom-left. Nothing important goes in either.
 */
class DashRenderer(ctx: Context) {
    private val board = CarBoard(ctx)
    private val guide = NavBoard(ctx)
    private val bold = ResourcesCompat.getFont(ctx, R.font.barlowc_bold) ?: Typeface.DEFAULT_BOLD
    private val semi = ResourcesCompat.getFont(ctx, R.font.barlowc_semibold) ?: Typeface.DEFAULT
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    // instrument-cluster warm white and needle amber on near black
    private val accent = 0xFFFF9D1F.toInt(); private val ink = 0xFFF2EFE6.toInt();
    private val dim = 0xFF8D8A80.toInt(); private val bg = 0xFF08090A.toInt()

    fun draw(c: Canvas, f: DashFrame) {
        c.drawColor(bg)
        when (f.page) {
            NAV_PAGE -> guide.draw(c, DashLink.navZoom, f.now)
            CarBoard.MAP -> board.draw(c, Rect(150, 30, 528, 268), f.page) {}           // the box keeps the label clear of the dash's ring
            CarBoard.CONVOY -> board.draw(c, Rect(40, 20, 488, 300), f.page) {}
            else -> trip(c, f)
        }
        f.peers.firstOrNull { f.now - it.talkedAt < 900 }?.let { pill(c, "● ${it.name.uppercase()}", 263f, 40f) }
    }

    private fun trip(c: Canvas, f: DashFrame) {
        val s = f.ride
        text(c, when (s.status) { Status.IDLE -> "NO RIDE RUNNING"; Status.PAUSED -> "PAUSED"; Status.AUTO_PAUSED -> "STANDING"; else -> "THIS RIDE" }, 263f, 46f, 17f, accent, semi, Paint.Align.CENTER, spacing = 0.14f)
        text(c, Fmt.km(s.distanceM), 263f, 130f, 92f, ink, bold, Paint.Align.CENTER)
        text(c, "km", 263f, 152f, 18f, dim, semi, Paint.Align.CENTER)
        p.color = 0xFF2C2C28.toInt(); c.drawRect(70f, 164f, 456f, 166f, p)
        stat(c, "TIME", "%d:%02d".format(s.movingMs / 3_600_000, (s.movingMs / 60_000) % 60), 186f, 188f)
        stat(c, "AVG", s.avgKmh.toInt().toString(), 298f, 188f); stat(c, "TOP", s.maxKmh.toInt().toString(), 408f, 188f)
        // while Raahi is guiding, the next turn matters more than the hint
        val nav = app.raahi.nav.Nav.state.value
        if (nav != null) {
            val m = nav.toTurnM.toDouble()
            val far = if (m >= 1000) "%.1f km".format(m / 1000) else "${(m / 10).toInt() * 10} m"
            text(c, "$far  ·  ${nav.instruction}", 320f, 270f, 19f, accent, bold, Paint.Align.CENTER, 310f)
        } else text(c, "DOWN FOR DIRECTIONS", 320f, 270f, 14f, dim, semi, Paint.Align.CENTER, 300f)
    }

    private fun stat(c: Canvas, k: String, v: String, x: Float, y: Float) {
        text(c, k, x, y, 13f, dim, semi, Paint.Align.CENTER, spacing = 0.12f); text(c, v, x, y + 40f, 38f, ink, bold, Paint.Align.CENTER)
    }

    private fun pill(c: Canvas, s: String, cx: Float, cy: Float) {
        p.typeface = bold; p.textSize = 19f; p.letterSpacing = 0.08f; val w = p.measureText(s) + 30f
        p.style = Paint.Style.FILL; p.color = accent; c.drawRoundRect(RectF(cx - w / 2, cy - 17f, cx + w / 2, cy + 15f), 17f, 17f, p)
        p.color = bg; p.textAlign = Paint.Align.CENTER; c.drawText(s, cx, cy + 6f, p); p.letterSpacing = 0f
    }

    private fun text(c: Canvas, s: String, x: Float, y: Float, size: Float, col: Int, face: Typeface, align: Paint.Align, max: Float = 0f, spacing: Float = 0f) {
        p.style = Paint.Style.FILL; p.shader = null; p.typeface = face; p.textSize = size; p.color = col; p.textAlign = align; p.letterSpacing = spacing
        var t = s
        if (max > 0 && p.measureText(t) > max) { while (t.length > 2 && p.measureText("$t…") > max) t = t.dropLast(1); t = "$t…" }
        c.drawText(t, x, y, p); p.letterSpacing = 0f; p.textAlign = Paint.Align.LEFT
    }

    companion object {
        /** Trip, map and convoy, which left and right move between. */
        const val PAGES = 3
        /** Guidance. Not part of that cycle: here left and right zoom. */
        const val NAV_PAGE = 3
    }
}
