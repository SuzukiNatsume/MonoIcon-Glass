package io.github.suzukinatsume.monoiconglass.theme.render

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class RenderingInvariantsTest {
    @Test fun independentOfSourceResolutionHueShapeAndAlpha() {
        val colors = listOf(0x050505, 0xffffff, 0x991111, 0x19552b, 0x102088, 0xffcc22, 0x702e99, 0x929292)
        for (n in listOf(48, 97, 192)) for (shape in 0..2) for (alpha in listOf(120, 255)) {
            val masks = colors.map { color ->
                val pixels = IntArray(n * n) { i ->
                    val x = abs((i % n + .5f)/n - .5f)
                    val y = abs((i / n + .5f)/n - .5f)
                    val inside = when (shape) {
                        0 -> x*x + y*y < .16f
                        1 -> x + y < .47f
                        else -> x < .42f && y < .16f
                    }
                    if (inside) (alpha shl 24) or color else 0
                }
                requireNotNull(GlassMask.analyze(pixels,n)).framed(GlassMode.COLOR_DARK)
            }
            for (mask in masks) {
                assertArrayEquals(masks.first().coverage, mask.coverage)
                for (mode in GlassMode.entries.filterNot { it == GlassMode.AUTO }) {
                    val image = GlassTile.render(mask,mode,64,64)
                    val center = image[32*64 + 32]
                    val edge = image[32*64 + 3]
                    val delta = maxOf(abs(center.r()-edge.r()),abs(center.g()-edge.g()),abs(center.b()-edge.b()))
                    assertEquals(0, image.first())
                    assertTrue("mode=$mode size=$n alpha=$alpha shape=$shape color=${center.toUInt().toString(16)}",
                        delta > 24 || abs((center ushr 24)-(edge ushr 24)) > 28)
                }
            }
        }
    }
}
