package app.raahi.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import app.raahi.R
import java.io.File
import kotlin.math.cos

/** Draws the ride card people post: route, numbers, the photo if there is one. */
object Card {
    const val TEAL = 0xFFFF9D1F.toInt()

    /** Fits a GPS track into a box, keeping its true shape. Returns x,y pairs. */
    fun project(pts: List<Fix>, w: Float, h: Float, pad: Float): FloatArray {
        if (pts.size < 2) return FloatArray(0)
        val minLat = pts.minOf { it.lat }; val maxLat = pts.maxOf { it.lat }
        val minLon = pts.minOf { it.lon }; val maxLon = pts.maxOf { it.lon }
        val k = cos(Math.toRadians((minLat + maxLat) / 2))
        val gw = ((maxLon - minLon) * k).coerceAtLeast(1e-6); val gh = (maxLat - minLat).coerceAtLeast(1e-6)
        val s = minOf((w - 2 * pad) / gw, (h - 2 * pad) / gh)
        val ox = (w - gw * s) / 2; val oy = (h - gh * s) / 2
        val out = FloatArray(pts.size * 2)
        pts.forEachIndexed { i, p -> out[i * 2] = (ox + (p.lon - minLon) * k * s).toFloat(); out[i * 2 + 1] = (h - oy - (p.lat - minLat) * s).toFloat() }
        return out
    }

    fun path(xy: FloatArray, dx: Float = 0f, dy: Float = 0f) = Path().apply {
        if (xy.size >= 4) { moveTo(xy[0] + dx, xy[1] + dy); var i = 2; while (i < xy.size) { lineTo(xy[i] + dx, xy[i + 1] + dy); i += 2 } }
    }

