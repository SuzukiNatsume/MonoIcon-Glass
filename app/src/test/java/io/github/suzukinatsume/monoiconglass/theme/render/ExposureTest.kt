package io.github.suzukinatsume.monoiconglass.theme.render

import org.junit.Assert.*
import org.junit.Test

class ExposureTest {
    @Test fun liftIsMonotoneAcrossChannelPermutations() {
        for (channel in listOf(0,8,16)) {
            val colors = IntArray(256) { it shl channel }
            val coverage = IntArray(256) { if (it < 80) 255 else 40 }
            val output = Exposure.forGraphite(colors,coverage)
            val levels = output.map(Exposure::luminance)
            assertTrue(levels.zipWithNext().all { (a,b) -> b + .004f >= a })
            assertTrue(levels[64] > Exposure.luminance(colors[64]))
        }
    }
    @Test fun leavesBrightPalettesAlone() {
        val colors = intArrayOf(0xffff00,0xffffff,0x888888)
        assertArrayEquals(colors, Exposure.forGraphite(colors,IntArray(3){255}))
    }
}
