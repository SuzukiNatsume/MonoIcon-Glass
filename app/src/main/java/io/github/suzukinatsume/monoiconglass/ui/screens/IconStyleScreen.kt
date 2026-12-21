// Controls adapted from KernelSU SettingsMiuix and ColorPaletteScreenMiuix, GPL-3.0-or-later.
// Source revision: 2fe188310309bd7a7c9b5a80beed6f14469c6cd2.
package io.github.suzukinatsume.monoiconglass.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.suzukinatsume.monoiconglass.config.ConfigManager
import io.github.suzukinatsume.monoiconglass.config.GlassAppearance
import io.github.suzukinatsume.monoiconglass.config.SystemAccent
import io.github.suzukinatsume.monoiconglass.theme.archive.ThemeArchiveInstaller
import io.github.suzukinatsume.monoiconglass.theme.wallpaper.WallpaperSnapshot
import io.github.suzukinatsume.monoiconglass.theme.wallpaper.WallpaperSourceRepository
import io.github.suzukinatsume.monoiconglass.ui.LocalStrings
import io.github.suzukinatsume.monoiconglass.ui.UiLanguage
import io.github.suzukinatsume.monoiconglass.ui.restartSettingsHosts
import io.github.suzukinatsume.monoiconglass.ui.uiLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.LocalTime
import kotlin.math.roundToInt

/**
 * Liquid Glass icon, notification/control-center glass, and decoupled system accent settings.
 */
