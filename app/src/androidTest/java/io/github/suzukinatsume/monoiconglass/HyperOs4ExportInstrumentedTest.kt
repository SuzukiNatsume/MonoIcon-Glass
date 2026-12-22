package io.github.suzukinatsume.monoiconglass

import android.graphics.BitmapFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.suzukinatsume.monoiconglass.config.IconTint
import io.github.suzukinatsume.monoiconglass.config.ThemeIconSet
import io.github.suzukinatsume.monoiconglass.hook.HyperOs4RenderSettings
import io.github.suzukinatsume.monoiconglass.hook.HyperOs4ThemeRenderer
import io.github.suzukinatsume.monoiconglass.theme.render.GlassDrawable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
            val settings = HyperOs4RenderSettings.current(context).copy(iconSet = ThemeIconSet.DARK)
            val icons = HyperOs4ThemeRenderer.render(context, directory, setOf(context.packageName, missing), settings)!!
            assertTrue(icons.getValue(missing).isEmpty())
            val entries = icons.getValue(context.packageName)
            val prefix = "res/drawable-xxhdpi/" + context.packageName
            assertEquals(entries.getValue("$prefix.MainActivity.png"), entries.getValue("$prefix.png"))
            val bitmap = BitmapFactory.decodeFile(entries.getValue("$prefix.png").path)
            try {
                assertEquals(GlassDrawable.ICON_SIZE, bitmap.width)
                assertEquals(GlassDrawable.ICON_SIZE, bitmap.height)
            } finally {
                bitmap.recycle()
            }
            val rebuilt = HyperOs4ThemeRenderer.render(context, directory, setOf(context.packageName), settings)!!
            assertTrue(
                entries.getValue("$prefix.png").readBytes().contentEquals(
                    rebuilt.getValue(context.packageName).getValue("$prefix.png").readBytes(),
                ),
            )
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun samePackageExportsDistinctGlassAndTintedModes() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = kotlin.io.path.createTempDirectory(context.cacheDir.toPath(), "glass-test").toFile()
        try {
            val tint = IconTint(hue = 210, strength = 80)
            val dark = HyperOs4RenderSettings.current(context).copy(iconSet = ThemeIconSet.DARK, sharedTint = tint)
            val light = dark.copy(iconSet = ThemeIconSet.LIGHT)
            val tintedLight = dark.copy(iconSet = ThemeIconSet.TINTED_LIGHT)
            val tintedDark = dark.copy(iconSet = ThemeIconSet.TINTED_DARK)
            assertNotEquals(
                HyperOs4ThemeRenderer.signature(context, dark),
                HyperOs4ThemeRenderer.signature(context, light),
            )
            assertNotEquals(
                HyperOs4ThemeRenderer.signature(context, light),
                HyperOs4ThemeRenderer.signature(context, tintedLight),
            )
            assertNotEquals(
                HyperOs4ThemeRenderer.signature(context, dark),
                HyperOs4ThemeRenderer.signature(context, tintedDark),
            )
            val packageFile = "res/drawable-xxhdpi/${context.packageName}.png"
            val packages = setOf(context.packageName)
            fun export(settings: HyperOs4RenderSettings) = requireNotNull(
                HyperOs4ThemeRenderer.render(context, directory, packages, settings = settings),
            ).getValue(context.packageName).getValue(packageFile).readBytes()
            val darkPng = export(dark)
            val lightPng = export(light)
            val tintedLightPng = export(tintedLight)
            val tintedDarkPng = export(tintedDark)
            assertTrue(!darkPng.contentEquals(lightPng))
            assertTrue(!lightPng.contentEquals(tintedLightPng))
            assertTrue(!darkPng.contentEquals(tintedDarkPng))
            assertTrue(!tintedLightPng.contentEquals(tintedDarkPng))
            assertTrue(darkPng.contentEquals(export(dark)))
        } finally {
            directory.deleteRecursively()
        }
    }
}
