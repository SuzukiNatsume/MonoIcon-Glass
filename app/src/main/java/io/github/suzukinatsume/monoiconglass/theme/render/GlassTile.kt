package io.github.suzukinatsume.monoiconglass.theme.render

import android.graphics.*

/** Static glass for theme PNGs. No wallpaper pixels are baked into the tile. */
internal enum class GlassMode { OFF, AUTO, LIGHT, DARK, TINTED;
    fun resolve(night: Boolean) = if (this == AUTO) (if (night) DARK else LIGHT) else this
}

internal object GlassTile {
    fun draw(c: Canvas, bounds: RectF, radius: Float, mask: Bitmap, glyph: RectF,
             mode: GlassMode, tint: Int, tonal: Boolean) {
        val d = minOf(bounds.width(), bounds.height())
        val dark = mode == GlassMode.DARK
        val darkInk = mode == GlassMode.LIGHT ||
            (mode == GlassMode.TINTED && Color.luminance(tint) > .45f)
        val ink = if (darkInk) 0xee223046.toInt() else 0xf5ffffff.toInt()
        val base = when (mode) {
            GlassMode.TINTED -> tint
            GlassMode.DARK -> 0xff101522.toInt()
            else -> Color.WHITE
        }
        fun baseAt(a: Int) = (base and 0xffffff) or (a shl 24)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val clamp = Shader.TileMode.CLAMP
        val save = c.save()
        try {
            c.clipPath(Path().apply { addRoundRect(bounds, radius, radius, Path.Direction.CW) })
            p.shader = LinearGradient(0f, bounds.top, 0f, bounds.bottom,
                baseAt(if (dark) 124 else 82), baseAt(if (dark) 170 else 39), clamp)
            c.drawRect(bounds, p)
            p.shader = RadialGradient(bounds.left + d * .18f, bounds.top, d * .82f,
                0x45ffffff, 0x00ffffff, clamp)
            c.drawRect(bounds, p)
            p.shader = null
            fun paintMask(color: Int, offset: Float) {
                p.colorFilter = BlendModeColorFilter(color, BlendMode.SRC_IN)
                c.drawBitmap(mask, null, RectF(glyph).apply { offset(0f, offset) }, p)
            }
            paintMask(0x42000000, d * .018f)
            paintMask(0x66ffffff, -d * .007f)
            // Isolate SRC_ATOP so the gradient only lights the symbol.
            val layer = c.saveLayer(bounds, null)
            try {
                p.colorFilter = if (tonal) ColorMatrixColorFilter(
                    GeneratedTonePalette.colorMatrix(ink, if (darkInk) Color.WHITE else 0xff303745.toInt()))
                    else BlendModeColorFilter(ink, BlendMode.SRC_IN)
                c.drawBitmap(mask, null, glyph, p)
                p.colorFilter = null
                p.blendMode = BlendMode.SRC_ATOP
                p.shader = LinearGradient(0f, glyph.top, 0f, glyph.bottom, 0x55ffffff, 0x30213248, clamp)
                c.drawRect(glyph, p)
            } finally {
                c.restoreToCount(layer)
            }
            p.blendMode = BlendMode.SRC_OVER
            p.style = Paint.Style.STROKE
            p.strokeWidth = d * .022f
            p.shader = LinearGradient(bounds.left, bounds.top, bounds.right, bounds.bottom,
                intArrayOf(0xe6ffffff.toInt(), 0x30ffffff, 0x22000000, 0x99ffffff.toInt()),
                floatArrayOf(0f, .43f, .69f, 1f), clamp)
            c.drawRoundRect(bounds, radius, radius, p)
        } finally {
            c.restoreToCount(save)
        }
    }
}
