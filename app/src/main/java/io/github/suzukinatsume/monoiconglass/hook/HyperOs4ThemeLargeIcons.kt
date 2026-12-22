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
        packages: Set<String>? = null,
        stamps: Map<String, String>? = null,
        rebuild: Boolean = false,
    ): File? {
        val pm = context.packageManager
        val images = mutableMapOf<String, File>()
        for ((pkg, assets) in catalog.groupBy { it.pkg }) {
            if (packages != null && pkg !in packages) continue
            if (stamps != null && pkg !in stamps) continue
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
            val drawable by lazy {
                try {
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
            }

            for ((sizePx, variants) in assets.groupBy { it.width to it.height }) {
                if (!isCurrent()) return null
                val (width, height) = sizePx
                val stamp = stamps?.get(pkg)?.let { apkStamp ->
                    settings.tintRenderKey?.let { "$apkStamp:$it" } ?: apkStamp
                }
                val root = File(context.filesDir, "prepared-large-v1/${settings.iconSet?.name}/$pkg")
                val image = if (stamp != null) File(root, "$width-$height.png")
                    else File(work, "$pkg-$width-$height.png")
                val stampFile = File(root, "$width-$height.stamp")
                val reuse = stamp != null && !rebuild && image.isFile &&
                    runCatching { stampFile.readText() }.getOrNull() == stamp
                if (!reuse) {
                    val targetDir = checkNotNull(image.parentFile)
                    check(targetDir.isDirectory || targetDir.mkdirs())
                    val stage = File.createTempFile("large-", ".png", targetDir)
                    try {
                        drawable.writeHyperOsPng(stage, width, height)
                        java.nio.file.Files.move(stage.toPath(), image.toPath(),
                            java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                        if (stamp != null) stampFile.writeText(stamp)
                    } catch (failure: Exception) {
                        throw IOException("Could not write the ${width}×$height large icon for $pkg", failure)
                    } finally {
                        stage.delete()
                    }
                }
                variants.forEach { images[it.path] = image }
            }
        }
        if (!isCurrent()) return null
        val patch = File(work, "large-images.bin")
        val preserve = if (packages == null) emptySet() else
            catalog.filter { it.pkg !in packages }.mapTo(mutableSetOf()) { it.path }
        LargeIconPatch.write(patch, catalog, images, preserve)
        return patch.takeIf { isCurrent() }
    }
}
