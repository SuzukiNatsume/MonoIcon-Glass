package io.github.suzukinatsume.monoiconglass.theme.render

import org.junit.Assert.assertEquals
import org.junit.Test

class ArtworkKindTest {
    @Test fun identicalGeometryWithDifferentLayerStructure() {
        fun kind(bg: Int, ink: Int) = requireNotNull(GlassMask.analyze(IntArray(10000) {
            if (it % 100 in 30..69 && it / 100 in 30..69) ink else bg
        }, 100)).kind
        assertEquals(ArtworkKind.SILHOUETTE, kind(0, -1))
        assertEquals(ArtworkKind.DARK_INK, kind(-1, 0xff000000.toInt()))
        assertEquals(ArtworkKind.DARK_TILE, kind(0xff101010.toInt(), -1))
        assertEquals(ArtworkKind.MULTICOLOR, kind(-1, 0xff0066cc.toInt()))
        for (bg in listOf(0xffdd0022, 0xff22bb33, 0xff0033dd)) {
            assertEquals(ArtworkKind.COLOR_BACKPLATE, kind(bg.toInt(), -1))
        }
    }

    @Test fun embeddedLightDetailStaysDistinctFromAllHues() {
        for (ink in listOf(0xffe51a39, 0xff00b652, 0xff2270ff, 0xffffda00)) {
            val mask = requireNotNull(GlassMask.analyze(IntArray(10000) {
                val radius = maxOf(kotlin.math.abs(it%100-50), kotlin.math.abs(it/100-50))
                when {
                    radius < 9 -> -1
                    radius < 31 -> ink.toInt()
                    else -> 0
                }
            },100))
            assertEquals(true, mask.hasWhiteDetail)
            for (mode in listOf(GlassMode.DARK, GlassMode.LIGHT)) {
                val output = GlassTile.render(mask,mode,100,100)
                fun composited(pixel: Int) = mix(0x304255, pixel, (pixel ushr 24)/255f).y()
                org.junit.Assert.assertTrue(composited(output[5050]) - composited(output[5030]) > 30)
            }
        }
    }
}
