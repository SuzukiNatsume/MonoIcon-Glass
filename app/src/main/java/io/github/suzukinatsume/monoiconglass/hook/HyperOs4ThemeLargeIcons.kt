package io.github.suzukinatsume.monoiconglass.hook

import android.content.Context
import android.content.pm.PackageManager
import io.github.suzukinatsume.monoiconglass.theme.archive.LargeIconPatch
import io.github.suzukinatsume.monoiconglass.theme.archive.LargeIconResources
import java.io.File
import java.io.IOException

internal object HyperOs4ThemeLargeIcons {
    fun renderPatch(
        context: Context,
        work: File,
        catalog: List<LargeIconResources.Asset>,
        settings: HyperOs4RenderSettings = HyperOs4RenderSettings.current(context),
        isCurrent: () -> Boolean,
    ): File? {
        val pm = context.packageManager
        val images = mutableMapOf<String, File>()
        for ((pkg, assets) in catalog.groupBy { it.pkg }) {
            if (!isCurrent()) return null
            val main = pm.getLaunchIntentForPackage(pkg)?.component?.className
            val activities = launcherActivities(pm, pkg)
            val activity = activities.firstOrNull { it.name == main } ?: activities.firstOrNull()
            val app = activity?.applicationInfo ?: try {
                pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
            } catch (_: PackageManager.NameNotFoundException) {
                continue
            }
            val glassSize = assets.maxOf { minOf(it.width, it.height) }.coerceAtMost(512)
            val drawable = try {
                val stock = when (activity) {
                    null -> HyperOs4DefaultThemeIcons.locate(pkg, null, true)
                    else -> HyperOs4DefaultThemeIcons.locateForActivity(activity, main, activities.size)
                }?.let { HyperOs4DefaultThemeIcons.load(it, context.resources) }
                if (stock == null && (activity?.iconResource ?: app.icon) == 0) {
                    settings.fallback(glassSize)
                } else if (stock != null) {
                    settings.buildGlass(stock, glassSize)
                } else {
                    HyperOs4ApkIcons(context, app, settings.configuration).use { resources ->
                        val raw = activity?.let(resources::drawable) ?: resources.applicationDrawable()
                        settings.buildGlass(raw, glassSize)
                    }
                }
            } catch (failure: Exception) {
                android.util.Log.w("SukaIcon", "Using fallback artwork for $pkg", failure)
                settings.fallback(glassSize)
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
