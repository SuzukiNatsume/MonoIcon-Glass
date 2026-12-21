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

        // Classification and framing thresholds were calibrated on the original 2x192 grid.
        private const val ANALYSIS_SIZE = 384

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
            val size = ANALYSIS_SIZE
            val image = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            // Gravity and absolute insets use the adaptive drawable's intrinsic viewport.
            // Supersample through the canvas so fixed-size layers scale with that viewport.
            val viewport = if (raw is AdaptiveIconDrawable) {
                maxOf(raw.intrinsicWidth, raw.intrinsicHeight).takeIf { it > 0 } ?: size
            } else size
            val vectorSize = (outputSize * 4).coerceIn(size, 1024)
            var vectorImage: Bitmap? = null
            fun read(layer: Drawable, inset: Int, detail: Boolean = false): IntArray {
                val previous = layer.copyBounds()
                val target = if (detail) {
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
                    return pixels
                } finally {
                    canvas.restoreToCount(saved)
                    layer.bounds = previous
                }
            }
            fun render(layer: Drawable, inset: Int, pixels: IntArray, mask: GlassMask): GlassDrawable {
                val framed = mask.framed(mode)
                val detailSize = (outputSize * 2).coerceIn(size, vectorSize)
                // Only replace raw, untransformed vector coverage. Segmented artwork and
                // reframed glyphs must keep their analyzed edges and optical bounds.
                if (detailSize > size && !framed.relief && framed.sparseSource && framed.coverage === mask.coverage &&
                    framed.color === pixels && hasVector(layer) &&
                    pixels.indices.all { framed.coverage[it] == pixels[it] ushr 24 }) {
                    val high = read(layer, inset, detail = true)
                    val colors = if (vectorSize == detailSize) high else Sampling.reduce(high, vectorSize, detailSize)
                    val detailed = Sampling.fit(framed, detailSize).copy(
                        color = colors, coverage = IntArray(colors.size) { colors[it] ushr 24 },
                    )
                    return GlassDrawable(detailed, mode)
                }
                return GlassDrawable(framed, mode)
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
                            return render(it, extra, foreground, mask)
                        }
                    }
                }
                val pixels = read(raw, 0)
                GlassMask.analyze(pixels, size)?.let { return render(raw, 0, pixels, it) }
                if (raw is AdaptiveIconDrawable) raw.monochrome?.let { mono ->
                    val extra = (viewport * AdaptiveIconDrawable.getExtraInsetFraction()).toInt()
                    val glyph = read(mono, extra)
                    GlassMask.analyze(glyph, size)?.let { return render(mono, extra, glyph, it) }
                }
                return GlassMask.contained(pixels, size)?.let { GlassDrawable(it.framed(mode), mode) }
            } finally {
                vectorImage?.recycle()
                image.recycle()
            }
        }
    }
}
