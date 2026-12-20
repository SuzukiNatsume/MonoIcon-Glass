package io.github.suzukinatsume.monoiconglass.hook

import android.content.pm.ActivityInfo
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import io.github.suzukinatsume.monoiconglass.theme.render.chroma
import java.io.File

/**
 * Loads HyperOS default-theme icons from the ROM's built-in `miui_mod_icons` catalog so
 * system apps render from the real HyperOS default icon set instead of stale APK icons.
 *
 * When a layered `dynamic/<key>/0.png + 1.png` pair exists (351x351 adaptive-scale canvas),
 * prefer it whenever the background is neutral or the foreground has clean alpha separation
 * (preserving 3D metallic gears, rainbow flower, clouds), and fall back to the composited
 * `<key>.png` when a saturated backplate carries soft baked drop-shadow haze on `1.png`.
 */
internal object HyperOs4DefaultThemeIcons {
    private val defaultRoots = listOf(
        File("/mi_ext/product/media/theme/miui_mod_icons"),
        File("/product/media/theme/miui_mod_icons"),
        File("/system/media/theme/miui_mod_icons"),
    )

    internal data class SourceFiles(val flat: File?, val layerBg: File?, val layerFg: File?) {
        val stamp: String
            get() = listOfNotNull(flat, layerBg, layerFg)
                .joinToString("|") { "${it.path}:${it.length()}:${it.lastModified()}" }
    }

    internal fun candidateKeys(pkg: String, activityClass: String?, allowPackageFallback: Boolean): List<String> = buildList {
        if (!activityClass.isNullOrEmpty()) {
            val cls = if (activityClass.startsWith('.')) pkg + activityClass else activityClass
            val activityKey = if (cls.startsWith("$pkg.")) cls else "$pkg#$cls"
            add(activityKey)
        }
        if (allowPackageFallback) add(pkg)
    }

    internal fun locate(
        pkg: String,
        activityClass: String?,
        allowPackageFallback: Boolean,
        roots: List<File> = defaultRoots,
    ): SourceFiles? {
        val keys = candidateKeys(pkg, activityClass, allowPackageFallback)
        for (key in keys) {
            if (!isSafeKey(key)) continue
            for (root in roots) {
                if (!root.isDirectory) continue
                val flat = File(root, "$key.png").takeIf(File::isFile)
                val dynDir = File(File(root, "dynamic"), key)
                val bg = File(dynDir, "0.png").takeIf(File::isFile)
                val fg = File(dynDir, "1.png").takeIf(File::isFile)
                if (flat != null || (bg != null && fg != null)) {
                    return SourceFiles(flat, bg.takeIf { fg != null }, fg.takeIf { bg != null })
                }
            }
        }
        return null
    }

    /**
     * Look up an activity in the ROM-owned `miui_mod_icons` directory.
     * Note: do NOT filter by `FLAG_SYSTEM`, because HyperOS preinstalled built-in apps in
     * `/product/data-app` (e.g. Downloads, Clock, Gallery, Notes, Calculator, Weather, Compass,
     * SoundRecorder, ThemeStore) are removable user-partition apps without `FLAG_SYSTEM`.
     */
    fun locateForActivity(
        activity: ActivityInfo,
        primaryClass: String?,
        activityCount: Int,
        roots: List<File> = defaultRoots,
    ): SourceFiles? {
        val allowPackage = activityCount <= 1 || primaryClass == null || activity.name == primaryClass
        return locate(activity.packageName, activity.name, allowPackage, roots)
    }

    /**
     * Decide whether the 351x351 layered pair (bg=0.png, fg=1.png) should be preferred over flat.
     * Neutral backgrounds (white/silver/graphite) and crisp foreground alpha (softAlpha < 0.20)
     * benefit hugely from exact layer separation; colored backgrounds with diffuse baked shadows
     * on `1.png` segment cleaner from the composited flat icon.
     */
    internal fun preferLayered(bgPixels: IntArray, fgPixels: IntArray, width: Int, height: Int): Boolean {
        val crop = (minOf(width, height) * 235f / 351f).toInt().coerceIn(1, minOf(width, height))
        val ox = (width - crop) / 2
        val oy = (height - crop) / 2
        var bgChromaSum = 0L
        var bgCount = 0
        var fgVisible = 0
        var fgSoft = 0
        for (y in oy until oy + crop step 2) {
            val row = y * width
            for (x in ox until ox + crop step 2) {
                val i = row + x
                bgChromaSum += bgPixels[i].chroma()
                bgCount++
                val a = fgPixels[i] ushr 24
                if (a > 5) {
                    fgVisible++
                    if (a < 220) fgSoft++
                }
            }
        }
        val meanBgChroma = if (bgCount > 0) bgChromaSum.toFloat() / bgCount else 0f
        val softRatio = if (fgVisible > 0) fgSoft.toFloat() / fgVisible else 1f
        return meanBgChroma < 35f || softRatio < .20f
    }

    fun load(source: SourceFiles, resources: Resources): Drawable? {
        if (source.layerBg != null && source.layerFg != null) {
            val bg = BitmapFactory.decodeFile(source.layerBg.path)
            val fg = BitmapFactory.decodeFile(source.layerFg.path)
            if (bg != null && fg != null && bg.width == fg.width && bg.height == fg.height && bg.width >= 32) {
                val w = bg.width; val h = bg.height
                val bgPx = IntArray(w * h); val fgPx = IntArray(w * h)
                bg.getPixels(bgPx, 0, w, 0, 0, w, h)
                fg.getPixels(fgPx, 0, w, 0, 0, w, h)
                if (source.flat == null || preferLayered(bgPx, fgPx, w, h)) {
                    return AdaptiveIconDrawable(
                        BitmapDrawable(resources, bg),
                        BitmapDrawable(resources, fg),
                    )
                }
            }
            bg?.recycle()
            fg?.recycle()
        }
        val flat = source.flat ?: return null
        val bitmap = BitmapFactory.decodeFile(flat.path) ?: return null
        return BitmapDrawable(resources, bitmap)
    }

    private fun isSafeKey(key: String): Boolean =
        key.isNotEmpty() && key.length <= 255 && key.none { it == '/' || it == '\\' || it.isISOControl() } &&
            key != "." && key != ".."
}
