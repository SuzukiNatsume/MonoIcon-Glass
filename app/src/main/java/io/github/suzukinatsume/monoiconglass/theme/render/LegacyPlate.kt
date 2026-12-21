package io.github.suzukinatsume.monoiconglass.theme.render

import kotlin.math.abs
import kotlin.math.roundToInt

/** Low-resolution launcher PNGs often include a shadow and bevel outside the opaque tile.
 * Sample the interior before deciding which pixels belong to the artwork. */
internal object LegacyPlate {
    private fun scene(p: IntArray, n: Int) = GlassMask(n, p, IntArray(p.size) { 255 }, p,
        false, false, true, false, false, 1f, continuousTone = true, fullBleed = true)

    fun inset(p: IntArray, n: Int): GlassMask? {
        val lo = n / 3
        val hi = n - lo
        fun edge(index: (Int, Int) -> Int) = (0 until n / 5).firstOrNull { d ->
            (lo until hi step 3).all { p[index(it, d)] ushr 24 >= 215 }
        }
        val left = edge { y, d -> y*n+d } ?: return null
        val right = edge { y, d -> y*n+n-1-d } ?: return null
        val top = edge { x, d -> d*n+x } ?: return null
        val bottom = edge { x, d -> (n-1-d)*n+x } ?: return null
        if (minOf(left, right, top, bottom) < n/20 || abs(left+right-top-bottom) > n/10) return null
        val pad = n / 40
        val tile = IntArray(p.size) { i ->
            val x = left + pad + (i%n)*(n-left-right-2*pad)/n
            val y = top + pad + (i/n)*(n-top-bottom-2*pad)/n
            p[y*n+x]
        }
        if (tile.count { it ushr 24 < 196 } > tile.size / 50) return null
        val rows = IntArray(n) { y ->
            val offset = y*n
            val k = n/14
            mix(tile[offset+k], tile[offset+n-1-k], .5f)
        }
        val colored = rows.count { it.chroma() > 72 }
        val bright = rows.count { it.chroma() < 30 && it.y() > 185 }
        val saturated = tile.count { it.chroma() > 95 }
        // A header spanning the width over a neutral grid is a continuous illustration.
        if (colored in n/10..n/3 && bright > n/3 &&
            rows.take(n/10).all { it.chroma() > 72 }) return scene(tile, n)
        val whiteInk = colored > n*.85 && saturated > tile.size*.45
        val colorInk = bright > n*.85 && saturated in tile.size/12..tile.size/2
        if (!whiteInk && !colorInk) return null
        val field = IntArray(p.size) { rows[it/n] }
        val coverage = IntArray(p.size) { i ->
            val c = tile[i]
            val bg = field[i]
            val alpha = if (whiteInk) minOf(
                (bg.chroma()-c.chroma()).toFloat()/bg.chroma().coerceAtLeast(1),
                (c.y()-bg.y()).toFloat()/(255-bg.y()).coerceAtLeast(1)
            ) else (c.chroma()-bg.chroma()) / 145f
            ((alpha-.06f)*305).roundToInt().coerceIn(0,255)
        }
        if (coverage.count { it > 120 } !in tile.size/30..tile.size/2) return null
        // Keep translucent interior strokes distinct from the antialiased outline.
        if (whiteInk) {
            val before = coverage.clone()
            val radius = maxOf(1, n / 130)
            for (y in radius until n-radius) for (x in radius until n-radius) {
                val i = y*n+x
                val mean = (before[i-radius]+before[i+radius]+before[i-radius*n]+before[i+radius*n])*.25f
                val v = (before[i] + .85f*(before[i]-mean)).coerceIn(0f,255f) / 255f
                coverage[i] = (255f*v*(1f+.75f*(1f-v))).roundToInt()
            }
            // Tint from the full gradient, lifting dark bands rather than multiplying
            // them by the original stroke opacity a second time.
            for (i in field.indices) {
                val base = field[i]
                field[i] = mix(base, -1, ((163 - base.y()) / 218f).coerceIn(.08f,.42f))
            }
        }
        val ink = if (whiteInk) IntArray(tile.size) { -1 } else tile
        val side = if (whiteInk) (n * .88f).roundToInt() else (n * .83f).roundToInt()
        val mask = GlassMask(n, ink, coverage, field,
            whiteInk, false, false, false, false, 1f)

        val fitted = Sampling.fit(mask, side)
        val margin = (n - side) / 2
        coverage.fill(0)
        for (y in 0 until side) {
            val dst = (y + margin) * n + margin
            fitted.coverage.copyInto(coverage, dst, y * side, (y+1) * side)
            fitted.color.copyInto(ink, dst, y * side, (y+1) * side)
        }
        return mask
    }

    /** If one side of the foreground is a solid slab all the way to both corners,
     * keep its contrast relative to the plate instead of raising it as a white glyph. */
    fun splitLayer(fg: IntArray, bg: IntArray, n: Int): GlassMask? {
        if (fg[0] ushr 24 < 250 && fg[n-1] ushr 24 < 250) return null
        for (x in listOf(0, n - n/3)) {
            val base = fg[x]
            if (base ushr 24 < 250 || base.chroma() > 90 || bg[x] ushr 24 < 250 ||
                abs(base.y()-bg[x].y()) > 85) continue
            if ((0 until n step 5).any { y -> (x until x+n/3 step 5).any { fg[y*n+it] != base } }) continue
            if (fg.count { it ushr 24 < 15 } !in fg.size/5..fg.size*3/5) continue
            return scene(IntArray(fg.size) { mix(bg[it], fg[it], (fg[it] ushr 24)/255f) }, n)
        }
        return null
    }
}
