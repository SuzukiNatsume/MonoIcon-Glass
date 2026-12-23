package io.github.suzukinatsume.monoiconglass.hook.glass

import android.content.Context
import android.os.Handler
import android.view.View
import android.view.ViewGroup
import io.github.libxposed.api.XposedInterface
import io.github.suzukinatsume.monoiconglass.hook.CoverSheetMath
import io.github.suzukinatsume.monoiconglass.hook.HookRegistry
import io.github.suzukinatsume.monoiconglass.hook.NotificationCoverSheetController

internal enum class ShadeProviderKind { COMBINED, NOTIFICATION, CONTROL_CENTER }

/**
 * Manages full-screen Notification / Control Center shade backdrop blur and the iOS 27-style
 * lockscreen wallpaper Cover Sheet pull-down transition.
 */
internal class GlassShadeBackdrop(
    private val main: Handler,
    private val isGlassEnabled: () -> Boolean,
    private val notifBlurPercent: () -> Int,
    private val ctrlBlurPercent: () -> Int,
    private val notifTintPercent: () -> Int,
    private val isLockscreenBackdropEnabled: () -> Boolean,
    private val onBlendSourceChanged: () -> Unit,
    private val onCoverSheetModeChanged: (useCover: Boolean, active: Boolean) -> Unit,
    private val onShadeScaleChanged: () -> Unit,
) {
    val coverSheet = NotificationCoverSheetController { syncCoverSheetAndBackdrop() }
    val shadeViews = java.util.WeakHashMap<View, ShadeProviderKind>()
    val shadeBaseRadii = java.util.WeakHashMap<View, IntArray>()

    @Volatile
    private var shadeController: Any? = null
    var lastNotifRatio = 0f
        private set
    var lastCtrlRatio = 0f
        private set
    var lastIsSwitching = false
        private set
    var lastSwitchProgress = 1f
        private set
    var lastIsKeyguard = false
        private set
    private var hasCombinedState = false
    private var framePending = false
    private val updateFrame = android.view.Choreographer.FrameCallback {
        framePending = false
        runCatching {
            if (hasCombinedState) syncCoverSheetAndBackdrop() else pollShadeStateFromController()
        }
    }

    // The combined flow and up to three provider writes describe one display frame.
    // Keep the latest complete tuple, including switch progress when both ratios stay at 1.
    private fun requestBackdropFrame() {
        if (framePending) return
        framePending = true
        android.view.Choreographer.getInstance().postFrameCallback(updateFrame)
    }

    private var lastShadeScale = -1f
    private var lastCoverMode = false

    private var fShadeBlurController: java.lang.reflect.Field? = null
    private var fKeyguardDelegate: java.lang.reflect.Field? = null
    private var fShadeWindowView: java.lang.reflect.Field? = null
    private var fNotifPanelView: java.lang.reflect.Field? = null
    private var fAppContext: java.lang.reflect.Field? = null
    private var fCombinedProvider: java.lang.reflect.Field? = null
    private var fNotifProvider: java.lang.reflect.Field? = null
    private var fCtrlProvider: java.lang.reflect.Field? = null
    private var fProviderView: java.lang.reflect.Field? = null
    private var fBlendThis0: java.lang.reflect.Field? = null
    private var mGetNotifBlurState: java.lang.reflect.Method? = null
    private var mGetCtrlBlurState: java.lang.reflect.Method? = null
    private var mStateFlowGetValue: java.lang.reflect.Method? = null
    private var mLazyGet: java.lang.reflect.Method? = null
    private var fIsKeyguardShowing: java.lang.reflect.Field? = null

    fun isCoverSheetActive(): Boolean =
        isLockscreenBackdropEnabled() && !lastIsKeyguard && coverSheet.isBackingNotifications

    fun isCoverSheetActiveFor(view: View): Boolean =
        isLockscreenBackdropEnabled() && !lastIsKeyguard && coverSheet.isBackingView(view)

    // Never fall through to the other state's provider while SystemUI is attaching.
    fun controlBlendSource(): View? =
        if (lastIsKeyguard) lockedControlSource() else unlockedControlSource()

    private fun lockedControlSource(): View? =
        shadeViews.entries.firstOrNull {
            it.value == ShadeProviderKind.CONTROL_CENTER && it.key.isAttachedToWindow
        }?.key

    private fun unlockedControlSource(): View? {
        val window = shadeController?.let { unwrapLazy(runCatching { fShadeWindowView?.get(it) }.getOrNull()) as? View }
        return window?.takeIf { it.isAttachedToWindow } ?: shadeViews.entries.firstOrNull {
            it.value == ShadeProviderKind.COMBINED && it.key.isAttachedToWindow
        }?.key
    }

    private var lastSource = java.lang.ref.WeakReference<View>(null)

    fun effectiveShadeScale(kind: ShadeProviderKind): Float = when (kind) {
        ShadeProviderKind.NOTIFICATION ->
            if (isLockscreenBackdropEnabled() && coverSheet.isWallpaperReady && !lastIsKeyguard) 0f
            else notifBlurPercent().coerceIn(0, 100) / 100f
        ShadeProviderKind.CONTROL_CENTER ->
            ctrlBlurPercent().coerceIn(0, 100) / 100f
        ShadeProviderKind.COMBINED ->
            CoverSheetMath.combinedBackdropScale(
                notifRatio = lastNotifRatio,
                ctrlRatio = lastCtrlRatio,
                isSwitching = lastIsSwitching,
                switchProgress = lastSwitchProgress,
                notifBlurPercent = notifBlurPercent(),
                ctrlBlurPercent = ctrlBlurPercent(),
                lockscreenBackdrop = isLockscreenBackdropEnabled() && coverSheet.isWallpaperReady,
                isKeyguard = lastIsKeyguard,
            )
    }

    fun install(api: XposedInterface, loader: ClassLoader) {
        runCatching {
            mStateFlowGetValue = runCatching {
                loader.loadClass("kotlinx.coroutines.flow.StateFlow").getMethod("getValue")
            }.getOrNull()
            mLazyGet = runCatching {
                loader.loadClass("dagger.Lazy").getMethod("get")
            }.getOrNull()

            val blurCtrlClass = loader.loadClass("com.miui.systemui.shade.blur.ShadeBlurController")
            mGetNotifBlurState = runCatching { blurCtrlClass.getMethod("getNotificationBlurRatioState") }.getOrNull()
            mGetCtrlBlurState = runCatching { blurCtrlClass.getMethod("getControlCenterBlurRatioState") }.getOrNull()

            val ctrlClass = loader.loadClass("com.miui.systemui.shade.blur.ShadeBlendBlurControllerImpl")
            fShadeBlurController = runCatching { ctrlClass.getDeclaredField("shadeBlurController").apply { isAccessible = true } }.getOrNull()
            fKeyguardDelegate = runCatching { ctrlClass.getDeclaredField("keyguardDelegate").apply { isAccessible = true } }.getOrNull()
            fShadeWindowView = runCatching { ctrlClass.getDeclaredField("shadeWindowView").apply { isAccessible = true } }.getOrNull()
            fNotifPanelView = runCatching { ctrlClass.getDeclaredField("notificationPanelView").apply { isAccessible = true } }.getOrNull()
            fAppContext = runCatching { ctrlClass.getDeclaredField("applicationContext").apply { isAccessible = true } }.getOrNull()
            fCombinedProvider = runCatching { ctrlClass.getDeclaredField("combinedBlurProvider").apply { isAccessible = true } }.getOrNull()
            fNotifProvider = runCatching { ctrlClass.getDeclaredField("notificationBlurProvider").apply { isAccessible = true } }.getOrNull()
            fCtrlProvider = runCatching { ctrlClass.getDeclaredField("controlCenterBlurProvider").apply { isAccessible = true } }.getOrNull()

            val providerClass = loader.loadClass("com.miui.systemui.shade.blur.ShadeBlendBlurControllerImpl\$BlurProvider")
            val viewField = providerClass.getDeclaredField("view").apply { isAccessible = true }
            fProviderView = viewField

            runCatching {
                val startMethod = ctrlClass.getDeclaredMethod("start")
                HookRegistry.intercept(api, startMethod) { chain ->
                    shadeController = chain.thisObject
                    val res = chain.proceed()
                    chain.thisObject?.let { registerAllProviderViews(it) }
                    res
                }
            }

            runCatching {
                val combineClass = loader.loadClass("com.miui.systemui.shade.blur.ShadeBlurController\$combinedBlurRatio\$1")
                val invokeMethod = combineClass.declaredMethods.firstOrNull {
                    it.name == "invoke" && it.parameterTypes.size == 5
                }
                if (invokeMethod != null) {
                    HookRegistry.intercept(api, invokeMethod) { chain ->
                        val n = (chain.getArg(0) as? Number)?.toFloat()?.coerceIn(0f, 1f)
                        val c = (chain.getArg(1) as? Number)?.toFloat()?.coerceIn(0f, 1f)
                        val sw = chain.getArg(2) as? Boolean
                        val sp = (chain.getArg(3) as? Number)?.toFloat()?.coerceIn(0f, 1f)
                        if (n != null && c != null && sw != null && sp != null) {
                            val applyState = {
                                lastNotifRatio = n
                                lastCtrlRatio = c
                                lastIsSwitching = sw
                                lastSwitchProgress = sp
                                hasCombinedState = true
                                requestBackdropFrame()
                            }
                            if (main.looper.isCurrentThread) applyState() else main.post { applyState() }
                        }
                        chain.proceed()
                    }
                }
            }

            val setter = providerClass.getDeclaredMethod("setBlurRatio", Float::class.javaPrimitiveType)
            HookRegistry.intercept(api, setter) { chain ->
                if (main.looper.isCurrentThread) {
                    val provider = chain.thisObject
                    val ctrlObj = shadeController
                    val kind = when {
                        ctrlObj != null && provider === runCatching { fNotifProvider?.get(ctrlObj) }.getOrNull() ->
                            ShadeProviderKind.NOTIFICATION
                        ctrlObj != null && provider === runCatching { fCtrlProvider?.get(ctrlObj) }.getOrNull() ->
                            ShadeProviderKind.CONTROL_CENTER
                        else -> ShadeProviderKind.COMBINED
                    }
                    (viewField.get(provider) as? View)?.let {
                        if (shadeViews.put(it, kind) != kind) requestBackdropFrame()
                    }
                    if (!hasCombinedState) requestBackdropFrame()
                }
                chain.proceed()
            }

            runCatching {
                val blendClass = loader.loadClass("com.miui.systemui.shade.blur.ShadeBlendBlurControllerImpl\$BlendBackground")
                fBlendThis0 = runCatching { blendClass.getDeclaredField("this\$0").apply { isAccessible = true } }.getOrNull()
                val applyBlend = blendClass.getDeclaredMethod("applyBlendColors")
                HookRegistry.intercept(api, applyBlend) { chain ->
                    if (shadeController == null) {
                        val owner = runCatching { fBlendThis0?.get(chain.thisObject) }.getOrNull()
                        if (owner != null) {
                            shadeController = owner
                            registerAllProviderViews(owner)
                        }
                    }
                    chain.proceed()
                }
            }
        }
    }

    fun pollShadeStateFromController() {
        val ctrlObj = shadeController ?: return
        val blurCtrl = unwrapLazy(runCatching { fShadeBlurController?.get(ctrlObj) }.getOrNull())
        if (blurCtrl != null) {
            val nFlow = runCatching { mGetNotifBlurState?.invoke(blurCtrl) }.getOrNull()
            val cFlow = runCatching { mGetCtrlBlurState?.invoke(blurCtrl) }.getOrNull()
            if (nFlow != null) lastNotifRatio = readFloatFlow(nFlow)
            if (cFlow != null) lastCtrlRatio = readFloatFlow(cFlow)
        }
        syncCoverSheetAndBackdrop()
    }

    fun syncCoverSheetAndBackdrop() {
        val ctrlObj = shadeController
        var panelView: ViewGroup? = null
        var appCtx: Context? = null
        if (ctrlObj != null) {
            val locked = readKeyguardShowing(ctrlObj)
            val changed = lastIsKeyguard != locked
            lastIsKeyguard = locked
            val source = controlBlendSource()
            if (changed || lastSource.get() !== source) {
                lastSource = java.lang.ref.WeakReference(source)
                onBlendSourceChanged()
            }
            val shadeWindow = unwrapLazy(runCatching { fShadeWindowView?.get(ctrlObj) }.getOrNull()) as? ViewGroup
            val notifPanel = unwrapLazy(runCatching { fNotifPanelView?.get(ctrlObj) }.getOrNull()) as? ViewGroup
            // Keep wallpaper stationary while the notification container slides horizontally.
            panelView = shadeWindow ?: notifPanel
            appCtx = runCatching { fAppContext?.get(ctrlObj) as? Context }.getOrNull() ?: panelView?.context
        }
        coverSheet.update(
            panelView = panelView,
            appContext = appCtx,
            notifRatio = lastNotifRatio,
            ctrlRatio = lastCtrlRatio,
            isSwitching = lastIsSwitching,
            switchProgress = lastSwitchProgress,
            isKeyguard = lastIsKeyguard,
            enabled = isLockscreenBackdropEnabled(),
            notifBlurPercent = notifBlurPercent(),
        )
        val useCover = isCoverSheetActive()
        if (useCover != lastCoverMode) {
            lastCoverMode = useCover
            onCoverSheetModeChanged(useCover, isGlassEnabled())
        }
        val combinedScale = effectiveShadeScale(ShadeProviderKind.COMBINED)
        if (kotlin.math.abs(combinedScale - lastShadeScale) > 0.005f) {
            lastShadeScale = combinedScale
            onShadeScaleChanged()
        }
    }

    private fun readFloatFlow(flow: Any?): Float {
        if (flow == null) return 0f
        val getter = mStateFlowGetValue ?: return 0f
        return (runCatching { getter.invoke(flow) as? Number }.getOrNull()?.toFloat() ?: 0f).coerceIn(0f, 1f)
    }

    private fun readBoolFlow(flow: Any?): Boolean {
        if (flow == null) return false
        val getter = mStateFlowGetValue ?: return false
        return runCatching { getter.invoke(flow) as? Boolean }.getOrNull() ?: false
    }

    private fun unwrapLazy(lazy: Any?): Any? {
        if (lazy == null) return null
        val getter = mLazyGet ?: return null
        return runCatching { getter.invoke(lazy) }.getOrNull()
    }

    private fun readKeyguardShowing(ctrlObj: Any): Boolean {
        val kgDelegate = unwrapLazy(runCatching { fKeyguardDelegate?.get(ctrlObj) }.getOrNull()) ?: return false
        val field = fIsKeyguardShowing ?: runCatching {
            kgDelegate.javaClass.getDeclaredField("isKeyguardShowing").apply { isAccessible = true }
        }.getOrNull()?.also { fIsKeyguardShowing = it } ?: return false
        return readBoolFlow(runCatching { field.get(kgDelegate) }.getOrNull())
    }

    private fun registerAllProviderViews(ctrlObj: Any) {
        val vf = fProviderView ?: return
        runCatching {
            fCombinedProvider?.get(ctrlObj)?.let { p ->
                (vf.get(p) as? View)?.let { shadeViews[it] = ShadeProviderKind.COMBINED }
            }
            fNotifProvider?.get(ctrlObj)?.let { p ->
                (vf.get(p) as? View)?.let { shadeViews[it] = ShadeProviderKind.NOTIFICATION }
            }
            fCtrlProvider?.get(ctrlObj)?.let { p ->
                (vf.get(p) as? View)?.let { shadeViews[it] = ShadeProviderKind.CONTROL_CENTER }
            }
        }
    }
}