@Composable
fun IconStyleScreen(
    modifier: Modifier = Modifier,
    wallpaperSnapshot: WallpaperSnapshot? = null,
) {
    val strings = LocalStrings.current
    val repositoryWallpaper by WallpaperSourceRepository.state.collectAsState()
    var glassAppearance by remember { mutableStateOf(ConfigManager.glassAppearance()) }
    var notifBlur by remember { mutableIntStateOf(ConfigManager.shadeBlur()) }
    var notifTint by remember { mutableIntStateOf(ConfigManager.notificationTint()) }
    var lockscreenBackdrop by remember { mutableStateOf(ConfigManager.notificationLockscreenBackdrop()) }
    var ctrlBlur by remember { mutableIntStateOf(ConfigManager.controlCenterBlur()) }
    var ctrlTint by remember { mutableIntStateOf(ConfigManager.controlCenterTint()) }
    val scope = rememberCoroutineScope()
    DisposableEffect(Unit) {
        val listener: (String?) -> Unit = {
            scope.launch {
                glassAppearance = ConfigManager.glassAppearance()
                notifBlur = ConfigManager.shadeBlur()
                notifTint = ConfigManager.notificationTint()
                lockscreenBackdrop = ConfigManager.notificationLockscreenBackdrop()
                ctrlBlur = ConfigManager.controlCenterBlur()
                ctrlTint = ConfigManager.controlCenterTint()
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
            val context = LocalContext.current.applicationContext

            Card(modifier = Modifier.padding(horizontal = PageSpacing.gutter)) {
                val labels = listOf("Original", "Dark", "Clear Light", "Clear Dark", "Auto Wallpaper", "Auto Time")
                OverlayDropdownPreference(
                    title = label("玻璃外观", "ガラスの外観", "Glass appearance"),
                    items = labels,
                    selectedIndex = glassAppearance.ordinal,
                    startAction = { IconStylePreferenceIcon(Icons.Rounded.Style) },
                    modifier = Modifier.testTag("glass-mode"),
                    onSelectedIndexChange = { index ->
                        glassAppearance = GlassAppearance.entries[index]
                        ConfigManager.setGlassAppearance(glassAppearance)
                    },
                )
            }

            Card(modifier = Modifier.padding(horizontal = PageSpacing.gutter)) {
                NotificationTintPreview(
                    notifTint,
                    notifBlur,
                    label("通知中心", "通知センター", "Notifications"),
                    (wallpaperSnapshot ?: repositoryWallpaper).bitmap,
                )
                SwitchPreference(
                    title = label("通知下拉背景对齐锁屏", "通知背景をロック画面に同期", "Match lockscreen backdrop"),
                    summary = label(
                        "复刻 iOS 27 下拉帘，下拉通知时展示锁屏壁纸并平滑衔接控制中心。",
                        "iOS 27 風に通知シェード背面へロック画面の壁紙を表示し、切り替えを滑らかにします。",
                        "Show the lockscreen wallpaper behind the notification pull-down like iOS 27.",
                    ),
                    checked = lockscreenBackdrop,
                    onCheckedChange = { checked ->
                        lockscreenBackdrop = checked
                        ConfigManager.setNotificationLockscreenBackdrop(checked)
                    },
                    startAction = { IconStylePreferenceIcon(Icons.Rounded.Wallpaper) },
                    modifier = Modifier.testTag("notification-lockscreen-backdrop"),
                )
                IconStyleSlider(
                    title = label("通知中心玻璃", "通知センターのガラス", "Notification glass"),
                    summary = label("向左更清晰，向右更磨砂着色。", "左でクリア、右で磨りガラス着色。", "Slide left for clear glass or right for frosted tint."),
                    icon = Icons.Rounded.Style,
                    value = notifTint,
                    minimum = -100,
                    centerLabel = label("系统默认", "標準", "Default"),
                    startLabel = label("清晰", "クリア", "Clear"),
                    endLabel = label("着色", "色付き", "Tinted"),
                    tag = "notification-glass-tint",
                    onValueChange = { notifTint = it },
                    onValueChangeFinished = { ConfigManager.setNotificationTint(notifTint) },
                )
                IconStyleSlider(
                    title = label("通知背景模糊", "通知の背景ぼかし", "Notification background blur"),
                    summary = label("单独调整通知下拉后方的整屏背景模糊（默认 100%）。", "通知背面のぼかし量を調整します（標準 100%）。", "Adjust the backdrop blur behind notifications (default 100%)."),
                    icon = Icons.Rounded.Style,
                    value = notifBlur,
                    startLabel = label("清晰", "クリア", "Clear"),
                    endLabel = label("100%", "100%", "100%"),
                    tag = "shade-background-blur",
                    onValueChange = { notifBlur = it },
                    onValueChangeFinished = { ConfigManager.setShadeBlur(notifBlur) },
                )
            }

            Card(modifier = Modifier.padding(horizontal = PageSpacing.gutter)) {
                NotificationTintPreview(
                    ctrlTint,
                    ctrlBlur,
                    label("控制中心", "コントロールセンター", "Control Center"),
                    (wallpaperSnapshot ?: repositoryWallpaper).bitmap,
                )
                IconStyleSlider(
                    title = label("控制中心与音量玻璃", "コントロールセンター・音量ガラス", "Control Center & volume glass"),
                    summary = label("联动控制中心磁贴与音量滑块；向左清晰，向右着色。", "コントロールセンターと音量スライダーに連動します。", "Applies to Control Center tiles and volume slider."),
                    icon = Icons.Rounded.Style,
                    value = ctrlTint,
                    minimum = -100,
                    centerLabel = label("系统默认", "標準", "Default"),
                    startLabel = label("清晰", "クリア", "Clear"),
                    endLabel = label("着色", "色付き", "Tinted"),
                    tag = "control-center-glass-tint",
                    onValueChange = { ctrlTint = it },
                    onValueChangeFinished = { ConfigManager.setControlCenterTint(ctrlTint) },
                )
                IconStyleSlider(
                    title = label("控制中心背景模糊", "コントロールセンターの背景ぼかし", "Control Center background blur"),
                    summary = label("单独调整控制中心后方的整屏背景模糊（默认 100%）。", "コントロールセンター背面のぼかし量を調整します（標準 100%）。", "Adjust the backdrop blur behind Control Center (default 100%)."),
                    icon = Icons.Rounded.Style,
                    value = ctrlBlur,
                    startLabel = label("清晰", "クリア", "Clear"),
                    endLabel = label("100%", "100%", "100%"),
                    tag = "control-center-background-blur",
                    onValueChange = { ctrlBlur = it },
                    onValueChangeFinished = { ConfigManager.setControlCenterBlur(ctrlBlur) },
                )
            }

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
        }
    }
}

@Composable
internal fun GlobalIconStylePreview() {
    var glassAppearance by remember { mutableStateOf(ConfigManager.glassAppearance()) }
    val scope = rememberCoroutineScope()
    DisposableEffect(Unit) {
        val listener: (String?) -> Unit = { key ->
            if (key == null || key == ConfigManager.KEY_GLASS) {
                scope.launch { glassAppearance = ConfigManager.glassAppearance() }
            }
        }
        ConfigManager.addOnConfigChangedListener(listener)
        onDispose { ConfigManager.removeOnConfigChangedListener(listener) }
    }
    GlassIconStylePreview(glassAppearance)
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
    IconStylePreview(
        previewKey = "glass:${resolved?.name ?: "original"}",
        loadExamples = { ctx -> IconStylePreviewRepository.loadGlassExamples(ctx, resolved) },
        modifier = Modifier.padding(horizontal = PageSpacing.gutter).padding(top = 12.dp, bottom = 12.dp),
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
    minimum: Int = 0,
    centerLabel: String? = null,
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
                    onValueChange = { onValueChange(it.roundToInt().coerceIn(minimum, 100)) },
                    onValueChangeFinished = onValueChangeFinished,
                    valueRange = minimum.toFloat()..100f,
                    steps = 0,
                    enabled = enabled,
                    modifier = Modifier.testTag(tag).semantics {
                        contentDescription = title
                        if (!enabled) disabled()
                        setProgress { target ->
                            if (!enabled) return@setProgress false
                            onValueChange(target.roundToInt().coerceIn(minimum, 100))
                            onValueChangeFinished()
                            true
                        }
                    },
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(startLabel, style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    if (centerLabel != null) Text(centerLabel, style = MiuixTheme.textStyles.footnote1,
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
