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

    private fun edge(x: Float, y: Float): Float {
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

    private fun plate(mode: GlassMode, t: Float, distance: Float, vertical: Float): Int {
        val opaque = mode == GlassMode.COLOR_DARK
        val base = when (mode) {
            GlassMode.COLOR_DARK -> mix(0x212122, 0x0c0c0d, t)
            GlassMode.LIGHT -> 0x2894dfff
            else -> 0x92000f1c.toInt()
        }
        if (distance > 6f) return base
        val line = (1.55f - distance).coerceIn(0f, 1f)
        val glow = (1 - distance / 6f).coerceIn(0f, 1f)
        val strength = if (opaque) {
            (.47f - .17f * t) * line * vertical + .10f * glow * glow * vertical
        } else {
            val peak = if (mode == GlassMode.LIGHT) .23f else .18f
            (.065f + (peak - .065f) * vertical) * line + .14f * vertical * glow * glow
        }
        return over(base, if (opaque) 0xffffff else 0xc0eaff, strength)
    }

    fun render(source: GlassMask, mode: GlassMode, width: Int, height: Int): IntArray {
        require(mode != GlassMode.AUTO)
        // Bound temporary memory for exceptionally large OEM theme assets.
        if (width.toLong() * height > 420_000 || max(width, height) > 1280) {
            return raster(Sampling.fit(source, min(width, height)), mode, width, height)
        }
        val hi = Sampling.fit(source, 2 * min(width, height))
        return Sampling.half(raster(hi, mode, width * 2, height * 2), width, height)
    }

    private fun raster(source: GlassMask, mode: GlassMode, width: Int, height: Int): IntArray {
        val n = source.size
        val d = min(width, height)
        val unit = 136f / d
        val out = IntArray(width * height)
        val opaque = mode == GlassMode.COLOR_DARK
        val shift = max(1, n / 68)
        val step = max(1, n / 136)
        val weights = source.coverage
        fun at(x: Int, y: Int) = if (x in 0 until n && y in 0 until n) weights[y * n + x] else 0
        for (y in 0 until height) {
            val dy = (min(y, height - 1 - y) + .5f) * unit
            val t = (y + .5f) / height
            val sy = y - (height - d) / 2
            for (x in 0 until width) {
                val dx = (min(x, width - 1 - x) + .5f) * unit
                val e = edge(dx, dy)
                if (e < -unit * .5f) continue
                val vertical = ((dx - dy) / 30f + .5f).coerceIn(0f, 1f)
                var pixel = plate(mode, t, e, vertical)
                val sx = x - (width - d) / 2
                if (sx in 0 until n && sy in 0 until n) {
                    val i = sy * n + sx
                    val c = source.color[i]
                    if (opaque && source.retainField) {
                        pixel = mix(pixel, source.field[i], .58f + .04f * (1f - t))
                    } else if (opaque && source.darkField && e > 1) {
                        pixel = mix(pixel, c, (c ushr 24) / 255f)
                    }
                    val a = if (opaque && source.darkField) 0f else weights[i] / 255f
                    val shadow = (at(sx, sy - shift) + at(sx - shift, sy - shift) +
                        at(sx + shift, sy - shift) + at(sx, sy - shift * 2)) / 1020f
                    if (shadow > 0 && a < 1 && !(opaque && source.darkField)) {
                        val shade = if (opaque && source.coloredField) source.field[i] else 0
                        pixel = over(pixel, shade, shadow * (if (opaque) .11f else .43f) * (1 - a))
                    }
                    if (a > 0f) {
                        val above = at(sx, sy - step)
                        val below = at(sx, sy + step)
                        val bevel = (1f - min(above, below) / 255f) * a
                        if (opaque) {
                            val ink = when {
                                source.fullBleed -> c
                                source.retainField -> mix(c, 0, .10f)
                                source.coloredField -> {
                                    val base = source.field[i]
                                    // A hue-independent exposure curve preserves brand colors.
                                    val luminance = base.y() / 255f
                                    val gain = (1f + .55f * (.57f - luminance)) *
                                        (1f - .21f * t * t) * (.93f + .19f * c.y() / 255f)
                                    val lift = (1f - luminance) * .53f
                                    fun channel(value: Int): Int =
                                        ((value + lift * value * (1f - value / 255f)) * gain).roundToInt()
                                    rgb(channel(base.r()), channel(base.g()), channel(base.b()))
                                }
                                source.kind == ArtworkKind.DARK_INK && c.chroma() < 44 ->
                                    mix(0xffffff, 0xc7c7ca, t * t)
                                source.kind == ArtworkKind.SILHOUETTE && c.chroma() < 44 ->
                                    mix(0xffffff, 0xd8dce1, t * t)
                                else -> c
                            }
                            val highlight = if (source.continuousTone) .05f else .22f
                            pixel = over(pixel, mix(ink, 0xffffff, bevel * highlight), a)
                        } else {
                            val light = mode == GlassMode.LIGHT
                            val luma = when (source.kind) {
                                ArtworkKind.FULL_BLEED -> .20f + .8f * c.y() / 255f
                                ArtworkKind.COLOR_BACKPLATE -> ((c.y() - 130f) / 119f).coerceIn(.40f, 1f)
                                ArtworkKind.DARK_TILE, ArtworkKind.ILLUSTRATION -> c.y() / 255f
                                ArtworkKind.DARK_INK -> if (c.chroma() < 45) 1f - c.y() / 255f else c.y() / 255f
                                ArtworkKind.SILHOUETTE -> 1f
                                ArtworkKind.MULTICOLOR -> if (source.hasWhiteDetail) {
                                    // Separate the white core from colored enamel, independent of hue.
                                    val saturation = c.chroma() / 255f
                                    (c.y() / 255f) * (1f - .55f * saturation)
                                } else (c.y() * source.toneScale / 255f).coerceAtMost(1f)
                            }
                            // Preserve tonal ordering while raising the contrast floor of dark logos.
                            val density = when {
                                source.continuousTone -> luma
                                source.hasWhiteDetail && source.kind == ArtworkKind.MULTICOLOR -> .29f + .71f * luma
                                source.multicolor -> .25f + .75f * sqrt(luma)
                                else -> .12f + .88f * luma
                            }
                            val ink = if (light) mix(0xf9ffff, 0xe0eef6, t * t)
                                else mix(0xceffff, 0xacebf4, t * t)
                            val opacity = if (light) .98f - .19f * t * t else .94f - .26f * t * t
                            pixel = over(pixel, ink, a * density * opacity)
                            val relief = !source.multicolor || source.coloredField || source.invertDark
                            if (relief && !source.continuousTone) {
                                val lower = (1f - at(sx, sy + 3 * step) / 255f) * a
                                pixel = over(pixel, 0x16283a, lower * .10f)
                                pixel = over(pixel, 0xffffff, bevel * .96f)
                            }
                        }
                    }
                }
                val clip = (e / unit + .5f).coerceIn(0f, 1f)
                out[y * width + x] = alpha(pixel, (pixel ushr 24) * clip)
            }
        }
        return out
    }
}
