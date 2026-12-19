package io.github.suzukinatsume.monoiconglass.theme.render

import android.graphics.*
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable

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
            val size = (outputSize * 2).coerceIn(32, 1024)
            val image = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(image)
            fun read(layer: Drawable, inset: Int): IntArray {
                val previous = layer.copyBounds()
                image.eraseColor(Color.TRANSPARENT)
                try {
                    layer.setBounds(-inset, -inset, size + inset, size + inset)
                    if (layer is android.graphics.drawable.BitmapDrawable) {
                        val filtering = layer.paint.isFilterBitmap
                        try {
                            layer.paint.isFilterBitmap = true
                            layer.draw(canvas)
                        } finally {
                            layer.paint.isFilterBitmap = filtering
                        }
                    } else layer.draw(canvas)
                    return IntArray(size * size).also { image.getPixels(it, 0, size, 0, 0, size, size) }
                } finally {
                    layer.bounds = previous
                }
            }
            try {
                if (raw is AdaptiveIconDrawable) {
                    val extra = (size * AdaptiveIconDrawable.getExtraInsetFraction()).toInt()
                    val background = raw.background?.let { read(it, extra) }
                    raw.foreground?.let {
                        val expanded = read(it, extra)
                        val edgeHits = (0 until size).count { x ->
                            expanded[x] ushr 24 > 96 || expanded[expanded.lastIndex - x] ushr 24 > 96 ||
                                expanded[x * size] ushr 24 > 96 || expanded[x * size + size - 1] ushr 24 > 96
                        }
                        val foreground = if (edgeHits > size / 20 &&
                            expanded.count { c -> c ushr 24 > 32 } < expanded.size * .85)
                            read(it, 0) else expanded
                        GlassMask.analyze(foreground, size, background)?.let { mask ->
                            return GlassDrawable(mask.framed(mode), mode)
                        }
                    }
                }
                val pixels = read(raw, 0)
                GlassMask.analyze(pixels, size)?.let { return GlassDrawable(it.framed(mode), mode) }
                if (raw is AdaptiveIconDrawable) raw.monochrome?.let { mono ->
                    GlassMask.analyze(read(mono, (size * .25f).toInt()), size)?.let { return GlassDrawable(it.framed(mode), mode) }
                }
                return GlassMask.contained(pixels, size)?.let { GlassDrawable(it.framed(mode), mode) }
            } finally {
                image.recycle()
            }
        }
    }
}
