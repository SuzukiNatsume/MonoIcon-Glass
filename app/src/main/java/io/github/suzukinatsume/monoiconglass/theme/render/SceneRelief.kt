package io.github.suzukinatsume.monoiconglass.theme.render

import kotlin.math.*

/** Low-contrast illustrated backgrounds, analyzed at the drawable sampling resolution. */
internal object SceneRelief {
    private const val n = 384

    fun prepare(
        mask: GlassMask,
        raw: IntArray,
        pixels: IntArray,
        background: IntArray?,
    ): GlassMask {
        if (
            mask.size != n ||
                mask.darkField ||
                mask.fullBleed ||
                (mask.sparseSource && background == null) ||
                !detect(background ?: raw)
        )
            return mask
        val coverage = if (background != null) mask.coverage else matte(pixels, mask.coverage)
        val tones = levels(background ?: pixels, background == null)
        val field =
            if (background != null) tones
            else
                planes(pixels, tones).also { p ->
                    if (p !== tones)
                        for (j in p.indices) {
                            // Do not project reconstructed seams through translucent foreground
                            // artwork.
                            val a = coverage[j] / 255f
                            p[j] = mix(p[j], tones[j], a * a)
                        }
                }
        return mask.copy(
            relief = true,
            retainField = true,
            sparseSource = true,
            lightField = true,
            brightField = true,
            field = field,
            coverage = coverage,
        )
    }

    private fun detect(src: IntArray): Boolean {
        val side = 64
        val grid =
            IntArray(side * side) { i ->
                val c = src[((i / side * 2 + 1) * n / 128) * n + (i % side * 2 + 1) * n / 128]
                when {
                    c ushr 24 < 245 -> 0
                    c.y() >= 251 && c.chroma() <= 5 -> 1
                    c.y() in 207..249 && c.chroma() in 9..85 -> 2
                    else -> 0
                }
            }
        val white = grid.count { it == 1 }
        val pastel = grid.count { it == 2 }
        val steps = intArrayOf(1, 64)
        var runs = 0
        var zones = 0
        for (y in 3..60) for (x in 3..60) {
            val i = y * 64 + x
            if (grid[i] == 0) continue
            for (step in steps) if (
                grid[i - step * 3] == 3 - grid[i] && grid[i + step * 3] == 3 - grid[i]
            ) {
                runs++
                zones = zones or (1 shl (y / 16 * 4 + x / 16))
            }
        }
        val ok =
            white + pastel > 2200 &&
                white > 400 &&
                pastel > 180 &&
                runs >= 12 &&
                zones.countOneBits() >= 3
        return ok
    }

    // Pack depth, directional relief and tint into RGB for the regular field sampler.
    private fun levels(src: IntArray, flat: Boolean): IntArray {
        val w = n + 1
        val area = IntArray(w * w)
        for (y in 1..n) for (x in 1..n) {
            val j = y * w + x
            area[j] =
                area[j - 1] + area[j - w] - area[j - w - 1] +
                    if (src[(y - 1) * n + x - 1].chroma() > 90) 1 else 0
        }
        fun proximity(i: Int): Float {
            if (!flat) return 0f
            val x = i % n
            val y = i / n
            val r = n / 10
            val l = maxOf(0, x - r)
            val right = minOf(n, x + r)
            val u = maxOf(0, y - r) * w
            val b = minOf(n, y + r) * w
            return ((area[b + right] + area[u + l] - area[b + l] - area[u + right]) /
                    (r * r * .88f))
                .coerceIn(0f, 1f)
        }
        fun signal(c: Int) = 255 - c.y() + c.chroma() * .30f
        val hist =
            src.filter { it.y() > 204 && it.chroma() < 90 && signal(it) > 3 }
                .map { signal(it) }
                .sorted()
        if (hist.isEmpty()) return IntArray(src.size) { rgb(128, 128, 128) }
        val mid = hist[hist.size / 2].coerceIn(6f, 22f)
        val high = hist[hist.size * 9 / 10].coerceAtLeast(mid + 4)
        val weight =
            FloatArray(src.size) { i ->
                val s = signal(src[i])
                val t = ((s - 1f) / (mid - 1f)).coerceIn(0f, 1f)
                val a = .72f * t * (2 - t) + .28f * ((s - mid) / (high - mid)).coerceIn(0f, 1f)
                a + (.52f - a) * proximity(i)
            }
        return IntArray(src.size) { i ->
            val x = i % n
            val y = i / n
            fun avg(dx: Int, dy: Int): Float {
                var sum = 0f
                for (j in -2..2) for (k in -2..2) sum +=
                    weight[(y + j + dy).coerceIn(0, n - 1) * n + (x + k + dx).coerceIn(0, n - 1)]
                return sum / 25f
            }
            val edge = avg(3, 3) - avg(-3, -3)
            val a = avg(0, 0)
            val c = src[i]
            rgb(
                (255 * a).toInt(),
                (128 + edge * 120).toInt(),
                (128 + (c.b() - c.r()) * (1 - proximity(i))).toInt(),
            )
        }
    }

