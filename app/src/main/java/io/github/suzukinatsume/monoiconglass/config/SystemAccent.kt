package io.github.suzukinatsume.monoiconglass.config

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Eight macOS-aligned system accent colors for HyperOS 4 system apps (via native Android
 * FabricatedOverlays) and AOSP / Google Material You apps (via Monet preset overlay settings).
 *
 * [BLUE] matches HyperOS 4's exact stock system accent blue (`#3482FF` light / `#277AF7` dark).
 */
enum class SystemAccent(
    val swatchRgb: Int,
    val lightPrimaryRgb: Int,
    val darkPrimaryRgb: Int,
    val darkLevel1Rgb: Int,
    val monetSeedHex: String,
    val labelZh: String,
    val labelJa: String,
    val labelEn: String,
) {
    BLUE(
        swatchRgb = 0x3482FF,
        lightPrimaryRgb = 0x3482FF,
        darkPrimaryRgb = 0x277AF7,
        darkLevel1Rgb = 0x4788FF,
        monetSeedHex = "3482FF",
        labelZh = "蓝色（系统默认）",
        labelJa = "ブルー（標準）",
        labelEn = "Blue (Default)",
    ),
    PURPLE(
        swatchRgb = 0x9A55A3,
        lightPrimaryRgb = 0x9A55A3,
        darkPrimaryRgb = 0xA662B0,
        darkLevel1Rgb = 0xB878C2,
        monetSeedHex = "9A55A3",
        labelZh = "紫色",
        labelJa = "パープル",
        labelEn = "Purple",
    ),
    PINK(
        swatchRgb = 0xE45C9C,
        lightPrimaryRgb = 0xE45C9C,
        darkPrimaryRgb = 0xE45C9C,
        darkLevel1Rgb = 0xEE72AC,
        monetSeedHex = "E45C9C",
        labelZh = "粉色",
        labelJa = "ピンク",
        labelEn = "Pink",
    ),
    RED(
        swatchRgb = 0xEC5F5D,
        lightPrimaryRgb = 0xEC5F5D,
        darkPrimaryRgb = 0xEC5F5D,
        darkLevel1Rgb = 0xF47573,
        monetSeedHex = "EC5F5D",
        labelZh = "红色",
        labelJa = "レッド",
        labelEn = "Red",
    ),
    ORANGE(
        swatchRgb = 0xE8883A,
        lightPrimaryRgb = 0xE8883A,
        darkPrimaryRgb = 0xE8883A,
        darkLevel1Rgb = 0xF29B52,
        monetSeedHex = "E8883A",
        labelZh = "橙色",
        labelJa = "オレンジ",
        labelEn = "Orange",
    ),
    YELLOW(
        swatchRgb = 0xF6C844,
        lightPrimaryRgb = 0xD9A314,
        darkPrimaryRgb = 0xE8B82E,
        darkLevel1Rgb = 0xF6C844,
        monetSeedHex = "F6C844",
        labelZh = "黄色",
        labelJa = "イエロー",
        labelEn = "Yellow",
    ),
    GREEN(
        swatchRgb = 0x78B856,
        lightPrimaryRgb = 0x64A642,
        darkPrimaryRgb = 0x78B856,
        darkLevel1Rgb = 0x8CC86C,
        monetSeedHex = "78B856",
        labelZh = "绿色",
        labelJa = "グリーン",
        labelEn = "Green",
    ),
    GRAPHITE(
        swatchRgb = 0x8C8C8C,
        lightPrimaryRgb = 0x75757A,
        darkPrimaryRgb = 0x8C8C92,
        darkLevel1Rgb = 0xA0A0A6,
        monetSeedHex = "8C8C8C",
        labelZh = "石墨色",
        labelJa = "グラファイト",
        labelEn = "Graphite",
    );

    internal val defaultStyle: MonetStyle
        get() = if (this == GRAPHITE) MonetStyle.MONOCHROMATIC else MonetStyle.TONAL_SPOT

    val swatchArgb: Int get() = (0xFF shl 24) or (swatchRgb and 0xFFFFFF)

    companion object {
        fun fromStored(value: String?): SystemAccent =
            entries.firstOrNull { it.name == value } ?: BLUE
    }
}

/**
 * Pure color-mapping helpers shared by the root overlay generator and unit tests.
 */
internal object SystemAccentPalette {
    /** Exact HyperOS 4 / MIUIX / AOSP system accent blues found across ROM apps. */
    private val canonicalAccentBlues = setOf(
        0x3482FF, 0x277AF7, 0x4788FF, 0x0D84FF, 0x3482F7, 0x3885F8,
        0x317AF0, 0x3078EB, 0x267DFF, 0x2878FF, 0x3882FF, 0x4C8EFF,
        0x0099FF, 0x0077CC, 0x155BC2, 0x4F7ADF, 0x007AFF, 0x0A84FF,
        0x3C84FF, 0x4A80F7, 0x2E7CF6, 0x1A73E8, 0x3482FE, 0x66B1FF,
        0x3367D6, 0x4285F4, 0x448AFF, 0x669DF6, 0x0B57D0, 0x2979FF,
        0x1E88E5, 0x2196F3, 0x0073DD, 0x0066CC, 0x7DA7F1, 0x4182EF,
        0x3B78E7, 0x009DFF, 0x038CE7, 0x01A8FB, 0x33B4FF, 0x0091DC,
    )

