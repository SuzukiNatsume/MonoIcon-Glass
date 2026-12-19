package io.github.suzukinatsume.monoiconglass.theme.render

import org.junit.Assert.*
import org.junit.Test

class GlassMaskTest {
    @Test fun preservesTranslucentLogos() {
        val pixels = IntArray(100).apply { this[55] = 0x84ffffff.toInt() }
        val original = pixels.copyOf()
        val mask = requireNotNull(GlassMask.analyze(pixels, 10))
        assertEquals(132, mask.coverage[55])
        assertArrayEquals(original, pixels)
    }

    @Test fun separatesSameBrightnessColorsByChannel() {
        val pixels = IntArray(100) { 0xffff0000.toInt() }
        for (i in 43..46) pixels[i] = 0xff00ff00.toInt()
        val mask = requireNotNull(GlassMask.analyze(pixels, 10))
        assertEquals(0, mask.coverage[0])
        assertEquals(255, mask.coverage[45])
    }

    @Test fun rejectsBlankTiles() {
        assertNull(GlassMask.analyze(IntArray(100), 10))
        assertNull(GlassMask.analyze(IntArray(100) { -1 }, 10))
    }

    @Test fun onlyAutomaticModeFollowsNightSetting() {
        assertEquals(GlassMode.LIGHT, GlassMode.AUTO.resolve(false))
        assertEquals(GlassMode.DARK, GlassMode.AUTO.resolve(true))
        assertEquals(GlassMode.LIGHT, GlassMode.LIGHT.resolve(true))
        assertEquals(GlassMode.DARK, GlassMode.DARK.resolve(false))
    }
}
