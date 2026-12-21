package io.github.suzukinatsume.monoiconglass.theme.render

import kotlin.math.*

internal enum class GlassMode { AUTO, COLOR_DARK, LIGHT, DARK;
    fun resolve(night: Boolean) = if (this == AUTO) (if (night) DARK else LIGHT) else this
}

/** All dimensions in the reference profile are in units of a 136 px icon. */
internal object GlassTile {
    // Offsets from a straight edge at the corner, indexed by |x-y|.
    private val corner = floatArrayOf(10.5f, 10f, 9.5f, 9f, 8.6f, 8.2f, 7.7f, 7.3f, 7f,
        6.6f, 6.2f, 5.8f, 5.5f, 5.2f, 4.9f, 4.6f, 4.3f, 4f, 3.7f, 3.4f, 3.15f, 2.9f,
        2.65f, 2.45f, 2.25f, 2f, 1.8f, 1.6f, 1.45f, 1.3f, 1.15f, 1f, .87f, .75f,
        .62f, .51f, .42f, .34f, .27f, .21f, .16f, .11f, .07f, .04f, .02f, 0f)

    internal fun edge(x: Float, y: Float): Float {
        val delta = abs(x - y)
        val j = delta.toInt()
        if (j >= corner.lastIndex) return min(x, y)
        val slope = corner[j + 1] - corner[j]
        return (min(x, y) - corner[j] - (delta - j) * slope) /
            sqrt((1 + slope) * (1 + slope) + slope * slope)
    }

    private fun alpha(c: Int, a: Float) = (c and 0xffffff) or (a.roundToInt().coerceIn(0, 255) shl 24)

    private fun over(base: Int, ink: Int, amount: Float): Int {
        val a = amount.coerceIn(0f, 1f)
        if (a == 0f) return base
        val sum = a + (base ushr 24) * (1f - a) / 255f
        return alpha(mix(base, ink, a / sum), sum * 255)
    }

    /** Screen blend keeps dark-background tiles on the exact same graphite gradient as all other dark icons. */
    private fun screen(plate: Int, src: Int): Int {
        fun ch(p: Int, s: Int) = p + s - (p * s + 127) / 255
        return rgb(ch(plate.r(), src.r()), ch(plate.g(), src.g()), ch(plate.b(), src.b()))
    }

    private fun colorDiff(a: Int, b: Int) =
        maxOf(abs(a.r() - b.r()), abs(a.g() - b.g()), abs(a.b() - b.b()))

    private fun plate(mode: GlassMode, t: Float, distance: Float, vertical: Float, cornerFactor: Float): Int {
        val opaque = mode == GlassMode.COLOR_DARK
        // Neutral frosted glass materials calibrated directly to iPadOS 27 (top=31 -> mid=22 -> bot=15).
        val base = when (mode) {
            GlassMode.COLOR_DARK -> mix(0x212122, 0x0e0e0f, t)
            GlassMode.LIGHT -> 0x26ffffff
            else -> 0x7604060a
        }
        if (distance > 6f) return base
        val line = (1.28f - distance).coerceIn(0f, 1f)
        val glow = (1f - distance / 5.5f).coerceIn(0f, 1f)
        if (opaque) {
            // Authentic iPadOS 27 Dark Liquid Glass rim: crisp top (~0.38) & bottom (~0.28) specular,
            // plus subtle dark refraction edge along left/right straight walls.
            val topBot = .38f - .10f * t
            val rimWhite = (topBot * vertical + .14f * cornerFactor) * line + .08f * glow * glow * (vertical + .30f * cornerFactor)
            val sideShade = (1f - vertical) * (1f - cornerFactor) * (1.1f - distance).coerceIn(0f, 1f) * .42f
            val shaded = over(base, 0x000000, sideShade)
            return over(shaded, 0xffffff, rimWhite)
        }
        val peak = if (mode == GlassMode.LIGHT) .28f else .24f
        val rim = (.06f + (peak - .06f) * max(vertical, cornerFactor * .80f)) * (.88f + .24f * t) * line +
            .11f * max(vertical, cornerFactor * .55f) * glow * glow
        return over(base, 0xffffff, rim)
    }

