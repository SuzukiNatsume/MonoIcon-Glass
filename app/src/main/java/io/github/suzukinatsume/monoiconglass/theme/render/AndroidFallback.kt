package io.github.suzukinatsume.monoiconglass.theme.render

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.drawable.BitmapDrawable

/** A single alpha silhouette, also available in SystemUI without module resources. */
internal object AndroidFallback {
    private val artwork by lazy {
        val size = GlassDrawable.ICON_SIZE
        val image = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        canvas.scale(size / 100f, size / 100f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(61, 220, 132)
            strokeWidth = 3f
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawLine(27f, 29f, 35f, 42f, paint)
        canvas.drawLine(73f, 29f, 65f, 42f, paint)
        canvas.drawArc(15f, 35f, 85f, 105f, 180f, 180f, true, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        canvas.drawCircle(34f, 56f, 3.4f, paint)
        canvas.drawCircle(66f, 56f, 3.4f, paint)
        canvas.setBitmap(null)
        image
    }

    val mask: Bitmap by lazy { artwork.extractAlpha() }

    // Each consumer owns its bounds and paint. Only immutable artwork is shared.
    fun drawable() = BitmapDrawable(Resources.getSystem(), artwork).mutate()
}
