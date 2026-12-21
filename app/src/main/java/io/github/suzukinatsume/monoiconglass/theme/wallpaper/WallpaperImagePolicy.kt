package io.github.suzukinatsume.monoiconglass.theme.wallpaper

import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sqrt

/** Limit the memory used to decode the system's preview image. */
internal object WallpaperImagePolicy {
    const val MAX_ENCODED_BYTES = 32 * 1024 * 1024
    const val MAX_IMAGE_PIXELS = 1_500_000
    const val MAX_IMAGE_EDGE = 1536

    fun previewDimensions(width: Int, height: Int): Pair<Int, Int> =
        dimensions(width, height, MAX_IMAGE_EDGE, MAX_IMAGE_PIXELS)

    fun dimensions(width: Int, height: Int, edge: Int, pixels: Int): Pair<Int, Int> {
        require(width > 0 && height > 0 && edge > 0 && pixels > 0)
        val scale = min(1.0, min(edge.toDouble() / maxOf(width, height), sqrt(pixels.toDouble() / width / height)))
        return maxOf(1, floor(width * scale).toInt()) to maxOf(1, floor(height * scale).toInt())
    }
}
