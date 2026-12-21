package io.github.suzukinatsume.monoiconglass.theme.render

import org.junit.Assert.*
import org.junit.Test

class LegacyPlateTest {
    private val n = 120

    private fun plate(inset: Int, pixel: (Int, Int) -> Int) = IntArray(n*n) {
        val x = it % n
        val y = it / n
        if (x in inset until n-inset && y in inset until n-inset) pixel(x,y) else 0
    }

    @Test fun ignoresExistingEdgeToEdgeAndThinRimIcons() {
        for (inset in listOf(0, 3, 5)) {
            val pixels = plate(inset) { x,y -> if (x in 30..80 && y in 30..80) -1 else rgb(0,80,190) }
            assertNull(LegacyPlate.inset(pixels, n))
        }
    }

    @Test fun recoversTranslucentInkAcrossGradient() {
        val pixels = plate(9) { x,y ->
            val bg = rgb(5, 165-y, 230)
            val c = if (x in 35..85 && y in 30..90 && x !in 55..60) mix(bg, -1, .72f) else bg
            (c and 0xffffff) or (235 shl 24)
        }
        val mask = requireNotNull(LegacyPlate.inset(pixels,n))
        assertTrue(mask.coverage[70*n+45] > 160)
        assertEquals(0,mask.coverage[70*n+57])
        assertEquals(0,mask.coverage[70*n+8])
    }

    @Test fun keepsNeutralGridBeneathColoredHeader() {
        val pixels = plate(10) { x,y ->
            if (y < 30) rgb(150,230,0) else if (x%14 == 0) rgb(95,95,95) else rgb(220,220,220)
        }
        val mask = requireNotNull(LegacyPlate.inset(pixels,n))
        assertTrue(mask.fullBleed)
        assertTrue(mask.coverage.all { it == 255 })
    }

    @Test fun removesNeutralBevelAndPreservesHole() {
        val pixels = plate(14) { x,y ->
            val dist = (x-60)*(x-60) + (y-60)*(y-60)
            if (dist in 350..1100) rgb(4,90,180) else rgb(242,240,240)
        }
        val mask = requireNotNull(LegacyPlate.inset(pixels,n))
        assertEquals(0, mask.coverage[60*n+60])
        assertTrue(mask.coverage[60*n+86] > 180)
        assertEquals(0, mask.coverage[60*n+109])
    }

    @Test fun preservesLayerSeamButIgnoresFloatingArtwork() {
        val bg = IntArray(n*n) { rgb(88,90,75) }
        val fg = IntArray(n*n) { if (it%n >= 60) rgb(143,155,135) else 0 }
        val mask = requireNotNull(LegacyPlate.splitLayer(fg,bg,n))
        assertTrue(mask.fullBleed)
        assertEquals(bg[0],mask.color[0])
        assertEquals(fg[90],mask.color[90])
        assertNull(LegacyPlate.splitLayer(plate(10) { _,_ -> -1 },bg,n))
    }
}
