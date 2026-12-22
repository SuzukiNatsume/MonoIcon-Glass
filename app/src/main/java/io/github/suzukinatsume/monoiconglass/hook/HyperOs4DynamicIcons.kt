package io.github.suzukinatsume.monoiconglass.hook

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.AdaptiveIconDrawable
import io.github.suzukinatsume.monoiconglass.logging.logw
import io.github.suzukinatsume.monoiconglass.theme.archive.ThemeIconZip
import io.github.suzukinatsume.monoiconglass.theme.render.GlassMask
import io.github.suzukinatsume.monoiconglass.theme.render.GlassMode
import io.github.suzukinatsume.monoiconglass.theme.render.GlassTile
import io.github.suzukinatsume.monoiconglass.theme.render.IconTintFilter
import io.github.suzukinatsume.monoiconglass.theme.render.mix
import io.github.suzukinatsume.monoiconglass.theme.render.y
import org.w3c.dom.Element
import java.io.File
import java.util.zip.ZipFile
import kotlin.math.roundToInt

/** Convert a compatible ROM MAML icon to one alpha-bearing surface. */
internal object HyperOs4DynamicIcons {
    private val archives = listOf(
        File("/mi_ext/product/media/theme/default/dynamicicons"),
        File("/product/media/theme/default/dynamicicons"),
        File("/system/media/theme/default/dynamicicons"),
    )

    class Catalog private constructor(private val zip: ZipFile?) : AutoCloseable {
        override fun close() { zip?.close() }

        fun generate(pkg: String, mode: GlassMode, workDir: File, tint: IconTintFilter? = null): Map<String, File> {
            val resources = zip ?: return emptyMap()
            val prefix = "${ThemeIconZip.LAYER_ANIMATING}$pkg/"
            val configEntry = resources.getEntry("${prefix}config.xml") ?: return emptyMap()
            return try {
                val layers = DynamicIconLayout.layers(readXml(resources, configEntry.name)).map { id ->
                    val path = "$prefix$id/fancy/"
                    DynamicIconLayout.Layer(
                        id,
                        readXml(resources, "${path}manifest.xml"),
                        resources.entries().asSequence().map { it.name }.filter {
                            it.startsWith(path) && DynamicIconLayout.assetName.matches(it.removePrefix(path))
                        }.associateBy { it.removePrefix(path) },
                    )
                }
                val layout = DynamicIconLayout.flatten(layers, AdaptiveIconDrawable.getExtraInsetFraction().toDouble())
                val backing = requireNotNull(resources.getEntry(layout.backing))
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                resources.getInputStream(backing).use { BitmapFactory.decodeStream(it, null, bounds) }
                require(bounds.outWidth == layout.originalWidth && bounds.outHeight == layout.originalHeight) {
                    "ROM backdrop does not cover the icon viewport"
                }
                writeAssets(pkg, mode, workDir, resources, layout, tint)
            } catch (error: Exception) {
                logw("GlassIcon.Dynamic", "Cannot convert ROM dynamic icon for $pkg", error)
                emptyMap()
            }
        }

        companion object {
            fun open(file: File? = archives.firstOrNull(File::isFile)): Catalog {
                val zip = file?.let {
                    runCatching { ZipFile(it) }.onFailure { error ->
                        logw("GlassIcon.Dynamic", "Cannot open ROM dynamic icon catalog", error)
                    }.getOrNull()
                }
                return Catalog(zip)
            }
        }
    }

    private fun readXml(zip: ZipFile, name: String): Element {
        val entry = requireNotNull(zip.getEntry(name))
        require(entry.size in 1..65536)
        return zip.getInputStream(entry).use(DynamicIconLayout::parse)
    }

