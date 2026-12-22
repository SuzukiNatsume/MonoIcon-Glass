package io.github.suzukinatsume.monoiconglass.config

import android.content.SharedPreferences
import java.util.Locale

/**
 * Complete parameter lab for HyperOS 4 BionicsToken soft-glass shader (all meaningful slots of
 * the 42-float setMiGlass array + setMiGlassBlurRadius).
 *
 * Spatial parameters are stored in DPI-independent `dp` and multiplied by live
 * `view.resources.displayMetrics.density` at render time.
 *
 * Slots preserved dynamically from each view's base profile:
 * - 11..13 (r, g, b): distinguishes light/dark/focus/activated tile base tint color
 * - 18 (overallAlpha): animated 0..1 by SystemUI during fade transitions
 */
object GlassRefractionLab {

    enum class Profile {
        IOS_27, HYPEROS_4, MANUAL;

        companion object {
            fun fromStored(value: String?, legacyEnabled: Boolean) = entries.firstOrNull { it.name == value }
                ?: if (legacyEnabled) IOS_27 else HYPEROS_4
        }
    }

    enum class Section(val titleZh: String, val titleEn: String) {
        HIGHLIGHT("一、边缘高光与光源方向", "1. Rim Specular Highlight & Light Vector"),
        REFRACTION("二、边缘折射、内反射与模糊（全 DPI 自适应）", "2. Edge Refraction, Reflection & Blur (DPI-Adaptive)"),
        COLOR_TONE("三、内部混色、环境溢色与明暗曲线", "3. Interior Mix, Backdrop Bleed & Tone Curve"),
    }

    data class Param(
        val id: String,
        val slot: Int, // 0..36 in 42-float array, or -1 for setMiGlassBlurRadius
        val section: Section,
        val titleZh: String,
        val titleEn: String,
        val summaryZh: String,
        val summaryEn: String,
        val minInt: Int,
        val maxInt: Int,
        val defaultInt: Int,
        val scale: Float,
        val unit: String = "",
        val isDp: Boolean = false,
    ) {
        val prefKey: String get() = "${ConfigManager.KEY_REFRACT_LAB_PREFIX}$id"

        fun toFloat(rawInt: Int): Float = rawInt.coerceIn(minInt, maxInt) / scale

        fun formatValue(rawInt: Int): String {
            val clamped = rawInt.coerceIn(minInt, maxInt)
            return when (scale) {
                1f -> if (unit.isEmpty()) "$clamped" else "$clamped$unit"
                10f -> {
                    val formatted = String.format(Locale.US, "%.1f", clamped / scale)
                    if (unit.isEmpty()) formatted else "$formatted$unit"
                }
                else -> {
                    val formatted = String.format(Locale.US, "%.2f", clamped / scale)
                    if (unit.isEmpty()) formatted else "$formatted$unit"
                }
            }
        }
    }

