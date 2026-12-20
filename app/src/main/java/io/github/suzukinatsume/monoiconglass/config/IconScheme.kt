package io.github.suzukinatsume.monoiconglass.config

internal enum class IconScheme {
    MATERIAL, LIQUID_GLASS;

    companion object {
        fun fromPreferences(scheme: String?, legacyGlass: String?): IconScheme =
            entries.firstOrNull { it.name == scheme } ?: when {
                GlassAppearance.parse(legacyGlass) != null -> LIQUID_GLASS
                else -> MATERIAL
            }
    }
}