    fun render(ctx: Context, r: Ride, pts: List<Fix>, rider: String, tripLine: String? = null, W: Int = 1080, H: Int = 1920, map: Bitmap? = null, mapXy: FloatArray? = null): Bitmap {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888); val c = Canvas(bmp)
        val cond = ResourcesCompat.getFont(ctx, R.font.barlowc_bold) ?: Typeface.DEFAULT_BOLD
        val ital = ResourcesCompat.getFont(ctx, R.font.barlowc_extrabolditalic) ?: Typeface.DEFAULT_BOLD
        val med = ResourcesCompat.getFont(ctx, R.font.barlowc_medium) ?: Typeface.DEFAULT
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawColor(0xFF08090A.toInt())
        val photo = r.photo?.let { runCatching { decode(it, W) }.getOrNull() }
        if (photo != null) {
            val s = maxOf(W / photo.width.toFloat(), H / photo.height.toFloat())
            val m = Matrix().apply { setScale(s, s); postTranslate((W - photo.width * s) / 2, (H - photo.height * s) / 2) }
            c.drawBitmap(photo, m, Paint(Paint.FILTER_BITMAP_FLAG))
            p.shader = LinearGradient(0f, 0f, 0f, H.toFloat(), intArrayOf(0xCC08090A.toInt(), 0x2208090A, 0x3308090A, 0xF208090A.toInt()), floatArrayOf(0f, 0.28f, 0.5f, 0.86f), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), p); p.shader = null
        } else if (map != null) {
            val k = W / map.width.toFloat(); val mh = map.height * k
            c.drawBitmap(map, Matrix().apply { setScale(k, k) }, Paint(Paint.FILTER_BITMAP_FLAG))
            p.shader = LinearGradient(0f, 0f, 0f, mh, intArrayOf(0xD908090A.toInt(), 0x3308090A, 0x0008090A, 0xFF08090A.toInt(), 0xFF08090A.toInt()), floatArrayOf(0f, 0.2f, 0.6f, 0.9f, 1f), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, W.toFloat(), mh + 2f, p); p.shader = null
        } else {
            p.shader = LinearGradient(0f, 0f, W.toFloat(), H.toFloat(), intArrayOf(0xFF1C1408.toInt(), 0xFF08090A.toInt(), 0xFF08090A.toInt()), null, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), p); p.shader = null
            p.color = 0x0CFFFFFF; p.strokeWidth = 2f                       // faint grid, like a paper map
            var g = 0f; while (g < H) { c.drawLine(0f, g, W.toFloat(), g, p); g += 120f }
            g = 0f; while (g < W) { c.drawLine(g, 0f, g, H.toFloat(), p); g += 120f }
        }
        val m = W * 0.075f
        // top: brand and date
        p.color = TEAL; p.typeface = ital; p.textSize = W * 0.062f; p.letterSpacing = 0.06f
        c.drawText("RAAHI", m, m + p.textSize, p)
        p.color = 0xCCFFFFFF.toInt(); p.typeface = med; p.textSize = W * 0.034f; p.letterSpacing = 0.04f; p.textAlign = Paint.Align.RIGHT
        c.drawText(Fmt.date(r.startedAt).uppercase(), W - m, m + W * 0.056f, p); p.textAlign = Paint.Align.LEFT

        // route
        val boxTop = H * 0.13f; val boxH = if (photo != null) H * 0.36f else H * 0.42f
        val onMap = photo == null && map != null && mapXy != null
        val xy = if (onMap) FloatArray(mapXy!!.size) { mapXy[it] * (W / map!!.width.toFloat()) } else project(pts, W.toFloat(), boxH, W * 0.14f)
        val offY = if (onMap) 0f else boxTop
        if (xy.isNotEmpty()) {
            val path = path(xy, 0f, offY)
            val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
            line.color = TEAL; line.alpha = 120; line.strokeWidth = 30f; line.maskFilter = BlurMaskFilter(34f, BlurMaskFilter.Blur.NORMAL); c.drawPath(path, line)
            line.maskFilter = null; line.alpha = 255; line.strokeWidth = 11f
            line.shader = LinearGradient(0f, boxTop, W.toFloat(), boxTop + boxH, 0xFFFFFFFF.toInt(), TEAL, Shader.TileMode.CLAMP); c.drawPath(path, line)
            p.color = Color.WHITE; c.drawCircle(xy[0], xy[1] + offY, 15f, p)
            p.color = 0xFF08090A.toInt(); c.drawCircle(xy[0], xy[1] + offY, 7f, p)
            p.color = TEAL; c.drawCircle(xy[xy.size - 2], xy[xy.size - 1] + offY, 19f, p)
        }

        // the number
        var y = H * 0.665f
        p.color = Color.WHITE; p.typeface = ital; p.textSize = W * 0.30f; p.letterSpacing = -0.01f
        val km = Fmt.km(r.distanceM); c.drawText(km, m - 6f, y, p)
        val kw = p.measureText(km)
        p.color = TEAL; p.textSize = W * 0.075f; p.letterSpacing = 0.04f; c.drawText("KM", m + kw + 22f, y, p)
        y += W * 0.075f
        p.color = Color.WHITE; p.typeface = cond; p.textSize = W * 0.058f; p.letterSpacing = 0.01f
        c.drawText(ellip(r.name.uppercase(), p, W - 2 * m), m, y, p)
        if (!tripLine.isNullOrBlank()) { y += W * 0.05f; p.color = TEAL; p.typeface = med; p.textSize = W * 0.036f; p.letterSpacing = 0.05f; c.drawText(ellip(tripLine.uppercase(), p, W - 2 * m), m, y, p) }

        // stats
        y += W * 0.075f
        val stats = listOf("SADDLE TIME" to Fmt.dur(r.movingMs), "AVG" to "${r.avgKmh.toInt()} km/h", "TOP" to "${r.maxKmh.toInt()} km/h", "CLIMB" to "${r.climbM.toInt()} m")
        val cw = (W - 2 * m) / stats.size
        p.color = 0x33FFFFFF; c.drawRect(m, y, W - m, y + 2f, p); y += W * 0.055f
        stats.forEachIndexed { i, (k, v) ->
            val x = m + cw * i
            p.color = 0x99FFFFFF.toInt(); p.typeface = med; p.textSize = W * 0.026f; p.letterSpacing = 0.1f; c.drawText(k, x, y, p)
            p.color = Color.WHITE; p.typeface = cond; p.textSize = W * 0.052f; p.letterSpacing = 0f; c.drawText(v, x, y + W * 0.06f, p)
        }
        // foot
        p.color = 0xB3FFFFFF.toInt(); p.typeface = med; p.textSize = W * 0.032f; p.letterSpacing = 0.03f
        val who = listOf(rider, r.bike).filter { it.isNotBlank() }.joinToString("  ·  ")
        // the rider's own photo of the bike they rode, as a small round badge beside the name
        var fx = m
        Garage.get(ctx).bikes.firstOrNull { it.name == r.bike }?.photo?.let { runCatching { decode(it, W / 4) }.getOrNull() }?.let { bike ->
            val d = W * 0.11f; val cy = H - m - p.textSize * 0.35f
            val round = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val s = d / minOf(bike.width, bike.height)
            round.shader = android.graphics.BitmapShader(bike, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setScale(s, s); postTranslate(m + d / 2 - bike.width * s / 2, cy - bike.height * s / 2) }) }
            c.drawCircle(m + d / 2, cy, d / 2, round)
            fx = m + d + W * 0.025f
        }
        c.drawText(ellip(who, p, W - fx - m - (if (onMap) W * 0.28f else 0f)), fx, H - m, p)
        if (onMap) { p.color = 0x66FFFFFF; p.textSize = W * 0.02f; p.letterSpacing = 0f; p.textAlign = Paint.Align.RIGHT; c.drawText("\u00A9 OpenStreetMap \u00B7 OpenFreeMap", W - m, H - m, p); p.textAlign = Paint.Align.LEFT }
        return bmp
    }

    private fun ellip(s: String, p: Paint, max: Float): String { if (p.measureText(s) <= max) return s; var t = s; while (t.length > 2 && p.measureText("$t…") > max) t = t.dropLast(1); return "$t…" }

    fun decode(path: String, want: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(path, o)
        var s = 1; while (o.outWidth / (s * 2) >= want) s *= 2
        val b = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s }) ?: return null
        val rot = runCatching { android.media.ExifInterface(path).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1)
        val deg = when (rot) { 6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f }
        return if (deg == 0f) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(deg) }, true)
    }

    fun toFile(ctx: Context, b: Bitmap, name: String): File {
        val d = File(ctx.cacheDir, "share").apply { mkdirs() }; val f = File(d, name)
        f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 93, it) }; return f
    }
}
