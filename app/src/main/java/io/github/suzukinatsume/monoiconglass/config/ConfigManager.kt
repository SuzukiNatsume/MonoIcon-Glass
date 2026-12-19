package io.github.suzukinatsume.monoiconglass.config

import android.content.Context
import android.content.SharedPreferences
import io.github.suzukinatsume.monoiconglass.theme.render.GlassMode

internal object ConfigManager {
    private lateinit var prefs: SharedPreferences
    fun init(context: Context) {
        // Preserve the previous installation's enable switch so restoration remains available.
        prefs = context.getSharedPreferences("monoicon_config", Context.MODE_PRIVATE)
    }
    fun isEnabledFromUi() = prefs.getBoolean("enabled", false)
    fun setEnabled(value: Boolean) = prefs.edit().putBoolean("enabled", value).apply()
    fun mode() = GlassMode.entries.firstOrNull { it.name == prefs.getString("glass_mode", null) } ?: GlassMode.AUTO
    fun setMode(mode: GlassMode) = prefs.edit().putString("glass_mode", mode.name).apply()
}