    /** Whole underscore-separated tokens that denote semantic blue content (charts, weather, categories) rather than UI accent. */
    private val semanticBlueTokens = setOf(
        "weather", "sky", "water", "rain", "snow", "ocean", "sea", "aqi",
        "chart", "graph", "pie", "series", "legend", "map", "route", "traffic",
        "sim1", "sim2", "slot1", "slot2", "category", "tag",
    )

    private val semanticBluePrefixes = listOf(
        "miuix_color_cyan", "miuix_color_teal", "miuix_color_indigo", "miuix_color_purple",
        "miuix_color_green", "miuix_color_red", "miuix_color_orange", "miuix_color_yellow",
        "material_blue", "gm2_blue", "google_blue",
    )

    fun monetOverlayJson(accent: SystemAccent, timestampMillis: Long, style: MonetStyle = accent.defaultStyle): String =
        """{"android.theme.customization.color_both":"1","android.theme.customization.color_source":"preset","android.theme.customization.system_palette":"${accent.monetSeedHex}","android.theme.customization.accent_color":"${accent.monetSeedHex}","android.theme.customization.theme_style":"${style.name}","_applied_timestamp":$timestampMillis}"""

    /**
     * Explicit token map for HyperOS MIUIX blue tokens (`miuix_color_blue_*`) and default primary tokens.
     * Returns ARGB color if [name] is a known MIUIX blue token, or null otherwise.
     */
    fun miuixBlueToken(accent: SystemAccent, name: String): Int? {
        val lp = accent.lightPrimaryRgb
        val dp = accent.darkPrimaryRgb
        val dl1 = accent.darkLevel1Rgb
        return when (name) {
            "miuix_color_blue_light_primary_default",
            "miuix_color_blue_light_level1",
            "miuix_color_blue_light_solid_level1",
            "miuix_default_color_primary_light",
            "miuix_appcompat_accent_color_light",
            "miuix_appcompat_sliding_button_bar_on_light",
            "miuix_color_blue_solid_60" -> argb(0xFF, lp)

            "miuix_color_blue_light_primary_hover" -> argb(0xFF, mixRgb(lp, 0x000000, 0.06f))
            "miuix_color_blue_light_primary_pressed" -> argb(0xFF, mixRgb(lp, 0x000000, 0.10f))
            "miuix_color_blue_light_primary_disable",
            "miuix_color_blue_light_level2" -> argb(0x4D, lp)
            "miuix_color_blue_light_level3" -> argb(0x14, lp)
            "miuix_color_blue_light_secondary_default",
            "miuix_color_blue_light_secondary_disable" -> argb(0x1A, lp)
            "miuix_color_blue_light_secondary_hover" -> argb(0xFF, mixRgb(0xFFFFFF, lp, 0.14f))
            "miuix_color_blue_light_secondary_pressed" -> argb(0xFF, mixRgb(0xFFFFFF, lp, 0.19f))
            "miuix_color_blue_light_solid_level2" -> argb(0xFF, mixRgb(0xFFFFFF, lp, 0.28f))
            "miuix_color_blue_light_solid_level3" -> argb(0xFF, mixRgb(0xFFFFFF, lp, 0.08f))

            "miuix_color_blue_dark_primary_default",
            "miuix_appcompat_sliding_button_bar_on_dark",
            "miuix_color_blue_solid_70" -> argb(0xFF, dp)

            "miuix_color_blue_dark_level1",
            "miuix_color_blue_dark_solid_level1",
            "miuix_default_color_primary_dark",
            "miuix_appcompat_accent_color_dark" -> argb(0xFF, dl1)

            "miuix_color_blue_dark_primary_hover" -> argb(0xFF, mixRgb(dp, 0xFFFFFF, 0.07f))
            "miuix_color_blue_dark_primary_pressed" -> argb(0xFF, mixRgb(dp, 0xFFFFFF, 0.12f))
            "miuix_color_blue_dark_primary_disable",
            "miuix_color_blue_dark_level2" -> argb(0x4D, dl1)
            "miuix_color_blue_dark_level3" -> argb(0x40, dl1)
            "miuix_color_blue_dark_secondary_default",
            "miuix_color_blue_dark_secondary_disable" -> argb(0x33, dp)
            "miuix_color_blue_dark_secondary_hover" -> argb(0xFF, mixRgb(0x121214, dp, 0.18f))
            "miuix_color_blue_dark_secondary_pressed" -> argb(0xFF, mixRgb(0x121214, dp, 0.24f))
            "miuix_color_blue_dark_solid_level2" -> argb(0xFF, mixRgb(0x0E0E10, dp, 0.25f))
            "miuix_color_blue_dark_solid_level3" -> argb(0xFF, mixRgb(0x0A0A0C, dp, 0.15f))

            "miuix_color_blue_solid_10" -> argb(0xFF, mixRgb(0xFFFFFF, lp, 0.08f))
            "miuix_color_blue_solid_20" -> argb(0xFF, mixRgb(0xFFFFFF, lp, 0.18f))
            "miuix_color_blue_solid_30" -> argb(0xFF, mixRgb(0xFFFFFF, lp, 0.36f))
            "miuix_color_blue_solid_40" -> argb(0xFF, mixRgb(0xFFFFFF, lp, 0.58f))
            "miuix_color_blue_solid_50" -> argb(0xFF, mixRgb(0xFFFFFF, lp, 0.80f))
            "miuix_color_blue_solid_80" -> argb(0xFF, mixRgb(dp, 0x000000, 0.22f))
            "miuix_color_blue_solid_90" -> argb(0xFF, mixRgb(dp, 0x000000, 0.55f))
            "miuix_color_blue_solid_100" -> argb(0xFF, mixRgb(dp, 0x000000, 0.72f))
            else -> null
        }
    }