    internal fun clearInk(mode: GlassMode, position: Float): Int =
        if (mode == GlassMode.LIGHT) mix(0xffffff, 0xeaeef2, position * position)
        else mix(0xf2f6fa, 0xd4dce4, position * position)

    internal fun clearOpacity(mode: GlassMode, position: Float): Float =
        if (mode == GlassMode.LIGHT) .96f - .16f * position * position
        else .90f - .20f * position * position

    internal class Plate(val mode: GlassMode, val side: Int) {
        val pixels = IntArray(side * side)
        val distance = FloatArray(side * side)
        val clip = FloatArray(side * side)
        val inks = IntArray(side) { clearInk(mode, (it + .5f) / side) }
        val opacities = FloatArray(side) { clearOpacity(mode, (it + .5f) / side) }

        init {
            val unit = 136f / side
            for (y in 0 until side) {
                val dy = (min(y, side - 1 - y) + .5f) * unit
                for (x in 0 until side) {
                    val dx = (min(x, side - 1 - x) + .5f) * unit
                    val i = y * side + x
                    val e = edge(dx, dy)
                    distance[i] = e
                    clip[i] = (e / unit + .5f).coerceIn(0f, 1f)
                    pixels[i] = basePixel(mode, (y + .5f) / side, dx, dy, e)
                }
            }
        }
    }

    private fun basePixel(mode: GlassMode, t: Float, dx: Float, dy: Float, e: Float): Int {
        val vertical = ((dx - dy) / 28f + .5f).coerceIn(0f, 1f)
        val cornerFactor = (1f - abs(dx - dy) / 26f).coerceIn(0f, 1f) *
            (1f - min(dx, dy) / 24f).coerceIn(0f, 1f)
        return plate(mode, t, e, vertical, cornerFactor)
    }

    // A batch has exactly one mode. Keep this lazy so a cache hit allocates no plate.
    internal class Batch(val mode: GlassMode, val side: Int = 768) {
        val plate by lazy { Plate(mode, side) }
        var accelerate: ((GlassMask) -> IntArray?)? = null
    }

    // Only temporary buffers belong to a synchronous worker. Always detach them
    // from the dispatcher thread at the end of a batch.
    private class Scratch(val batch: Batch?) {
        var pixels = IntArray(0)
        var field = IntArray(0)
        var temp = IntArray(0)
    }

    private val scratch = ThreadLocal<Scratch>()

    internal fun withScratch(batch: Batch? = null, render: () -> Unit) {
        val previous = scratch.get()
        scratch.set(Scratch(batch))
        try {
            render()
        } finally {
            if (previous == null) scratch.remove() else scratch.set(previous)
        }
    }

