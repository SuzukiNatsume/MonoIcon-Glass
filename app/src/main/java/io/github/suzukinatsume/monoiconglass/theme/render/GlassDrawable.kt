package io.github.suzukinatsume.monoiconglass.theme.render

import android.graphics.*
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable

/** Uses only the installed APK. A missing monochrome layer is synthesized locally. */
internal class GlassDrawable(private val mask: Bitmap, private val mode: GlassMode) : Drawable() {
    private var opacity = 255
    override fun setAlpha(alpha: Int) { opacity = alpha.coerceIn(0, 255); invalidateSelf() }
    override fun setColorFilter(filter: ColorFilter?) = Unit
    @Deprecated("Android drawable API")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty) return
        val plate = RectF(bounds)
        val d = minOf(plate.width(), plate.height())
        val half = d * .36f
        val glyph = RectF(plate.centerX() - half, plate.centerY() - half,
            plate.centerX() + half, plate.centerY() + half)
        val layer = if (opacity < 255) canvas.saveLayerAlpha(plate, opacity) else -1
        try {
            GlassTile.draw(canvas, plate, d * .24f, mask, glyph, mode)
        } finally {
            if (layer >= 0) canvas.restoreToCount(layer)
        }
    }

    companion object {
        fun from(raw: Drawable, size: Int, mode: GlassMode): GlassDrawable? {
            val adaptive = raw as? AdaptiveIconDrawable
            val image = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(image)
            val pixels = IntArray(size * size)
            // Adaptive foreground layers include the extra launcher viewport inset.
            for (layer in listOfNotNull(adaptive?.monochrome, adaptive?.foreground, raw)) {
                image.eraseColor(Color.TRANSPARENT)
                val inset = if (layer === raw) 0 else (size * AdaptiveIconDrawable.getExtraInsetFraction()).toInt()
                layer.setBounds(-inset, -inset, size + inset, size + inset)
                layer.draw(canvas)
                image.getPixels(pixels, 0, size, 0, 0, size, size)
                if (GlassMask.extract(pixels, size)) {
                    image.setPixels(pixels, 0, size, 0, 0, size, size)
                    return GlassDrawable(image, mode)
                }
            }
            return null
        }
    }
}