    /** True when a system app color resource is an interactive HyperOS accent blue that should follow the accent. */
    fun isHyperOsAccentBlue(argb: Int, resourceName: String): Boolean {
        val alpha = (argb ushr 24) and 0xFF
        if (alpha == 0) return false
        val lower = resourceName.lowercase()
        if (semanticBluePrefixes.any { lower.startsWith(it) }) return false
        if (lower.split('_').any { it in semanticBlueTokens }) return false
        val rgb = argb and 0xFFFFFF
        if (rgb in canonicalAccentBlues) return true
        // Hue-band match for slight HyperOS accent blue variants (royal/sky accent blue, high saturation & brightness)
        val r = ((rgb ushr 16) and 0xFF) / 255f
        val g = ((rgb ushr 8) and 0xFF) / 255f
        val b = (rgb and 0xFF) / 255f
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC
        if (maxC < 0.68f || delta < 0.38f || b != maxC) return false
        val sat = delta / maxC
        if (sat < 0.56f) return false
        val hue = 60f * (((r - g) / delta) + 4f)
        return hue in 204f..230f
    }

    /** Recolor a matched HyperOS accent blue ARGB while preserving its original alpha channel. */
    fun recolorAccentBlue(originalArgb: Int, accent: SystemAccent, darkVariant: Boolean): Int {
        val alpha = (originalArgb ushr 24) and 0xFF
        val rgb = originalArgb and 0xFFFFFF
        val targetRgb = when {
            darkVariant && (rgb == 0x4788FF || rgb == 0x66B1FF || rgb == 0x4C8EFF) -> accent.darkLevel1Rgb
            darkVariant -> accent.darkPrimaryRgb
            else -> accent.lightPrimaryRgb
        }
        return (alpha shl 24) or (targetRgb and 0xFFFFFF)
    }

    internal fun argb(alpha: Int, rgb: Int): Int =
        ((alpha and 0xFF) shl 24) or (rgb and 0xFFFFFF)

    internal fun mixRgb(a: Int, b: Int, t: Float): Int {
        val f = t.coerceIn(0f, 1f)
        fun ch(shift: Int): Int {
            val av = (a ushr shift) and 0xFF
            val bv = (b ushr shift) and 0xFF
            return (av + (bv - av) * f).roundToInt().coerceIn(0, 255)
        }
        return (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}

// ThemeOverlayController validates theme_style against these seven global variants.
// Framework-only CONTENT, CLOCK, CLOCK_VIBRANT and CMF fall back to TONAL_SPOT.
internal enum class MonetStyle(val label: String) {
    TONAL_SPOT("Tonal Spot"), SPRITZ("Spritz"), VIBRANT("Vibrant"), EXPRESSIVE("Expressive"),
    RAINBOW("Rainbow"), FRUIT_SALAD("Fruit Salad"), MONOCHROMATIC("Monochromatic");

    companion object {
        fun parse(value: String?, accent: SystemAccent) = entries.find { it.name == value } ?: accent.defaultStyle
    }
}

internal data class AccentChoice(val accent: SystemAccent, val style: MonetStyle = accent.defaultStyle) {
    fun encode() = "${accent.name}/${style.name}"

    companion object {
        fun decode(value: String): AccentChoice {
            val accent = SystemAccent.fromStored(value.substringBefore('/'))
            return AccentChoice(accent, MonetStyle.parse(value.substringAfter('/', ""), accent))
        }
    }
}