    fun render(source: GlassMask, mode: GlassMode, width: Int, height: Int): IntArray {
        require(mode != GlassMode.AUTO)
        val prepared = if (mode == GlassMode.COLOR_DARK && !source.colorPrepared) {
            when {
                source.fullBleed -> source.copy(color = Exposure.forDarkFullBleed(source.color, source.size, mapStyle = source.lightField), colorPrepared = true)
                source.retainField && source.sparseSource && source.lightField -> source.copy(
                    color = Exposure.forGraphite(source.color, source.coverage),
                    field = if (source.relief) source.field else Exposure.forDarkMapBackground(source.field, source.size),
                    colorPrepared = true,
                )
                source.shadedNeutral -> source.copy(color = Exposure.forShadedDarkNeutral(source.color, source.coverage), colorPrepared = true)
                source.kind == ArtworkKind.COLOR_BACKPLATE && !source.retainField ->
                    source.copy(color = Exposure.forColoredBackplate(source.field, source.color, source.coverage, source.size, source.darkGlyphOnColor), colorPrepared = true)
                source.kind == ArtworkKind.ILLUSTRATION -> {
                    var c = if (source.tintWhiteFromField) Exposure.tintFlatWhiteFromField(source.color, source.field, source.coverage, source.size) else source.color
                    if (source.invertDarkStrokes) {
                        c = Exposure.recoverThinDarkInk(c, source.coverage, source.size, source.field)
                    }
                    if (source.brightField) c = Exposure.forGraphite(c, source.coverage)
                    source.copy(color = c, colorPrepared = true)
                }
                source.kind == ArtworkKind.MULTICOLOR || source.kind == ArtworkKind.SILHOUETTE -> {
                    var c = if (source.tintWhiteFromField) Exposure.tintFlatWhiteFromField(source.color, source.field, source.coverage, source.size) else source.color
                    if (source.invertDarkStrokes) {
                        c = Exposure.recoverThinDarkInk(c, source.coverage, source.size, source.field)
                    }
                    source.copy(color = c, colorPrepared = true)
                }
                else -> source
            }
        } else source
        // Bound temporary memory for exceptionally large OEM theme assets.
        if (width.toLong() * height > 420_000 || max(width, height) > 1280) {
            return raster(Sampling.fit(prepared, min(width, height)), mode, width, height)
        }
        val batch = scratch.get()?.batch?.takeIf {
            it.mode == mode && width == height && width * 2 == it.side
        }
        // Relief uses a packed depth field and filtered shadow not supported by the shader.
        if (!prepared.relief) batch?.accelerate?.invoke(prepared)?.let { return it }
        val hi = Sampling.fit(prepared, 2 * min(width, height))
        val buffer = scratch.get()?.let {
            val count = width * height * 4
            if (it.pixels.size != count) it.pixels = IntArray(count) else it.pixels.fill(0)
            it.pixels
        }
        return Sampling.half(raster(hi, mode, width * 2, height * 2, buffer, batch?.plate), width, height)
    }

    // Filter coverage only. The artwork itself keeps its original antialiasing.
    internal class Rim(mask: IntArray, private val n: Int) {
        private val field = scratch.get()?.let {
            if (it.field.size != mask.size) it.field = IntArray(mask.size)
            it.field
        } ?: IntArray(mask.size)
        private val radius = max(1, (n / 96f).roundToInt())
        private val delta = max(1, radius / 2)
        private val span = 2 * radius + 1

        init {
            // Transpose each pass so both running sums read contiguous rows.
            fun pass(src: IntArray, dst: IntArray) {
                for (y in 0 until n) {
                    val row = y * n
                    var sum = 0
                    for (x in -radius..radius) sum += src[row + x.coerceIn(0, n - 1)]
                    for (x in 0 until n) {
                        dst[x * n + y] = sum
                        sum += src[row + min(n - 1, x + radius + 1)] - src[row + max(0, x - radius)]
                    }
                }
            }
            val tmp = scratch.get()?.let {
                if (it.temp.size != mask.size) it.temp = IntArray(mask.size)
                it.temp
            } ?: IntArray(mask.size)
            pass(mask, tmp)
            pass(tmp, field)
        }

        // Near a cutout, the source colour can still contain the old background.
        // Sample inward only on broad, solid shapes. Leave thin strokes intact.
        fun interiorIndex(x: Int, y: Int): Int {
            val i = y*n + x
            val total = 255 * span * span
            if (field[i] == total || field[i] < total / 4) return i
            val gx = field[y*n + min(n-1, x+delta)] - field[y*n + max(0, x-delta)]
            val gy = field[min(n-1, y+delta)*n + x] - field[max(0, y-delta)*n + x]
            val length = sqrt(gx.toFloat()*gx + gy.toFloat()*gy)
            if (length < total * .2f) return i
            val offset = (1f - field[i].toFloat() / total) * span / length
            val u = (x + gx * offset).roundToInt().coerceIn(0, n-1)
            val v = (y + gy * offset).roundToInt().coerceIn(0, n-1)
            val j = v*n + u
            return if (field[j] > total * .88f) j else i
        }

