package io.github.suzukinatsume.monoiconglass.theme.render

import kotlin.math.floor
import kotlin.math.roundToInt

/** Resample colors in proportion to coverage. Transparent black must not darken a thin stroke. */
internal object Sampling {
    private fun weighted(a: Int, b: Int, c: Int, d: Int, wa: Int, wb: Int, wc: Int, wd: Int): Int {
        val total = wa + wb + wc + wd
        if (total == 0) return 0
        val half = total / 2
        return rgb((a.r()*wa + b.r()*wb + c.r()*wc + d.r()*wd + half) / total,
            (a.g()*wa + b.g()*wb + c.g()*wc + d.g()*wd + half) / total,
            (a.b()*wa + b.b()*wb + c.b()*wc + d.b()*wd + half) / total)
    }

    fun fit(source: GlassMask, side: Int): GlassMask {
        val n = source.size
        if (side == n) return source
        val colors = IntArray(side * side)
        val field = IntArray(colors.size)
        val coverage = IntArray(colors.size)
        val at = FloatArray(side) { ((it + .5f) * n / side - .5f).coerceIn(0f, n - 1f) }
        val fraction = IntArray(side) { ((at[it] - floor(at[it])) * 128).roundToInt() }
        for (y in 0 until side) {
            val top = at[y].toInt() * n
            val bottom = minOf(top + n, n * (n - 1))
            val v = fraction[y]
            for (x in 0 until side) {
                val left = at[x].toInt()
                val right = minOf(left + 1, n - 1)
                val u = fraction[x]
                val a = top + left
                val b = top + right
                val c = bottom + left
                val d = bottom + right
                val i = y * side + x
                val wa = (128-u)*(128-v)
                val wb = u*(128-v)
                val wc = (128-u)*v
                val wd = u*v
                val f = source.field
                field[i] = weighted(f[a], f[b], f[c], f[d], wa, wb, wc, wd)
                val mask = source.coverage
                val aa = wa * mask[a]
                val ab = wb * mask[b]
                val ac = wc * mask[c]
                val ad = wd * mask[d]
                coverage[i] = (aa + ab + ac + ad + 8192) shr 14
                val p = source.color
                colors[i] = weighted(p[a], p[b], p[c], p[d], aa, ab, ac, ad)
            }
        }
        return source.copy(size = side, color = colors, field = field, coverage = coverage)
    }

    /** Integrate the exact pixel footprint of a vector raster, including partial edge pixels. */
    fun reduce(pixels: IntArray, side: Int, target: Int): IntArray {
        require(side in 1..1024 && target in 1..side && pixels.size == side * side)
        val area = side * side
        return IntArray(target * target) { index ->
            // Coordinates in units of 1/target source pixel avoid rounding boundaries.
            val left = index % target * side
            val top = index / target * side
            var alpha = 0
            var red = 0L
            var green = 0L
            var blue = 0L
            for (y in top / target..(top + side - 1) / target) {
                val height = minOf(top + side, (y + 1) * target) - maxOf(top, y * target)
                for (x in left / target..(left + side - 1) / target) {
                    val width = minOf(left + side, (x + 1) * target) - maxOf(left, x * target)
                    val pixel = pixels[y * side + x]
                    val weight = width * height * (pixel ushr 24)
                    alpha += weight
                    red += pixel.r().toLong() * weight
                    green += pixel.g().toLong() * weight
                    blue += pixel.b().toLong() * weight
                }
            }
            val opacity = (alpha + area / 2) / area
            if (opacity == 0) 0 else {
                fun channel(sum: Long) = ((sum + alpha / 2) / alpha).toInt()
                (opacity shl 24) or (channel(red) shl 16) or (channel(green) shl 8) or channel(blue)
            }
        }
    }

    fun half(pixels: IntArray, w: Int, h: Int): IntArray {
        val result = IntArray(w*h)
        val stride = w*2
        for (y in 0 until h) for (x in 0 until w) {
            val i = y*2*stride + x*2
            val a = pixels[i]
            val b = pixels[i+1]
            val c = pixels[i+stride]
            val d = pixels[i+stride+1]
            val aa = a ushr 24
            val ab = b ushr 24
            val ac = c ushr 24
            val ad = d ushr 24
            val alpha = (aa + ab + ac + ad + 2) shr 2
            if (alpha > 0) result[y*w+x] = (alpha shl 24) or
                (weighted(a,b,c,d,aa,ab,ac,ad) and 0xffffff)
        }
        return result
    }
}
