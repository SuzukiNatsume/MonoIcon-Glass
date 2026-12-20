package io.github.suzukinatsume.monoiconglass.config

import io.github.suzukinatsume.monoiconglass.theme.render.GlassMode
import org.junit.Assert.assertNull
import org.junit.Assert.assertEquals
import org.junit.Test

class IconSchemeTest {
    @Test fun upgradesPreserveGlassChoiceAndOriginalInstallDefaultsToMaterial() {
        assertEquals(IconScheme.MATERIAL, IconScheme.fromPreferences(null, null))
        assertEquals(IconScheme.MATERIAL, IconScheme.fromPreferences(null, "OFF"))
        for (appearance in GlassMode.entries) {
            assertEquals(IconScheme.LIQUID_GLASS, IconScheme.fromPreferences(null, appearance.name))
            assertEquals(IconScheme.MATERIAL, IconScheme.fromPreferences("MATERIAL", appearance.name))
        }
        assertEquals(IconScheme.LIQUID_GLASS, IconScheme.fromPreferences("LIQUID_GLASS", "OFF"))
    }
    @Test fun appearancePreservesLegacyKeysAndResolvesAutomaticModes() {
        for (mode in GlassAppearance.entries) assertEquals(mode, GlassAppearance.parse(mode.preferenceId))
        assertEquals(GlassAppearance.CLEAR_DARK, GlassAppearance.parse("DARK"))
        assertEquals(GlassAppearance.AUTO_TIME, GlassAppearance.parse("AUTO"))
        assertNull(GlassAppearance.ORIGINAL.resolve(12, false, false))
        assertEquals(GlassMode.DARK, GlassAppearance.AUTO_TIME.resolve(5, false, false))
        assertEquals(GlassMode.LIGHT, GlassAppearance.AUTO_TIME.resolve(6, true, true))
        assertEquals(GlassMode.DARK, GlassAppearance.AUTO_TIME.resolve(18, false, false))
        assertEquals(GlassMode.DARK, GlassAppearance.AUTO_WALLPAPER.resolve(12, true, false))
        assertEquals(GlassMode.LIGHT, GlassAppearance.AUTO_WALLPAPER.resolve(12, false, true))
        assertEquals(GlassMode.DARK, GlassAppearance.AUTO_WALLPAPER.resolve(12, null, true))
    }
}
