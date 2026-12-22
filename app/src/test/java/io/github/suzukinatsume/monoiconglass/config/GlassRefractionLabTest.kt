package io.github.suzukinatsume.monoiconglass.config

import io.github.suzukinatsume.monoiconglass.config.GlassRefractionLab.Profile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test

class GlassRefractionLabTest {
    @Test
    fun iosKeepsItsOpticsAndUsesTheReceivingScenesNativeSliderBaseline() {
        val native = FloatArray(42).apply {
            this[11] = .7f
            this[12] = .3f
            this[13] = .2f
            this[14] = .19f
            this[16] = .41f
        }
        val aligned = FloatArray(42).apply { this[18] = .43f }
        val snapshot = GlassRefractionLab.Snapshot(Profile.IOS_27)
        val tuned = snapshot.applyTo(aligned, 3f, native)
        assertEquals(16.5f * 3f, tuned[19], .001f)
        assertEquals(1f, tuned[28], .001f)
        assertEquals(1.03f, tuned[29], .001f)
        assertEquals(.70f, tuned[30], .001f)
        assertEquals(1f, tuned[31] * .85f, .001f)
        assertEquals(2.20f, tuned[32], .001f)
        assertEquals(100, snapshot.glassBlurPercent)
        for (slot in listOf(11, 12, 13, 14, 16)) assertEquals(native[slot], tuned[slot], 0f)
        assertEquals(aligned[18], tuned[18], 0f)
    }

    @Test
    fun stockKeepsTheResolvedRomProfileAndManualUsesPersistedValues() {
        val base = FloatArray(42) { it / 42f }
        val stock = GlassRefractionLab.Snapshot(Profile.HYPEROS_4)
        assertSame(base, stock.applyTo(base, 3f))
        assertEquals(100, stock.glassBlurPercent)

        val manual = GlassRefractionLab.Snapshot(Profile.MANUAL, mapOf("refract_uv_scale" to 125,
            "shape_edge_dp" to 200, "glass_blur_percent" to 75))
        assertFalse(manual.supportsPanelAdjustments)
        val tuned = manual.applyTo(base, 2.5f)
        assertEquals(1.25f, tuned[31] * .85f, .001f)
        assertEquals(50f, tuned[19], .001f)
        assertEquals(75, manual.glassBlurPercent)
    }

    @Test
    fun migratesTheLegacySwitchAndHonorsAnExplicitSelection() {
        assertEquals(Profile.IOS_27, Profile.fromStored(null, true))
        assertEquals(Profile.HYPEROS_4, Profile.fromStored(null, false))
        assertEquals(Profile.MANUAL, Profile.fromStored("MANUAL", false))
    }

    @Test
    fun eachManualShaderControlChangesOnlyItsBoundSlot() {
        val density = 3f
        val base = FloatArray(42)
        val defaults = GlassRefractionLab.Snapshot(Profile.MANUAL).applyTo(base, density)
        for (param in GlassRefractionLab.params.filter { it.slot >= 0 }) {
            val raw = if (param.minInt != param.defaultInt) param.minInt else param.maxInt
            val tuned = GlassRefractionLab.Snapshot(Profile.MANUAL, mapOf(param.id to raw)).applyTo(base, density)
            assertEquals(param.id, listOf(param.slot), tuned.indices.filter { tuned[it] != defaults[it] })
        }
    }
}
