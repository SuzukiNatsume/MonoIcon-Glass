package io.github.suzukinatsume.monoiconglass.theme.render

import io.github.suzukinatsume.monoiconglass.config.IconTint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IconTintFilterTest {
    @Test
    fun zeroStrengthKeepsTheOriginalClearRender() {
        assertNull(IconTintFilter.create(IconTint(90, 0), GlassMode.LIGHT))
        assertEquals(IconTint(90, 0).renderKey, IconTint(180, 0).renderKey)
        assertEquals(IconTint(0, 50).renderKey, IconTint(360, 50).renderKey)
    }

    @Test
    fun tintPreservesCoverageAndToneOrderAcrossBothBases() {
        val source = intArrayOf(0, 0x26101010, 0x76808080, 0xe0fafafa.toInt())
        val tint = IconTint(210, 100)
        val light = source.copyOf().also { checkNotNull(IconTintFilter.create(tint, GlassMode.LIGHT)).apply(it) }
        val dark = source.copyOf().also { checkNotNull(IconTintFilter.create(tint, GlassMode.DARK)).apply(it) }
        for (pixels in listOf(light, dark)) {
            assertEquals(0, pixels[0])
            assertEquals(source.map { it ushr 24 }, pixels.map { it ushr 24 })
            assertTrue(pixels[1].y() < pixels[2].y() && pixels[2].y() < pixels[3].y())
            assertTrue(pixels[3].b() > pixels[3].r())
        }
        assertNotEquals(light[3], dark[3])
    }
}
