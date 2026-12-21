// Controls adapted from KernelSU SettingsMiuix and ColorPaletteScreenMiuix, GPL-3.0-or-later.
// Source revision: 2fe188310309bd7a7c9b5a80beed6f14469c6cd2.
package io.github.suzukinatsume.monoiconglass.ui.screens

import io.github.suzukinatsume.monoiconglass.config.IconScheme
import io.github.suzukinatsume.monoiconglass.config.IconSourceChain
import io.github.suzukinatsume.monoiconglass.config.GlassAppearance
import io.github.suzukinatsume.monoiconglass.config.SystemAccent
import io.github.suzukinatsume.monoiconglass.theme.archive.ThemeArchiveInstaller
import io.github.suzukinatsume.monoiconglass.ui.restartSettingsHosts
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import java.time.LocalTime
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.BorderOuter
import androidx.compose.material.icons.rounded.RoundedCorner
import androidx.compose.material.icons.rounded.DesignServices
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.unit.dp
import io.github.suzukinatsume.monoiconglass.config.ConfigManager
import io.github.suzukinatsume.monoiconglass.theme.color.dynamic.Material2025ColorEngine
import io.github.suzukinatsume.monoiconglass.theme.color.dynamic.IconColorEngineId
import io.github.suzukinatsume.monoiconglass.theme.wallpaper.WallpaperSnapshot
import io.github.suzukinatsume.monoiconglass.theme.wallpaper.WallpaperSourceRepository
import io.github.suzukinatsume.monoiconglass.ui.LocalStrings
import io.github.suzukinatsume.monoiconglass.ui.UiLanguage
import io.github.suzukinatsume.monoiconglass.ui.uiLanguage
import io.github.suzukinatsume.monoiconglass.logging.logi
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

private const val TAG = "MonoIcon.Settings"

/**
 * Icon style settings and decoupled system accent color picker.
 * Icon changes prepare the HyperOS icon archive independently; accent switches apply live
 * without restarting SystemUI.
 */
