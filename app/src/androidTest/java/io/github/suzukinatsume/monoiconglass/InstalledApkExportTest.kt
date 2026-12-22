package io.github.suzukinatsume.monoiconglass

import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.suzukinatsume.monoiconglass.config.IconTint
import io.github.suzukinatsume.monoiconglass.config.ThemeIconSet
import io.github.suzukinatsume.monoiconglass.hook.*
import io.github.suzukinatsume.monoiconglass.theme.archive.ThemeIconZip
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InstalledApkExportTest {
    @Test fun packagedMenuTilesHaveTransparentCornersAndDistinctStyles() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        for (key in MenuCatalog.pages.values.flatMap { it.values }.toSet()) {
            val hashes = mutableSetOf<Int>()
            for (mode in listOf("COLOR_DARK", "DARK", "LIGHT")) {
                val bytes = context.assets.open("menu/${mode}_$key.png").use { it.readBytes() }
                assertTrue(hashes.add(bytes.contentHashCode()))
                val bitmap = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                assertEquals(0, bitmap.getPixel(0, 0) ushr 24)
                assertTrue(bitmap.getPixel(bitmap.width / 2, bitmap.height / 2) ushr 24 > 128)
            }
        }
    }

    @Test fun installedCatalogAndStyledFallback() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val pm = context.packageManager
        val apps = pm.getInstalledApplications(
            PackageManager.ApplicationInfoFlags.of(PackageManager.MATCH_DISABLED_COMPONENTS.toLong())
        ).associateBy { it.packageName }
        val launchers = launcherActivities(pm).mapTo(mutableSetOf()) { it.packageName }
        val catalog = apps.keys + launchers
        val hidden = apps.keys - launchers
        val missing = hidden.filter { apps.getValue(it).icon == 0 && HyperOs4DefaultThemeIcons.locate(it, null, true) == null }
        val work = kotlin.io.path.createTempDirectory(context.cacheDir.toPath(), "all-apps").toFile()
        val settings = HyperOs4RenderSettings.current(context).copy(sharedTint = IconTint(208, 60))
        val images = mutableSetOf<Int>()
        try {
            val launcher = "com.miui.home"
            if (runCatching { pm.getApplicationInfo(launcher, 0) }.isSuccess) {
                val entry = requireNotNull(
                    HyperOs4ThemeRenderer.render(
                        context, work, setOf(launcher),
                        settings = settings.copy(iconSet = ThemeIconSet.DARK),
                    ),
                )
                assertTrue(entry.getValue(launcher).containsKey(ThemeIconZip.DRAWABLES + launcher + ".png"))
                assertFalse(SettingsTargets.eligible(launcher))
            }
            for (set in listOf(ThemeIconSet.DARK, ThemeIconSet.LIGHT, ThemeIconSet.COLOR_DARK, ThemeIconSet.TINTED_LIGHT, ThemeIconSet.TINTED_DARK)) {
                val full = set == ThemeIconSet.DARK
                val selected = if (full) null else missing.take(3).toSet()
                val result = requireNotNull(
                    HyperOs4ThemeRenderer.render(
                        context, work, selected,
                        settings = settings.copy(iconSet = set),
                    ),
                )
                if (selected == null) assertTrue(result.keys.containsAll(catalog)) else assertEquals(selected, result.keys)
                fun image(pkg: String) = result.getValue(pkg).getValue(ThemeIconZip.DRAWABLES + pkg + ".png")
                for (pkg in result.keys) assertTrue(image(pkg).isFile)
                val shared = missing.filter { it in result }.map(::image).distinct()
                if (shared.isNotEmpty()) {
                    assertEquals(1, shared.size)
                    val robot = shared.single()
                    assertTrue(images.add(robot.readBytes().contentHashCode()))
                }
                if (full) ThemeIconZip.writePatch(File(work, "test.zip"), result)
                android.util.Log.i(
                    "SukaExport",
                    "set=$set total=${result.size} hidden=${hidden.size} " +
                        "missing=${missing.size} shared=${shared.size} distinct=${result.keys.map(::image).distinct().size}",
                )
            }
        } finally {
            work.deleteRecursively()
        }
    }
}
