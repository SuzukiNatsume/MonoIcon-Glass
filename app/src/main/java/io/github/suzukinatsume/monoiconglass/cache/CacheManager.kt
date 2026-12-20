package io.github.suzukinatsume.monoiconglass.cache

import io.github.suzukinatsume.monoiconglass.color.IconDrawableCache
import io.github.suzukinatsume.monoiconglass.theme.color.dynamic.PixelMonetColorEngine
import io.github.suzukinatsume.monoiconglass.theme.mask.PackageIconEligibility
import io.github.suzukinatsume.monoiconglass.theme.render.LauncherPaletteSnapshot

/** Invalidates the in-process icon and palette caches used by SystemUI and previews. */
object CacheManager {

    fun invalidatePackage(packageName: String) {
        if (packageName.isBlank()) return
        PackageIconEligibility.invalidatePackage(packageName)
        val prefix = "$packageName/"
        IconDrawableCache.removeByPrefix(prefix)
        MonochromeCache.shared.removeByPrefix(prefix)
    }

    fun clearAll() {
        IconDrawableCache.clear()
        MonochromeCache.shared.clear()
        invalidateDynamicColor()
    }

    fun invalidateDynamicColor() {
        PixelMonetColorEngine.invalidate()
        LauncherPaletteSnapshot.refresh()
    }
}
