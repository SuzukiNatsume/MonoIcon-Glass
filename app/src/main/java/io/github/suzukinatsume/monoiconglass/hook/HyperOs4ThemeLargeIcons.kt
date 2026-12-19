package io.github.suzukinatsume.monoiconglass.hook

import android.content.Context
import io.github.suzukinatsume.monoiconglass.theme.archive.LargeIconResources
import io.github.suzukinatsume.monoiconglass.theme.archive.LargeIconPatch
import java.io.File
import java.io.IOException

internal object HyperOs4ThemeLargeIcons {
    fun renderPatch(context: Context, work: File, catalog: List<LargeIconResources.Asset>,
                    isCurrent: () -> Boolean): File? {
        val settings = lazy { HyperOs4RenderSettings.current(context) }
        val pm = context.packageManager
        val images = mutableMapOf<String, File>()
        for ((pkg, assets) in catalog.groupBy { it.pkg }) {
            if (!isCurrent()) return null
            val main = pm.getLaunchIntentForPackage(pkg)?.component?.className
            val activities = launcherActivities(pm, pkg)
            val activity = activities.firstOrNull { it.name == main } ?: activities.firstOrNull() ?: continue
            val size = assets.maxOf { minOf(it.width, it.height) }
            val drawable = try {
                HyperOs4ApkIcons(context, activity.applicationInfo, settings.value.configuration).use { resources ->
                    settings.value.build(resources.drawable(activity), size.coerceAtMost(512)) {
                        activity.loadLabel(pm).toString()
                    }
                }
            } catch (failure: Exception) {
                android.util.Log.w("GlassIcon", "Using fallback artwork for $pkg", failure)
                settings.value.build(null, size.coerceAtMost(512)) { pkg.substringAfterLast('.') }
            }
            for ((sizePx, variants) in assets.groupBy { it.width to it.height }) {
                if (!isCurrent()) return null
                val (width, height) = sizePx
                val image = File(work, "$pkg-$width-$height.png")
                try {
                    drawable.writeHyperOsPng(image, width, height)
                } catch (failure: Exception) {
                    throw IOException("Could not write the ${width}×$height large icon for $pkg", failure)
                }
                variants.forEach { images[it.path] = image }
            }
        }
        if (!isCurrent()) return null
        val patch = File(work, "large-images.bin")
        LargeIconPatch.write(patch, catalog, images)
        return patch.takeIf { isCurrent() }
    }
}