    // Repair only narrow seams bracketed by foreground on opposite sides.
    private fun matte(raw: IntArray, base: IntArray): IntArray {
        val evidence =
            IntArray(raw.size) { i ->
                val c = raw[i]
                val density = maxOf(c.chroma(), (228 - c.y()) * 2)
                minOf(base[i], ((density - 65) * 255 / 100).coerceIn(0, 255))
            }
        val repaired = evidence.copyOf()
        for (y in 2 until n - 2) for (x in 2 until n - 2) {
            val i = y * n + x
            if (evidence[i] < 250 && raw[i].y() < 183) {
                val across =
                    maxOf(
                        minOf(evidence[i - 1], evidence[i + 1]),
                        minOf(evidence[i - n], evidence[i + n]),
                        minOf(evidence[i - n - 1], evidence[i + n + 1]),
                        minOf(evidence[i - n + 1], evidence[i + n - 1]),
                    )
                repaired[i] = maxOf(evidence[i], across)
            }
        }
        return IntArray(raw.size) { i ->
            if (i < n + 1 || i >= raw.size - n - 1) repaired[i]
            else
                (repaired[i] * 8 +
                    repaired[i - 1] +
                    repaired[i + 1] +
                    repaired[i - n] +
                    repaired[i + n] +
                    6) / 12
        }
    }

    // Require sustained, aligned changes on both axes before fitting independent planes.
    // A low percentile rejects soft shadows baked into the source.
    private fun planes(src: IntArray, tones: IntArray): IntArray {
        fun signal(c: Int) = 255 - c.y() + c.chroma() * .3f
        fun boundaries(stride: Int, across: Int): List<Int> {
            val score = IntArray(n)
            for (x in 2 until n - 2) {
                var up = 0
                var down = 0
                for (y in 0 until n) {
                    val i = x * stride + y * across
                    val a = signal(src[i - stride])
                    val b = signal(src[i])
                    if (maxOf(a, b) > 45) continue
                    if (b - a > 3) up++ else if (a - b > 3) down++
                }
                score[x] = maxOf(up, down)
            }
            val edges =
                (2 until n - 2).filter {
                    score[it] > n / 8 && score[it] > score[it - 1] && score[it] >= score[it + 1]
                }
            return listOf(0) + edges + n
        }
        val xs = boundaries(1, n)
        val ys = boundaries(n, 1)
        if (xs.size < 4 || ys.size < 4) return tones
        val dst = tones.copyOf()
        for ((l, r) in xs.zipWithNext()) for ((t, b) in ys.zipWithNext()) {
            val samples = mutableListOf<Int>()
            for (y in t + 2 until b - 2) for (x in l + 2 until r - 2) {
                val i = y * n + x
                if (signal(src[i]) < 48) samples.add(i)
            }
            if (samples.size < 40) continue
            samples.sortBy { signal(src[it]) }
            val c = tones[samples[samples.size / 5]]
            for (y in t until b) for (x in l until r) dst[y * n + x] = c
        }
        return IntArray(n * n) { i ->
            val x = i % n
            val y = i / n
            fun avg(d: Int): Float {
                var sum = 0
                for (j in -2..2) for (k in -2..2) sum +=
                    dst[(y + j + d).coerceIn(0, n - 1) * n + (x + k + d).coerceIn(0, n - 1)].r()
                return sum / 25f
            }
            rgb(avg(0).toInt(), (128 + (avg(3) - avg(-3)) * .47f).toInt(), dst[i].b())
        }
    }

    // Three box passes approximate a Gaussian; only the cast shadow is blurred.
    fun penumbra(weights: IntArray, n: Int): FloatArray {
        val radius = max(1, (n / 85f).roundToInt())
        val scale = 1f / (2 * radius + 1)
        val a = FloatArray(weights.size) { weights[it] / 255f }
        val b = FloatArray(a.size)
        fun pass(src: FloatArray, dst: FloatArray, stride: Int, step: Int) {
            for (line in 0 until n) {
                val start = line * step
                var sum = 0f
                for (j in 0 until radius) sum += src[start + j * stride]
                for (j in 0 until n) {
                    if (j + radius < n) sum += src[start + (j + radius) * stride]
                    if (j > radius) sum -= src[start + (j - radius - 1) * stride]
                    dst[start + j * stride] = (sum * scale).coerceIn(0f, 1f)
                }
            }
        }
        repeat(3) {
            pass(a, b, 1, n)
            pass(b, a, n, 1)
        }
        return a
    }
}
