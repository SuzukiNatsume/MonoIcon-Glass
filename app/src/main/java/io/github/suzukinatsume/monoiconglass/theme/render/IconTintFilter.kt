package io.github.suzukinatsume.monoiconglass.theme.render

import io.github.suzukinatsume.monoiconglass.config.IconTint
import kotlin.math.abs
import kotlin.math.roundToInt

/** Recolors the rendered material without resampling its silhouette or changing coverage. */
internal class IconTintFilter private constructor(private val colors: IntArray) {
    fun color(pixel: Int): Int = (pixel and -0x1000000) or colors[pixel.y()]

    fun apply(pixels: IntArray) {
        for (i in pixels.indices) {
            val pixel = pixels[i]
            if (pixel ushr 24 != 0) pixels[i] = color(pixel)
        }
    }

    companion object {
        fun create(tint: IconTint?, mode: GlassMode): IconTintFilter? {
            if (tint == null || tint.strength == 0) return null
            val hue = (tint.hue % 360) / 60f
            val x = (255f * (1f - abs(hue % 2f - 1f))).roundToInt()
            val chroma = when (hue.toInt()) {
                0 -> rgb(255, x, 0)
                1 -> rgb(x, 255, 0)
                2 -> rgb(0, 255, x)
                3 -> rgb(0, x, 255)
                4 -> rgb(x, 0, 255)
                else -> rgb(255, 0, x)
            }
            val strength = tint.strength / 100f
            val light = mode == GlassMode.LIGHT
            val shadow = mix(0x000000, chroma, strength * if (light) .08f else .16f)
            val highlight = mix(0xffffff, chroma, strength * if (light) .34f else .54f)
            return IconTintFilter(IntArray(256) { tone -> mix(shadow, highlight, tone / 255f) and 0xffffff })
        }
    }
}
