package io.github.suzukinatsume.monoiconglass

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.suzukinatsume.monoiconglass.hook.writeHyperOsPng
import io.github.suzukinatsume.monoiconglass.theme.render.GlassDrawable
import io.github.suzukinatsume.monoiconglass.theme.render.GlassMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class GlassExportTest {
    @Test fun pngRetainsClearCornersTranslucentPlateAndSolidGlyph() {
        val mask = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        Canvas(mask).drawCircle(64f, 64f, 20f, Paint())
        val file = File.createTempFile("glass", ".png", InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)
        try {
            for (mode in listOf(GlassMode.LIGHT, GlassMode.DARK)) {
                val icon = requireNotNull(GlassDrawable.from(android.graphics.drawable.BitmapDrawable(null as android.content.res.Resources?, mask), 128, mode))
                for (width in listOf(128, 256)) {
                    icon.writeHyperOsPng(file, width, 128)
                    val result = requireNotNull(BitmapFactory.decodeFile(file.path))
                    assertEquals(0, Color.alpha(result.getPixel(0, 0)))
                    assertTrue(Color.alpha(result.getPixel(width / 2, 16)) in 1..220)
                    assertTrue(Color.alpha(result.getPixel(width / 2, 64)) > 200)
                }
            }
        } finally {
            file.delete()
        }
    }
}
