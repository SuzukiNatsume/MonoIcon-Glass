package io.github.suzukinatsume.monoiconglass.theme.render

import kotlin.math.pow
import kotlin.math.roundToInt

/** Linear-light exposure shared across a mark. Ignore near-transparent fringe pixels. */
internal object Exposure {
    private val linear = FloatArray(256) {
        val x = it / 255f
        if (x <= .04045f) x / 12.92f else ((x + .055f) / 1.055f).pow(2.4f)
    }

    fun luminance(pixel: Int) =
        .2126f * linear[pixel.r()] + .7152f * linear[pixel.g()] + .0722f * linear[pixel.b()]

    fun forGraphite(colors: IntArray, coverage: IntArray): IntArray {
        val bins = IntArray(512)
        var total = 0L
        for (i in colors.indices) {
            val weight = coverage[i]
            if (weight < 32) continue
            bins[(luminance(colors[i]) * bins.lastIndex).roundToInt()] += weight
            total += weight
        }
        if (total == 0L) return colors
        var cumulative = 0L
        val anchor = bins.indices.first { cumulative += bins[it]; cumulative * 5 >= total * 4 }
        val reference = anchor.toFloat() / bins.lastIndex
        // Expose the 80th percentile to a 3:1 contrast ratio against the brightest plate stop.
        val target = 3f * (luminance(0x212122) + .05f) - .05f
        if (reference >= target || reference == 0f) return colors
        val gain = (target / reference).coerceAtMost(6f)
        fun encode(value: Float): Int {
            val index = linear.binarySearch(value)
            return if (index >= 0) index else (-index - 1).coerceAtMost(255)
        }
        return IntArray(colors.size) { i ->
            val c = colors[i]
            if (coverage[i] == 0) c else {
                val y = luminance(c)
                val peak = linear[maxOf(c.r(),c.g(),c.b())]
                // Rescale RGB together. At the gamut boundary, compress chroma toward
                // the new luminance rather than independently clipping channels.
                val goal = if (y <= reference) y * gain else
                    y + reference * (gain - 1f) * (1f - y) / (1f - reference)
                val scale = if (y > 0f) goal / y else 1f
                val chroma = if (peak * scale > 1f && peak > y) (1f-goal)/(peak-y) else scale
                fun channel(v: Int) = encode((goal + (linear[v]-y)*chroma).coerceIn(0f,1f))
                rgb(channel(c.r()), channel(c.g()), channel(c.b()))
            }
        }
    }
}
