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
    val sparseSource: Boolean = false,
    val lightField: Boolean = false,
    val brightField: Boolean = false,
    val invertDarkStrokes: Boolean = false,
    val shadedNeutral: Boolean = false,
    val darkGlyphOnColor: Boolean = false,
    val tintWhiteFromField: Boolean = false,
    val relief: Boolean = false,
    val colorPrepared: Boolean = false,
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

    /** Prepare dark-mode exposure and normalize extreme optical sizes without distorting balanced icons. */
    fun framed(mode: GlassMode): GlassMask {
        if (darkField) return this
        if (fullBleed) {
            return if (mode == GlassMode.COLOR_DARK && !colorPrepared) {
                copy(color = Exposure.forDarkFullBleed(color, size, mapStyle = lightField), colorPrepared = true)
            } else this
        }
        if (retainField && sparseSource && lightField) {
            return if (mode == GlassMode.COLOR_DARK && !colorPrepared) {
                copy(
                    color = Exposure.forGraphite(color, coverage),
                    field = if (relief) field else Exposure.forDarkMapBackground(field, size),
                    colorPrepared = true,
                )
            } else this
        }
        val adjusted = when {
            mode != GlassMode.COLOR_DARK || colorPrepared -> this
            shadedNeutral -> copy(color = Exposure.forShadedDarkNeutral(color, coverage), colorPrepared = true)
            kind == ArtworkKind.COLOR_BACKPLATE && !retainField ->
                copy(color = Exposure.forColoredBackplate(field, color, coverage, size, darkGlyphOnColor), colorPrepared = true)
            kind == ArtworkKind.ILLUSTRATION -> {
                var c = if (tintWhiteFromField) Exposure.tintFlatWhiteFromField(color, field, coverage, size) else color
                if (invertDarkStrokes) c = Exposure.recoverThinDarkInk(c, coverage, size, field)
                c = Exposure.forGraphite(c, coverage)
                copy(color = c, colorPrepared = true)
            }
            kind == ArtworkKind.MULTICOLOR || kind == ArtworkKind.SILHOUETTE -> {
                var c = if (tintWhiteFromField) Exposure.tintFlatWhiteFromField(color, field, coverage, size) else color
                if (invertDarkStrokes) c = Exposure.recoverThinDarkInk(c, coverage, size, field)
                c = Exposure.forGraphite(c, coverage)
                copy(color = c, colorPrepared = true)
            }
            else -> this
        }
        var minX = size; var maxX = -1; var minY = size; var maxY = -1
        var cornerClipped = 0
        val unit = 136f / size
        for (i in coverage.indices) {
            if (coverage[i] < 105) continue
            val x = i % size
            val y = i / size
            if (x < minX) minX = x; if (x > maxX) maxX = x
            if (y < minY) minY = y; if (y > maxY) maxY = y
            val dx = (minOf(x, size - 1 - x) + .5f) * unit
            val dy = (minOf(y, size - 1 - y) + .5f) * unit
            if (dx < 26f && dy < 26f && GlassTile.edge(dx, dy) < 4.5f) cornerClipped++
        }
        if (maxX < minX) return adjusted
        val insetL = minX
        val insetR = size - 1 - maxX
        val insetT = minY
        val insetB = size - 1 - maxY
        val spanX = (maxX - minX + 1f) / size
        val spanY = (maxY - minY + 1f) / size
        val maxSpan = maxOf(spanX, spanY)
        val cx = (minX + maxX) * .5f / size
        val cy = (minY + maxY) * .5f / size
        val tightSides = listOf(insetL, insetR, insetT, insetB).count { it < size * .075f }
        // Single-edge anchored narrow marks (e.g. a bottom-anchored stem) should stay anchored.
        val singleEdgeAnchored = tightSides == 1 && minOf(spanX, spanY) < .62f && cornerClipped <= maxOf(2, size / 24)

        // 1. Scale down marks that genuinely clip the rounded corners or crowd 3-4 outer edges.
        // Never shrink artwork that genuinely bleeds off the outer canvas boundary (edge-to-edge
        // banners, cropped characters, anchored stems, bleeding textures) — shrinking edge-cropped
        // artwork exposes raw scissor-cut edges floating inside the rounded rectangle.
        val edgeDepth = maxOf(1, size / 96)
        fun maxEdgeRun(vertical: Boolean, high: Boolean): Int {
            var best = 0; var cur = 0
            for (k in 0 until size) {
                var hit = false
                for (d in 0..edgeDepth) {
                    val x = if (vertical) (if (high) size - 1 - d else d) else k
                    val y = if (vertical) k else (if (high) size - 1 - d else d)
                    if (coverage[y * size + x] >= 105) { hit = true; break }
                }
                if (hit) { cur++; if (cur > best) best = cur } else cur = 0
            }
            return best
        }
        val minBleedRun = (size * .14f).roundToInt()
        // Detect corner-bleeding badges/ribbons (e.g. a top-right corner tab hugging the squircle
        // arc at 1-2 corners): outsideContour masks the square corner outside the squircle, so
        // checking the squircle contour itself prevents shrinking corner ribbons into floating shapes
        // while still shrinking oversized centered glyphs that crowd all 4 corners.
        val cornerContour = IntArray(4)
        for (i in coverage.indices) {
            if (coverage[i] < 105) continue
            val x = i % size; val y = i / size
            val dx = (minOf(x, size - 1 - x) + .5f) * unit
            val dy = (minOf(y, size - 1 - y) + .5f) * unit
            if (dx < 26f && dy < 26f && GlassTile.edge(dx, dy) in .4f..2.6f) {
                val quad = (if (x >= size / 2) 1 else 0) or (if (y >= size / 2) 2 else 0)
                cornerContour[quad]++
            }
        }
        val minCornerContour = maxOf(10, size / 6)
        val bleedingCorners = cornerContour.count { it >= minCornerContour }
        val cornerRibbonBleed = bleedingCorners in 1..2
        val edgeBleeding = cornerRibbonBleed ||
            maxEdgeRun(false, false) >= minBleedRun ||
            maxEdgeRun(false, true) >= minBleedRun ||
            maxEdgeRun(true, false) >= minBleedRun ||
            maxEdgeRun(true, true) >= minBleedRun
        val needsShrink = !edgeBleeding && (cornerClipped > maxOf(4, size / 18) ||
            (sparseSource && tightSides >= 3) ||
            (tightSides == 4 && maxSpan > .86f) ||
            (!singleEdgeAnchored && maxSpan > .90f && tightSides >= 3))
        if (needsShrink) {
            val inset = minOf(insetL, insetR, insetT, insetB)
            val targetInset = if (sparseSource) .095f else .088f
            val byInset = size * (1f - 2f * targetInset) / (1f - 2f * inset.coerceAtLeast(0) / size.toFloat())
            val bySpan = size * .82f / maxSpan
            val side = minOf(byInset, bySpan).roundToInt().coerceIn((size * .76f).roundToInt(), size)
            if (side < size - 1) {
                val scaled = Sampling.fit(adjusted, side)
                val start = (size - side) / 2
                fun pad(values: IntArray) = IntArray(size * size).also { output ->
                    for (row in 0 until side) values.copyInto(output, (start + row) * size + start,
                        row * side, (row + 1) * side)
                }
                return adjusted.copy(color = pad(scaled.color), coverage = pad(scaled.coverage),
                    field = if (retainField) field else pad(scaled.field))
            }
        }

        // 2. Gently enlarge ultra-tiny centered marks or thin wordmarks so the icon grid stays balanced.
        val centered = abs(cx - .5f) < .09f && abs(cy - .5f) < .09f
        val tinyMark = maxSpan in .16f..0.49f || (maxSpan in .40f..0.66f && minOf(spanX, spanY) < .22f)
        if (!retainField && centered && tinyMark) {
            val targetSpan = if (minOf(spanX, spanY) < .22f) .74f else .64f
            val scale = (targetSpan / maxSpan).coerceIn(1.08f, 1.32f)
            val cropSide = (size / scale).roundToInt().coerceIn(8, size - 2)
            val start = (size - cropSide) / 2
            fun crop(values: IntArray) = IntArray(cropSide * cropSide).also { output ->
                for (row in 0 until cropSide) values.copyInto(output, row * cropSide,
                    (start + row) * size + start, (start + row) * size + start + cropSide)
            }
            val cropped = adjusted.copy(size = cropSide, color = crop(adjusted.color),
                coverage = crop(adjusted.coverage), field = crop(adjusted.field))
            return Sampling.fit(cropped, size)
        }
        return adjusted
    }

    companion object {
        private fun distance(a: Int, b: Int) =
            maxOf(abs(a.r() - b.r()), abs(a.g() - b.g()), abs(a.b() - b.b()))

        /** Perpendicular RGB distance from pixel c to the monochrome ramp [black -> base -> white]. */
        internal fun offBackplateRamp(c: Int, base: Int): Float {
            fun distSeg(ax: Int, ay: Int, az: Int, bx: Int, by: Int, bz: Int): Float {
                val vx = bx - ax; val vy = by - ay; val vz = bz - az
                val vv = vx * vx + vy * vy + vz * vz
                if (vv < 4) return maxOf(abs(c.r() - ax), abs(c.g() - ay), abs(c.b() - az)).toFloat()
                val dx = c.r() - ax; val dy = c.g() - ay; val dz = c.b() - az
                val t = ((dx * vx + dy * vy + dz * vz) / vv.toFloat()).coerceIn(0f, 1f)
                return maxOf(abs(dx - t * vx), abs(dy - t * vy), abs(dz - t * vz))
            }
            return minOf(
                distSeg(base.r(), base.g(), base.b(), 255, 255, 255),
                distSeg(0, 0, 0, base.r(), base.g(), base.b())
            )
        }

        /**
         * Remove background color spill (e.g. white or colored anti-aliasing fringes) along
         * segmented foreground boundaries via closed-form local alpha matting against [field].
         */
        private fun decontaminateEdges(pixels: IntArray, coverage: IntArray, field: IntArray, n: Int): IntArray {
            val out = pixels.copyOf()
            val boundary = BooleanArray(pixels.size)
            for (y in 0 until n) {
                val row = y * n
                for (x in 0 until n) {
                    val i = row + x
                    if (coverage[i] == 0) continue
                    // Only treat pixels within 2px of actual removed background (coverage < 100)
                    // as fringe pixels; never overwrite interior light-gray surfaces.
                    var nearBg = false
                    for (d in 1..2) {
                        if ((x >= d && coverage[i - d] < 100) ||
                            (x + d < n && coverage[i + d] < 100) ||
                            (y >= d && coverage[i - d * n] < 100) ||
                            (y + d < n && coverage[i + d * n] < 100)) {
                            nearBg = true
                            break
                        }
                    }
                    if (nearBg) boundary[i] = true
                }
            }
            for (y in 0 until n) {
                val row = y * n
                for (x in 0 until n) {
                    val i = row + x
                    if (!boundary[i]) continue
                    val c = pixels[i]
                    val b = field[i]
                    // Find nearest clean interior pixel in 5x5 neighborhood
                    var bestJ = -1
                    var bestScore = Int.MIN_VALUE
                    val y0 = maxOf(0, y - 2); val y1 = minOf(n - 1, y + 2)
                    val x0 = maxOf(0, x - 2); val x1 = minOf(n - 1, x + 2)
                    for (ny in y0..y1) {
                        val nrow = ny * n
                        for (nx in x0..x1) {
                            val j = nrow + nx
                            if (boundary[j] || coverage[j] < 215) continue
                            val distBg = distance(pixels[j], field[j])
                            val manhattan = abs(nx - x) + abs(ny - y)
                            val score = distBg - manhattan * 32
                            if (score > bestScore) {
                                bestScore = score
                                bestJ = j
                            }
                        }
                    }
                    if (bestJ >= 0) {
                        val f = pixels[bestJ]
                        val vx = f.r() - b.r(); val vy = f.g() - b.g(); val vz = f.b() - b.b()
                        val vv = vx * vx + vy * vy + vz * vz
                        if (vv > 256) {
                            val dx = c.r() - b.r(); val dy = c.g() - b.g(); val dz = c.b() - b.b()
                            val t = (dx * vx + dy * vy + dz * vz) / vv.toFloat()
                            val tc = t.coerceIn(0f, 1f)
                            val perp = maxOf(abs(dx - tc * vx), abs(dy - tc * vy), abs(dz - tc * vz))
                            if (perp < 46f && t < .97f) {
                                out[i] = f
                                coverage[i] = (tc * (c ushr 24)).roundToInt()
                                continue
                            }
                        }
                    }
                    // Fallback for ultra-thin 1-2px strokes:
                    // 1) On bright colored backgrounds (e.g. black text on yellow/lime), thin dark strokes
                    //    have no non-boundary interior neighbors, so solve exact linear matting along [dark -> b]
                    //    whenever a genuine dark ink pixel sits within 2px to eliminate olive/muddy fringes.
                    // 2) On neutral/light backgrounds, un-premultiply against b directly.
                    val cov = coverage[i]
                    if (b.chroma() >= 45 && b.y() > 110 && c.y() < b.y() - 18 && offBackplateRamp(c, b) < 34f) {
                        var nearDark = false
                        loop@ for (ny in y0..y1) {
                            val nrow = ny * n
                            for (nx in x0..x1) {
                                val j = nrow + nx
                                val pj = pixels[j]
                                if (coverage[j] >= 120 && pj.y() < 60 && pj.chroma() < 40) {
                                    nearDark = true; break@loop
                                }
                            }
                        }
                        if (nearDark) {
                            val t = ((c.y() - 24f) / maxOf(1f, b.y() - 24f)).coerceIn(0f, 1f)
                            out[i] = rgb(24, 24, 24)
                            coverage[i] = ((1f - t) * (c ushr 24)).roundToInt()
                            continue
                        }
                    }
                    if (cov in 24..235 && b.chroma() < 45) {
                        val a = (cov / 255f).coerceAtLeast(.38f)
                        out[i] = rgb(
                            ((c.r() - (1f - a) * b.r()) / a).roundToInt(),
                            ((c.g() - (1f - a) * b.g()) / a).roundToInt(),
                            ((c.b() - (1f - a) * b.b()) / a).roundToInt()
                        )
                    }
                }
            }
            return out
        }

        /**
         * Normalize standalone non-adaptive icon shapes before segmentation:
         * - Full squares stay flush (cropped inside the squircle without shrinking to 4-corner touch).
         * - Rounded rectangles (including inset ones with transparent padding) scale flush to the edges
         *   and extend edge colors into transparent corners so no transparent border remains.
         * - Circular icons scale to the exact inscribed circle tangent to the rounded-rect edges and
         *   bleed their perimeter background color into the 4 corners.
         */
        internal fun normalizeSourceShape(pixels: IntArray, n: Int): IntArray {
            if (n < 16) return pixels
            // Fast path: already a fully opaque square.
            if (pixels[0] ushr 24 >= 250 && pixels[n - 1] ushr 24 >= 250 &&
                pixels[(n - 1) * n] ushr 24 >= 250 && pixels[n * n - 1] ushr 24 >= 250 &&
                pixels[n / 2] ushr 24 >= 250 && pixels[(n - 1) * n + n / 2] ushr 24 >= 250 &&
                pixels[(n / 2) * n] ushr 24 >= 250 && pixels[(n / 2) * n + n - 1] ushr 24 >= 250) {
                return pixels
            }
            var x0 = n; var x1 = -1; var y0 = n; var y1 = -1
            var opaqueCount = 0
            for (y in 0 until n) {
                val row = y * n
                for (x in 0 until n) {
                    if (pixels[row + x] ushr 24 > 128) {
                        opaqueCount++
                        if (x < x0) x0 = x; if (x > x1) x1 = x
                        if (y < y0) y0 = y; if (y > y1) y1 = y
                    }
                }
            }
            if (x1 < x0 || y1 < y0) return pixels
            val bw = x1 - x0 + 1
            val bh = y1 - y0 + 1
            val fillRatio = opaqueCount.toFloat() / (bw * bh)
            val isSquareOrRounded = fillRatio > .84f && bw >= n * .72f && bh >= n * .72f && abs(bw - bh) <= n * .12f
            val isCircle = if (!isSquareOrRounded && fillRatio in .72f..0.84f &&
                bw >= n * .76f && bh >= n * .76f && abs(bw - bh) <= n * .08f &&
                pixels[(y0 + bh / 2) * n + (x0 + bw / 2)] ushr 24 > 240) {
                // Only treat as a circular icon badge (not a flat single-color circle silhouette)
                // when its interior contains genuine artwork contrasting against its rim color.
                val rim = pixels[(y0 + bh / 2) * n + (x0 + maxOf(2, bw / 14))]
                var innerContrast = 0
                val cx = x0 + bw / 2; val cy = y0 + bh / 2; val rIn = (bw * .36f).roundToInt()
                for (yy in (cy - rIn)..(cy + rIn) step 2) {
                    for (xx in (cx - rIn)..(cx + rIn) step 2) {
                        if (distance(pixels[yy * n + xx], rim) > 36) innerContrast++
                    }
                }
                innerContrast > (rIn * rIn) / 16
            } else false
            if (!isSquareOrRounded && !isCircle) return pixels
            // 1. Crop tightly and scale flush to n x n if inset by transparent padding.
            val fitted = if (x0 > 0 || y0 > 0 || x1 < n - 1 || y1 < n - 1) {
                val out = IntArray(n * n)
                for (y in 0 until n) {
                    val sy = (y0 + (y + .5f) * bh / n - .5f).coerceIn(y0.toFloat(), y1.toFloat())
                    val iy0 = sy.toInt(); val iy1 = minOf(y1, iy0 + 1); val fy = sy - iy0
                    for (x in 0 until n) {
                        val sx = (x0 + (x + .5f) * bw / n - .5f).coerceIn(x0.toFloat(), x1.toFloat())
                        val ix0 = sx.toInt(); val ix1 = minOf(x1, ix0 + 1); val fx = sx - ix0
                        val c00 = pixels[iy0 * n + ix0]; val c10 = pixels[iy0 * n + ix1]
                        val c01 = pixels[iy1 * n + ix0]; val c11 = pixels[iy1 * n + ix1]
                        fun bilerp(shift: Int): Int {
                            val top = ((c00 ushr shift) and 255) * (1f - fx) + ((c10 ushr shift) and 255) * fx
                            val bot = ((c01 ushr shift) and 255) * (1f - fx) + ((c11 ushr shift) and 255) * fx
                            return (top * (1f - fy) + bot * fy).roundToInt().coerceIn(0, 255)
                        }
                        out[y * n + x] = (bilerp(24) shl 24) or (bilerp(16) shl 16) or (bilerp(8) shl 8) or bilerp(0)
                    }
                }
                out
            } else pixels.copyOf()
            // 2. Bleed opaque interior rim colors outward into any transparent/semi-transparent corners.
            val filled = BooleanArray(n * n)
            val q = IntArray(n * n)
            var head = 0; var tail = 0
            for (i in fitted.indices) {
                if (fitted[i] ushr 24 >= 245) {
                    filled[i] = true
                    fitted[i] = fitted[i] or -0x1000000
                    q[tail++] = i
                }
            }
            if (tail == 0 || tail == n * n) return fitted
            // Erode 1px from semi-transparent border before bleeding so anti-aliased edge haze doesn't bleed into corners.
            val seed = BooleanArray(n * n)
            tail = 0
            for (y in 0 until n) {
                val row = y * n
                for (x in 0 until n) {
                    val i = row + x
                    if (!filled[i]) continue
                    val nearTrans = (x > 0 && !filled[i - 1]) || (x + 1 < n && !filled[i + 1]) ||
                        (y > 0 && !filled[i - n]) || (y + 1 < n && !filled[i + n])
                    if (!nearTrans) {
                        seed[i] = true
                        q[tail++] = i
                    }
                }
            }
            if (tail == 0) return fitted
            val dx4 = intArrayOf(-1, 1, 0, 0)
            val dy4 = intArrayOf(0, 0, -1, 1)
            while (head < tail) {
                val u = q[head++]
                val ux = u % n; val uy = u / n
                val col = fitted[u] or -0x1000000
                for (d in 0 until 4) {
                    val nx = ux + dx4[d]; val ny = uy + dy4[d]
                    if (nx !in 0 until n || ny !in 0 until n) continue
                    val v = ny * n + nx
                    if (!seed[v]) {
                        seed[v] = true
                        if (!filled[v]) fitted[v] = col
                        q[tail++] = v
                    }
                }
            }
            return fitted
        }

        /** Contain unsegmented artwork inside the same plate, keeping square/rounded/circular tiles flush. */
        fun contained(pixels: IntArray, n: Int): GlassMask? {
            if (pixels.none { it ushr 24 > 32 }) return null
            val norm = normalizeSourceShape(pixels, n)
            if (norm[0] ushr 24 >= 250 && norm[n * n - 1] ushr 24 >= 250) {
                val cov = IntArray(norm.size) { 255 }
                return GlassMask(n, norm, cov, norm, false, false, true, false, false,
                    1f, continuousTone = true, fullBleed = true, sparseSource = false, lightField = false)
            }
            val fitted = IntArray(n * n)
            val side = (n * .78f).roundToInt()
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

        fun analyze(rawPixels: IntArray, n: Int, backing: IntArray? = null): GlassMask? {
            require(n >= 8 && rawPixels.size == n * n && (backing == null || backing.size == rawPixels.size))
            val pixels = if (backing == null) normalizeSourceShape(rawPixels, n) else rawPixels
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
            val pad = maxOf(1, n / 32)
            var colored = 0
            var dark = 0
            var bright = 0
            val yLo = n / 5
            val yHi = n - 1 - yLo
            // Only shift samples on inset plates with a smooth, opaque inner rim.
            val inset = n / 16
            val insetPlate = run {
                for (x in intArrayOf(inset, n - 1 - inset)) {
                    val outer = if (x == inset) pad else n - 1 - pad
                    if (pixels[n / 2 * n + outer] ushr 24 !in 1..249) return@run false
                    val mid = pixels[n / 2 * n + x]
                    if (mid.chroma() > 60 || mid.y() !in 60..220) return@run false
                    for (y in yLo..yHi) {
                        val c = pixels[y * n + x]
                        if (c ushr 24 < 250 || distance(c, mid) > 22) return@run false
                    }
                }
                true
            }
            fun sideSamples(right: Boolean): IntArray {
                val stops = 8
                val samples = IntArray(stops + 1)
                val band = IntArray(27)
                for (k in 0..stops) {
                    val center = yLo + k * (yHi - yLo) / stops
                    for (j in band.indices) {
                        val y = (center + (j / 3 - 4) * n / 48).coerceIn(yLo, yHi)
                        val x = (if (insetPlate) inset else pad) + j % 3 * n / 128
                        band[j] = pixels[y * n + if (right) n - 1 - x else x]
                    }
                    samples[k] = band.minBy { c -> band.sumOf { distance(it, c) } }
                }
                return samples
            }
            fun rejectBannerStops(samples: IntArray) {
                var upperJump = 0
                for (k in 0..3) upperJump = maxOf(upperJump, distance(samples[k], samples[k + 1]))
                if (upperJump < 40) {
                    // Reject only genuine discontinuous banner jumps (not smooth vertical gradients
                    // whose step-to-step change stays small even when total top-to-bottom span > 82).
                    for (k in 4..8) {
                        val step1 = distance(samples[k], samples[k - 1])
                        val step2 = distance(samples[k], samples[k - 2])
                        if (step1 > 52 || (step2 > 80 && step1 > 32)) {
                            for (m in k..8) samples[m] = samples[k - 1]
                            break
                        }
                    }
                    if (distance(samples[0], samples[1]) > 78) samples[0] = samples[1]
                }
            }
            fun interpSide(samples: IntArray): IntArray {
                val stops = samples.size - 1
                val span = maxOf(1, yHi - yLo).toFloat()
                fun extrap(base: Int, slopeA: Int, slopeB: Int, steps: Float) = rgb(
                    (base.r() + (slopeB.r() - slopeA.r()) * steps).roundToInt(),
                    (base.g() + (slopeB.g() - slopeA.g()) * steps).roundToInt(),
                    (base.b() + (slopeB.b() - slopeA.b()) * steps).roundToInt()
                )
                return IntArray(n) { y ->
                    val offset = (y - yLo) * stops / span
                    when {
                        // Use 3-stop average slope instead of noisy 1-stop difference to prevent corner overshoot.
                        offset < 0f -> extrap(samples[0], samples[0], samples[3], (offset / 3f).coerceAtLeast(-.85f))
                        offset >= stops -> extrap(samples[stops], samples[stops - 3], samples[stops], ((offset - stops) / 3f).coerceAtMost(.85f))
                        else -> {
                            val i = offset.toInt()
                            mix(samples[i], samples[i + 1], offset - i)
                        }
                    }
                }
            }
            val estimate = !sparse && background == null
            val leftStops = if (estimate) sideSamples(false) else null
            val rightStops = if (estimate) sideSamples(true) else null
            // Only reject bottom/top banner outlier stops when left & right upper sides share a
            // consistent backplate (not diagonal multi-panel full-bleed tiles like ThemeStore).
            if (leftStops != null && rightStops != null) {
                // Single-corner ribbon/tab repair via left-right symmetry: if the mid-height sides
                // match, replace any upper corner stop that diverges from its opposite side.
                if (distance(leftStops[3], rightStops[3]) < 18 && distance(leftStops[4], rightStops[4]) < 18) {
                    for (k in 0..2) {
                        if (distance(leftStops[k], rightStops[k]) > 18) {
                            if (distance(leftStops[k], leftStops[3]) > distance(rightStops[k], rightStops[3]) + 10) {
                                leftStops[k] = rightStops[k]
                            } else if (distance(rightStops[k], rightStops[3]) > distance(leftStops[k], leftStops[3]) + 10) {
                                rightStops[k] = leftStops[k]
                            }
                        }
                    }
                }
                // A corner label can pull one pale endpoint towards white.
                fun repairCorner(side: IntArray, opposite: IntArray) {
                    if (side[0].y() > 220 && side[3].y() > 220 && side[0].chroma() < 40 &&
                        distance(side[3], opposite[3]) < 18 && distance(side[0], side[3]) > 15 &&
                        distance(opposite[0], opposite[3]) < 5 && side[0].chroma() < side[3].chroma()) {
                        side[0] = side[3]
                    }
                }
                repairCorner(leftStops, rightStops)
                repairCorner(rightStops, leftStops)
                if (distance(leftStops[1], rightStops[1]) < 55) {
                    rejectBannerStops(leftStops)
                    rejectBannerStops(rightStops)
                }
            }
            val leftEdge = leftStops?.let(::interpSide)
            val rightEdge = rightStops?.let(::interpSide)
            var maxEdgeJump = 0
            if (leftStops != null && rightStops != null) {
                for (k in 0 until leftStops.size - 1) {
                    maxEdgeJump = maxOf(maxEdgeJump, distance(leftStops[k], leftStops[k + 1]),
                        distance(rightStops[k], rightStops[k + 1]))
                }
            }
            if (!sparse || background != null) for (y in 0 until n) {
                val row = y * n
                val left = leftEdge?.get(y) ?: 0
                val right = rightEdge?.get(y) ?: 0
                for (x in 0 until n) {
                    val i = row + x
                    val base = background?.get(i) ?: mix(left, right, x.toFloat() / (n - 1))
                    field[i] = base
                    if (base.chroma() > 38) colored++
                    if (base.y() < 62 && base.chroma() < 30) dark++
                    if (base.y() > 150) bright++
                }
            }
            var topBotMismatch = 0
            if (estimate) {
                val midX = n / 2
                val topRow = (pad + n / 64).coerceAtMost(n / 6)
                val botRow = (n - 1 - topRow).coerceAtLeast(n * 5 / 6)
                topBotMismatch = maxOf(
                    distance(pixels[topRow * n + midX], field[topRow * n + midX]),
                    distance(pixels[botRow * n + midX], field[botRow * n + midX])
                )
            }
            val lightField = !sparse && field.count { it.y() > 185 && it.chroma() < 40 } > area * .60
            val brightField = (!sparse || background != null) && bright > area * .55
            val hasColoredBacking = (!sparse || background != null) && colored > area * .50
            val colorField = colored > area * .50 &&
                (!sparse || pixels.count { it ushr 24 > 100 && it.chroma() > 60 } < area / 50)
            val darkField = dark > area * .80 && !sparse && !colorField &&
                pixels.count { it ushr 24 < 40 } < area / 10
            val first = field[(n / 4) * n + pad]
            val last = field[(3 * n / 4) * n + n - pad - 1]
            val uniform = distance(first, last) < 34
            val edgeSmooth = maxEdgeJump < 72 && topBotMismatch < 95
            val separable = (distance(first, last) < 100 &&
                distance(field[(n / 2) * n + pad], field[(n / 2) * n + n - pad - 1]) < 75) ||
                topBotMismatch < 85
            // True only for chromatic foreground marks on a uniform colored backplate (not black text on yellow/cyan).
            val coloredMark = colorField && uniform &&
                pixels.count { it ushr 24 > 100 && it.chroma() < 65 && it.y() > 160 } < area / 50 &&
                pixels.count { it ushr 24 > 100 && distance(it, field[0]) > 45 && it.chroma() > 45 } > area / 60
            val unit = 136f / n
            val tones = IntArray(16)
            var touches = 0
            var topTouches = 0
            var sides = 0
            var perimeter = 0
            var black = 0
            var visible = 0
            var chromatic = 0
            var white = 0
            var flatWhite = 0
            var nearWhite = 0
            var darkNeutralFg = 0
            var interior = 0
            var fgOffWhite = 0
            var fgDarkNeutral = 0
            val interiorTones = IntArray(16)
            for (i in pixels.indices) {
                val c = pixels[i]
                val base = field[i]
                val x = i % n
                val y = i / n
                val edge = minOf(x, n - 1 - x, y, n - 1 - y)
                val dx = (minOf(x, n - 1 - x) + .5f) * unit
                val dy = (minOf(y, n - 1 - y) + .5f) * unit
                // Mask strictly outside the squircle contour so edge-to-edge banners and bleeds
                // stay 100% flush to the rounded corners without carving dark corner notches.
                val outsideContour = background == null && !sparse && GlassTile.edge(dx, dy) < .5f
                val f = when {
                    sparse -> 1f
                    outsideContour -> 0f
                    coloredMark || colorField && separable ->
                        (distance(c, base) - 24) / 76f
                    colorField -> (minOf(c.r(), c.g(), c.b()) - 100) / 118f
                    lightField -> {
                        val chromaAboveBg = (c.chroma() - base.chroma()).coerceAtLeast(0)
                        val signal = maxOf(minOf(c.chroma(), distance(c, base)), chromaAboveBg, maxOf(190, base.y()) - c.y())
                        (signal - 25) / 68f
                    }
                    else -> (distance(c, base) - 16) / 76f
                }.coerceIn(0f, 1f)
                coverage[i] = ((c ushr 24) * f).roundToInt()
                val along = maxOf(minOf(x, n - 1 - x), minOf(y, n - 1 - y))
                if (edge == maxOf(1, n / 14) && along >= n / 5) {
                    perimeter++
                    if (coverage[i] > 155) {
                        touches++
                        if (y == edge) topTouches++
                        sides = sides or when {
                            x == edge -> 1
                            y == edge -> 2
                            n - 1 - x == edge -> 4
                            else -> 8
                        }
                    }
                }
                if (coverage[i] > 80) {
                    visible++
                    val cy = c.y(); val ch = c.chroma()
                    tones[cy shr 4]++
                    if (cy < 55 && ch < 35) black++
                    if (ch > 52) chromatic++
                    if (cy > 220 && ch < 35) white++
                    if (cy > 235 && ch < 22) flatWhite++
                    if (cy > 205 && ch < 35) nearWhite++
                    if (cy < 140 && ch < 40) darkNeutralFg++
                }
            }
            // Multi-panel full-bleed tiles (e.g. sharp diagonal color panels with no separable glyph)
            if (visible < maxOf(1, area / 45) && !sparse && !darkField && background == null &&
                colorField && !separable) {
                for (i in coverage.indices) coverage[i] = pixels[i] ushr 24
                return GlassMask(n, pixels, coverage, field, false, false, true, false, false,
                    1f, continuousTone = true, fullBleed = true, sparseSource = false, lightField = false)
            }
            // Recover enclosed pastel subject matter (pale skin, pastel avatar circles) on a white field
            // before rejecting low-contrast artwork.
            if (lightField && !sparse && background == null) {
                val added = fillLightFieldSubject(coverage, pixels, field, n, fillPureWhiteHoles = false)
                if (added > 0) {
                    visible = 0; black = 0; chromatic = 0; white = 0; flatWhite = 0; nearWhite = 0; darkNeutralFg = 0
                    tones.fill(0)
                    for (i in pixels.indices) if (coverage[i] > 80) {
                        visible++
                        val c = pixels[i]; val cy = c.y(); val ch = c.chroma()
                        tones[cy shr 4]++
                        if (cy < 55 && ch < 35) black++
                        if (ch > 52) chromatic++
                        if (cy > 220 && ch < 35) white++
                        if (cy > 235 && ch < 22) flatWhite++
                        if (cy > 205 && ch < 35) nearWhite++
                        if (cy < 140 && ch < 40) darkNeutralFg++
                    }
                }
            }
            if (visible < maxOf(1, area / 250)) return null
            // Compute strictly interior (eroded) foreground statistics free of anti-aliasing fringe.
            val erodeR = maxOf(2, n / 36)
            for (y in erodeR until n - erodeR) {
                val row = y * n
                for (x in erodeR until n - erodeR) {
                    val i = row + x
                    if (coverage[i] < 145) continue
                    if (coverage[i - erodeR] < 130 || coverage[i + erodeR] < 130 ||
                        coverage[i - erodeR * n] < 130 || coverage[i + erodeR * n] < 130) continue
                    interior++
                    val c = pixels[i]
                    val base = field[i]
                    interiorTones[c.y() shr 4]++
                    if (colorField) {
                        val off = offBackplateRamp(c, base)
                        if (off > 46f) fgOffWhite++
                        if (c.y() < 178 && c.chroma() < 45 && distance(c, base) > 45) fgDarkNeutral++
                    }
                }
            }
            // A design genuinely wrapping around the perimeter, or a colored gradient tile with a
            // long directional drop shadow extending toward the bottom-right edge (like iOS 27),
            // keeps its full-bleed gradient plate instead of tearing the shadow into a cutout blob.
            var shadowPx = 0
            var botEdgeSh = 0
            if (hasColoredBacking && !darkField) {
                for (i in pixels.indices) {
                    if (coverage[i] <= 40) continue
                    val c = pixels[i]; val b = field[i]
                    if (c.y() < b.y() - 10 && c.chroma() > 55 && offBackplateRamp(c, b) < 40f) {
                        shadowPx++
                        val x = i % n; val y = i / n
                        if (y >= n * 5 / 6 || x >= n * 5 / 6) botEdgeSh++
                    }
                }
            }
            val nonUni = if (estimate) {
                val p = maxOf(1, n / 16)
                val tl = pixels[p * n + p]; val tr = pixels[p * n + n - 1 - p]
                val bl = pixels[(n - 1 - p) * n + p]; val br = pixels[(n - 1 - p) * n + n - 1 - p]
                maxOf(distance(tl, br), distance(tr, bl), distance(tl, tr), distance(bl, br))
            } else 0
            // Detect multi-region illustrated/map scenes (e.g. green park + cyan river + white roads)
            // where both top and bottom corners split across distinct hues.
            fun isMultiRegionScene(src: IntArray): Pair<Boolean, Boolean> {
                val p = maxOf(2, n / 16)
                val tl = src[p * n + p]; val tr = src[p * n + n - 1 - p]
                val bl = src[(n - 1 - p) * n + p]; val br = src[(n - 1 - p) * n + n - 1 - p]
                val dTop = distance(tl, tr); val dBot = distance(bl, br)
                val dDiag = maxOf(distance(tl, br), distance(tr, bl))
                val cMax = maxOf(tl.chroma(), tr.chroma(), bl.chroma(), br.chroma())
                val corners = intArrayOf(tl, tr, bl, br)
                val lightNeutralCorners = corners.count { it.y() > 205 && it.chroma() < 32 }
                val chromCorners = corners.count { it.chroma() > 55 }
                val multi = dTop > 50 && dBot > 50 && dDiag > 65 && cMax > 55 && chromCorners >= 2
                return multi to (multi && lightNeutralCorners >= 1)
            }
            // Sparse adaptive icon with a multi-region illustrated/map backing (e.g. Amap):
            // keep the map backing as a darkened/frosted scene layer behind the crisp foreground glyph!
            if (sparse && background != null && !darkField) {
                val (bgMulti, bgPastelMap) = isMultiRegionScene(background)
                if (bgMulti && bgPastelMap) {
                    return GlassMask(
                        size = n, color = pixels, coverage = coverage, field = background,
                        coloredField = false, darkField = false, multicolor = true,
                        retainField = true, invertDark = false, toneScale = 1f,
                        continuousTone = false, fullBleed = false,
                        hasWhiteDetail = white > visible * .015,
                        sparseSource = true, lightField = true, brightField = true,
                    )
                }
            }
            // Sparse adaptive icon with a colored gradient backing and a long same-hue drop shadow
            // (e.g. white glyph + diagonal shadow over multi-tone gradient): composite full-bleed like iOS 27.
            if (sparse && background != null && hasColoredBacking && !darkField &&
                shadowPx > visible * .14f && botEdgeSh > area * .004f) {
                val compPixels = IntArray(area) { i ->
                    val fg = pixels[i]; val bg = background[i]
                    val a = (fg ushr 24) / 255f
                    if (a <= 0f) bg or -0x1000000
                    else if (a >= 1f) fg or -0x1000000
                    else mix(bg, fg, a)
                }
                val fullCov = IntArray(area) { 255 }
                return GlassMask(n, compPixels, fullCov, background, false, false, true, false, false,
                    1f, continuousTone = true, fullBleed = true, sparseSource = false, lightField = false)
            }
            val (pxMulti, pxPastelMap) = if (!sparse && background == null) isMultiRegionScene(pixels) else (false to false)
            fun hueDeg(c: Int): Float {
                val r = c.r(); val g = c.g(); val b = c.b()
                val mx = maxOf(r, g, b); val mn = minOf(r, g, b); val ch = mx - mn
                if (ch == 0) return 0f
                val h = when (mx) {
                    r -> 60f * ((g - b).toFloat() / ch)
                    g -> 60f * ((b - r).toFloat() / ch + 2f)
                    else -> 60f * ((r - g).toFloat() / ch + 4f)
                }
                return if (h < 0f) h + 360f else h
            }
            fun isFullBleedStructuredCard(src: IntArray, bgField: IntArray, hasColorBg: Boolean): Boolean {
                val p = maxOf(2, n / 16)
                val tl = src[p * n + p]; val tr = src[p * n + n - 1 - p]
                val bl = src[(n - 1 - p) * n + p]; val br = src[(n - 1 - p) * n + n - 1 - p]
                val corners = intArrayOf(tl, tr, bl, br)
                val topColored = tl.chroma() > 55 && tr.chroma() > 55 && distance(tl, tr) < 55
                val dTB = minOf(distance(tl, bl), distance(tr, br))

                // 1. Warm cream / tinted pastel card (y > 200, chroma 18..55 across >= 3 corners)
                // carrying detailed artwork (e.g. character portrait + corner page curl).
                val creamCorners = corners.count { it.y() > 200 && it.chroma() in 18..55 }
                if (creamCorners >= 3) {
                    var darkPx = 0
                    var midTonePx = 0
                    for (i in 0 until area) {
                        val c = src[i]
                        if (c ushr 24 < 200) continue
                        val cy = c.y()
                        if (cy < 75 && c.chroma() < 42) darkPx++
                        if (cy in 80..190 && c.chroma() > 35) midTonePx++
                    }
                    if (darkPx > area * .01f && midTonePx > area * .08f) return true
                }

                // 1b. White-top + colored-bottom multi-hue full-composition promo card (>= 4 distinct
                // hues and > 45% chromatic area, e.g. large colored badge + pastel wave + footer ribbon).
                val topWhiteCorners = tl.y() > 220 && tl.chroma() < 25 && tr.y() > 220 && tr.chroma() < 25
                val botColCorners = bl.chroma() > 80 && br.chroma() > 80
                if (topWhiteCorners && botColCorners) {
                    var chromCnt = 0
                    val hueBins = IntArray(12)
                    for (i in 0 until area) {
                        val c = src[i]
                        if (c ushr 24 < 200) continue
                        val ch = c.chroma()
                        if (ch > 50) chromCnt++
                        if (ch > 45) hueBins[(hueDeg(c) / 30f).toInt().coerceIn(0, 11)]++
                    }
                    if (chromCnt > area * .45f && hueBins.count { it > area * .015f } >= 4) return true
                }

                // 1c. Strong 4-corner colored gradient carrying large sweeping pure-white artwork
                // that extends into >= 2 outer margins (like sweeping white arcs/star on red-orange gradient).
                val allFourColored = corners.all { it.chroma() > 55 }
                if (allFourColored) {
                    val cornerSpan = maxOf(
                        distance(tl, br), distance(tr, bl), distance(tl, tr), distance(bl, br)
                    )
                    if (cornerSpan >= 50) {
                        val e = maxOf(2, n / 12)
                        var whiteTotal = 0
                        var offRampChrom = 0
                        val topHit = BooleanArray(n); val botHit = BooleanArray(n)
                        val leftHit = BooleanArray(n); val rightHit = BooleanArray(n)
                        for (y in 0 until n) {
                            val row = y * n
                            for (x in 0 until n) {
                                val c = src[row + x]
                                if (c ushr 24 < 200) continue
                                if (c.y() > 215 && c.chroma() < 42) {
                                    whiteTotal++
                                    if (y < e) topHit[x] = true
                                    if (y >= n - e) botHit[x] = true
                                    if (x < e) leftHit[y] = true
                                    if (x >= n - e) rightHit[y] = true
                                } else if (c.chroma() > 60 && offBackplateRamp(c, bgField[row + x]) > 48f) {
                                    offRampChrom++
                                }
                            }
                        }
                        if (whiteTotal > area * .16f) {
                            val tW = topHit.count { it }.toFloat() / n
                            val bW = botHit.count { it }.toFloat() / n
                            val lW = leftHit.count { it }.toFloat() / n
                            val rW = rightHit.count { it }.toFloat() / n
                            val sidesHit = listOf(tW, bW, lW, rW).count { it > .12f }
                            if (sidesHit >= 2 && maxOf(tW, bW, lW, rW) > .35f) return true
                            // Strong smooth vertical colored gradient (>= 100 span) carrying a large
                            // white container/text plus a multi-color shaded illustration (like iOS 27).
                            if (distance(tl, tr) < 25 && distance(bl, br) < 25 &&
                                minOf(distance(tl, bl), distance(tr, br)) >= 100 &&
                                offRampChrom > area * .04f) return true
                        }
                    }
                }

                // 1d. Bright saturated colored card (e.g. yellow/lime) with bold black ink + white
                // character details + bottom-bleeding same-hue shaded character (stripping the bright
                // colored field would chew holes into the matching-hue character's highlights).
                if (tl.y() > 170 && tr.y() > 170 && tl.chroma() > 100 && tr.chroma() > 100 && distance(tl, tr) < 35) {
                    var darkPx = 0; var whitePx = 0; var botDiff = 0; var botTotal = 0
                    val botY0 = (n - maxOf(4, n / 19)).coerceAtLeast(0)
                    val botY1 = (n - 2).coerceAtLeast(botY0)
                    for (y in 0 until n) {
                        val row = y * n
                        for (x in 0 until n) {
                            val c = src[row + x]
                            if (c ushr 24 < 200) continue
                            val cy = c.y(); val ch = c.chroma()
                            if (cy < 60 && ch < 40) darkPx++
                            if (cy > 230 && ch < 30) whitePx++
                            if (y in botY0..botY1) {
                                botTotal++
                                if (distance(c, tl) > 35) botDiff++
                            }
                        }
                    }
                    if (darkPx > area * .025f && whitePx > area * .02f &&
                        botTotal > 0 && botDiff > botTotal * .30f) return true
                }

                // 2. Low-contrast faint same-hue embossed watermark behind crisp pure-white foreground
                // on a colored backplate: thresholding would turn the subtle watermark into a solid
                // foreground blob colliding with the text.
                if (hasColorBg) {
                    val emb = BooleanArray(area)
                    var pureW = 0
                    for (i in 0 until area) {
                        val c = src[i]
                        if (c ushr 24 < 200) continue
                        val cy = c.y(); val ch = c.chroma()
                        if (cy > 235 && ch < 25) pureW++
                        val b = bgField[i]
                        val d = distance(c, b)
                        if (cy > b.y() + 12 && cy < 215 && ch > b.chroma() * .55f &&
                            d in 20..82 && offBackplateRamp(c, b) < 28f) {
                            val vx = 255 - b.r(); val vy = 255 - b.g(); val vz = 255 - b.b()
                            val vv = vx * vx + vy * vy + vz * vz
                            if (vv > 64) {
                                val t = ((c.r() - b.r()) * vx + (c.g() - b.g()) * vy + (c.b() - b.b()) * vz) / vv.toFloat()
                                if (t in .14f..0.45f) emb[i] = true
                            }
                        }
                    }
                    if (pureW > area * .03f) {
                        // Erode by ~2px so thin anti-aliasing strokes around white text never trigger.
                        val erR = maxOf(1, n / 96)
                        var cur = emb
                        repeat(erR) {
                            val nxt = BooleanArray(area)
                            for (y in 1 until n - 1) {
                                val row = y * n
                                for (x in 1 until n - 1) {
                                    val i = row + x
                                    if (cur[i] && cur[i - 1] && cur[i + 1] && cur[i - n] && cur[i + n]) nxt[i] = true
                                }
                            }
                            cur = nxt
                        }
                        val lo = n / 6; val hi = n - lo
                        var erCen = 0
                        for (y in lo until hi) {
                            val row = y * n
                            for (x in lo until hi) if (cur[row + x]) erCen++
                        }
                        val cenArea = maxOf(1, (hi - lo) * (hi - lo))
                        if (erCen > cenArea * .04f) return true
                    }
                }

                // 3. Large white character/mascot enclosing dark neutral features (eyes/nose/mouth)
                // on a colored top field, or colored-top + white-upper-mark + multi-hue bright bottom banner.
                if (topColored) {
                    val midY0 = n / 4; val midY1 = 3 * n / 4
                    val topLimit = (n * .58f).roundToInt()
                    val botStart = (n * .62f).roundToInt()
                    var pureW = 0; var midW = 0; var darkFeat = 0
                    var topPx = 0; var topW = 0
                    var botPx = 0; var botBright = 0
                    val topHueBins = IntArray(36)
                    val allHueBins = IntArray(12)
                    for (y in 0 until n) {
                        val row = y * n
                        for (x in 0 until n) {
                            val c = src[row + x]
                            if (c ushr 24 < 200) continue
                            val cy = c.y(); val ch = c.chroma()
                            val isW = cy > 222 && ch < 34
                            if (isW) {
                                pureW++
                                if (y in midY0..midY1) midW++
                            }
                            if (cy < 72 && ch < 38) darkFeat++
                            if (ch > 45) {
                                val h = hueDeg(c)
                                allHueBins[(h / 30f).toInt().coerceIn(0, 11)]++
                                if (y < topLimit && ch > 55) topHueBins[(h / 10f).toInt().coerceIn(0, 35)]++
                            }
                            if (y < topLimit) {
                                topPx++
                                if (cy > 225 && ch < 30) topW++
                            }
                            if (y >= botStart) {
                                botPx++
                                if (cy > 195) botBright++
                            }
                        }
                    }
                    if (pureW > area * .28f && midW > area * .18f && darkFeat > area * .014f) return true
                    if (dTB > 100 && topPx > 0 && botPx > 0 &&
                        topW > topPx * .08f && botBright > botPx * .45f) {
                        val nHues = allHueBins.count { it > area * .008f }
                        if (nHues >= 3) {
                            var domBin = 0
                            for (b in 1 until 36) if (topHueBins[b] > topHueBins[domBin]) domBin = b
                            val topH = domBin * 10f + 5f
                            var botOtherHue = 0
                            for (y in botStart until n) {
                                val row = y * n
                                for (x in 0 until n) {
                                    val c = src[row + x]
                                    if (c ushr 24 < 200 || c.chroma() <= 45) continue
                                    val d = abs(hueDeg(c) - topH)
                                    val hd = minOf(d, 360f - d)
                                    if (hd > 45f) botOtherHue++
                                }
                            }
                            if (botOtherHue > botPx * .035f) return true
                        }
                    }
                }
                return false
            }
            // Adaptive icons whose composited artwork forms a structured full-bleed card
            // (embossed watermark, white mascot on color, multi-hue split banner, or warm cream illustration).
            if (sparse && background != null && !darkField) {
                val compPixels = IntArray(area) { i ->
                    val fg = pixels[i]; val bg = background[i]
                    val a = (fg ushr 24) / 255f
                    if (a <= 0f) bg or -0x1000000
                    else if (a >= 1f) fg or -0x1000000
                    else mix(bg, fg, a)
                }
                if (isFullBleedStructuredCard(compPixels, background, hasColoredBacking)) {
                    val fullCov = IntArray(area) { 255 }
                    return GlassMask(n, compPixels, fullCov, background, false, false, true, false, false,
                        1f, continuousTone = true, fullBleed = true, sparseSource = false, lightField = false)
                }
            }
            val structuredCard = !sparse && !darkField && background == null &&
                isFullBleedStructuredCard(pixels, field, colorField)
            val gradientShadowTile = colorField && shadowPx > visible * .12f &&
                botEdgeSh > area * .004f && topBotMismatch < 75 &&
                (interior == 0 || fgOffWhite < interior * .06f)
            val fullBleed = !sparse && !darkField && background == null &&
                (gradientShadowTile || pxPastelMap || structuredCard ||
                (lightField && sides == 15 && visible > area * .62) ||
                (colorField && !edgeSmooth && visible > area * .35 && sides.countOneBits() >= 3 &&
                    touches > perimeter * .25 && topTouches > perimeter * .14) ||
                (colorField && edgeSmooth && visible > area * .32 && sides.countOneBits() >= 3 &&
                    touches > perimeter * .30 && topTouches > perimeter * .14))
            if (fullBleed) {
                for (i in coverage.indices) coverage[i] = pixels[i] ushr 24
                return GlassMask(n, pixels, coverage, field, false, false, true, false, false,
                    1f, continuousTone = true, fullBleed = true, sparseSource = false, lightField = pxPastelMap || (lightField && !structuredCard))
            }
            // Pure-white enclosed cutouts inside solid colored badges (play button, ring, letter)
            // stay cleanly hollow like iOS 27 (Dark & Clear), while pastel subjects and edge-band
            // colored footer ribbons are already handled cleanly inside fillLightFieldSubject.
            val fgBins = interiorTones.count { it > interior * .025 }
            // Neutral black glyphs on bright colored backplates (e.g. black logo on yellow/cyan)
            // inherit the backplate's brand color instead of losing it to plain white.
            val neutralBlackOnColor = colorField && !coloredMark && black > visible * .40 &&
                chromatic <= visible * .25 && white < visible * .15
            val fgHasOwnObject = colorField && !neutralBlackOnColor && interior > 0 &&
                (fgOffWhite > interior * .045 || (fgDarkNeutral > interior * .14 && fgBins >= 4))
            val isColorBackplate = colorField && !coloredMark && (!fgHasOwnObject || neutralBlackOnColor)
            // On a white-on-color glyph over a curved/radial 2D gradient (high topBotMismatch),
            // suppress residual saturated backplate-like radial glow pixels so no blurry tail leaks.
            if (isColorBackplate && !neutralBlackOnColor && !sparse && background == null && topBotMismatch > 30) {
                for (i in coverage.indices) {
                    if (coverage[i] == 0) continue
                    val c = pixels[i]; val base = field[i]
                    if (c.chroma() > base.chroma() * .52f && distance(c, base) < 88 && c.y() < 225) {
                        coverage[i] = 0
                    }
                }
            }

            // When a colored backplate (flat or adaptive backing) carries a flat pure-white primary glyph
            // plus colored accents/banners (not a 3D shaded object), tint the flat white glyph with the brand color.
            val tintWhiteFromField = hasColoredBacking && !isColorBackplate && !darkField &&
                flatWhite > visible * .26 && flatWhite > nearWhite * .70 &&
                darkNeutralFg < visible * .15 && chromatic < visible * .72

            val isNeutralArtwork = !isColorBackplate && !darkField && chromatic <= visible * .15
            val neutralSpread = if (interior > 0) {
                var acc = 0
                val p10 = interiorTones.indices.first { acc += interiorTones[it]; acc >= interior * .10 }
                acc = 0
                val p90 = interiorTones.indices.first { acc += interiorTones[it]; acc >= interior * .90 }
                (p90 - p10) * 16
            } else 0
            val thickBody = visible > 0 && interior > visible * .60 && interior > area * .16
            val shadedNeutral = isNeutralArtwork && thickBody && fgBins >= 2 && neutralSpread >= 16

            val detailed = (!isColorBackplate && chromatic > visible * .09 && visible > area * .26 &&
                tones.count { it > visible * .015 } >= 7 && black > visible * .12) ||
                (fgHasOwnObject && fgBins >= 5) ||
                shadedNeutral
            if (detailed || (tintWhiteFromField && colorField)) {
                fillEnclosed(coverage, pixels, field, n, skipBackgroundColor = colorField)
            }

            // Decontaminate segmented edges against the removed background to eliminate white/colored halos.
            val cleanColors = if (!sparse && !darkField && background == null) {
                decontaminateEdges(pixels, coverage, field, n)
            } else pixels

            // Recover thin dark strokes/text on bright backgrounds (white, yellow, lime), excluding
            // thick black characters (penguins) where black exceeds 44% of the foreground.
            val hasThinDarkStrokes = brightField && !isColorBackplate && !darkField && !shadedNeutral &&
                chromatic > visible * .15 && black > visible * .010 && black < visible * .44 &&
                isThinDarkInk(cleanColors, coverage, n)

            var accumulated = 0
            val upper = tones.indices.first { bin ->
                accumulated += tones[bin]
                accumulated >= visible * .80
            }
            val exposure = (197f / (upper * 16 + 12)).coerceIn(1f, 3.2f)
            val result = GlassMask(
                size = n, color = cleanColors, coverage = coverage, field = field,
                coloredField = isColorBackplate,
                darkField = darkField,
                multicolor = chromatic > visible * .15,
                retainField = false,
                invertDark = !detailed && !darkField && !isColorBackplate && black > visible * .35 &&
                    !(white > visible * .12 && chromatic > visible * .04),
                toneScale = if (detailed) 1f else exposure,
                continuousTone = detailed,
                fullBleed = false,
                hasWhiteDetail = white > visible * .015 && chromatic > visible * .15,
                sparseSource = sparse,
                lightField = lightField,
                brightField = brightField,
                invertDarkStrokes = hasThinDarkStrokes,
                shadedNeutral = shadedNeutral,
                darkGlyphOnColor = neutralBlackOnColor,
                tintWhiteFromField = tintWhiteFromField,
            )
            return SceneRelief.prepare(result, rawPixels, pixels, background)
        }

        /** True when dark neutral pixels are predominantly thin strokes/text rather than a thick solid dark body. */
        private fun isThinDarkInk(pixels: IntArray, coverage: IntArray, n: Int): Boolean {
            val r = maxOf(2, n / 28)
            var totalDark = 0
            var deepDark = 0
            for (y in r until n - r) {
                val row = y * n
                for (x in r until n - r) {
                    val i = row + x
                    if (coverage[i] < 120) continue
                    val c = pixels[i]
                    if (c.y() >= 60 || c.chroma() >= 35) continue
                    totalDark++
                    fun isDark(j: Int) = coverage[j] >= 120 && pixels[j].y() < 75 && pixels[j].chroma() < 40
                    if (isDark(i - r) && isDark(i + r) && isDark(i - r * n) && isDark(i + r * n)) {
                        deepDark++
                    }
                }
            }
            return totalDark > 0 && deepDark < totalDark * .38
        }

        /**
         * Flood-fill strictly pure-white background from the outer border. Enclosed components
         * containing genuine pastel/shaded pixels (e.g. pale skin or pastel circular portraits)
         * are filled solid, while pure-white counter holes inside hollow line art stay transparent
         * unless surrounded by a thick solid colored badge (e.g. play button, paper plane).
         */
        private fun fillLightFieldSubject(
            coverage: IntArray, pixels: IntArray, field: IntArray, n: Int,
            fillPureWhiteHoles: Boolean, visibleCount: Int = 0,
        ): Int {
            val size = coverage.size
            val queue = IntArray(size)
            val exterior = BooleanArray(size)
            var head = 0
            var tail = 0
            val pastelField = field[n / 2 * n].chroma() in 16..50 &&
                field[n / 2 * n + n - 1].chroma() in 16..50
            fun isOuterWhite(i: Int): Boolean {
                val c = pixels[i]
                val d = distance(c, field[i])
                if (coverage[i] == 0 && (d < 28 || i % n < n / 12 || i % n >= n - n / 12 || i / n < n / 12 || i / n >= n - n / 12)) {
                    return true
                }
                // A pale field beside a corner label may deviate from the
                // extrapolated side by more than the normal flood tolerance.
                // Only follow low-contrast pastel pixels connected to the rim.
                val corner = pastelField && minOf(i % n, n - 1 - i % n) < n * 2 / 5 && i / n < n / 3
                if (corner && field[i].y() > 220 && field[i].chroma() in 10..45 &&
                    c.y() > 210 && c.chroma() in 25..70 && d < 50 && coverage[i] < 135) {
                    coverage[i] = 0
                    return true
                }
                return coverage[i] < 100 && d < 22
            }
            fun seed(i: Int) {
                if (!exterior[i] && (coverage[i] < 40 || isOuterWhite(i))) {
                    exterior[i] = true
                    queue[tail++] = i
                }
            }
            for (i in 0 until n) {
                seed(i); seed(size - 1 - i)
                seed(i * n); seed(i * n + n - 1)
            }
            while (head < tail) {
                val i = queue[head++]
                val x = i % n; val y = i / n
                fun step(j: Int) {
                    if (!exterior[j] && isOuterWhite(j)) {
                        exterior[j] = true
                        queue[tail++] = j
                    }
                }
                if (y > 0) step(i - n)
                if (y + 1 < n) step(i + n)
                if (x > 0) step(i - 1)
                if (x + 1 < n) step(i + 1)
            }
            // For solid colored badges, measure local foreground wall half-thickness vs enclosed hole half-width
            // so genuine cutout symbols inside solid badges fill while hollow rings/thin outlines stay open.
            var fgDistArr: IntArray? = null
            var holeDist: IntArray? = null
            if (fillPureWhiteHoles) {
                val fgDist = IntArray(size) { -1 }
                var dh = 0; var dt = 0
                for (i in 0 until size) if (coverage[i] < 120) { fgDist[i] = 0; queue[dt++] = i }
                while (dh < dt) {
                    val u = queue[dh++]
                    val d1 = fgDist[u] + 1
                    val x = u % n; val y = u / n
                    fun push(v: Int) {
                        if (fgDist[v] < 0) {
                            fgDist[v] = d1
                            queue[dt++] = v
                        }
                    }
                    if (y > 0) push(u - n)
                    if (y + 1 < n) push(u + n)
                    if (x > 0) push(u - 1)
                    if (x + 1 < n) push(u + 1)
                }
                fgDistArr = fgDist
                val hd = IntArray(size) { -1 }
                dh = 0; dt = 0
                for (i in 0 until size) if (coverage[i] >= 120) { hd[i] = 0; queue[dt++] = i }
                while (dh < dt) {
                    val u = queue[dh++]
                    val d1 = hd[u] + 1
                    val x = u % n; val y = u / n
                    fun push(v: Int) {
                        if (hd[v] < 0) { hd[v] = d1; queue[dt++] = v }
                    }
                    if (y > 0) push(u - n)
                    if (y + 1 < n) push(u + n)
                    if (x > 0) push(u - 1)
                    if (x + 1 < n) push(u + 1)
                }
                holeDist = hd
            }
            val visited = BooleanArray(size)
            val pureWhiteHole = BooleanArray(size)
            val comp = IntArray(size)
            var filled = 0
            var filledSubject = 0
            val minBadgeThickness = maxOf(2, n / 11)
            val maxCutoutArea = maxOf(1, visibleCount) * .32f
            for (start in 0 until size) {
                if (exterior[start] || visited[start] || coverage[start] >= 120) continue
                var ch = 0; var ct = 0
                visited[start] = true
                comp[ct++] = start
                var sumDist = 0L
                var nonWhite = 0
                var compMaxR = 0
                var cMinX = n; var cMaxX = -1; var cMinY = n; var cMaxY = -1
                while (ch < ct) {
                    val i = comp[ch++]
                    val c = pixels[i]
                    val pureWhite = c.y() > 240 && c.chroma() < 16
                    val d = distance(c, field[i])
                    if (!pureWhite) {
                        sumDist += d
                        if (d > 22) nonWhite++
                    }
                    if (holeDist != null && holeDist[i] > compMaxR) compMaxR = holeDist[i]
                    val x = i % n; val y = i / n
                    if (x < cMinX) cMinX = x; if (x > cMaxX) cMaxX = x
                    if (y < cMinY) cMinY = y; if (y > cMaxY) cMaxY = y
                    fun add(j: Int) {
                        if (!exterior[j] && !visited[j] && coverage[j] < 120) {
                            visited[j] = true
                            comp[ct++] = j
                        }
                    }
                    if (y > 0) add(i - n)
                    if (y + 1 < n) add(i + n)
                    if (x > 0) add(i - 1)
                    if (x + 1 < n) add(i + 1)
                }
                var localMaxFgR = 0
                if (fillPureWhiteHoles && fgDistArr != null) {
                    val padR = maxOf(6, n / 12)
                    val y0 = (cMinY - padR).coerceAtLeast(0); val y1 = (cMaxY + padR).coerceAtMost(n - 1)
                    val x0 = (cMinX - padR).coerceAtLeast(0); val x1 = (cMaxX + padR).coerceAtMost(n - 1)
                    for (yy in y0..y1) {
                        val row = yy * n
                        for (xx in x0..x1) {
                            val d = fgDistArr[row + xx]
                            if (d > localMaxFgR) localMaxFgR = d
                        }
                    }
                }
                // Require substantial component area (> 4% of icon) for pastel subjects (portraits, shaded bellies)
                // so tiny tinted counter loops inside hollow glyphs (e.g. cloud rings) stay cleanly open.
                val isSubject = ct > size * .04f && sumDist > ct * 22L && nonWhite * 4 > ct * 3
                val isBadgeCutout = fillPureWhiteHoles && localMaxFgR >= minBadgeThickness &&
                    compMaxR <= localMaxFgR && ct < maxCutoutArea
                if (isSubject || isBadgeCutout) {
                    for (k in 0 until ct) coverage[comp[k]] = 255
                    filled += ct
                    if (isSubject) filledSubject += ct
                } else {
                    for (k in 0 until ct) pureWhiteHole[comp[k]] = true
                }
            }
            // If an enclosed pastel subject (e.g. pale skin inside a portrait circle) was recovered,
            // solidify interior non-exterior pixels with real signal (never zero-coverage drop shadows).
            if (filledSubject > 0) {
                for (y in 2 until n - 2) {
                    val row = y * n
                    for (x in 2 until n - 2) {
                        val i = row + x
                        if (exterior[i] || pureWhiteHole[i] || coverage[i] == 0 || coverage[i] >= 255) continue
                        if (!exterior[i - 1] && !exterior[i + 1] && !exterior[i - n] && !exterior[i + n] &&
                            !pureWhiteHole[i - 1] && !pureWhiteHole[i + 1] && !pureWhiteHole[i - n] && !pureWhiteHole[i + n]) {
                            coverage[i] = 255
                        }
                    }
                }
            }
            // Losslessly restore white text & anti-aliased strokes printed inside edge-band colored
            // header/footer ribbons (top or bottom quarter spanning > 48% of width): fill the entire
            // horizontal span [xLeft..xRight] between outermost chromatic pixels on each ribbon row
            // so text characters never suffer Swiss-cheese holes and center-icon holes are never touched.
            val origCov = coverage.copyOf()
            val rowChrom = IntArray(n) { y ->
                val row = y * n
                var cnt = 0
                for (x in 0 until n) if (origCov[row + x] >= 150 && pixels[row + x].chroma() > 55) cnt++
                cnt
            }
            for (y in 0 until n) {
                val edgeBand = y < n / 4 || y >= n * 3 / 4
                if (!edgeBand || rowChrom[y] <= n * .55f) continue
                val row = y * n
                var xL = n; var xR = -1
                for (x in 0 until n) {
                    if (origCov[row + x] >= 150 && pixels[row + x].chroma() > 55) {
                        if (x < xL) xL = x
                        if (x > xR) xR = x
                    }
                }
                // Only fill genuine edge-to-edge header/footer ribbons (reaching near both left & right
                // canvas borders), never the narrow chord near the top/bottom of a centered circle/badge.
                if (xL <= n / 10 && xR >= n - 1 - n / 10) {
                    for (x in xL..xR) {
                        if (coverage[row + x] < 255) {
                            coverage[row + x] = 255
                            filled++
                        }
                    }
                }
            }
            return filled
        }

        private fun fillEnclosed(
            coverage: IntArray, pixels: IntArray, field: IntArray, n: Int, skipBackgroundColor: Boolean = false,
        ) {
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
            val visited = BooleanArray(coverage.size)
            val comp = IntArray(coverage.size)
            for (start in coverage.indices) {
                if (exterior[start] || visited[start] || coverage[start] >= 240) continue
                if (!skipBackgroundColor) {
                    coverage[start] = 255
                    continue
                }
                if (distance(pixels[start], field[start]) >= 65 && coverage[start] >= 120) {
                    coverage[start] = 255
                    continue
                }
                // Connected component of background-colored enclosed pixels (including its anti-aliased
                // fringe up to coverage < 200 so the component reaches the surrounding white card border):
                // Keep hollow letter counters inside white glyphs transparent, but restore brand-colored
                // logos/text printed inside a white card/pill (surrounded by white + sibling printed ink).
                var ch = 0; var ct = 0
                visited[start] = true
                comp[ct++] = start
                var borderTotal = 0; var borderWhite = 0; var borderChrom = 0
                while (ch < ct) {
                    val u = comp[ch++]
                    val x = u % n; val y = u / n
                    fun check(v: Int) {
                        if (exterior[v]) return
                        if (coverage[v] < 200 && (distance(pixels[v], field[v]) < 75 || offBackplateRamp(pixels[v], field[v]) < 24f)) {
                            if (!visited[v]) {
                                visited[v] = true
                                comp[ct++] = v
                            }
                        } else if (coverage[v] >= 120) {
                            borderTotal++
                            val pv = pixels[v]
                            val fv = field[v]
                            val onWhiteRamp = offBackplateRamp(pv, fv) < 30f && pv.y() > fv.y() + 25
                            if ((pv.y() > 205 && pv.chroma() < 55) || onWhiteRamp) borderWhite++
                            else if (pv.chroma() > 45 && distance(pv, fv) > 45) borderChrom++
                        }
                    }
                    if (y > 0) check(u - n)
                    if (y + 1 < n) check(u + n)
                    if (x > 0) check(u - 1)
                    if (x + 1 < n) check(u + 1)
                }
                if (borderTotal == 0 || borderWhite * 3 <= borderTotal || ct >= coverage.size * .035f) continue
                // Look across a resampled seam (or sibling wordmark letter on the same white card)
                // for adjacent ink of a different color.
                val reach = maxOf(1, n / 48)
                val wordReach = maxOf(8, n / 5)
                var ink = 0
                var cardInk = 0
                if (borderChrom <= 4 && ct > coverage.size / 1500 && borderWhite > borderTotal / 2) {
                    for (k in 0 until ct) {
                        val i = comp[k]
                        val x = i % n; val y = i / n
                        fun printed(j: Int) = coverage[j] >= 140 && pixels[j].chroma() > 45 &&
                            offBackplateRamp(pixels[j], field[j]) > 14f
                        if ((x >= reach && printed(i - reach)) ||
                            (x < n - reach && printed(i + reach))) ink++
                        if (borderWhite * 4 > borderTotal * 3) {
                            val step = maxOf(2, wordReach / 4)
                            for (dx in intArrayOf(-wordReach, -step * 3, -step * 2, -step, step, step * 2, step * 3, wordReach)) {
                                val nx = x + dx
                                if (nx in 0 until n && printed(y * n + nx)) { cardInk++; break }
                            }
                        }
                    }
                }
                if (borderChrom > 4 || ink > ct * .025f || cardInk > ct * .08f) {
                    for (k in 0 until ct) {
                        val u = comp[k]
                        coverage[u] = 255
                        // Also restore 1px anti-aliased transition pixels around the restored letter
                        // so no dark cutout ring remains between the letter and the surrounding white card.
                        val ux = u % n; val uy = u / n
                        if (ux > 0 && !exterior[u - 1]) coverage[u - 1] = 255
                        if (ux + 1 < n && !exterior[u + 1]) coverage[u + 1] = 255
                        if (uy > 0 && !exterior[u - n]) coverage[u - n] = 255
                        if (uy + 1 < n && !exterior[u + n]) coverage[u + n] = 255
                    }
                }
            }
        }
    }
}
