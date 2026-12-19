package io.github.suzukinatsume.monoiconglass.theme.render

import kotlin.math.abs
import kotlin.math.roundToInt

internal fun Int.r() = ushr(16) and 255
internal fun Int.g() = ushr(8) and 255
internal fun Int.b() = this and 255
internal fun Int.y() = (54 * r() + 183 * g() + 19 * b()) shr 8
internal fun Int.chroma() = maxOf(r(), g(), b()) - minOf(r(), g(), b())
internal fun rgb(r: Int, g: Int, b: Int) = -0x1000000 or
    (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
internal fun mix(a: Int, b: Int, t: Float): Int {
    val f = t.coerceIn(0f, 1f)
    return rgb((a.r() + (b.r() - a.r()) * f).roundToInt(),
        (a.g() + (b.g() - a.g()) * f).roundToInt(), (a.b() + (b.b() - a.b()) * f).roundToInt())
}

/** Structure of the source, independent of the appearance selected by the user. */
internal enum class ArtworkKind {
    FULL_BLEED, DARK_TILE, ILLUSTRATION, COLOR_BACKPLATE, DARK_INK, MULTICOLOR, SILHOUETTE
}

/** A color image and separate coverage, so transparent variants retain internal detail. */
internal data class GlassMask(
    val size: Int, val color: IntArray, val coverage: IntArray, val field: IntArray,
    val coloredField: Boolean, val darkField: Boolean, val multicolor: Boolean,
    val retainField: Boolean, val invertDark: Boolean, val toneScale: Float,
    val continuousTone: Boolean = false, val fullBleed: Boolean = false,
    val hasWhiteDetail: Boolean = false,
) {
    // Choose one route for the entire image. In particular a neutral pixel in
    // a multicolor picture must not switch independently to inverted text.
    val kind = when {
        fullBleed -> ArtworkKind.FULL_BLEED
        darkField -> ArtworkKind.DARK_TILE
        continuousTone -> ArtworkKind.ILLUSTRATION
        coloredField -> ArtworkKind.COLOR_BACKPLATE
        invertDark -> ArtworkKind.DARK_INK
        multicolor -> ArtworkKind.MULTICOLOR
        else -> ArtworkKind.SILHOUETTE
    }

    /** Keep an optical margin around the mark without enlarging small type. */
    fun framed(mode: GlassMode): GlassMask {
        if (fullBleed || darkField) return this
        var inset = size
        for (i in coverage.indices) {
            if (coverage[i] < 100) continue
            val x = i % size
            val y = i / size
            inset = minOf(inset, x, y, size - 1 - x, size - 1 - y)
        }
        val adjusted = when {
            mode != GlassMode.COLOR_DARK -> this
            kind == ArtworkKind.MULTICOLOR || kind == ArtworkKind.SILHOUETTE ->
                copy(color = Exposure.forGraphite(color, coverage))
            else -> this
        }
        if (inset >= size * .09f) return adjusted
        val side = (size * .81f / (1f - 2f * inset / size)).roundToInt().coerceAtMost(size)
        val scaled = Sampling.fit(adjusted, side)
        val start = (size - side) / 2
        fun pad(values: IntArray) = IntArray(size * size).also { output ->
            for (row in 0 until side) values.copyInto(output, (start + row) * size + start,
                row * side, (row + 1) * side)
        }
        return adjusted.copy(color = pad(scaled.color), coverage = pad(scaled.coverage),
            field = if (retainField) field else pad(scaled.field))
    }

    companion object {
        private fun distance(a: Int, b: Int) =
            maxOf(abs(a.r() - b.r()), abs(a.g() - b.g()), abs(a.b() - b.b()))

        /** Contain unsegmented artwork inside the same plate, even for a solid or circular bitmap. */
        fun contained(pixels: IntArray, n: Int): GlassMask? {
            if (pixels.none { it ushr 24 > 32 }) return null
            val fitted = IntArray(n * n)
            val side = (n * .74f).roundToInt()
            val start = (n - side) / 2
            val scaled = Sampling.fit(GlassMask(n, pixels, IntArray(pixels.size) { pixels[it] ushr 24 },
                IntArray(pixels.size), false, false, false, false, false, 1f), side)
            for (y in 0 until side) for (x in 0 until side) {
                val i = y * side + x
                fitted[(start + y) * n + start + x] =
                    (scaled.color[i] and 0xffffff) or (scaled.coverage[i] shl 24)
            }
            return analyze(fitted, n)
        }

        fun analyze(pixels: IntArray, n: Int, backing: IntArray? = null): GlassMask? {
            require(n >= 8 && pixels.size == n * n && (backing == null || backing.size == pixels.size))
            val area = pixels.size
            val covered = pixels.count { it ushr 24 > 32 }
            val transparentSides = backing != null && (0 until n).count {
                pixels[it] ushr 24 < 32 && pixels[area - it - 1] ushr 24 < 32 &&
                    pixels[it * n] ushr 24 < 32 && pixels[it * n + n - 1] ushr 24 < 32
            } > n * .85
            val sparse = covered < area * .62 || transparentSides
            // Some adaptive foregrounds contain a full opaque tile. The backing
            // layer is not the color to subtract from such a tile.
            val background = if (sparse) backing else null
            val field = IntArray(area)
            val coverage = IntArray(area)
            // Estimate a gradient from opposite sides, avoiding the rounded corners and rim.
            val pad = maxOf(1, n / 32)
            var colored = 0
            var dark = 0
            // A single scan line can hit a letter, a badge or a stripe. Use robust
            // samples over a band and interpolate vertically as well as horizontally.
            fun side(right: Boolean): IntArray {
                val stops = 8
                val samples = IntArray(stops + 1)
                val band = IntArray(27)
                for (k in 0..stops) {
                    val center = (k * n / stops).coerceIn(n / 6, n - n / 6 - 1)
                    for (j in band.indices) {
                        val y = (center + (j / 3 - 4) * n / 40).coerceIn(n / 6, n - 1 - n / 6)
                        val x = pad + j % 3 * n / 128
                        band[j] = pixels[y * n + if (right) n - 1 - x else x]
                    }
                    // Pick a representative pixel, preserving channel correlation.
                    samples[k] = band.minBy { c -> band.sumOf { distance(it, c) } }
                }
                return IntArray(n) { y ->
                    val offset = y * stops.toFloat() / n
                    val i = offset.toInt()
                    mix(samples[i], samples[i + 1], offset - i)
                }
            }
            val estimate = !sparse && background == null
            val leftEdge = if (estimate) side(false) else null
            val rightEdge = if (estimate) side(true) else null
            if (!sparse || background != null) for (y in 0 until n) {
                val row = y * n
                val left = leftEdge?.get(y) ?: 0
                val right = rightEdge?.get(y) ?: 0
                for (x in 0 until n) {
                    val i = row + x
                    val base = background?.get(i) ?: mix(left, right, x.toFloat() / (n - 1))
                    field[i] = base
                    if (base.chroma() > 55) colored++
                    if (base.y() < 60) dark++
                }
            }
            // Decide polarity once for the whole image. A mark crossing the edge
            // cannot turn a bright field into a dark one in just a few scan lines.
            val lightField = !sparse && field.count { it.y() > 185 && it.chroma() < 40 } > area * .60
            val colorField = colored > area * .50 &&
                (!sparse || pixels.count { it ushr 24 > 100 && it.chroma() > 60 } < area / 50)
            val darkField = dark > area * .80 && !sparse && !colorField &&
                pixels.count { it ushr 24 < 40 } < area / 10
            val first = field[(n / 4) * n + pad]
            val last = field[(3 * n / 4) * n + n - pad - 1]
            val uniform = distance(first, last) < 34
            val saturated = uniform && first.chroma() > 185
            val separable = distance(first, last) < 100 &&
                distance(field[(n/2) * n + pad], field[(n/2) * n + n-pad-1]) < 75
            val coloredMark = colorField && uniform &&
                pixels.count { it ushr 24 > 100 && it.chroma() < 65 && it.y() > 160 } < area / 50
            val tones = IntArray(16)
            var touches = 0
            var sides = 0
            var perimeter = 0
            var black = 0
            var visible = 0
            var chromatic = 0
            var white = 0
            for (i in pixels.indices) {
                val c = pixels[i]
                val base = field[i]
                val edge = minOf(i % n, n - 1 - i % n, i / n, n - 1 - i / n)
                val f = when {
                    sparse -> 1f
                    background == null && edge < n * .035f -> 0f
                    // A white logo on a saturated tile can itself contain a colored reflection.
                    coloredMark || colorField && separable ->
                        (distance(c, base) - 22) / 108f
                    colorField -> (minOf(c.r(), c.g(), c.b()) - 100) / 128f
                    lightField -> (maxOf(c.chroma(), maxOf(190, base.y()) - c.y()) - 26) / 102f
                    else -> (distance(c, base) - 15) / 100f
                }.coerceIn(0f, 1f)
                coverage[i] = ((c ushr 24) * f).roundToInt()
                val along = maxOf(minOf(i % n, n - 1 - i % n), minOf(i / n, n - 1 - i / n))
                if (edge == n / 14 && along >= n / 5) {
                    perimeter++
                    if (coverage[i] > 155) {
                        touches++
                        sides = sides or when {
                            i % n == edge -> 1
                            i / n == edge -> 2
                            n - 1 - i % n == edge -> 4
                            else -> 8
                        }
                    }
                }
                if (coverage[i] > 80) {
                    visible++
                    tones[c.y() shr 4]++
                    if (c.y() < 55 && c.chroma() < 35) black++
                    if (c.chroma() > 52) chromatic++
                    if (c.y() > 220 && c.chroma() < 35) white++
                }
            }
            if (visible < maxOf(1, area / 250)) return null
            // A design reaching the perimeter has no reliably removable backplate.
            // Keep the complete composition and impose only the shared outer contour.
            val fullBleed = !sparse && !darkField && background == null &&
                ((lightField && sides == 15 && visible > area * .41) ||
                (colorField && touches > perimeter * .08 && visible > area * .15 && sides.countOneBits() >= 1 && separable))
            if (fullBleed) {
                for (i in coverage.indices) coverage[i] = pixels[i] ushr 24
                return GlassMask(n, pixels, coverage, field, false, false, true, false, false,
                    1f, continuousTone = true, fullBleed = true)
            }
            // White details enclosed in a colored badge (e.g. a paper plane) belong to
            // the badge. Do not flood the counters of black type or thin line artwork.
            if (!sparse && !colorField && chromatic > area * .40 && first.y() > 185) {
                fillEnclosed(coverage, n)
                white = coverage.indices.count { coverage[it] > 80 && pixels[it].y() > 220 && pixels[it].chroma() < 35 }
            }
            val detailed = !colorField && chromatic > visible * .09 && visible > area * .26 &&
                tones.count { it > visible * .015 } >= 7 && black > visible * .12
            // Bright reflections in continuous artwork are not holes in the background.
            if (detailed) fillEnclosed(coverage, n)
            val complex = colorField && separable && !sparse &&
                tones.count { it > visible * .025 } >= 5 && chromatic > visible * .20
            // Use a percentile rather than a single bright pixel to expose the mark.
            var accumulated = 0
            val upper = tones.indices.first { bin ->
                accumulated += tones[bin]
                accumulated >= visible * .80
            }
            val exposure = (197f / (upper * 16 + 12)).coerceIn(1f, 3.2f)
            return GlassMask(n, pixels, coverage, field, colorField && !coloredMark && !complex, darkField,
                chromatic > visible * .15, !sparse && colorField && !coloredMark && !complex && saturated && first.y() > 130 && visible < area * .29,
                !detailed && !darkField && black > visible * .35,
                if (detailed || complex) 1f else exposure, detailed || complex,
                hasWhiteDetail = white > visible * .035 && chromatic > visible * .15)
        }

        private fun fillEnclosed(coverage: IntArray, n: Int) {
            val queue = IntArray(coverage.size)
            val exterior = BooleanArray(coverage.size)
            var head = 0
            var tail = 0
            fun visit(i: Int) {
                if (coverage[i] < 100 && !exterior[i]) {
                    exterior[i] = true
                    queue[tail++] = i
                }
            }
            for (i in 0 until n) {
                visit(i); visit(coverage.lastIndex - i)
                visit(i * n); visit(i * n + n - 1)
            }
            while (head < tail) {
                val i = queue[head++]
                if (i >= n) visit(i - n)
                if (i + n < coverage.size) visit(i + n)
                if (i % n > 0) visit(i - 1)
                if (i % n < n - 1) visit(i + 1)
            }
            // Only fill enclosed areas. Preserve the original antialiased outer edge.
            for (i in coverage.indices) if (!exterior[i] && coverage[i] < 100) coverage[i] = 255
        }
    }
}
