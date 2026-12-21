package io.github.suzukinatsume.monoiconglass.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import io.github.suzukinatsume.monoiconglass.config.ConfigManager
import io.github.suzukinatsume.monoiconglass.config.SystemAccent
import io.github.suzukinatsume.monoiconglass.ui.screens.SettingsScreen
import io.github.suzukinatsume.monoiconglass.ui.settings.rememberUiSettings
import io.github.suzukinatsume.monoiconglass.ui.theme.MonoIconTheme
import top.yukonga.miuix.kmp.theme.ThemePaletteStyle

@Composable
fun MonoIconApp() {
    val settings = rememberUiSettings()
    val systemDensity = LocalDensity.current
    val systemAccent by ConfigManager.systemAccent.collectAsState()

    MonoIconTheme(
        seedColor = systemAccent.swatchArgb,
        paletteStyle = if (systemAccent == SystemAccent.GRAPHITE) {
            ThemePaletteStyle.Monochrome
        } else {
            ThemePaletteStyle.TonalSpot
        },
        darkTheme = isSystemInDarkTheme(),
    ) {
        CompositionLocalProvider(LocalDensity provides Density(systemDensity.density * settings.pageScale, systemDensity.fontScale)) {
            SettingsScreen()
        }
    }
}
