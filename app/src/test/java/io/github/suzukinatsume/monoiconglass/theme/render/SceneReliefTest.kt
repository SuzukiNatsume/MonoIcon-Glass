package io.github.suzukinatsume.monoiconglass.theme.render

import org.junit.Assert.*
import org.junit.Test

class SceneReliefTest {
    private val n = 384
    private val glyph = IntArray(n * n) { i ->
        if (i % n in 112..272 && i / n in 80..270) rgb(245, 35, 43) else 0
    }

    @Test fun plainBackingKeepsExistingRoute() {
        val mask = requireNotNull(GlassMask.analyze(glyph, n, IntArray(n * n) { -1 }))
        assertFalse(mask.relief)
    }

    @Test fun structuredBackingRetainsDepthInBatchWithoutUsingLegacyShader() {
        val backing = IntArray(n * n) { i ->
            if (i % n % 96 in 36..59 || i / n % 96 in 36..59) -1 else rgb(228, 242, 251)
        }
        val mask = requireNotNull(GlassMask.analyze(glyph, n, backing))
        assertTrue(mask.relief)
        assertTrue(mask.field[16 * n + 16].r() > mask.field[16 * n + 48].r())
        for (mode in listOf(GlassMode.COLOR_DARK, GlassMode.DARK, GlassMode.LIGHT)) {
            val source = mask.framed(mode)
            assertArrayEquals(mask.field, source.field)
            val expected = GlassTile.render(source, mode, n, n)
            val batch = GlassTile.Batch(mode).apply { accelerate = { error("Unexpected GPU dispatch") } }
            GlassTile.withScratch(batch) {
                assertArrayEquals(expected, GlassTile.render(source, mode, n, n))
            }
        }
    }
}