        fun light(x: Int, y: Int): Float {
            val i = y * n + x
            val total = 255 * span * span
            val value = field[i]
            if (value == 0 || value == total) return 0f
            val gx = (field[y*n + min(n-1, x+delta)] - field[y*n + max(0, x-delta)]).toFloat()
            val gy = (field[min(n-1, y+delta)*n + x] - field[max(0, y-delta)*n + x]).toFloat()
            val length = sqrt(gx*gx + gy*gy)
            if (length == 0f) return 0f
            // First-order signed distance to the half-coverage contour, in source pixels.
            val distance = (value - total * .5f) * (2 * delta) / length
            val band = max(0f, 1f - abs(distance) / max(1.25f, n / 105f))
            val confidence = min(1f, length * span / (total * 1.5f * delta))
            return band * band * (3 - 2 * band) * confidence * (.92f + .08f * gy / length)
        }
    }

    private fun ridge(mask: IntArray, n: Int, x: Int, y: Int, d: Int): Float {
        if (x < d || y < d || x >= n - d || y >= n - d) return 0f
        val i = y * n + x
        val across = max(mask[i-d], mask[i+d])
        val down = max(mask[i-d*n], mask[i+d*n])
        return max(0, mask[i] - min(across, down)) / 255f
    }

    // Estimate how often soft tones form folds instead of a monotone gradient.
    // Use one gain for the artwork so the interiors of broad folds stay continuous.
    internal fun shadowTexture(mask: IntArray, n: Int, step: Int): Float {
        val d = 3 * step
        var samples = 0
        var folds = 0f
        for (y in d until n - d step step) {
            for (x in d until n - d step step) {
                if (mask[y*n + x] !in 8..150) continue
                samples++
                folds += (ridge(mask, n, x, y, d) / .08f).coerceAtMost(1f)
            }
        }
        val density = folds / max(samples, (n / step) * (n / step) / 25).coerceAtLeast(1)
        return ((density - .04f) / .18f).coerceIn(0f, 1f)
    }

