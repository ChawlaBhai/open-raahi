package app.raahi.dash

/**
 * H.264 for the dash. Its decoder is picky: Baseline only, a fixed SPS shape, no SPS or PPS
 * packets of their own, and each keyframe must arrive glued to its SPS and PPS as one unit.
 */
class DashVideo(private val ssrc: Int, private var seq: Int, private val tsBase: Int, private val send: (ByteArray) -> Unit) {
    private var sps: ByteArray? = null
    private var pps: ByteArray? = null
    var started = false; private set          // nothing goes out before the first keyframe
    var needKeyframe = false; private set

    /** Feed one encoder output buffer in Annex-B form. */
    fun onEncoded(buf: ByteArray, len: Int, ptsMs: Long) {
        for (nal in split(buf, len)) {
            when (nal[0].toInt() and 0x1F) {
                7 -> sps = fixSps(nal)
                8 -> pps = nal
                6, 9 -> {}
                5 -> {
                    val s = sps; val p = pps
                    if (s == null || p == null) { needKeyframe = true; continue }
                    val blob = ByteArray(s.size + 4 + p.size + 4 + nal.size)
                    var o = 0; System.arraycopy(s, 0, blob, o, s.size); o += s.size
                    blob[o + 3] = 1; o += 4; System.arraycopy(p, 0, blob, o, p.size); o += p.size
                    blob[o + 3] = 1; o += 4; System.arraycopy(nal, 0, blob, o, nal.size)
                    started = true; needKeyframe = false; packetise(blob, ptsMs)
                }
                else -> if (started) packetise(nal, ptsMs)
            }
        }
    }

    private fun packetise(nal: ByteArray, ptsMs: Long) {
        val ts = tsBase + (ptsMs * 90).toInt()
        if (nal.size <= MAX) { send(packet(ts, true, nal, 0, nal.size, null)); return }
        val ind = (nal[0].toInt() and 0xE0) or 28; val type = nal[0].toInt() and 0x1F
        var off = 1
        while (off < nal.size) {
            val n = minOf(MAX - 2, nal.size - off); val first = off == 1; val last = off + n == nal.size
            send(packet(ts, last, nal, off, n, byteArrayOf(ind.toByte(), ((if (first) 0x80 else 0) or (if (last) 0x40 else 0) or type).toByte())))
            off += n
        }
    }

    private fun packet(ts: Int, marker: Boolean, src: ByteArray, off: Int, n: Int, fu: ByteArray?): ByteArray {
        val h = fu?.size ?: 0; val p = ByteArray(12 + h + n)
        p[0] = 0x80.toByte(); p[1] = ((if (marker) 0x80 else 0) or 96).toByte()
        p[2] = (seq shr 8).toByte(); p[3] = seq.toByte(); seq = (seq + 1) and 0xFFFF
        p[4] = (ts ushr 24).toByte(); p[5] = (ts ushr 16).toByte(); p[6] = (ts ushr 8).toByte(); p[7] = ts.toByte()
        p[8] = (ssrc ushr 24).toByte(); p[9] = (ssrc ushr 16).toByte(); p[10] = (ssrc ushr 8).toByte(); p[11] = ssrc.toByte()
        if (fu != null) System.arraycopy(fu, 0, p, 12, h)
        System.arraycopy(src, off, p, 12 + h, n); return p
    }

    companion object {
        const val MAX = 1380
        const val W = 528; const val H = 304; const val SEEN_W = 526; const val SEEN_H = 300

        /** Cuts an Annex-B buffer at its start codes (3 or 4 byte). */
        fun split(b: ByteArray, len: Int = b.size): List<ByteArray> {
            val out = ArrayList<ByteArray>(); var start = -1; var i = 0
            while (i + 2 < len) {
                if (b[i].toInt() == 0 && b[i + 1].toInt() == 0 && (b[i + 2].toInt() == 1 || (i + 3 < len && b[i + 2].toInt() == 0 && b[i + 3].toInt() == 1))) {
                    val sc = if (b[i + 2].toInt() == 1) 3 else 4
                    if (start >= 0 && i > start) out.add(b.copyOfRange(start, i))
                    start = i + sc; i += sc
                } else i++
            }
            if (start in 0 until len) out.add(b.copyOfRange(start, len))
            return out.filter { it.isNotEmpty() }
        }

        /** The dash wants profile 66, no constraint flags, level 4.1, whatever the encoder wrote. */
        fun fixSps(sps: ByteArray): ByteArray {
            if (sps.size < 4 || (sps[1].toInt() and 0xFF) != 0x42 || (sps[3].toInt() and 0xFF) > 0x29) return sps
            return sps.copyOf().also { it[2] = 0x00; it[3] = 0x29 }
        }
    }
}
