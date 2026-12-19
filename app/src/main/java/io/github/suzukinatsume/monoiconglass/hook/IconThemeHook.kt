package io.github.suzukinatsume.monoiconglass.hook

import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface
import java.lang.reflect.Method

class IconThemeHook : XposedModule() {
    override fun onSystemServerStarting(param: XposedModuleInterface.SystemServerStartingParam) {
        runCatching { ThemeArchiveObserver.start(this, param.classLoader) }
            .onFailure { android.util.Log.w("GlassIcon", "Theme observer unavailable", it) }
    }

    override fun onPackageLoaded(param: XposedModuleInterface.PackageLoadedParam) {
        if (param.isFirstPackage && param.packageName == "com.android.systemui" && HyperOs4Environment.isVersion4()) {
            runCatching { HyperOs4SystemEvents.install(this) }
                .onFailure { android.util.Log.w("GlassIcon", "System events unavailable", it) }
        }
    }
}

internal object HookRegistry {
    fun intercept(api: XposedInterface, method: Method, block: (XposedInterface.Chain) -> Any?) {
        api.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept { chain -> block(chain) }
    }
}
