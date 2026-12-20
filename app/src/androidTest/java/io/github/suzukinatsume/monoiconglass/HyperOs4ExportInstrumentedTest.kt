package io.github.suzukinatsume.monoiconglass

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import io.github.suzukinatsume.monoiconglass.color.IconDrawableCache
import io.github.suzukinatsume.monoiconglass.hook.HyperOs4ThemeRenderer
import io.github.suzukinatsume.monoiconglass.hook.HyperOs4RenderSettings
import io.github.suzukinatsume.monoiconglass.theme.render.GlassMode
import org.junit.Assert.assertNotEquals
import io.github.suzukinatsume.monoiconglass.theme.mask.AospMonochromeMaskStrategy
import android.graphics.BitmapFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class HyperOs4ExportInstrumentedTest {
    @Test fun rendersInstalledAppAndReportsRemovedPackage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "hyperos4-test-system-icons")
        try {
            val missing = "io.github.suzukinatsume.monoiconglass.uninstalled"
            val icons = HyperOs4ThemeRenderer.render(context, directory, setOf(context.packageName, missing))!!
            assertTrue(icons.getValue(missing).isEmpty())
            val entries = icons.getValue(context.packageName)
            val prefix = "res/drawable-xxhdpi/" + context.packageName
            assertEquals(entries.getValue("$prefix.MainActivity.png"), entries.getValue("$prefix.png"))
            val bitmap = BitmapFactory.decodeFile(entries.getValue("$prefix.png").path)
            try {
                assertEquals(192, bitmap.width)
                assertEquals(192, bitmap.height)
            } finally { bitmap.recycle() }
            val identity = "${context.packageName}/${context.packageName}.MainActivity"
            val previous = IconDrawableCache.get(identity)
            try {
                IconDrawableCache.put(identity, ColorDrawable(Color.MAGENTA))
                val rebuilt = HyperOs4ThemeRenderer.render(context, directory, setOf(context.packageName))!!
                assertTrue(entries.getValue("$prefix.png").readBytes().contentEquals(
                    rebuilt.getValue(context.packageName).getValue("$prefix.png").readBytes()))
            } finally {
                if (previous == null) IconDrawableCache.remove(identity) else IconDrawableCache.put(identity, previous)
            }
        } finally { directory.deleteRecursively() }
    }

    @Test fun legacyStandaloneSettingsArePromotedBeforeFrameworkSync() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "glass-migration-test"
        val prefs = context.getSharedPreferences(name, android.content.Context.MODE_PRIVATE)
        try {
            prefs.edit().clear().putString("glass_mode", "DARK").putBoolean("enabled", false).commit()
            io.github.suzukinatsume.monoiconglass.config.ConfigManager.promoteLegacyGlassPreferences(prefs)
            assertEquals("LIQUID_GLASS", prefs.getString("icon_scheme", null))
            assertEquals("DARK", prefs.getString("glass_mode", null))
            assertEquals(setOf("icon_scheme", "glass_mode", "enabled"), prefs.getStringSet("pending_remote_keys", null))
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test fun samePackageExportsDistinctExclusiveStyles() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = kotlin.io.path.createTempDirectory(context.cacheDir.toPath(), "dual-test").toFile()
        try {
            val material = HyperOs4RenderSettings.current(context).copy(
                glassMode = null, foreground = Color.WHITE, background = Color.rgb(50, 80, 120),
            )
            val glass = material.copy(glassMode = GlassMode.LIGHT)
            assertNotEquals(HyperOs4ThemeRenderer.signature(context, material),
                HyperOs4ThemeRenderer.signature(context, glass))
            val packageFile = "res/drawable-xxhdpi/${context.packageName}.png"
            val packages = setOf(context.packageName)
            fun export(settings: HyperOs4RenderSettings) = requireNotNull(HyperOs4ThemeRenderer.render(
                context, directory, packages, perfectPackages = emptySet(), settings = settings,
            )).getValue(context.packageName).getValue(packageFile).readBytes()
            val materialPng = export(material)
            val glassPng = export(glass)
            assertTrue(!materialPng.contentEquals(glassPng))
            assertTrue(materialPng.contentEquals(export(material)))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun opaqueTonalArtworkUsesItsVisibleContrast() {
        val bitmap = Bitmap.createBitmap(intArrayOf(Color.WHITE, Color.BLACK), 2, 1, Bitmap.Config.ARGB_8888)
        try {
            assertTrue(AospMonochromeMaskStrategy.hasUsableGlyph(bitmap, tonal = true))
            assertTrue(!AospMonochromeMaskStrategy.hasUsableGlyph(bitmap))
        } finally { bitmap.recycle() }
    }
}
