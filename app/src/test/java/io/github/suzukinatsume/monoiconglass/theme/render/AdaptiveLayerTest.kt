package io.github.suzukinatsume.monoiconglass.theme.render

import org.junit.Assert.*
import org.junit.Test

class AdaptiveLayerTest {
    private val n = 100

    @Test fun opaqueForegroundIgnoresUnrelatedBacking() {
        val pixels = IntArray(n*n) { if (it % n in 25..74 && it / n in 25..74) 0xffde1010.toInt() else -1 }
        val backing = IntArray(n*n) { 0xff0033ff.toInt() }
        val mask = requireNotNull(GlassMask.analyze(pixels, n, backing))
        assertEquals(0, mask.coverage[1010])
        assertEquals(255, mask.coverage[5050])
        assertFalse(mask.coloredField)
    }

    @Test fun transparentBorderAndDarkArtworkRemainLegible() {
        val pixels = IntArray(n*n) { if (it % n in 6..93 && it / n in 6..93) 0xff072860.toInt() else 0 }
        val mask = requireNotNull(GlassMask.analyze(pixels, n, IntArray(n*n) { -1 })).framed(GlassMode.COLOR_DARK)
        assertEquals(0, mask.coverage[5007])
        assertEquals(255, mask.coverage[5050])
        assertTrue(mask.color[5050].b() > pixels[5050].b())
        for (mode in listOf(GlassMode.LIGHT, GlassMode.DARK)) {
            val output = GlassTile.render(mask, mode, n, n)
            assertTrue((output[5050] ushr 24) > (output[5004] ushr 24) + 50)
        }
    }
}
