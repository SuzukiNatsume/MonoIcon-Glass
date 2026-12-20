package io.github.suzukinatsume.monoiconglass.hook

import android.content.Context
import io.github.suzukinatsume.monoiconglass.theme.render.ColoredMonochromeDrawable
import io.github.suzukinatsume.monoiconglass.theme.archive.LargeIconResources
import io.github.suzukinatsume.monoiconglass.theme.archive.LargeIconPatch
import java.io.File
import java.io.IOException

internal object HyperOs4ThemeLargeIcons {
    fun renderPatch(context: Context, work: File, catalog: List<LargeIconResources.Asset>,
                    settings: HyperOs4RenderSettings = HyperOs4RenderSettings.current(context),
                    isCurrent: () -> Boolean): File? {
        val pm = context.packageManager
        val images = mutableMapOf<String, File>()
        for ((pkg, assets) in catalog.groupBy { it.pkg }) {
            if (!isCurrent()) return null
            val main = pm.getLaunchIntentForPackage(pkg)?.component?.className
            val activities = launcherActivities(pm, pkg)
            val activity = activities.firstOrNull { it.name == main } ?: activities.firstOrNull() ?: continue
            val size = assets.maxOf { minOf(it.width, it.height) }
            val drawable = try {
                if (settings.glassMode == null) {
                    HyperOs4ApkIcons(context, activity.applicationInfo, settings.configuration).use { resources ->
                        settings.drawable(context, resources, activity, size)
                    }
                } else {
                    val stock = HyperOs4DefaultThemeIcons.locateForActivity(activity, main, activities.size)
                        ?.let { HyperOs4DefaultThemeIcons.load(it, context.resources) }
                    val glassSize = size.coerceAtMost(512)
                    if (stock != null) {
                        settings.buildGlass(stock, glassSize) { activity.loadLabel(pm).toString() }
                    } else HyperOs4ApkIcons(context, activity.applicationInfo, settings.configuration).use {
                        settings.buildGlass(it.drawable(activity), glassSize) { activity.loadLabel(pm).toString() }
                    }
                }
            } catch (failure: Exception) {
                if (settings.glassMode == null) throw IOException("Could not load the large icon source for $pkg", failure)
                android.util.Log.w("GlassIcon", "Using fallback artwork for $pkg", failure)
                settings.buildGlass(null, size.coerceAtMost(512)) { pkg.substringAfterLast('.') }
            } ?: continue
            for ((sizePx, variants) in assets.groupBy { it.width to it.height }) {
                if (!isCurrent()) return null
                val (width, height) = sizePx
                val image = File(work, "$pkg-$width-$height.png")
                try {
                    val sized = if (drawable is ColoredMonochromeDrawable) drawable.forLargeIcon(width, height) else drawable
                    sized.writeHyperOsPng(image, width, height)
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
