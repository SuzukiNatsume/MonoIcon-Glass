package io.github.suzukinatsume.monoiconglass.theme.wallpaper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperImagePolicyTest {
    @Test fun previewsStayWithinImageBoundsEvenForExtremeAspectRatios() {
        for ((width, height) in listOf(1 to Int.MAX_VALUE, Int.MAX_VALUE to 1, Int.MAX_VALUE to Int.MAX_VALUE, 1080 to 2400)) {
            val (imageWidth, imageHeight) = WallpaperImagePolicy.dimensions(
                width, height, WallpaperImagePolicy.MAX_IMAGE_EDGE, WallpaperImagePolicy.MAX_IMAGE_PIXELS,
            )
            assertTrue(imageWidth > 0 && imageHeight > 0)
            assertTrue(maxOf(imageWidth, imageHeight) <= WallpaperImagePolicy.MAX_IMAGE_EDGE)
            assertTrue(imageWidth.toLong() * imageHeight <= WallpaperImagePolicy.MAX_IMAGE_PIXELS)
        }
    }

    @Test fun smallWallpapersKeepOriginalPreviewDimensions() {
        assertEquals(640 to 1280, WallpaperImagePolicy.previewDimensions(640, 1280))
    }
}
