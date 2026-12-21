package io.github.suzukinatsume.monoiconglass

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.suzukinatsume.monoiconglass.hook.HyperOs4ApkIcons
import io.github.suzukinatsume.monoiconglass.theme.render.GlassDrawable
import io.github.suzukinatsume.monoiconglass.theme.render.GlassMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Optional on-device sample set. No package identities are passed to the renderer. */
@RunWith(AndroidJUnit4::class)
class GlassSampleTest {
    @Test fun installedArtworkSamples() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val samples = listOf(
            "com.miui.cit", "com.google.android.syncadapters.calendar",
            "org.frknkrc44.hma_oss", "com.wapi.wapicertmanage",
        ).mapNotNull { runCatching { context.packageManager.getApplicationInfo(it, 0) }.getOrNull() }
        assumeTrue(samples.isNotEmpty())
        val side = GlassDrawable.ICON_SIZE
        for (app in samples) {
            HyperOs4ApkIcons(context, app, context.resources.configuration).use { apk ->
                val raw = apk.applicationDrawable()
                val pixels = IntArray(side * side)
                val results = mutableSetOf<Int>()
                for (mode in listOf(GlassMode.COLOR_DARK, GlassMode.LIGHT, GlassMode.DARK)) {
                    val image = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
                    val drawable = requireNotNull(GlassDrawable.from(raw, side, mode))
                    drawable.setBounds(0, 0, side, side)
                    drawable.draw(Canvas(image))
                    image.getPixels(pixels, 0, side, 0, 0, side, side)
                    assertTrue(results.add(pixels.contentHashCode()))
                    assertEquals(0, pixels.first() ushr 24)
                    assertTrue(pixels.toSet().size > 100)
                    image.recycle()
                }
            }
        }
    }
}
