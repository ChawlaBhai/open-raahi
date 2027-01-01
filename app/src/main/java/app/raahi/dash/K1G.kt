package app.raahi.dash

import java.io.ByteArrayOutputStream

/**
 * The Tripper Dash control packet. Written from the protocol's wire facts:
 * a length, a count, then entries of type, sub, length and value. Everything big-endian.
 */
class Entry(val type: Int, val sub: Int, val value: ByteArray) {
    val key get() = (type shl 8) or sub
    val first get() = if (value.isEmpty()) -1 else value[0].toInt() and 0xFF
    val last get() = if (value.isEmpty()) -1 else value[value.size - 1].toInt() and 0xFF
}

object K1G {
    const val ON = 0x55; const val OFF = 0xAA

    fun e(type: Int, sub: Int, vararg bytes: Int) = Entry(type, sub, ByteArray(bytes.size) { bytes[it].toByte() })
    fun e(type: Int, sub: Int, value: ByteArray) = Entry(type, sub, value)

    /** Dash text is Latin-1, one byte per letter, ending in a zero. Anything else becomes '?'. */
    fun text(s: String, max: Int, nul: Boolean = true): ByteArray {
        val t = s.take(max); val out = ByteArray(t.length + if (nul) 1 else 0)
        t.forEachIndexed { i, c -> out[i] = (if (c.code in 0x20..0xFF) c.code else '?'.code).toByte() }
        return out
    }

    /** Phone to dash: header carries the magic and a rolling sequence byte as its own first entry. */
    fun build(seq: Int, entries: List<Entry>): ByteArray {
        val o = ByteArrayOutputStream()
        val total = 17 + entries.sumOf { 4 + it.value.size }
        o.write(total shr 8); o.write(total); o.write((entries.size + 1) shr 8); o.write(entries.size + 1)
        o.write(byteArrayOf(0, 0, 0, 0)); o.write(byteArrayOf(0x02, 0x01, 0x00, 0x05)); o.write("K1G ".toByteArray(Charsets.US_ASCII)); o.write(seq and 0xFF)
        entries.forEach { o.write(it.type); o.write(it.sub); o.write(it.value.size shr 8); o.write(it.value.size); o.write(it.value) }
        return o.toByteArray()
    }

    /** Either direction: entries start at byte 8. A cut-off entry is thrown away, never shortened. */
    fun parse(d: ByteArray, len: Int = d.size): List<Entry> {
        val out = ArrayList<Entry>(); if (len < 8) return out
        var p = 8
        while (p + 4 <= len) {
            val n = ((d[p + 2].toInt() and 0xFF) shl 8) or (d[p + 3].toInt() and 0xFF)
            if (p + 4 + n > len) break
            out.add(Entry(d[p].toInt() and 0xFF, d[p + 1].toInt() and 0xFF, d.copyOfRange(p + 4, p + 4 + n))); p += 4 + n
        }
        return out
    }
}

/** Joystick presses as the dash reports them. One code per press, no release. */
object Joy {
    const val LEFT = 0x14; const val RIGHT = 0x13; const val DOWN = 0x15; const val UP_EXIT = 0x12; const val CENTRE = 0x18
    const val M_CENTRE = 0x05; const val M_UP = 0x06; const val M_DOWN = 0x07; const val M_RIGHT = 0x09; const val M_LEFT = 0x0A
    const val OPEN_NAV = 0x0B
}
