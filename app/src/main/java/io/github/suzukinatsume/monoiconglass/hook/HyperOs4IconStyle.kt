package io.github.suzukinatsume.monoiconglass.hook

import io.github.suzukinatsume.monoiconglass.theme.render.GlassMode
import io.github.suzukinatsume.monoiconglass.config.ConfigManager
import io.github.suzukinatsume.monoiconglass.config.AppIconOverrides
import io.github.suzukinatsume.monoiconglass.config.AppIconOverridesCodec
import io.github.suzukinatsume.monoiconglass.config.IconSourceChain
import java.security.MessageDigest

/** Settings included in the theme renderer's cache signature. */
internal data class HyperOs4IconStyle(
    val theme: String,
    val engine: String,
    val variant: String,
    val circle: Boolean,
    val sourceChain: IconSourceChain,
    val roundnessPercent: Int = if (circle) 100 else 0,
    val sizePercent: Int = 0,
    val generatedBorderPercent: Int = 100,
    val appOverrides: Map<String, AppIconOverrides> = emptyMap(),
    val generatedArtworkRoundnessPercent: Int = 0,
    val generatedArtworkFollowIconRoundness: Boolean = false,
    val glass: GlassMode = GlassMode.OFF,
) {
    fun signature(): String {
        val fields = listOf("icon-style-v13-source-chain", theme, engine, variant, glass.name, circle.toString(),
            roundnessPercent.coerceIn(0, 100).toString(), sizePercent.coerceIn(0, 100).toString(),
            generatedBorderPercent.coerceIn(0, 100).toString(), sourceChain.encode(),
            generatedArtworkRoundnessPercent.coerceIn(0, 100).toString(),
            generatedArtworkFollowIconRoundness.toString(), AppIconOverridesCodec.encode(appOverrides))
        val encoded = fields.joinToString("") { "${it.length}:$it" }
        return MessageDigest.getInstance("SHA-256").digest(encoded.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    companion object {
        fun current(engine: String): HyperOs4IconStyle = HyperOs4IconStyle(
            glass = ConfigManager.glassMode(),
            theme = ConfigManager.getThemeIdFromUi(),
            engine = engine,
            variant = ConfigManager.getVariantIdFromUi(),
            // Native 'circle' patches preserve the exported alpha silhouette, including
            // intermediate corners and padding in the return-animation bitmap.
            circle = true,
            sourceChain = ConfigManager.getDefaultIconSourceChainFromUi(),
            roundnessPercent = ConfigManager.getIconRoundnessPercentFromUi(),
            sizePercent = ConfigManager.getIconSizePercentFromUi(),
            generatedBorderPercent = Math.round(ConfigManager.getGeneratedIconBorderRatioFromUi() * 100),
            appOverrides = ConfigManager.getAllAppIconOverridesFromUi(),
            generatedArtworkRoundnessPercent = ConfigManager.getGeneratedArtworkRoundnessPercentFromUi(),
            generatedArtworkFollowIconRoundness = ConfigManager.getGeneratedArtworkFollowIconRoundnessFromUi(),
        )
    }
}
