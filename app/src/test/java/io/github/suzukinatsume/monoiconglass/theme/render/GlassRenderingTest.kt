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

    @Test fun rimFollowsCurvesAndRejectsFlatCoverage() {
        val n = 272
        val mask = IntArray(n*n) {
            val x = it % n - 136
            val y = it / n - 136
            if (x*x + y*y <= 10000) 255 else 0
        }
        val rim = GlassTile.Rim(mask, n)
        for ((x, y) in listOf(100 to 0, 0 to 100, 0 to -100, 60 to 80, -80 to -60)) {
            assertTrue(rim.light(136+x, 136+y) in .62f..1f)
            assertEquals(0f, rim.light(136+x*9/10, 136+y*9/10), 0f)
        }
        val flat = GlassTile.Rim(IntArray(n*n) { 128 }, n)
        assertEquals(0f, flat.light(0, 0), 0f)
    }

    @Test fun fringeSamplingRequiresSolidInterior() {
        val n = 272
        val edge = 136*n + 100
        val solid = GlassTile.Rim(IntArray(n*n) { if (it%n >= 100) 255 else 0 }, n)
        assertTrue(solid.interiorIndex(100, 136) in edge+1..edge+4)
        val line = GlassTile.Rim(IntArray(n*n) { if (it%n in 100..101) 255 else 0 }, n)
        assertEquals(edge, line.interiorIndex(100, 136))
    }

    @Test fun flatGradientDoesNotTriggerShadowRecovery() {
        val ramp = IntArray(side*side) { it % side }
        assertEquals(0f, GlassTile.shadowTexture(ramp, side, 1), 0f)
    }

    @Test fun darkFieldKeepsSoftFoldsWithoutLightingFlatBackground() {
        val base = mark(-1).copy(darkField = true, fullBleed = false,
            color = IntArray(side*side) { rgb(5, 5, 5) })
        val folds = base.copy(coverage = IntArray(side*side) {
            if (it % side in 47..49) 48 else 0
        })
        for (mode in listOf(GlassMode.LIGHT, GlassMode.DARK)) {
            val image = GlassTile.render(folds, mode, side, side)
            val blank = GlassTile.render(base.copy(coverage = IntArray(side*side)), mode, side, side)
            val center = 48*side + 48
            val onBlack = { pixel: Int -> pixel.y() * (pixel ushr 24) / 255 }
            assertTrue(onBlack(image[center]) > onBlack(blank[center]) + 20)
            assertEquals(blank[center-24], image[center-24])
        }
    }

    @Test fun parallelScratchPreservesEveryPixelAcrossIconsAndSizes() {
        val inputs = listOf(mark(-1), mark(0xff348fe2.toInt()).copy(
            coverage = IntArray(side * side) { if (it % side < 45) 170 else 0 }))
        val sizes = listOf(96, 96, 136, 96)
        fun render(index: Int) = GlassTile.render(inputs[index % 2],
            if (index == 0) GlassMode.LIGHT else GlassMode.DARK, sizes[index], sizes[index])
        val expected = sizes.indices.map(::render)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
        try {
            val futures = List(4) { worker ->
                pool.submit {
                    GlassTile.withScratch {
                        val results = sizes.indices.map { (it + worker) % sizes.size }.associateWith(::render)
                        results.forEach { (index, pixels) -> assertArrayEquals(expected[index], pixels) }
                    }
                }
            }
            futures.forEach { it.get() }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test fun cachedPlateAndDeclinedAccelerationMatchReference() {
        for (mode in modes) {
            val batch = GlassTile.Batch(mode, side * 2)
            var calls = 0
            batch.accelerate = { calls++; null }
            for (sample in listOf(mark(-1), mark(0xff26789f.toInt()))) {
                val expected = GlassTile.render(sample, mode, side, side)
                GlassTile.withScratch(batch) {
                    assertArrayEquals(expected, GlassTile.render(sample, mode, side, side))
                    GlassTile.render(sample, mode, side, side + 1)
                    GlassTile.render(sample, mode, side + 1, side + 1)
                }
            }
            assertEquals(2, calls)
        }
    }

    @Test fun batchIsNotUsedForADifferentModeOrAfterCleanup() {
        val source = mark(-1)
        val batch = GlassTile.Batch(GlassMode.DARK, side * 2)
        val pixels = IntArray(side * side) { 123 }
        batch.accelerate = { pixels }
        GlassTile.withScratch(batch) {
            assertSame(pixels, GlassTile.render(source, GlassMode.DARK, side, side))
            assertNotSame(pixels, GlassTile.render(source, GlassMode.LIGHT, side, side))
        }
        assertNotSame(pixels, GlassTile.render(source, GlassMode.DARK, side, side))
    }
}
