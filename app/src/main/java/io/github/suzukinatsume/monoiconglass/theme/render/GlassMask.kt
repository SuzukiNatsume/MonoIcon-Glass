package io.github.suzukinatsume.monoiconglass.theme.render

import kotlin.math.abs

internal object GlassMask {
    /** Preserve sparse alpha artwork. On solid badges estimate the background from
     * the outer band, then convert color distance into antialiased coverage. */
    fun extract(pixels: IntArray, size: Int): Boolean {
        val visible = pixels.count { it ushr 24 > 32 }
        if (visible == 0) return false
        if (visible < pixels.size * .58) return true
        val histogram = IntArray(4096)
        fun bin(c: Int) = ((c ushr 12) and 0xf00) or ((c ushr 8) and 0xf0) or ((c ushr 4) and 15)
        for (i in pixels.indices) {
            val x = i % size
            val y = i / size
            if (minOf(x, y, size - x - 1, size - y - 1) < size / 4 && pixels[i] ushr 24 > 128)
                histogram[bin(pixels[i])]++
        }
        val background = histogram.indices.maxBy { histogram[it] }
        fun delta(c: Int, shift: Int) = abs(((c ushr shift) and 15) - ((background ushr shift) and 15))
        var coverage = 0
        for (i in pixels.indices) {
            val c = pixels[i]
            val b = bin(c)
            val distance = maxOf(delta(b, 8), delta(b, 4), delta(b, 0))
            val alpha = (c ushr 24) * (distance - 1).coerceIn(0, 4) / 4
            pixels[i] = (alpha shl 24) or 0xffffff
            if (alpha > 32) coverage++
        }
        return coverage > pixels.size / 100
    }
}
