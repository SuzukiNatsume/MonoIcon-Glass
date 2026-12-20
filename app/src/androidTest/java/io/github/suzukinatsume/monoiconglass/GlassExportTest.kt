package io.github.suzukinatsume.monoiconglass

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.view.Gravity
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
    @Test fun supersamplingPreservesIntrinsicSizeOfCenteredAdaptiveBitmap() {
        val background = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).apply {
            density = Bitmap.DENSITY_NONE
            eraseColor(Color.rgb(26, 26, 46))
        }
        val foreground = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888).apply {
            density = Bitmap.DENSITY_NONE
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        Canvas(foreground).drawRoundRect(6f, 55f, 122f, 73f, 7f, 7f, paint)
        val icon = AdaptiveIconDrawable(BitmapDrawable(null, background), BitmapDrawable(null, foreground).apply {
            gravity = Gravity.CENTER
        })
        val renders = listOf(96, 192).map { samples ->
            Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888).also { result ->
                val glass = requireNotNull(GlassDrawable.from(icon, samples, GlassMode.DARK))
                glass.setBounds(0, 0, result.width, result.height)
                glass.draw(Canvas(result))
            }
        }
        try {
            val (low, high) = renders
            assertEquals(0, Color.alpha(high.getPixel(0, 0)))
            assertTrue("Artwork should extend beyond the central half of the output",
                Color.alpha(high.getPixel(38, 96)) > 150)
            assertEquals(Color.alpha(low.getPixel(38, 96)).toDouble(),
                Color.alpha(high.getPixel(38, 96)).toDouble(), 12.0)
        } finally {
            renders.forEach(Bitmap::recycle)
            foreground.recycle()
            background.recycle()
        }
    }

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
