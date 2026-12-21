package io.github.suzukinatsume.monoiconglass.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import io.github.suzukinatsume.monoiconglass.ui.settings.InstalledAppsPermission
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import io.github.suzukinatsume.monoiconglass.ui.settings.rememberUiSettings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.suzukinatsume.monoiconglass.config.ConfigManager
import io.github.suzukinatsume.monoiconglass.theme.wallpaper.WallpaperSourceRepository
import io.github.suzukinatsume.monoiconglass.ui.screens.SettingsScreen
import io.github.suzukinatsume.monoiconglass.ui.theme.MonoIconTheme
import io.github.suzukinatsume.monoiconglass.ui.theme.paletteStyleForVariant

/**
 * Root composable for the MonoIcon configuration UI.
 *
 * Keeps icon rendering preferences in ConfigManager and observes the manager's
 * separate theme and scale preferences, as in KernelSU.
 */
@Composable
fun MonoIconApp(
    canCustomizeAppIcons: Boolean = InstalledAppsPermission.isGranted(LocalContext.current),
    onRequestInstalledAppsPermission: (() -> Unit)? = null,
) {
    val settings = rememberUiSettings()
    val systemDensity = LocalDensity.current
    var variant by remember { mutableStateOf(ConfigManager.getVariantIdFromUi()) }
    val wallpaper by WallpaperSourceRepository.state.collectAsState()
    val wallpaperColorMode by ConfigManager.wallpaperColorMode.collectAsState()
    val systemAccent by ConfigManager.systemAccent.collectAsState()
    val seedColor = systemAccent.swatchArgb

    MonoIconTheme(
        seedColor = seedColor,
        paletteStyle = if (systemAccent == io.github.suzukinatsume.monoiconglass.config.SystemAccent.GRAPHITE) {
            top.yukonga.miuix.kmp.theme.ThemePaletteStyle.Monochrome
        } else {
            paletteStyleForVariant(variant)
        },
        darkTheme = isSystemInDarkTheme(),
    ) {
        CompositionLocalProvider(LocalDensity provides Density(systemDensity.density * settings.pageScale, systemDensity.fontScale)) {
            SettingsScreen(
                variant = variant,
                onVariantChange = { variant = it },
                canCustomizeAppIcons = canCustomizeAppIcons,
                onRequestInstalledAppsPermission = onRequestInstalledAppsPermission,
            )
        }
    }
}