    val params: List<Param> = listOf(
        // ── 1. Rim Specular Highlight & Light Vector ──────────────────
        Param(
            id = "dir_light_x",
            slot = 25,
            section = Section.HIGHLIGHT,
            titleZh = "光源方向 X",
            titleEn = "Light Direction X",
            summaryZh = "定向光向量的水平分量，改变左右边缘的受光方向。",
            summaryEn = "Horizontal component of the light vector. Changes which side of the rim catches the light.",
            minInt = -150, maxInt = 150, defaultInt = 0, scale = 100f,
        ),
        Param(
            id = "dir_light_y",
            slot = 26,
            section = Section.HIGHLIGHT,
            titleZh = "光源方向 Y",
            titleEn = "Light Direction Y",
            summaryZh = "定向光向量的垂直分量，改变上下边缘的受光方向。",
            summaryEn = "Vertical component of the light vector. Changes how the upper and lower rims catch the light.",
            minInt = -150, maxInt = 150, defaultInt = 75, scale = 100f,
        ),
        Param(
            id = "dir_light_z",
            slot = 27,
            section = Section.HIGHLIGHT,
            titleZh = "光源方向 Z",
            titleEn = "Light Direction Z",
            summaryZh = "定向光向量的深度分量。和 X、Y 共同决定入射角及边缘的受光范围。",
            summaryEn = "Depth component of the light vector. Works with X and Y to determine the incidence angle and rim coverage.",
            minInt = -250, maxInt = 50, defaultInt = -78, scale = 100f,
        ),
        Param(
            id = "dir_light_intensity",
            slot = 28,
            section = Section.HIGHLIGHT,
            titleZh = "主高光强度",
            titleEn = "Primary Specular Intensity",
            summaryZh = "主定向光对玻璃边缘的提亮强度。",
            summaryEn = "Brightening contributed by the main directional light at the rim.",
            minInt = 0, maxInt = 400, defaultInt = 100, scale = 100f,
        ),
        Param(
            id = "dir_light_opposite",
            slot = 29,
            section = Section.HIGHLIGHT,
            titleZh = "对侧高光强度",
            titleEn = "Opposite Specular Intensity",
            summaryZh = "水平、垂直方向均反转的第二束定向光的提亮强度。",
            summaryEn = "Brightening from the second light. Its X and Y directions oppose the main light.",
            minInt = 0, maxInt = 300, defaultInt = 103, scale = 100f,
        ),
        Param(
            id = "dir_light_angle_range",
            slot = 30,
            section = Section.HIGHLIGHT,
            titleZh = "高光角度范围",
            titleEn = "Specular Angle Range",
            summaryZh = "控制定向光在多大角度范围内提亮玻璃边缘。",
            summaryEn = "Controls how far from the light direction the rim receives a highlight.",
            minInt = 10, maxInt = 200, defaultInt = 70, scale = 100f,
        ),
        Param(
            id = "inner_bottom",
            slot = 10,
            section = Section.HIGHLIGHT,
            titleZh = "玻璃底部提亮",
            titleEn = "Inner Bottom Brightening",
            summaryZh = "沿玻璃纵向向底部逐渐加亮。",
            summaryEn = "Adds a vertical brightening gradient toward the bottom of the glass.",
            minInt = 0, maxInt = 30, defaultInt = 0, scale = 100f,
        ),

        // ── 2. Edge Refraction, Reflection & Blur (DPI-Adaptive) ──────
        Param(
            id = "refract_ior",
            slot = 32,
            section = Section.REFRACTION,
            titleZh = "折射率",
            titleEn = "Index of Refraction",
            summaryZh = "控制倒角处背景采样的光线弯折。",
            summaryEn = "Controls how strongly light bends across the beveled edge.",
            minInt = 100, maxInt = 600, defaultInt = 220, scale = 100f,
        ),
        Param(
            id = "shape_edge_dp",
            slot = 19,
            section = Section.REFRACTION,
            titleZh = "倒角宽度",
            titleEn = "Bevel Width",
            summaryZh = "决定从边缘到平坦中心的过渡宽度。",
            summaryEn = "Sets the width of the transition between the rim and flat interior.",
            minInt = 40, maxInt = 600, defaultInt = 165, scale = 10f, unit = " dp", isDp = true,
        ),
        Param(
            id = "shape_thickness_dp",
            slot = 21,
            section = Section.REFRACTION,
            titleZh = "折射厚度",
            titleEn = "Refraction Thickness",
            summaryZh = "影响折射采样偏移。外沿计算会扣除倒角宽度。",
            summaryEn = "Scales refraction sampling displacement. The outer edge calculation subtracts the bevel width.",
            minInt = 40, maxInt = 800, defaultInt = 165, scale = 10f, unit = " dp", isDp = true,
        ),
        Param(
            id = "shape_edge_pow",
            slot = 20,
            section = Section.REFRACTION,
            titleZh = "倒角曲线指数",
            titleEn = "Bevel Curve Exponent",
            summaryZh = "改变倒角法线由外沿过渡到中心的曲线，也改变反射在边缘的分布。",
            summaryEn = "Shapes the bevel slope and the distribution of reflection across the rim.",
            minInt = 50, maxInt = 600, defaultInt = 175, scale = 100f,
        ),
        Param(
            id = "shape_reflect_offset_dp",
            slot = 22,
            section = Section.REFRACTION,
            titleZh = "反射采样距离",
            titleEn = "Reflection Sampling Distance",
            summaryZh = "控制边缘反射从背景偏移多远取样。",
            summaryEn = "Controls how far the rim reflection samples from the backdrop.",
            minInt = 0, maxInt = 300, defaultInt = 40, scale = 1f, unit = " dp", isDp = true,
        ),
        Param(
            id = "reflection_lighten",
            slot = 23,
            section = Section.REFRACTION,
            titleZh = "边缘反射提亮",
            titleEn = "Reflection Light Gain",
            summaryZh = "以反射取样颜色为光源，提亮倾斜的倒角区域。",
            summaryEn = "Uses the sampled reflection as light to brighten the sloped bevel.",
            minInt = 0, maxInt = 250, defaultInt = 3, scale = 100f,
        ),
        Param(
            id = "reflection_strength",
            slot = 24,
            section = Section.REFRACTION,
            titleZh = "边缘反射混合",
            titleEn = "Reflection Blend",
            summaryZh = "控制倒角处反射与折射图像的混合，平坦中心保持折射。",
            summaryEn = "Blends reflected and refracted samples on the bevel. The flat interior uses the refraction sample.",
            minInt = 0, maxInt = 250, defaultInt = 10, scale = 100f,
        ),
        Param(
            id = "refract_uv_scale",
            slot = 31,
            section = Section.REFRACTION,
            titleZh = "折射采样缩放",
            titleEn = "Refraction Sampling Scale",
            summaryZh = "围绕玻璃中心缩放背景采样坐标。1.00 为原尺寸，大于 1 采样更远，小于 1 采样更近。",
            summaryEn = "Scales backdrop sampling coordinates around the glass center. 1.00 is native size. Higher values sample farther out.",
            minInt = 50, maxInt = 200, defaultInt = 100, scale = 100f, unit = "×",
        ),
        Param(
            id = "glass_blur_percent",
            slot = -1,
            section = Section.REFRACTION,
            titleZh = "局部模糊半径比例",
            titleEn = "Local Blur Radius Scale",
            summaryZh = "按玻璃块原生模糊半径缩放。需要独立采样时以 18 dp 为基准。",
            summaryEn = "Scales the native blur radii for the glass itself. Independent capture uses an 18 dp reference.",
            minInt = 0, maxInt = 100, defaultInt = 12, scale = 1f, unit = "%",
        ),

        // ── 3. Interior Mix, Backdrop Bleed & Tone Curve ──────────────
        Param(
            id = "saturation",
            slot = 5,
            section = Section.COLOR_TONE,
            titleZh = "折射背景饱和度",
            titleEn = "Refracted Backdrop Saturation",
            summaryZh = "调整进入折射采样的背景颜色。0 为灰度，1 为原饱和度。",
            summaryEn = "Changes saturation of the refracted backdrop. 0 is grayscale and 1 retains the source saturation.",
            minInt = 0, maxInt = 300, defaultInt = 125, scale = 100f,
        ),
        Param(
            id = "brightness",
            slot = 6,
            section = Section.COLOR_TONE,
            titleZh = "折射背景亮度偏移",
            titleEn = "Refracted Backdrop Brightness Offset",
            summaryZh = "给折射背景加上亮度偏移，正值提亮，负值压暗。",
            summaryEn = "Adds a brightness offset to the refracted backdrop. Positive values brighten it.",
            minInt = -50, maxInt = 50, defaultInt = -2, scale = 100f,
        ),
        Param(
            id = "alpha",
            slot = 14,
            section = Section.COLOR_TONE,
            titleZh = "玻璃底色混合权重",
            titleEn = "Glass Tint Color Weight",
            summaryZh = "将系统玻璃底色混入内部调色；系统底色权重达到 0.55 的表面保留系统值。",
            summaryEn = "Mixes the system tint into interior coloration. Surfaces with a system tint weight of 0.55 or higher keep their native weight.",
            minInt = 0, maxInt = 80, defaultInt = 10, scale = 100f,
        ),
        Param(
            id = "inner_color_white",
            slot = 15,
            section = Section.COLOR_TONE,
            titleZh = "环境取色混白",
            titleEn = "Ambient Color White Mix",
            summaryZh = "在取自大半径模糊背景的环境色中混入白色。",
            summaryEn = "Mixes white into the ambient color sampled from the wider backdrop blur.",
            minInt = 0, maxInt = 100, defaultInt = 20, scale = 100f,
        ),
        Param(
            id = "inner_color_mix",
            slot = 16,
            section = Section.COLOR_TONE,
            titleZh = "内部调色混合权重",
            titleEn = "Interior Color Blend",
            summaryZh = "在背景经内部调色后，再把调色结果混入玻璃内部。",
            summaryEn = "Blends the interior color treatment back into the processed backdrop.",
            minInt = 0, maxInt = 100, defaultInt = 30, scale = 100f,
        ),
        Param(
            id = "color_pow",
            slot = 17,
            section = Section.COLOR_TONE,
            titleZh = "玻璃输出幂指数",
            titleEn = "Glass Output Exponent",
            summaryZh = "对玻璃输出应用幂运算。1.00 保持原曲线；大于 1 压深中间调。",
            summaryEn = "Applies a power curve to glass output. 1.00 is unchanged and higher values darken midtones.",
            minInt = 50, maxInt = 250, defaultInt = 100, scale = 100f,
        ),
        Param(
            id = "bg_color_saturation",
            slot = 33,
            section = Section.COLOR_TONE,
            titleZh = "环境取色饱和度",
            titleEn = "Ambient Color Saturation",
            summaryZh = "调整大半径模糊取出的环境色饱和度，供内部调色使用。",
            summaryEn = "Adjusts saturation of the wide-blur ambient sample used for interior coloration.",
            minInt = 0, maxInt = 400, defaultInt = 200, scale = 100f,
        ),
        Param(
            id = "bg_color_brightness",
            slot = 34,
            section = Section.COLOR_TONE,
            titleZh = "环境取色亮度偏移",
            titleEn = "Ambient Color Brightness Offset",
            summaryZh = "给大半径模糊取出的环境色加亮度偏移。",
            summaryEn = "Adds a brightness offset to the wide-blur ambient sample.",
            minInt = -50, maxInt = 50, defaultInt = 0, scale = 100f,
        ),
        Param(
            id = "burn",
            slot = 35,
            section = Section.COLOR_TONE,
            titleZh = "环境色混合指数",
            titleEn = "Ambient Color Blend Exponent",
            summaryZh = "改变用于计算内部调色权重的环境亮度幂指数。",
            summaryEn = "Changes the luminance exponent used to compute the interior color blend.",
            minInt = 0, maxInt = 100, defaultInt = 0, scale = 100f,
        ),
        Param(
            id = "un_shade",
            slot = 36,
            section = Section.COLOR_TONE,
            titleZh = "纯色玻璃混合",
            titleEn = "Flat Glass Color Mix",
            summaryZh = "将折射和高光结果与系统玻璃底色混合。1.00 时只显示底色和玻璃轮廓。",
            summaryEn = "Blends refraction and highlights toward the system glass color. 1.00 renders a flat fill inside the glass shape.",
            minInt = 0, maxInt = 100, defaultInt = 0, scale = 100f,
        ),
        Param(
            id = "luminance_amount",
            slot = 4,
            section = Section.COLOR_TONE,
            titleZh = "亮度曲线混合比例",
            titleEn = "Luminance Curve Blend",
            summaryZh = "控制亮度曲线的结果混入折射背景的比例。",
            summaryEn = "Controls how strongly the luminance curve remaps the refracted backdrop.",
            minInt = 0, maxInt = 100, defaultInt = 24, scale = 100f,
        ),
        Param(
            id = "luma_val_0",
            slot = 0,
            section = Section.COLOR_TONE,
            titleZh = "亮度曲线输入点 0",
            titleEn = "Luminance Curve Value 0",
            summaryZh = "构成亮度曲线的第 1 个输入值，和其余输入共同决定曲线。",
            summaryEn = "First input used to construct the luminance remapping curve.",
            minInt = 0, maxInt = 200, defaultInt = 67, scale = 100f,
        ),
        Param(
            id = "luma_val_1",
            slot = 1,
            section = Section.COLOR_TONE,
            titleZh = "亮度曲线输入点 1",
            titleEn = "Luminance Curve Value 1",
            summaryZh = "构成亮度曲线的第 2 个输入值，和其余输入共同决定曲线。",
            summaryEn = "Second input used to construct the luminance remapping curve.",
            minInt = 0, maxInt = 200, defaultInt = 16, scale = 100f,
        ),
        Param(
            id = "luma_val_2",
            slot = 2,
            section = Section.COLOR_TONE,
            titleZh = "亮度曲线输入点 2",
            titleEn = "Luminance Curve Value 2",
            summaryZh = "构成亮度曲线的第 3 个输入值，和其余输入共同决定曲线。",
            summaryEn = "Third input used to construct the luminance remapping curve.",
            minInt = 0, maxInt = 200, defaultInt = 9, scale = 100f,
        ),
        Param(
            id = "luma_val_3",
            slot = 3,
            section = Section.COLOR_TONE,
            titleZh = "亮度曲线输入点 3",
            titleEn = "Luminance Curve Value 3",
            summaryZh = "构成亮度曲线的第 4 个输入值，和其余输入共同决定曲线。",
            summaryEn = "Fourth input used to construct the luminance remapping curve.",
            minInt = 0, maxInt = 200, defaultInt = 0, scale = 100f,
        ),
        Param(
            id = "darker",
            slot = 7,
            section = Section.COLOR_TONE,
            titleZh = "亮背景压暗权重",
            titleEn = "Bright Backdrop Darkening",
            summaryZh = "超过亮度阈值时，把背景向深色混合。0 关闭该处理。",
            summaryEn = "Blends bright backdrop samples toward a dark color above the thresholds. 0 disables this step.",
            minInt = 0, maxInt = 100, defaultInt = 30, scale = 100f,
        ),
        Param(
            id = "darker_range_0",
            slot = 8,
            section = Section.COLOR_TONE,
            titleZh = "压暗起始亮度",
            titleEn = "Darkening Start Luminance",
            summaryZh = "背景亮度超过此阈值后开始渐进压暗。",
            summaryEn = "Backdrop darkening starts above this luminance threshold.",
            minInt = 0, maxInt = 100, defaultInt = 60, scale = 100f,
        ),
        Param(
            id = "darker_range_1",
            slot = 9,
            section = Section.COLOR_TONE,
            titleZh = "压暗饱和亮度",
            titleEn = "Darkening Full-Effect Luminance",
            summaryZh = "背景亮度达到此阈值后使用完整的压暗权重。",
            summaryEn = "Backdrop darkening reaches its full weight at this luminance threshold.",
            minInt = 0, maxInt = 100, defaultInt = 100, scale = 100f,
        ),
    )