    private fun writeAssets(
        pkg: String, mode: GlassMode, workDir: File, zip: ZipFile, layout: DynamicIconLayout.Flattened,
        tint: IconTintFilter?,
    ): Map<String, File> {
        val dir = File(workDir, pkg)
        check(dir.mkdirs() || dir.isDirectory)
        val prefix = "${ThemeIconZip.FANCY_ICONS}$pkg/"
        return buildMap {
            val manifest = File(dir, "manifest.xml")
            if (mode != GlassMode.COLOR_DARK) {
                val ink = GlassTile.clearInk(mode, .5f)
                DynamicIconLayout.tintText(layout.manifest, tint?.color(ink) ?: ink)
            }
            DynamicIconLayout.write(layout.manifest, manifest)
            put("${prefix}manifest.xml", manifest)
            val plate = File(dir, "glass_plate.png")
            val empty = GlassMask(8, IntArray(64), IntArray(64), IntArray(64), false, false,
                false, false, false, 1f)
            val contour by lazy { GlassTile.render(empty, GlassMode.COLOR_DARK, layout.width, layout.height) }
            val platePixels = GlassTile.render(empty, mode, layout.width, layout.height)
            tint?.apply(platePixels)
            writePng(plate, platePixels, layout.width, layout.height)
            put("${prefix}glass_plate.png", plate)
            for ((name, sourcePath) in layout.assets) {
                val entry = requireNotNull(zip.getEntry(sourcePath))
                require(entry.size in 1..(8L * 1024 * 1024))
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                zip.getInputStream(entry).use { BitmapFactory.decodeStream(it, null, bounds) }
                require(bounds.outWidth in 1..1024 && bounds.outHeight in 1..1024)
                val bitmap = zip.getInputStream(entry).use { requireNotNull(BitmapFactory.decodeStream(it)) }
                val file = File(dir, name)
                try {
                    val width = bitmap.width
                    val height = bitmap.height
                    val pixels = IntArray(width * height)
                    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
                    val styled = styleLayer(pixels, mode)
                    tint?.apply(styled)
                    if (name in layout.clipToViewport && width == layout.originalWidth && height == layout.originalHeight) {
                        clipCenteredArtwork(styled, width, height, contour, layout.width, layout.height)
                    }
                    writePng(file, styled, width, height)
                } finally {
                    bitmap.recycle()
                }
                put(prefix + name, file)
            }
        }
    }

    internal fun clipCenteredArtwork(
        pixels: IntArray, width: Int, height: Int, contour: IntArray, viewportWidth: Int, viewportHeight: Int,
    ) {
        val offsetX = (width - viewportWidth) / 2
        val offsetY = (height - viewportHeight) / 2
        for (index in pixels.indices) {
            val x = index % width - offsetX
            val y = index / width - offsetY
            val clip = if (x in 0 until viewportWidth && y in 0 until viewportHeight) {
                contour[y * viewportWidth + x] ushr 24
            } else 0
            val pixel = pixels[index]
            val alpha = ((pixel ushr 24) * clip + 127) / 255
            pixels[index] = if (alpha == 0) 0 else (pixel and 0xffffff) or (alpha shl 24)
        }
    }

    internal fun styleLayer(pixels: IntArray, mode: GlassMode): IntArray {
        require(mode != GlassMode.AUTO)
        val tones = IntArray(256)
        var samples = 0
        for (pixel in pixels) if (pixel ushr 24 > 160) {
            tones[pixel.y()]++
            samples++
        }
        var cumulative = 0
        val brightest = tones.indices.first { cumulative += tones[it]; cumulative * 20 >= samples * 19 }
        val darkInk = brightest < 100
        // A moving layer has no fixed on-screen vertical position. Use the shared
        // material at the center to keep rotating artwork evenly lit.
        val maxAlpha = GlassTile.clearOpacity(mode, .5f)
        val ink = GlassTile.clearInk(mode, .5f) and 0xffffff
        return IntArray(pixels.size) { i ->
            val pixel = pixels[i]
            val coverage = pixel ushr 24
            if (coverage == 0) 0 else if (mode == GlassMode.COLOR_DARK) {
                val color = if (darkInk) mix(0xffffff, 0xbcc6d0, pixel.y() / 255f) else pixel
                (coverage shl 24) or (color and 0xffffff)
            } else {
                val density = if (darkInk) 1f else .10f + .90f * (pixel.y() / 255f)
                val alpha = (coverage * density * maxAlpha).roundToInt()
                if (alpha == 0) 0 else (alpha shl 24) or ink
            }
        }
    }

    private fun writePng(file: File, pixels: IntArray, width: Int, height: Int) {
        val bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        try {
            file.outputStream().buffered().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally {
            bitmap.recycle()
        }
    }
}
