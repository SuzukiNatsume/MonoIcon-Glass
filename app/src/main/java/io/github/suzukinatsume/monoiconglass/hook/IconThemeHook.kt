package io.github.suzukinatsume.monoiconglass.hook

import android.os.Build
import android.os.Process
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface
import io.github.suzukinatsume.monoiconglass.BuildConfig
import io.github.suzukinatsume.monoiconglass.config.ConfigManager
import io.github.suzukinatsume.monoiconglass.logging.LogcatLogger
import io.github.suzukinatsume.monoiconglass.logging.logw
import io.github.suzukinatsume.monoiconglass.theme.ThemeManager

private const val TAG = "MonoIcon.Hook"

/** HyperOS 4 SystemUI and system-framework entry point. */
class IconThemeHook : XposedModule() {

    init {
        runCatching {
            LogcatLogger.setDebugEnabled(BuildConfig.DEBUG)
            android.util.Log.i(
                TAG,
                "═══ SukaIcon v${BuildConfig.VERSION_NAME} loaded — PID=${Process.myPid()} SDK=${Build.VERSION.SDK_INT} debugLog=${BuildConfig.DEBUG} ═══",
            )
        }
    }

    override fun onSystemServerStarting(param: XposedModuleInterface.SystemServerStartingParam) {
        runCatching { ThemeArchiveObserver.start(this, param.classLoader) }.onFailure {
            logw(TAG, "Theme archive monitoring unavailable: ${it.message}")
        }
    }

    override fun onPackageLoaded(param: XposedModuleInterface.PackageLoadedParam) {
        if (param.packageName != "com.android.systemui" || !param.isFirstPackage ||
            !HyperOs4Environment.isVersion4()
        ) return

        HookDiagnostics.start(this, param.packageName, param.packageName)
        ConfigManager.initForHooks(this)
        ThemeManager.initForHooks(this)

        HookRegistry.install("HyperOs4SystemEvents", required = false) {
            HyperOs4SystemEvents.install(this)
        }
        if (!ConfigManager.isEnabled()) {
            HookRegistry.skipPending("Module disabled")
            return
        }

        val classLoader = param.getDefaultClassLoader()
        HookRegistry.install("SystemUiNotificationIcons", required = false) {
            SystemUiIconHooks.install(this, classLoader)
        }
        HookRegistry.install("SystemUiStyledIconGuard", required = false) {
            SystemUiIconHooks.installStyledIconGuard(this, classLoader)
        }
        android.util.Log.i(TAG, "Hooks installed: ${HookRegistry.installedCount}/${HookRegistry.size}")
        android.util.Log.i(TAG, HookRegistry.statusReport())
    }
}
