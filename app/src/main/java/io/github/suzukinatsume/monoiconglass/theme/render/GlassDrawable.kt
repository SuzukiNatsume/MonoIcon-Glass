package io.github.suzukinatsume.monoiconglass.theme.render

import android.graphics.*
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.VectorDrawable

internal class GlassDrawable(private val source: GlassMask, private val mode: GlassMode) : Drawable() {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var cached: Bitmap? = null
    override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter; invalidateSelf() }
    @Deprecated("Android drawable API")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty) return
        val w = bounds.width()
        val h = bounds.height()
        val image = cached?.takeIf { it.width == w && it.height == h } ?: Bitmap.createBitmap(
            GlassTile.render(source, mode, w, h), w, h, Bitmap.Config.ARGB_8888
        ).also { cached = it }
        canvas.drawBitmap(image, null, bounds, paint)
    }

    companion object {
        const val ICON_SIZE = 384

        private fun hasVector(layer: Drawable?): Boolean = when (layer) {
            is VectorDrawable -> true
            is DrawableWrapper -> hasVector(layer.drawable)
            is LayerDrawable -> (0 until layer.numberOfLayers).any { hasVector(layer.getDrawable(it)) }
            else -> false
        }

        private fun sampleSize(raw: Drawable, outputSize: Int): Int {
            val limit = (outputSize * 2).coerceIn(32, 1024)
            // Keep small raster artwork at source resolution until the mask is composed.
            // Adaptive layers share one grid so their gravity and insets stay aligned.
            if (raw !is BitmapDrawable) return limit
            val bitmap = raw.bitmap
            return maxOf(bitmap.width, bitmap.height).coerceIn(minOf(128, limit), limit)
        }

        fun initial(label: String, size: Int, mode: GlassMode): GlassDrawable {
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = size * .64f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.DEFAULT_BOLD
            }
            val text = label.trim().ifEmpty { "?" }
            val first = text.substring(0, text.offsetByCodePoints(0, 1))
            Canvas(bitmap).drawText(if (p.hasGlyph(first)) first else "?", size / 2f,
                (size - p.ascent() - p.descent()) / 2f, p)
            val pixels = IntArray(size * size)
            bitmap.getPixels(pixels, 0, size, 0, 0, size, size)
            bitmap.recycle()
            val mask = GlassMask.analyze(pixels, size) ?: GlassMask.contained(IntArray(pixels.size) { -1 }, size)
            return GlassDrawable(requireNotNull(mask), mode)
        }

        fun from(raw: Drawable, outputSize: Int, mode: GlassMode): GlassDrawable? {
            val size = sampleSize(raw, outputSize)
            val image = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            // Gravity and absolute insets use the adaptive drawable's intrinsic viewport.
            // Supersample through the canvas so fixed-size layers scale with that viewport.
            val viewport = if (raw is AdaptiveIconDrawable) {
                maxOf(raw.intrinsicWidth, raw.intrinsicHeight).takeIf { it > 0 } ?: size
            } else size
            val vectorSize = (outputSize * 4).coerceIn(size, 1024)
            var vectorImage: Bitmap? = null
            fun read(layer: Drawable, inset: Int): IntArray {
                val previous = layer.copyBounds()
                val target = if (vectorSize > size && hasVector(layer)) {
                    vectorImage ?: Bitmap.createBitmap(vectorSize, vectorSize, Bitmap.Config.ARGB_8888)
                        .also { vectorImage = it }
                } else image
                val canvas = Canvas(target)
                val sampleScale = target.width.toFloat() / viewport
                target.eraseColor(Color.TRANSPARENT)
                val saved = canvas.save()
                try {
                    canvas.scale(sampleScale, sampleScale)
                    layer.setBounds(-inset, -inset, viewport + inset, viewport + inset)
                    if (layer is BitmapDrawable) {
                        val filtering = layer.paint.isFilterBitmap
                        try {
                            layer.paint.isFilterBitmap = true
                            layer.draw(canvas)
                        } finally {
                            layer.paint.isFilterBitmap = filtering
                        }
                    } else layer.draw(canvas)
                    val side = target.width
                    val pixels = IntArray(side * side)
                    target.getPixels(pixels, 0, side, 0, 0, side, side)
                    return if (side == size) pixels else Sampling.reduce(pixels, side, size)
                } finally {
                    canvas.restoreToCount(saved)
                    layer.bounds = previous
                }
            }
            try {
                if (raw is AdaptiveIconDrawable) {
                    val extra = (viewport * AdaptiveIconDrawable.getExtraInsetFraction()).toInt()
                    val background = raw.background?.let { read(it, extra) }
                    raw.foreground?.let {
                        // Always read foreground and background in the canonical 72dp launcher viewport
                        // so both layers stay pixel-aligned and hidden 108dp bleed strips never leak in.
                        val foreground = read(it, extra)
                        GlassMask.analyze(foreground, size, background)?.let { mask ->
                            return GlassDrawable(mask.framed(mode), mode)
                        }
                    }
                }
                val pixels = read(raw, 0)
                GlassMask.analyze(pixels, size)?.let { return GlassDrawable(it.framed(mode), mode) }
                if (raw is AdaptiveIconDrawable) raw.monochrome?.let { mono ->
                    val extra = (viewport * AdaptiveIconDrawable.getExtraInsetFraction()).toInt()
                    GlassMask.analyze(read(mono, extra), size)?.let { return GlassDrawable(it.framed(mode), mode) }
                }
                return GlassMask.contained(pixels, size)?.let { GlassDrawable(it.framed(mode), mode) }
            } finally {
                vectorImage?.recycle()
                image.recycle()
            }
        }
    }
}