    private fun raster(
        source: GlassMask, mode: GlassMode, width: Int, height: Int, buffer: IntArray? = null,
        cached: Plate? = null,
    ): IntArray {
        val n = source.size
        val d = min(width, height)
        val unit = 136f / d
        val out = buffer ?: IntArray(width * height)
        val opaque = mode == GlassMode.COLOR_DARK
        val shift = max(1, n / 68)
        val step = max(1, n / 136)
        val weights = source.coverage
        val blur = if (source.relief) SceneRelief.penumbra(weights, n) else null
        val texture = if (!opaque && source.darkField) shadowTexture(weights, n, step) else 0f
        val rim = if (opaque || source.fullBleed) null else Rim(weights, n)
        val colors = source.color
        val preserveMapDetails = !opaque && source.fullBleed && source.lightField &&
            Exposure.mapWhiteDetails(colors, n).any { it }
        fun at(x: Int, y: Int) = if (x in 0 until n && y in 0 until n) weights[y * n + x] else 0
        fun colAt(x: Int, y: Int) = if (x in 0 until n && y in 0 until n) colors[y * n + x] else 0
        for (y in 0 until height) {
            val dy = (min(y, height - 1 - y) + .5f) * unit
            val t = (y + .5f) / height
            val sy = y - (height - d) / 2
            for (x in 0 until width) {
                val dx = (min(x, width - 1 - x) + .5f) * unit
                val index = y * width + x
                val e = cached?.distance?.get(index) ?: edge(dx, dy)
                if (e < -unit * .5f) continue
                var pixel = cached?.pixels?.get(index) ?: basePixel(mode, t, dx, dy, e)
                val sx = x - (width - d) / 2
                if (sx in 0 until n && sy in 0 until n) {
                    val i = sy * n + sx
                    val inner = rim?.interiorIndex(sx, sy) ?: i
                    val c = if (weights[inner] >= 245) colors[inner] else colors[i]
                    if (source.relief) {
                        val f = source.field[i]
                        val depth = f.r() / 255f
                        val slope = (f.g() - 128) / 120f
                        val fade = ((e - 1f) / 2f).coerceIn(0f, 1f)
                        val tone = (depth + .38f * slope).coerceIn(-.3f, 1.3f)
                        if (opaque) {
                            val v = (24 + tone * 38).roundToInt()
                            val b = ((f.b() - 128) * .32f).roundToInt()
                            pixel = mix(pixel, rgb(v - b / 2, v + 4, v + 7 + b), fade)
                        } else {
                            val a = (tone - .45f) * if (mode == GlassMode.LIGHT) .40f else .34f
                            pixel = over(pixel, if (a > 0) 0xe6f1ff else 0x080f1a, abs(a) * fade)
                        }
                    } else if (opaque && source.retainField) {
                        if (source.sparseSource && source.lightField) {
                            val rimFade = ((e - 1.0f) / 2.0f).coerceIn(0f, 1f)
                            pixel = mix(pixel, source.field[i], .94f * rimFade)
                        } else {
                            pixel = mix(pixel, source.field[i], .58f + .04f * (1f - t))
                        }
                    } else if (!opaque && source.retainField && source.sparseSource && source.lightField && e > 1.0f) {
                        // Subtle translucent frosted map geometry behind bright frosted foreground arrow (like iOS 27 Amap).
                        val f = source.field[i]
                        val isRoad = f.y() > 205 && f.chroma() < 32
                        val mapTint = if (isRoad) 0x101822 else 0xdce6f0
                        val mapAmt = if (isRoad) .24f else (if (mode == GlassMode.LIGHT) .22f else .16f)
                        val rimFade = ((e - 1.0f) / 2.0f).coerceIn(0f, 1f)
                        pixel = over(pixel, mapTint, mapAmt * rimFade)
                    } else if (opaque && source.darkField && e > 1.2f) {
                        // Screen-blend dark tiles over the standard graphite plate so #000000 backgrounds
                        // seamlessly match the unified #212122 -> #0e0e0f Liquid Glass grid.
                        val blended = screen(pixel, c)
                        val rimFade = ((e - 1.2f) / 2.2f).coerceIn(0f, 1f)
                        pixel = mix(pixel, blended, ((c ushr 24) / 255f) * rimFade)
                    }
                    val a = if (opaque && source.darkField) 0f else weights[i] / 255f
                    val shadow = if (blur != null) {
                        if (sy >= shift) blur[i - shift * n] else 0f
                    } else (at(sx, sy - shift) + at(sx - shift, sy - shift) +
                        at(sx + shift, sy - shift) + at(sx, sy - shift * 2)) / 1020f
                    if (shadow > 0 && a < 1 && !(opaque && source.darkField)) {
                        val shade = if (opaque && source.coloredField) source.field[i] else 0
                        pixel = over(pixel, shade, shadow * (if (opaque) .12f else if (source.relief) .27f else .38f) * (1 - a))
                    }
                    if (a > 0f) {
                        val above = at(sx, sy - step)
                        if (opaque) {
                            val ink = when {
                                source.fullBleed -> c
                                source.retainField && source.sparseSource && source.lightField -> c
                                source.retainField -> mix(c, 0, .10f)
                                source.kind == ArtworkKind.COLOR_BACKPLATE -> c
                                source.kind == ArtworkKind.DARK_INK && c.chroma() < 44 ->
                                    mix(0xffffff, 0xc7c7ca, t * t)
                                source.kind == ArtworkKind.SILHOUETTE && c.chroma() < 44 ->
                                    mix(0xffffff, 0xd8dce1, t * t)
                                else -> c
                            }
                            // Subtle top-only specular avoids bright white outlines around dark/colored edges.
                            val topRim = (1f - above / 255f) * a
                            val highlight = if (source.continuousTone) .02f else .06f
                            pixel = over(pixel, mix(ink, 0xffffff, topRim * highlight), a)
                        } else {
                            val light = mode == GlassMode.LIGHT
                            val maxCh = maxOf(c.r(), c.g(), c.b()) / 255f
                            val yNorm = c.y() / 255f
                            val luma = when (source.kind) {
                                ArtworkKind.FULL_BLEED -> {
                                    // Preserve the source's tonal hierarchy and bright details. Map scenes
                                    // lift only vivid foreground tones so folded markers stay legible.
                                    val whiteness = ((c.y() - 195f) / 60f).coerceIn(0f, 1f) *
                                        ((48f - c.chroma()) / 48f).coerceIn(0f, 1f)
                                    val baseLuma = .03f + .82f * yNorm.pow(1.45f)
                                    val naturalLuma = baseLuma * (1f - whiteness) + .96f * whiteness
                                    if (!source.lightField) {
                                        naturalLuma
                                    } else {
                                        val vivid = ((c.chroma() - 135f) / 55f).coerceIn(0f, 1f)
                                        val road = ((c.y() - 205f) / 40f).coerceIn(0f, 1f) *
                                            ((35f - c.chroma()) / 25f).coerceIn(0f, 1f)
                                        val bgGlass = .24f * (1f - road) + .06f * road
                                        val backgroundLuma = if (preserveMapDetails) naturalLuma else bgGlass
                                        val markerTone = .65f * yNorm + .35f * maxCh
                                        val markerLight = ((markerTone - .38f) / .27f).coerceIn(0f, 1f).pow(1.35f)
                                        val markerLuma = if (preserveMapDetails) .38f + .58f * markerTone
                                            else .26f + .68f * markerLight
                                        backgroundLuma * (1f - vivid) + markerLuma * vivid
                                    }
                                }
                                ArtworkKind.COLOR_BACKPLATE -> if (source.darkGlyphOnColor) {
                                    ((160f - c.y()) / 150f).coerceIn(.55f, 1f)
                                } else {
                                    ((c.y() - 120f) / 130f).coerceIn(.50f, 1f)
                                }
                                ArtworkKind.DARK_TILE -> max(sqrt(yNorm), maxCh * .92f)
                                ArtworkKind.ILLUSTRATION -> if (source.shadedNeutral) {
                                    (.06f + .94f * yNorm).coerceIn(0f, 1f)
                                } else {
                                    (.10f + .90f * (.65f * yNorm + .35f * maxCh)).coerceIn(0f, 1f)
                                }
                                ArtworkKind.DARK_INK -> if (c.chroma() < 45) ((220f - c.y()) / 140f).coerceIn(.68f, 1f) else (.45f * yNorm + .55f * maxCh)
                                ArtworkKind.SILHOUETTE -> 1f
                                ArtworkKind.MULTICOLOR -> if (source.hasWhiteDetail) {
                                    val pLuma = .45f * yNorm + .55f * maxCh
                                    val whiteness = ((c.y() - 175f) / 80f).coerceIn(0f, 1f) *
                                        ((55f - c.chroma()) / 55f).coerceIn(0f, 1f)
                                    (.34f + .28f * pLuma) * (1f - whiteness) + (.92f + .08f * pLuma) * whiteness
                                } else {
                                    val perceptual = .48f * yNorm + .52f * maxCh
                                    val sat = c.chroma() / 255f
                                    (.22f + .72f * perceptual * (1f - .16f * sat)).coerceIn(.24f, .96f)
                                }
                            }
                            val density = when {
                                source.continuousTone -> luma
                                source.kind == ArtworkKind.MULTICOLOR -> luma
                                else -> .14f + .86f * luma
                            }
                            val ink = cached?.inks?.get(y) ?: clearInk(mode, t)
                            val opacity = cached?.opacities?.get(y) ?: clearOpacity(mode, t)
                            // On dark fields, coverage also encodes tonal distance from the
                            // background. Multiplying it by dark ink loses soft shadow detail.
                            // Exclude hard edges by fading out near solid foreground pixels.
                            var fill = a * density
                            if (source.darkField && a < .65f) {
                                val peak = maxOf(weights[i], above, at(sx, sy + step),
                                    at(sx - step, sy), at(sx + step, sy)) / 255f
                                val soft = ((.65f - peak) / .32f).coerceIn(0f, 1f)
                                val detail = a * (1f - a) * soft * texture
                                fill += (1f - fill) * detail
                            }
                            pixel = over(pixel, ink, fill * opacity)

                            // Outer silhouette bevel highlight
                            val relief = !source.multicolor || source.coloredField || source.invertDark
                            val strong = relief && !source.continuousTone
                            if (strong) {
                                val lower = (1f - at(sx, sy + 3 * step) / 255f) * a
                                pixel = over(pixel, 0x101820, lower * .08f)
                            }
                            val gain = if (strong) .84f else if (source.shadedNeutral) .72f else .48f
                            var highlight = (rim?.light(sx, sy) ?: 0f) * gain * a

                            // Narrow strokes can be thinner than the normal filter.
                            // Only reinforce a crest bounded on both sides.
                            if (rim != null && !source.darkField && a > .08f) {
                                val stroke = ridge(weights, n, sx, sy, step)
                                highlight = max(highlight, stroke * gain * .65f)
                            }

                            // Internal color/tone boundary glass specular (petals, nested shapes, lens rings, panels)
                            if (inner == i && a > .35f && (source.multicolor || source.continuousTone || source.fullBleed || source.shadedNeutral)) {
                                val wUp = min(weights[i], at(sx, sy - step)) / 255f
                                val wDn = min(weights[i], at(sx, sy + step)) / 255f
                                val wLt = min(weights[i], at(sx - step, sy)) / 255f
                                val wRt = min(weights[i], at(sx + step, sy)) / 255f
                                val dUp = colorDiff(c, colAt(sx, sy - step)) * wUp
                                val dDn = colorDiff(c, colAt(sx, sy + step)) * wDn
                                val dLt = colorDiff(c, colAt(sx - step, sy)) * wLt
                                val dRt = colorDiff(c, colAt(sx + step, sy)) * wRt
                                val peakDiff = maxOf(dUp, dDn, dLt, dRt)
                                if (peakDiff > 18f) {
                                    val edgeStrength = ((peakDiff - 18f) / 96f).coerceIn(0f, 1f)
                                    val upperBias = if (dUp >= dDn || dLt >= dRt) 1f else .70f
                                    // On full-bleed artwork, avoid washing out thin dark ink/text/portraits
                                    // with bright internal white bevels; keep subtle glass highlight on bright edges only.
                                    val edgeGain = when {
                                        source.fullBleed -> .22f * luma
                                        source.shadedNeutral -> .72f
                                        else -> .54f
                                    }
                                    if (edgeGain > .02f) {
                                        // A partially covered neighbour can contain background colour.
                                        val interior = minOf(wUp, wDn, wLt, wRt,
                                            minOf(at(sx-2*step, sy), at(sx+2*step, sy),
                                                at(sx, sy-2*step), at(sx, sy+2*step)) / 255f)
                                        val fade = ((interior - .55f) / .4f).coerceIn(0f, 1f)
                                        highlight = max(highlight, edgeStrength * upperBias * a * edgeGain * fade)
                                    }
                                }
                            }
                            if (highlight > 0f) pixel = over(pixel, 0xffffff, highlight)
                        }
                    }
                }
                val clip = cached?.clip?.get(index) ?: (e / unit + .5f).coerceIn(0f, 1f)
                out[y * width + x] = alpha(pixel, (pixel ushr 24) * clip)
            }
        }
        return out
    }
}