    val allPrefKeys: Set<String> = buildSet {
        add(ConfigManager.KEY_REFRACT_LAB_ENABLED)
        add(ConfigManager.KEY_REFRACT_LAB_PROFILE)
        params.forEach { add(it.prefKey) }
    }

    data class Snapshot(
        val profile: Profile,
        val values: Map<String, Int> = emptyMap(),
    ) {
        val overridesMaterial get() = profile != Profile.HYPEROS_4
        val supportsPanelAdjustments get() = profile != Profile.MANUAL

        val glassBlurPercent: Int
            get() = if (profile == Profile.MANUAL) (values["glass_blur_percent"] ?: 12).coerceIn(0, 100) else 100

        /**
         * Returns a modified copy of the 42-float BionicsToken array when enabled,
         * converting `dp` spatial parameters dynamically using the view's live [density].
         */
        fun applyTo(base: FloatArray, density: Float, native: FloatArray = base): FloatArray {
            if (!overridesMaterial || base.size != 42 || base.any { !it.isFinite() }) return base
            val safeDensity = density.takeIf { it.isFinite() && it > 0.5f } ?: 2.75f
            return base.copyOf().also { out ->
                if (supportsPanelAdjustments) {
                    // The tint slider owns these inputs. Use the receiving view's ROM
                    // colors even when its other optics are aligned with another panel.
                    native.copyInto(out, destinationOffset = 11, startIndex = 11, endIndex = 15)
                    out[16] = native[16]
                }
                for (param in params) {
                    val slot = param.slot
                    if (slot !in 0 until 42) continue
                    if (supportsPanelAdjustments && (slot == 14 || slot == 16)) continue
                    if (slot == 14 && base[14] >= 0.55f) continue
                    val raw = values[param.id] ?: param.defaultInt
                    val baseVal = param.toFloat(raw)
                    out[slot] = when {
                        slot == 31 -> baseVal / 0.85f // libhwui scales this slot by 0.85 before sampling.
                        param.isDp -> baseVal * safeDensity
                        else -> baseVal
                    }
                }
                // Guard against zero-vector fallback in libhwui.so (0xa4a874: if len^2 <= 0, falls
                // back to hardcoded (-0.3714, 0.5571, -0.7428)).
                if (out[25] == 0f && out[26] == 0f && out[27] == 0f) {
                    out[27] = -0.01f
                }
            }
        }

        fun formatForClipboard(): String = buildString {
            appendLine("SukaIcon glass parameters (${profile.name}, dp converted at render time)")
            var lastSection: Section? = null
            for (param in params) {
                if (param.section != lastSection) {
                    lastSection = param.section
                    appendLine("# ${param.section.titleZh}")
                }
                val raw = values[param.id] ?: param.defaultInt
                val slotTag = if (param.slot >= 0) "slot=${param.slot}" else "blur"
                appendLine("${param.id} ($slotTag): ${param.formatValue(raw)}")
            }
        }.trimEnd()
    }

    fun readFromPrefs(prefs: SharedPreferences?, moduleEnabled: Boolean): Snapshot {
        if (!moduleEnabled || prefs == null) return Snapshot(Profile.HYPEROS_4)
        val profile = Profile.fromStored(prefs.getString(ConfigManager.KEY_REFRACT_LAB_PROFILE, null),
            prefs.getBoolean(ConfigManager.KEY_REFRACT_LAB_ENABLED, true))
        if (profile != Profile.MANUAL) return Snapshot(profile)
        val map = params.associate { p ->
            p.id to prefs.getInt(p.prefKey, p.defaultInt).coerceIn(p.minInt, p.maxInt)
        }
        return Snapshot(profile, map)
    }
}
