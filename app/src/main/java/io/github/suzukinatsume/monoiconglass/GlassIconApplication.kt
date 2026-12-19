package io.github.suzukinatsume.monoiconglass

import android.app.Application
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import io.github.suzukinatsume.monoiconglass.config.ConfigManager
import io.github.suzukinatsume.monoiconglass.hook.HyperOs4ThemeSync
import kotlinx.coroutines.flow.MutableStateFlow

class GlassIconApplication : Application() {
    internal val service = MutableStateFlow<XposedService?>(null)

    override fun onCreate() {
        super.onCreate()
        ConfigManager.init(this)
        HyperOs4ThemeSync.init(this)
        XposedServiceHelper.registerListener(object : XposedServiceHelper.OnServiceListener {
            override fun onServiceBind(service: XposedService) {
                this@GlassIconApplication.service.value = service
            }

            override fun onServiceDied(service: XposedService) {
                this@GlassIconApplication.service.compareAndSet(service, null)
            }
        })
    }
}