@Composable
fun IconStyleScreen(
    variant: String,
    onVariantChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    onTitleBottomPositioned: ((Int) -> Unit)? = null,
    onOpenLawniconsApps: () -> Unit = {},
    onOpenParameter: (IconStyleParameter) -> Unit = {},
    onOpenWallpaperColorSource: () -> Unit = {},
    wallpaperSnapshot: WallpaperSnapshot? = null,
    canCustomizeAppIcons: Boolean = true,
    onRequestInstalledAppsPermission: (() -> Unit)? = null,
) {
    val strings = LocalStrings.current
    val labels = rememberIconPreferencesStrings()
    val wallpaperColorStrings = rememberWallpaperColorSourceStrings()
    val wallpaperColorMode by ConfigManager.wallpaperColorMode.collectAsState()
    val repositoryWallpaper by WallpaperSourceRepository.state.collectAsState()
    var scheme by remember { mutableStateOf(ConfigManager.iconSchemeFromUi()) }
    var glassAppearance by remember { mutableStateOf(ConfigManager.glassAppearance()) }
    val glassSelected = scheme == IconScheme.LIQUID_GLASS
    val colorEngineEnabled = (wallpaperSnapshot ?: repositoryWallpaper).usesRootColors(wallpaperColorMode)
    var sourceChain by remember { mutableStateOf(ConfigManager.getDefaultIconSourceChainFromUi()) }
    var roundness by remember { mutableIntStateOf(ConfigManager.getIconRoundnessPercentFromUi()) }
    var iconSize by remember { mutableIntStateOf(ConfigManager.getIconSizePercentFromUi()) }
    var borderSize by remember { mutableIntStateOf((ConfigManager.getGeneratedIconBorderRatioFromUi() * 100f).roundToInt()) }
    var artworkRoundness by remember { mutableIntStateOf(ConfigManager.getGeneratedArtworkRoundnessPercentFromUi()) }
    var artworkFollowRoundness by remember { mutableStateOf(ConfigManager.getGeneratedArtworkFollowIconRoundnessFromUi()) }
    var colorEngine by remember { mutableStateOf(ConfigManager.getColorEngineIdFromUi()) }
    val scope = rememberCoroutineScope()
    DisposableEffect(Unit) {
        val listener: (String?) -> Unit = {
            scope.launch {
                scheme = ConfigManager.iconSchemeFromUi()
                glassAppearance = ConfigManager.glassAppearance()
                sourceChain = ConfigManager.getDefaultIconSourceChainFromUi()
                roundness = ConfigManager.getIconRoundnessPercentFromUi()
                iconSize = ConfigManager.getIconSizePercentFromUi()
                borderSize = (ConfigManager.getGeneratedIconBorderRatioFromUi() * 100f).roundToInt()
                artworkRoundness = ConfigManager.getGeneratedArtworkRoundnessPercentFromUi()
                artworkFollowRoundness = ConfigManager.getGeneratedArtworkFollowIconRoundnessFromUi()
                colorEngine = ConfigManager.getColorEngineIdFromUi()
            }
        }
        ConfigManager.addOnConfigChangedListener(listener)
        onDispose { ConfigManager.removeOnConfigChangedListener(listener) }
    }

    Column(modifier = modifier.padding(top = 12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(PageSpacing.betweenCards)) {
            val language = strings.uiLanguage
            fun label(zh: String, ja: String, en: String) = when (language) {
                UiLanguage.CHINESE -> zh
                UiLanguage.JAPANESE -> ja
                UiLanguage.ENGLISH -> en
            }
            Card(modifier = Modifier.padding(horizontal = PageSpacing.gutter)) {
                    OverlayDropdownPreference(
                        title = label("图标方案", "アイコン方式", "Icon scheme"),
                        items = listOf("Material 3 Expressive", "Liquid Glass"),
                        selectedIndex = scheme.ordinal,
                        startAction = { IconStylePreferenceIcon(Icons.Rounded.Style) },
                        modifier = Modifier.testTag("icon-scheme"),
                        onSelectedIndexChange = { index ->
                            scheme = IconScheme.entries[index]
                            ConfigManager.setIconScheme(scheme)
                        },
                    )
                    if (glassSelected) {
                        val labels = listOf("Original", "Dark", "Clear Light", "Clear Dark", "Auto Wallpaper", "Auto Time")
                        OverlayDropdownPreference(
                            title = label("玻璃外观", "ガラスの外観", "Glass appearance"),
                            items = labels,
                            selectedIndex = glassAppearance.ordinal,
                            modifier = Modifier.testTag("glass-mode"),
                            onSelectedIndexChange = { index ->
                                glassAppearance = GlassAppearance.entries[index]
                                ConfigManager.setGlassAppearance(glassAppearance)
                            },
                        )
                    }
            }
            val context = LocalContext.current.applicationContext
            val currentAccent by ConfigManager.systemAccent.collectAsState()
            var applyingAccent by remember { mutableStateOf(false) }
            Card(modifier = Modifier.padding(horizontal = PageSpacing.gutter)) {
                SystemAccentCardContent(
                    selected = currentAccent,
                    applying = applyingAccent,
                    language = language,
                    onSelect = { accent ->
                        if (applyingAccent) return@SystemAccentCardContent
                        ConfigManager.setSystemAccent(accent)
                        applyingAccent = true
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                runCatching {
                                    val count = ThemeArchiveInstaller.applySystemAccent(context, accent)
                                    val refreshed = restartSettingsHosts()
                                    count to refreshed
                                }
                            }
                            applyingAccent = false
                            result.onSuccess { (count, refreshed) ->
                                val msg = when (language) {
                                    UiLanguage.CHINESE -> if (accent == SystemAccent.BLUE) {
                                        if (refreshed) "已恢复系统默认蓝并同步 Google 应用" else "已恢复系统默认蓝"
                                    } else {
                                        "已同步 ${count} 个系统应用与 Google 应用强调色"
                                    }
                                    UiLanguage.JAPANESE -> if (accent == SystemAccent.BLUE) {
                                        "標準ブルーへ戻し、Google アプリと同期しました"
                                    } else {
                                        "${count} 個のシステムアプリと Google アプリに適用しました"
                                    }
                                    UiLanguage.ENGLISH -> if (accent == SystemAccent.BLUE) {
                                        "Restored system blue and synced Google apps"
                                    } else {
                                        "Applied accent to $count system apps and Google apps"
                                    }
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }.onFailure { err ->
                                val msg = when (language) {
                                    UiLanguage.CHINESE -> "应用强调色失败：${err.message ?: "需要 Root 权限"}"
                                    UiLanguage.JAPANESE -> "アクセントカラーの適用に失敗しました"
                                    UiLanguage.ENGLISH -> "Failed to apply accent: ${err.message ?: "Root required"}"
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                )
            }
            if (glassSelected) return@Column

            Card(modifier = Modifier.padding(horizontal = PageSpacing.gutter)) {
                BasicComponent(
                    title = labels.sourcePriority,
                    summary = labels.sourcePrioritySummary(sourceChain.enabled.isNotEmpty()),
                    startAction = { IconStylePreferenceIcon(Icons.Rounded.Style) },
                    modifier = Modifier.testTag("default-icon-source-priority"),
                )
                IconSourcePriority(
                    chain = sourceChain,
                    tag = "default-icon-source",
                    onChange = { chain ->
                        sourceChain = chain
                        ConfigManager.setDefaultIconSourceChain(chain)
                    },
                )
            }

            Card(modifier = Modifier.padding(horizontal = PageSpacing.gutter)) {
                ArrowPreference(
                    title = strings.iconRoundness,
                    summary = "$roundness%",
                    startAction = { IconStylePreferenceIcon(Icons.Rounded.RoundedCorner) },
                    modifier = Modifier.testTag("open-icon-roundness"),
                    onClick = { onOpenParameter(IconStyleParameter.ROUNDNESS) },
                )
                ArrowPreference(
                    title = labels.artworkRoundness,
                    summary = if (artworkFollowRoundness) labels.artworkFollowingIcon else "$artworkRoundness%\n${labels.generatedBorderOnly}",
                    startAction = { IconStylePreferenceIcon(Icons.Rounded.RoundedCorner) },
                    modifier = Modifier.testTag("open-artwork-roundness"),
                    onClick = { onOpenParameter(IconStyleParameter.ARTWORK_ROUNDNESS) },
                )
                ArrowPreference(
                    title = strings.iconSize,
                    summary = "$iconSize%",
                    startAction = { IconStylePreferenceIcon(Icons.Rounded.AspectRatio) },
                    modifier = Modifier.testTag("open-icon-size"),
                    onClick = { onOpenParameter(IconStyleParameter.SIZE) },
                )
                ArrowPreference(
                    title = strings.iconBorderSize,
                    summary = "$borderSize%\n${labels.generatedBorderOnly}",
                    startAction = { IconStylePreferenceIcon(Icons.Rounded.BorderOuter) },
                    modifier = Modifier.testTag("open-icon-border-size"),
                    onClick = { onOpenParameter(IconStyleParameter.BORDER) },
                )
                ArrowPreference(
                    title = labels.perAppTitle,
                    summary = if (canCustomizeAppIcons) labels.perAppSummary else labels.perAppPermissionRequired,
                    startAction = { IconStylePreferenceIcon(Icons.Rounded.Apps) },
                    modifier = Modifier.testTag("open-app-icon-settings"),
                    enabled = canCustomizeAppIcons,
                    onClick = onOpenLawniconsApps,
                )
                if (!canCustomizeAppIcons && onRequestInstalledAppsPermission != null) {
                    ArrowPreference(
                        title = labels.perAppGrantPermission,
                        modifier = Modifier.testTag("grant-installed-apps-permission"),
                        onClick = onRequestInstalledAppsPermission,
                    )
                }
            }

            Card(modifier = Modifier.padding(horizontal = PageSpacing.gutter)) {
                ArrowPreference(
                    title = wallpaperColorStrings.title,
                    summary = wallpaperColorStrings.modeName(wallpaperColorMode),
                    startAction = { IconStylePreferenceIcon(Icons.Rounded.Wallpaper) },
                    modifier = Modifier.testTag("open-wallpaper-color-source"),
                    onClick = onOpenWallpaperColorSource,
                )
                val engines = IconColorEngineId.entries
                val selectedEngine = IconColorEngineId.fromId(colorEngine)
                val engineSummary = when (selectedEngine) {
                    IconColorEngineId.MATERIAL_2025 -> strings.colorEngine2025Summary
                    IconColorEngineId.MATERIAL_3 -> strings.colorEngineMaterial3Summary
                    IconColorEngineId.ANDROID_WALLPAPER -> strings.colorEngineAndroidWallpaperSummary
                }
                // Close an open dropdown if the wallpaper source changes to the system.
                key(colorEngineEnabled) {
                    OverlayDropdownPreference(
                        title = strings.colorEngine,
                        summary = if (colorEngineEnabled) engineSummary else strings.colorEngineRootRequired,
                        items = engines.map {
                            when (it) {
                                IconColorEngineId.MATERIAL_2025 -> strings.colorEngine2025
                                IconColorEngineId.MATERIAL_3 -> strings.colorEngineMaterial3
                                IconColorEngineId.ANDROID_WALLPAPER -> strings.colorEngineAndroidWallpaper
                            }
                        },
                        selectedIndex = engines.indexOf(selectedEngine),
                        enabled = colorEngineEnabled,
                        startAction = { IconStylePreferenceIcon(Icons.Rounded.DesignServices) },
                        modifier = Modifier.testTag("icon-color-engine"),
                        onSelectedIndexChange = { index ->
                            val id = engines[index].id
                            colorEngine = id
                            ConfigManager.setColorEngineId(id)
                            logi(TAG, "colorEngine=$id")
                        },
                    )
                }
                val variants = Material2025ColorEngine.VariantId.entries
                OverlayDropdownPreference(
                    title = strings.colorVariant,
                    summary = strings.colorVariantSummary,
                    items = strings.colorVariants,
                    selectedIndex = variants.indexOf(Material2025ColorEngine.VariantId.fromId(variant)),
                    startAction = { IconStylePreferenceIcon(Icons.Rounded.Style) },
                    modifier = Modifier.testTag("icon-color-style"),
                    onSelectedIndexChange = { index ->
                        val id = variants[index].id
                        onVariantChange(id)
                        ConfigManager.setVariantId(id)
                        logi(TAG, "variant=$id")
                    },
                )
            }

        }
    }
}

/** The style tab uses the same pinned preview host as its parameter subpages. */
@Composable
internal fun GlobalIconStylePreview(variant: String) {
    var scheme by remember { mutableStateOf(ConfigManager.iconSchemeFromUi()) }
    var glassAppearance by remember { mutableStateOf(ConfigManager.glassAppearance()) }
    val schemeScope = rememberCoroutineScope()
    DisposableEffect(Unit) {
        val listener: (String?) -> Unit = { key ->
            if (key == null || key == ConfigManager.KEY_ICON_SCHEME || key == ConfigManager.KEY_GLASS) {
                schemeScope.launch {
                    scheme = ConfigManager.iconSchemeFromUi()
                    glassAppearance = ConfigManager.glassAppearance()
                }
            }
        }
        ConfigManager.addOnConfigChangedListener(listener)
        onDispose { ConfigManager.removeOnConfigChangedListener(listener) }
    }
    if (scheme == IconScheme.LIQUID_GLASS) {
        GlassIconStylePreview(glassAppearance)
        return
    }
    var defaults by remember { mutableStateOf(ConfigManager.getEffectiveIconStyleFromUi(null)) }
    var colorEngine by remember { mutableStateOf(ConfigManager.getColorEngineIdFromUi()) }
    var revision by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    DisposableEffect(Unit) {
        val listener: (String?) -> Unit = { key ->
            scope.launch {
                defaults = ConfigManager.getEffectiveIconStyleFromUi(null)
                colorEngine = ConfigManager.getColorEngineIdFromUi()
                if (key == null || key == ConfigManager.KEY_GLASS) revision++
            }
        }
        ConfigManager.addOnConfigChangedListener(listener)
        onDispose { ConfigManager.removeOnConfigChangedListener(listener) }
    }
    IconStylePreview(
        roundnessPercent = defaults.roundnessPercent,
        sizePercent = defaults.sizePercent,
        colorEngineId = colorEngine,
        variantId = variant,
        sourceChain = defaults.sourceChain,
        configRevision = revision,
        generatedIconBorderRatio = defaults.generatedBorderRatio,
        generatedArtworkRadiusFraction = defaults.generatedArtworkRadiusFraction,
        modifier = Modifier.padding(horizontal = PageSpacing.gutter).padding(top = 12.dp, bottom = 12.dp),
    )
}

@Composable
private fun GlassIconStylePreview(appearance: GlassAppearance) {
    val context = LocalContext.current
    val wallpaper by WallpaperSourceRepository.state.collectAsState()
    val systemNight = LocalConfiguration.current.isNightModeActive
    val hour by produceState(LocalTime.now().hour, appearance) {
        if (appearance == GlassAppearance.AUTO_TIME) {
            while (true) {
                val now = LocalTime.now()
                value = now.hour
                delay((60L - now.second) * 1000)
            }
        }
    }
    val resolved = remember(context, appearance, hour, systemNight, wallpaper) { appearance.resolve(context, hour) }
    val rawSources = remember { IconSourceChain(enabled = emptySet()) }
    IconStylePreview(
        roundnessPercent = 0,
        sizePercent = 0,
        colorEngineId = IconColorEngineId.DEFAULT.id,
        variantId = "tonal_spot",
        sourceChain = rawSources,
        configRevision = 0,
        modifier = Modifier.padding(horizontal = PageSpacing.gutter).padding(top = 12.dp, bottom = 12.dp),
        previewKey = "glass:${resolved?.name ?: "original"}",
        loadExamples = { context, _ -> IconStylePreviewRepository.loadGlassExamples(context, resolved) },
        renderExamples = { examples, _, _, _, _ -> examples.map { it.bitmap } },
        showMaterialDetails = false,
    )
}

/** KernelSU's BasicComponent + bottomAction Slider layout, with explicit endpoints. */
@Composable
internal fun IconStyleSlider(
    title: String,
    summary: String,
    icon: ImageVector,
    value: Int,
    startLabel: String,
    endLabel: String,
    tag: String,
    onValueChange: (Int) -> Unit,
    onValueChangeFinished: () -> Unit,
    enabled: Boolean = true,
) {
    BasicComponent(
        title = title,
        summary = summary,
        startAction = { IconStylePreferenceIcon(icon) },
        endActions = {
            Text("$value%", color = MiuixTheme.colorScheme.onSurfaceVariantActions)
        },
        bottomAction = {
            Column {
                Slider(
                    value = value.toFloat(),
                    onValueChange = { onValueChange(it.roundToInt().coerceIn(0, 100)) },
                    onValueChangeFinished = onValueChangeFinished,
                    valueRange = 0f..100f,
                    steps = 0,
                    enabled = enabled,
                    modifier = Modifier.testTag(tag).semantics {
                        contentDescription = title
                        if (!enabled) disabled()
                        // Miuix's accessibility action only calls onValueChange.
                        // An accessibility adjustment is a complete edit, not a drag.
                        setProgress { target ->
                            if (!enabled) return@setProgress false
                            onValueChange(target.roundToInt().coerceIn(0, 100))
                            onValueChangeFinished()
                            true
                        }
                    },
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(startLabel, style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    Text(endLabel, style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            }
        },
    )
}

@Composable
internal fun IconStylePreferenceIcon(icon: ImageVector) {
    Icon(icon, contentDescription = null, modifier = Modifier.padding(end = 6.dp),
        tint = MiuixTheme.colorScheme.onBackground)
}

@Composable
private fun SystemAccentCardContent(
    selected: SystemAccent,
    applying: Boolean,
    language: UiLanguage,
    onSelect: (SystemAccent) -> Unit,
) {
    val title = when (language) {
        UiLanguage.CHINESE -> "系统强调色"
        UiLanguage.JAPANESE -> "システムアクセントカラー"
        UiLanguage.ENGLISH -> "System accent color"
    }
    val selectedName = when (language) {
        UiLanguage.CHINESE -> selected.labelZh
        UiLanguage.JAPANESE -> selected.labelJa
        UiLanguage.ENGLISH -> selected.labelEn
    }
    val statusText = if (applying) {
        when (language) {
            UiLanguage.CHINESE -> "正在同步…"
            UiLanguage.JAPANESE -> "適用中…"
            UiLanguage.ENGLISH -> "Applying…"
        }
    } else {
        selectedName
    }
    val summary = when (language) {
        UiLanguage.CHINESE -> "独立于图标设置：同步全部 HyperOS 系统应用、控制中心及类原生 / Google 系应用强调色，无需重启 SystemUI"
        UiLanguage.JAPANESE -> "アイコン設定とは独立：HyperOS システムアプリ・コントロールセンター・Google アプリに SystemUI 再起動なしで即時反映"
        UiLanguage.ENGLISH -> "Independent of icon settings: syncs HyperOS system apps, Control Center, and Material You / Google apps without restarting SystemUI"
    }
    val cardBg = MiuixTheme.colorScheme.surfaceContainer

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
            )
            Text(
                text = statusText,
                fontSize = 13.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("system-accent-picker"),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (accent in SystemAccent.entries) {
                val isSelected = accent == selected
                val swatch = Color(accent.swatchArgb)
                val label = when (language) {
                    UiLanguage.CHINESE -> accent.labelZh
                    UiLanguage.JAPANESE -> accent.labelJa
                    UiLanguage.ENGLISH -> accent.labelEn
                }
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .then(
                            if (isSelected) Modifier.border(2.2.dp, swatch, CircleShape)
                            else Modifier,
                        )
                        .clickable(
                            enabled = !applying,
                            role = Role.RadioButton,
                            onClickLabel = label,
                        ) { onSelect(accent) }
                        .testTag("system-accent-${accent.name.lowercase()}"),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(if (isSelected) 24.dp else 26.dp)
                            .clip(CircleShape)
                            .background(swatch)
                            .then(
                                if (isSelected) Modifier.border(1.5.dp, cardBg, CircleShape)
                                else Modifier,
                            ),
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = summary,
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}
