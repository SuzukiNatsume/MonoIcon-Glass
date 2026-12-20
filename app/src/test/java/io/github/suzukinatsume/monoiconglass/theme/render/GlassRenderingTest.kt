package io.github.suzukinatsume.monoiconglass.theme.render

import org.junit.Assert.*
import org.junit.Test

class GlassRenderingTest {
    private val modes = GlassMode.entries.filterNot { it == GlassMode.AUTO }
    private val side = 96
    private fun mark(color: Int) = requireNotNull(GlassMask.analyze(IntArray(side*side) {
        if (it % side in 32..63 && it / side in 24..71) color else 0
    }, side))

    @Test fun allShapesUseIdenticalRoundedOuterContour() {
        val circle = IntArray(side*side) {
            val x = it % side - 48
            val y = it / side - 48
            if (x*x + y*y < 44*44) -1 else 0
        }
        val inputs = listOf(mark(-1), requireNotNull(GlassMask.contained(circle, side)),
            requireNotNull(GlassMask.contained(IntArray(side*side) { -1 }, side)))
        for (mode in modes) for (w in listOf(96, 192)) {
            val images = inputs.map { GlassTile.render(it, mode, w, side) }
            for (image in images) {
                assertEquals(0, image.first())
                assertEquals(0, image.last())
                assertTrue(image[w/2] ushr 24 > 0)
                assertTrue(image[48*w] ushr 24 > 0)
                for (y in 0..17) for (x in 0..17)
                    assertEquals(images.first()[y*w+x] ushr 24 > 0, image[y*w+x] ushr 24 > 0)
            }
        }
    }

    @Test fun darkAndClearAreDistinctAndKeepLightInk() {
        val source = mark(0xffe83859.toInt())
        val dark = GlassTile.render(source, GlassMode.COLOR_DARK, side, side)
        val middle = 48*side + 48
        val plate = 48*side + 12
        assertEquals(255, dark[plate] ushr 24)
        assertTrue(dark[middle].chroma() > 100)
        for (mode in listOf(GlassMode.LIGHT, GlassMode.DARK)) {
            val clear = GlassTile.render(source, mode, side, side)
            assertTrue(clear[plate] ushr 24 in 1..200)
            assertTrue(clear[middle].y() > 125)
        }
    }

    @Test fun fractionalReductionKeepsThinLinesAndIgnoresTransparentRgb() {
        val line = IntArray(9) { if (it % 3 == 1) -1 else 0x00ff0000 }
        assertArrayEquals(IntArray(4) { 0x55ffffff }, Sampling.reduce(line, 3, 2))
        val white = IntArray(1024 * 1024) { -1 }
        assertTrue(Sampling.reduce(white, 1024, 576).all { it == -1 })
    }

    @Test fun averagingDoesNotIntroduceBlackHalos() {
        val sample = Sampling.half(intArrayOf(-1,0,0,0),1,1).single()
        assertEquals(0x40ffffff, sample)
        val diagonal = Sampling.fit(mark(-1), 193)
        assertTrue(diagonal.coverage.any { it in 1..254 })
        for (i in diagonal.coverage.indices) {
            if (diagonal.coverage[i] > 0) assertEquals(255, diagonal.color[i].y())
        }
    }
}
