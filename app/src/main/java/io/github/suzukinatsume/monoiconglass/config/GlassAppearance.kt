package io.github.suzukinatsume.monoiconglass.config

import android.app.WallpaperManager
import android.content.Context
import io.github.suzukinatsume.monoiconglass.theme.render.Exposure
import io.github.suzukinatsume.monoiconglass.theme.render.GlassMode
import java.time.LocalTime

internal enum class GlassAppearance {
    ORIGINAL, DARK, CLEAR_LIGHT, CLEAR_DARK, AUTO_WALLPAPER, AUTO_TIME;

    fun resolve(context: Context, hour: Int = LocalTime.now().hour): GlassMode? {
        val wallpaperIsDark = if (this == AUTO_WALLPAPER) {
            runCatching {
                WallpaperManager.getInstance(context)
                    .getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
                    ?.primaryColor?.toArgb()?.let { Exposure.luminance(it) < .35f }
            }.getOrNull()
        } else null
        return resolve(hour, wallpaperIsDark, context.resources.configuration.isNightModeActive)
    }

    fun resolve(hour: Int, wallpaperIsDark: Boolean?, systemNight: Boolean): GlassMode? = when (this) {
        ORIGINAL -> null
        DARK -> GlassMode.COLOR_DARK
        CLEAR_LIGHT -> GlassMode.LIGHT
        CLEAR_DARK -> GlassMode.DARK
        AUTO_WALLPAPER -> if (wallpaperIsDark ?: systemNight) GlassMode.DARK else GlassMode.LIGHT
        AUTO_TIME -> if (isDay(hour)) GlassMode.LIGHT else GlassMode.DARK
    }

    // Keep the old DARK key readable as transparent dark. The existing dark
    // color option was stored as COLOR_DARK.
    val preferenceId: String
        get() = when (this) {
            DARK -> "COLOR_DARK"
            CLEAR_LIGHT -> "LIGHT"
            CLEAR_DARK -> "DARK"
            else -> name
        }

    companion object {
        fun isDay(hour: Int): Boolean = hour in 6..17

        fun parse(id: String?): GlassAppearance? = when (id) {
            "AUTO" -> AUTO_TIME
            "TINTED" -> AUTO_WALLPAPER
            else -> entries.firstOrNull { it.preferenceId == id }
        }
    }
}
