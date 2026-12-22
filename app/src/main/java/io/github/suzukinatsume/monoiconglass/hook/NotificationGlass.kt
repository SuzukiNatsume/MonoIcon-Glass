package io.github.suzukinatsume.monoiconglass.hook

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.view.Choreographer
import android.view.View
import android.view.ViewGroup
import kotlin.math.roundToInt
import io.github.libxposed.api.XposedInterface
import io.github.suzukinatsume.monoiconglass.config.ConfigManager

/** Operate on each surface’s resolved profile, never on the shared ROM presets. */
internal object NotificationGlass {
    // Zero-based slots verified in MIUISystemUIPlugin BionicsToken.toBionicsParams.
    private const val RED = 11
    private const val GREEN = 12
    private const val BLUE = 13
    private const val ALPHA = 14
    private const val INNER_MIX = 16
    private const val SHAPE_EDGE_PX = 19
    private const val SHAPE_EDGE_POW = 20
    private const val SHAPE_THICKNESS_PX = 21
    private const val REFLECTION_LIGHTEN = 23
    private const val REFRACT_IOR = 32

    // iOS 27 Clear limit retains ~1.5dp soft blur (~10% of HyperOS 18dp default) rather than 0px raw cutout.
    private const val MIN_CARD_CLARITY_SCALE = 0.10f
    private const val DARK_FROST_WHITE = 0.92f

    fun clarityScale(percent: Int): Float {
        val t = (100 + percent.coerceIn(-100, 0)) / 100f
        return MIN_CARD_CLARITY_SCALE + (1f - MIN_CARD_CLARITY_SCALE) * t
    }

    fun shadeClarityScale(percent: Int): Float = (100 + percent.coerceIn(-100, 0)) / 100f

    /**
     * Scales PassBlur's shared behind-window capture texture smoothly from ROM default (0.25x)
     * up to full native 1.0x resolution as card clarity approaches -100%.
     */
    fun passTextureScale(percent: Int): Float {
        if (percent >= 0) return 0.25f
        val t = (-percent.coerceIn(-100, 0)) / 100f
        return (0.25f + 0.75f * t).coerceIn(0.25f, 1.0f)
    }

    fun visibleTextureScale(notif: Float, control: Float, notifWeight: Float, controlWeight: Float): Float {
        val total = notifWeight + controlWeight
        if (total <= 0.0001f) return .25f
        return (notif * notifWeight + control * controlWeight) / total
    }

    fun blurAdjustment(shade: Boolean, background: Int, glass: Int) =
        if (shade) background.coerceIn(0, 100) - 100 else glass.coerceIn(-100, 0)

    fun radius(base: Int, percent: Int, shade: Boolean = false): Int {
        if (base <= 0 || percent >= 0) return base
        val scale = if (shade) shadeClarityScale(percent) else clarityScale(percent)
        return (base * scale).roundToInt()
    }

    fun opacity(base: Float, percent: Int, dark: Boolean): Float {
        val t = percent.coerceIn(0, 100) / 100f
        // Calibrated to iOS 27 Tinted limit: frosted translucent sheen (~60% backdrop contrast retained)
        // rather than heavy opaque fill.
        val tint = if (dark) .28f * t else .30f * t + .08f * t * t
        return base + (1f - base) * tint
    }

    /** Transfer optics while retaining the receiving view's bevel dimensions and offsets. */
    fun alignMaterial(profile: FloatArray, panel: FloatArray): FloatArray {
        if (profile.size != 42 || panel.size != 42 || panel.any { !it.isFinite() } ||
            panel[ALPHA] !in 0f..1f) return profile
        return profile.copyOf().also {
            panel.copyInto(it, endIndex = SHAPE_EDGE_PX)
            it[SHAPE_EDGE_POW] = panel[SHAPE_EDGE_POW]
            panel.copyInto(it, destinationOffset = REFLECTION_LIGHTEN, startIndex = REFLECTION_LIGHTEN, endIndex = 37)
        }
    }

    fun adjust(
        profile: FloatArray,
        percent: Int,
        dark: Boolean = false,
        softenEdge: Boolean = false,
    ): FloatArray {
        if (profile.size != 42 || profile[ALPHA] !in 0f..1f || profile.any { !it.isFinite() }) return profile
        val applyTint = percent > 0
        if (!applyTint && !softenEdge) return profile
        return profile.copyOf().also { out ->
            if (softenEdge) {
                // HyperOS 4 defaults (edge=72px, edgePow=3.8, IOR=4.0) compress the entire bevel
                // into the outer ~20% of the rim, looking narrow and harsh. Widening shapeEdgePx
                // and lowering shapeEdgePow (~2.1) yields iOS 27's wider, gentler liquid-glass bevel.
                val baseEdge = profile[SHAPE_EDGE_PX]
                if (baseEdge > 0f) {
                    val widenedEdge = (baseEdge * 1.45f).coerceAtMost(140f)
                    out[SHAPE_EDGE_PX] = widenedEdge
                    val baseThickness = profile[SHAPE_THICKNESS_PX]
                    if (baseThickness > 0f) {
                        out[SHAPE_THICKNESS_PX] = maxOf(baseThickness * 1.20f, widenedEdge * 1.12f)
                    }
                }
                val basePow = profile[SHAPE_EDGE_POW]
                if (basePow > 2.2f) {
                    out[SHAPE_EDGE_POW] = (basePow * 0.56f).coerceIn(1.8f, 2.3f)
                }
                val baseLighten = profile[REFLECTION_LIGHTEN]
                if (baseLighten > 0f) {
                    out[REFLECTION_LIGHTEN] = baseLighten * 0.85f
                }
                val baseIor = profile[REFRACT_IOR]
                if (baseIor > 2.6f && baseIor <= 6f) {
                    out[REFRACT_IOR] = 2.6f + (baseIor - 2.6f) * 0.45f
                }
            }
            if (applyTint) {
                val t = percent.coerceIn(0, 100) / 100f
                out[ALPHA] = opacity(profile[ALPHA], percent, dark)
                if (dark) {
                    // Match iOS 27 dark-mode Tinted glass: lift neutral dark uGlassColor toward
                    // frosted cool-white instead of darkening cards toward black.
                    val r = profile[RED]
                    val g = profile[GREEN]
                    val b = profile[BLUE]
                    if (r in 0f..1f && g in 0f..1f && b in 0f..1f &&
                        maxOf(r, g, b) - minOf(r, g, b) <= 0.15f) {
                        val lift = 0.85f * t
                        if (r < DARK_FROST_WHITE) out[RED] = r + (DARK_FROST_WHITE - r) * lift
                        if (g < DARK_FROST_WHITE) out[GREEN] = g + (DARK_FROST_WHITE - g) * lift
                        if (b < DARK_FROST_WHITE) out[BLUE] = b + (DARK_FROST_WHITE - b) * lift
                    }
                    val mix = profile[INNER_MIX]
                    if (mix in 0f..1f) {
                        out[INNER_MIX] = mix + (1f - mix) * (0.22f * t)
                    }
                }
            }
        }
    }
}

internal enum class PanelKind { NOTIFICATION, CONTROL_CENTER, VOLUME }
private enum class ShadeProviderKind { COMBINED, NOTIFICATION, CONTROL_CENTER }

internal object NotificationGlassHook {
    private val originals = java.util.WeakHashMap<View, FloatArray>()
    private val main by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private var listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener? = null

    private val shadeViews = java.util.WeakHashMap<View, ShadeProviderKind>()
    private val shadeBaseRadii = java.util.WeakHashMap<View, IntArray>()
    private var glassEnabled = true
    private var notifTint = 0
    private var notifBlur = 100
    private var ctrlTint = 0
    private var ctrlBlur = 100
    private var lockscreenBackdrop = false

    private val coverSheet = NotificationCoverSheetController { syncCoverSheetAndBackdrop() }
    @Volatile private var shadeController: Any? = null
    private var lastNotifRatio = 0f
    private var lastCtrlRatio = 0f
    private var lastIsSwitching = false
    private var lastSwitchProgress = 1f
    private var lastIsKeyguard = false
    private var lastShadeScale = -1f

    // Reflection handles for ShadeBlendBlurControllerImpl / ShadeBlurController (resolved once on install).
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
    private var setBgBlurRadiusMethod: java.lang.reflect.Method? = null

    private data class LocalState(
        val radius: Int,
        val mode: Int,
        val pass: Boolean,
        val passScale: Float,
        val blurType: Int,
        val container: View?,
    )
    private val local = java.util.WeakHashMap<View, LocalState>()
    private val sharedContainers = java.util.WeakHashMap<View, LocalState>()
    private val bypassedBlendViews = java.util.WeakHashMap<View, Boolean>()
    private val floatingBackgroundRadii = java.util.WeakHashMap<View, Int>()
    private val headsUpCards = java.util.WeakHashMap<View, Boolean>()
    private val compactVolumeCards = java.util.WeakHashMap<View, Boolean>()

    private fun isCompactVolumeCard(view: View): Boolean = compactVolumeCards.getOrPut(view) {
        view.id != View.NO_ID && runCatching {
            view.resources.getResourceEntryName(view.id) in compactVolumeGlassIds
        }.getOrDefault(false)
    }

    private val compactVolumeGlassIds = setOf(
        "volume_column_slider",
        "volume_column_slider_bg_glass",
        "miui_standard_btn",
        "bg_blur",
    )
    private val compactVolumeRingerIds = setOf("miui_standard_btn", "bg_blur")
    private val compactVolumeRingerCards = java.util.WeakHashMap<View, Boolean>()

    private fun isCompactVolumeRingerButton(view: View): Boolean = compactVolumeRingerCards.getOrPut(view) {
        view.id != View.NO_ID && runCatching {
            view.resources.getResourceEntryName(view.id) in compactVolumeRingerIds
        }.getOrDefault(false)
    }
    private val attachWatched = java.util.WeakHashMap<View, Boolean>()
    private var applying = false

    private class CardBlur {
        private val type = View::class.java
        private val radius = type.getDeclaredMethod("getMiBackgroundBlurRadius")
        private val mode = type.getDeclaredMethod("getMiBackgroundBlurMode")
        private val pass = type.getDeclaredMethod("getPassWindowBlurEnabled")
        private val passScale = runCatching { type.getDeclaredMethod("getPassTextureScale") }.getOrNull()
        private val blurType = runCatching { type.getDeclaredMethod("getMiBackgroundBlurType") }.getOrNull()
        private val viewBlurMode = runCatching { type.getDeclaredMethod("getMiViewBlurMode") }.getOrNull()
        private val getContainer = runCatching { type.getDeclaredMethod("getBackGroundBlurContainer") }.getOrNull()
        private val chooseContainer = runCatching {
            type.getDeclaredMethod("chooseBackgroundBlurContainer", View::class.java)
        }.getOrNull()
        private val setMode = type.getDeclaredMethod("setMiBackgroundBlurMode", Integer.TYPE)
        private val setPass = type.getDeclaredMethod("setPassWindowBlurEnabled", Boolean::class.javaPrimitiveType)
        private val setRadius = type.getDeclaredMethod("setMiBackgroundBlurRadius", Integer.TYPE)
        private val setGlass = type.getDeclaredMethod("setMiGlassBlurRadius", Integer.TYPE, Integer.TYPE)
        private val setBlurType = runCatching {
            type.getDeclaredMethod("setMiBackgroundBlurType", Integer.TYPE)
        }.getOrNull()
        private val disableContainBelow = runCatching {
            type.getDeclaredMethod("disableMiBackgroundContainBelow", Boolean::class.javaPrimitiveType)
        }.getOrNull()
        private val setPassScale = runCatching {
            type.getDeclaredMethod("setPassTextureScale", Float::class.javaPrimitiveType)
        }.getOrNull()

        private data class SharedStyle(val radius: Int, val textureScale: Float, val clear: Boolean, val cover: Boolean)
        private val appliedSharedStyles = java.util.WeakHashMap<View, SharedStyle>()

        private fun captureState(view: View) = LocalState(
            radius = radius.invoke(view) as Int,
            mode = mode.invoke(view) as Int,
            pass = pass.invoke(view) as Boolean,
            passScale = (runCatching { passScale?.invoke(view) as? Float }.getOrNull() ?: 0.25f),
            blurType = (runCatching { blurType?.invoke(view) as? Int }.getOrNull() ?: 0),
            container = runCatching { getContainer?.invoke(view) as? View }.getOrNull(),
        )

        private fun setBlurTypeIfChanged(view: View, targetType: Int) {
            val currentType = runCatching { blurType?.invoke(view) as? Int }.getOrNull() ?: -1
            if (currentType != targetType) {
                runCatching { setBlurType?.invoke(view, targetType) }
            }
        }

        private fun setPassScaleIfChanged(view: View, targetScale: Float) {
            val currentScale = runCatching { passScale?.invoke(view) as? Float }.getOrNull() ?: -1f
            if (kotlin.math.abs(currentScale - targetScale) > 0.01f) {
                runCatching { setPassScale?.invoke(view, targetScale) }
            }
        }

        private fun redirectBlendViewToStockShade(view: View, stockShade: View) {
            if (view in originals || view in shadeViews || view in sharedContainers) return
            val current = runCatching { getContainer?.invoke(view) as? View }.getOrNull()
            // Never override an explicit mirrorBlurProvider when user is dragging Brightness mirror.
            if (current != null && current !== stockShade && current !in sharedContainers) return
            bypassedBlendViews[view] = true
            if (current !== stockShade) {
                runCatching { chooseContainer?.invoke(view, stockShade) }
            }
        }

        private fun redirectNonGlassBlendChildren(root: View, stockShade: View) {
            if (root !is ViewGroup) return
            for (i in 0 until root.childCount) {
                val child = root.getChildAt(i) ?: continue
                val vbm = runCatching { viewBlurMode?.invoke(child) as? Int }.getOrNull() ?: 0
                if (vbm > 0 && child !in originals) {
                    redirectBlendViewToStockShade(child, stockShade)
                }
                if (child is ViewGroup) {
                    redirectNonGlassBlendChildren(child, stockShade)
                }
            }
        }

        fun ensureBlendViewBypassesSharedContainer(view: View) {
            if (applying || view in originals || view in shadeViews || view in sharedContainers) return
            if (sharedContainers.keys.none { it.javaClass.name.contains("ControlCenter") }) return
            val stockShade = combinedShadeContainer() ?: return
            applying = true
            try {
                redirectBlendViewToStockShade(view, stockShade)
            } finally {
                applying = false
            }
        }

        fun configureSharedContainer(
            container: View,
            enable: Boolean,
            clearMode: Boolean,
            r: Int,
            tintPercent: Int,
            inWindowBackdrop: Boolean,
        ) {
            if (!enable && container !in sharedContainers) return
            val style = SharedStyle(r, if (clearMode) NotificationGlass.passTextureScale(tintPercent) else 0f,
                clearMode, inWindowBackdrop)
            if (enable && appliedSharedStyles[container] == style) return
            val isNew = container !in sharedContainers
            val state = sharedContainers.getOrPut(container) { captureState(container) }
            if (enable) {
                // For in-window CoverSheet sampling (pass=false), HWUI requires radius >= 1 to
                // capture the in-window canvas snapshot into container->mBBF+#0x588 for MiGlass.
                // For Control Center (pass=true), keep radius=0 so the shared container only runs
                // the single MiGlass pass, and redirect non-MiGlass setMiViewBlurMode(1) children
                // (Brightness & Volume slider progress fills) directly to NotificationShadeWindowView.
                setRadius.invoke(container, if (inWindowBackdrop) r.coerceAtLeast(1) else 0)
                // MiGlassFilter reads small/big glass blur radius from its container's mBBF (#0x3c0/#0x3c4)
                // and caches the single blurred image in container->mBBF+#0x588 for all child tiles.
                setGlass.invoke(container, r, r)
                setMode.invoke(container, 1)
                if (inWindowBackdrop) {
                    // Sample in-window CoverSheetHost directly below NotificationPanelView.
                    setPass.invoke(container, false)
                    runCatching { disableContainBelow?.invoke(container, false) }
                    setBlurTypeIfChanged(container, if (clearMode) 2 else state.blurType)
                } else {
                    setPass.invoke(container, true)
                    // Keep the Control Center's capture scheduler. Type 2 removes the
                    // platform interval and repeatedly resamples the full window during interaction.
                    val forceUnthrottled = clearMode && !container.javaClass.name.contains("ControlCenter")
                    setBlurTypeIfChanged(container, if (forceUnthrottled) 2 else state.blurType)
                    runCatching { disableContainBelow?.invoke(container, clearMode) }
                    setPassScaleIfChanged(
                        container,
                        if (clearMode) NotificationGlass.passTextureScale(tintPercent) else state.passScale,
                    )
                    if (isNew && container.javaClass.name.contains("ControlCenter")) {
                        combinedShadeContainer()?.let { stockShade ->
                            redirectNonGlassBlendChildren(container, stockShade)
                        }
                    }
                }
                appliedSharedStyles[container] = style
            } else {
                appliedSharedStyles.remove(container)
                setRadius.invoke(container, state.radius)
                setGlass.invoke(container, state.radius, state.radius)
                setMode.invoke(container, state.mode)
                setPass.invoke(container, state.pass)
                setBlurTypeIfChanged(container, state.blurType)
                runCatching { disableContainBelow?.invoke(container, false) }
                setPassScaleIfChanged(container, state.passScale)
                sharedContainers.remove(container)
                if (container.javaClass.name.contains("ControlCenter")) {
                    bypassedBlendViews.keys.toList().forEach { v ->
                        runCatching { chooseContainer?.invoke(v, null) }
                    }
                    bypassedBlendViews.clear()
                }
            }
        }

        fun restoreSharedContainers(filter: (View) -> Boolean = { true }) {
            if (applying) return
            applying = true
            try {
                sharedContainers.keys.toList().filter(filter).forEach { container ->
                    configureSharedContainer(
                        container = container,
                        enable = false,
                        clearMode = false,
                        r = 0,
                        tintPercent = 0,
                        inWindowBackdrop = false,
                    )
                }
            } finally {
                applying = false
            }
        }

        fun reconfigureNotificationSharedContainers(
            clearMode: Boolean,
            tintPercent: Int,
            inWindowBackdrop: Boolean,
        ) {
            if (applying) return
            applying = true
            try {
                sharedContainers.keys.toList()
                    .filter { it.javaClass.name.contains("Notification") }
                    .forEach { container ->
                        val r = NotificationGlass.radius(
                            (18 * container.resources.displayMetrics.density).roundToInt(),
                            tintPercent,
                        )
                        configureSharedContainer(
                            container = container,
                            enable = true,
                            clearMode = clearMode,
                            r = r,
                            tintPercent = tintPercent,
                            inWindowBackdrop = inWindowBackdrop,
                        )
                    }
            } finally {
                applying = false
            }
        }

        fun applyVolumeBackdrop(view: View) {
            if (applying) return
            val clearMode = ctrlTint < 0
            if (!clearMode && view !in local) return
            applying = true
            try {
                val state = local.getOrPut(view) { captureState(view) }
                setBlurTypeIfChanged(view, if (clearMode) 2 else state.blurType)
                setPassScaleIfChanged(
                    view,
                    if (clearMode) NotificationGlass.passTextureScale(ctrlTint) else state.passScale,
                )
                if (!clearMode) local.remove(view)
            } finally {
                applying = false
            }
        }

        fun apply(view: View, active: Boolean) {
            if (applying || view in shadeViews || view in sharedContainers) return
            val kind = panelKind(view) ?: return
            val tint = tintFor(kind)
            val compactVolume = kind == PanelKind.VOLUME && isCompactVolumeCard(view)
            val headsUp = view in headsUpCards
            val bgBlur = if (compactVolume) ctrlBlur else backgroundBlurFor(kind)
            val useCoverSheet = active && kind == PanelKind.NOTIFICATION && isCoverSheetActiveFor(view)
            val clearMode = active && tint < 0
            val enable = clearMode || useCoverSheet || (active && (kind != PanelKind.VOLUME || compactVolume) && bgBlur < 100)
            if (active && !view.isAttachedToWindow &&
                (enable || (kind == PanelKind.NOTIFICATION && lockscreenBackdrop && !lastIsKeyguard)) &&
                attachWatched.put(view, true) == null) {
                view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) {
                        v.removeOnAttachStateChangeListener(this)
                        attachWatched.remove(v)
                        if (v in originals) runCatching { apply(v, true) }
                    }
                    override fun onViewDetachedFromWindow(v: View) = Unit
                })
            }
            if (!enable && view !in local) return
            applying = true
            try {
                val state = local.getOrPut(view) { captureState(view) }
                val target = NotificationGlass.radius((18 * view.resources.displayMetrics.density).roundToInt(), tint)
                val r = if (enable) target else state.radius

                if (headsUp || compactVolume) {
                    // Floating windows sample their own backdrop. Keep the OEM capture
                    // mode and adjust the two radii without borrowing a shade container.
                    val baseRadius = floatingBackgroundRadii[view] ?: state.radius
                    val localRadius = if (enable) target else baseRadius
                    setGlass.invoke(view, localRadius, localRadius)
                    if (state.mode > 0 || state.pass) {
                        setRadius.invoke(view, if (enable) {
                            NotificationGlass.radius(baseRadius, bgBlur - 100, shade = true)
                        } else baseRadius)
                        setBlurTypeIfChanged(view, if (clearMode) 2 else state.blurType)
                        setPassScaleIfChanged(view, if (clearMode) {
                            NotificationGlass.passTextureScale(tint)
                        } else state.passScale)
                    }
                    if (!enable) local.remove(view)
                    return
                }

                if (kind == PanelKind.VOLUME) {
                    // VolumePanelDialogController has no full-screen BlurProviderView behind it.
                    // Never force mode=1, pass=true, or disableContainBelow=true on child buttons
                    // (such as the expanded mute button), which would punch a transparent hole
                    // through ExpandBlurFrameLayout down to the app behind the dialog.
                    setGlass.invoke(view, r, r)
                    if (state.mode > 0 || state.pass) {
                        setRadius.invoke(view, if (enable) 0 else state.radius)
                        setBlurTypeIfChanged(view, if (clearMode) 2 else state.blurType)
                        setPassScaleIfChanged(
                            view,
                            if (clearMode) NotificationGlass.passTextureScale(tint) else state.passScale,
                        )
                    }
                    if (!enable) local.remove(view)
                    return
                }

                val shared = if (chooseContainer != null) findSharedContainer(view) else null

                if (enable && shared != null) {
                    configureSharedContainer(
                        container = shared,
                        enable = true,
                        clearMode = clearMode,
                        r = r,
                        tintPercent = tint,
                        inWindowBackdrop = useCoverSheet,
                    )
                    setRadius.invoke(view, 0)
                    setGlass.invoke(view, r, r)
                    setMode.invoke(view, 0)
                    runCatching { chooseContainer?.invoke(view, shared) }
                    setPass.invoke(view, state.pass)
                    setBlurTypeIfChanged(view, state.blurType)
                    runCatching { disableContainBelow?.invoke(view, false) }
                    return
                }

                if (enable) {
                    setRadius.invoke(view, if (useCoverSheet) r.coerceAtLeast(1) else 0)
                    setGlass.invoke(view, r, r)
                    setMode.invoke(view, 1)
                    setPass.invoke(view, !useCoverSheet)
                    val forceUnthrottled = clearMode && kind != PanelKind.CONTROL_CENTER
                    setBlurTypeIfChanged(view, if (forceUnthrottled) 2 else state.blurType)
                    runCatching { disableContainBelow?.invoke(view, !useCoverSheet && clearMode) }
                    if (!useCoverSheet) {
                        setPassScaleIfChanged(
                            view,
                            if (clearMode) NotificationGlass.passTextureScale(tint) else state.passScale,
                        )
                    }
                } else {
                    setRadius.invoke(view, state.radius)
                    setGlass.invoke(view, state.radius, state.radius)
                    setMode.invoke(view, state.mode)
                    runCatching { chooseContainer?.invoke(view, state.container) }
                    setPass.invoke(view, state.pass)
                    setBlurTypeIfChanged(view, state.blurType)
                    runCatching { disableContainBelow?.invoke(view, false) }
                    setPassScaleIfChanged(view, state.passScale)
                    local.remove(view)
                }
            } finally {
                applying = false
            }
        }

        fun applyShadeScale(view: View) {
            if (applying) return
            val notifScale = if (isCoverSheetActive()) 0.25f else NotificationGlass.passTextureScale(notifTint)
            val ctrlScale = NotificationGlass.passTextureScale(ctrlTint)
            val targetScale = when (shadeViews[view]) {
                ShadeProviderKind.NOTIFICATION -> notifScale
                ShadeProviderKind.CONTROL_CENTER -> ctrlScale
                else -> if (lastIsSwitching) {
                    NotificationGlass.visibleTextureScale(notifScale, ctrlScale, lastSwitchProgress, 1f - lastSwitchProgress)
                } else {
                    NotificationGlass.visibleTextureScale(notifScale, ctrlScale, lastNotifRatio, lastCtrlRatio)
                }
            }
            val currentScale = runCatching { passScale?.invoke(view) as? Float }.getOrNull() ?: -1f
            if (kotlin.math.abs(currentScale - targetScale) <= 0.01f) return
            applying = true
            try {
                runCatching { setPassScale?.invoke(view, targetScale) }
            } finally {
                applying = false
            }
        }
    }
    private val cardBlur by lazy { runCatching { CardBlur() }.getOrNull() }

    private fun isCoverSheetActive(): Boolean =
        lockscreenBackdrop && !lastIsKeyguard && coverSheet.isBackingNotifications

    private fun isCoverSheetActiveFor(view: View): Boolean =
        view !in headsUpCards && lockscreenBackdrop && !lastIsKeyguard && coverSheet.isBackingView(view)

    private fun tintFor(kind: PanelKind): Int = when (kind) {
        PanelKind.NOTIFICATION -> notifTint
        PanelKind.CONTROL_CENTER, PanelKind.VOLUME -> ctrlTint
    }

    private fun backgroundBlurFor(kind: PanelKind): Int = when (kind) {
        PanelKind.NOTIFICATION -> notifBlur
        PanelKind.CONTROL_CENTER -> ctrlBlur
        PanelKind.VOLUME -> 100
    }

    private fun refreshSettings(prefs: SharedPreferences) {
        glassEnabled = prefs.getBoolean(ConfigManager.KEY_ENABLED, true)
        fun read(key: String, default: Int, min: Int): Int =
            if (glassEnabled) prefs.getInt(key, default).coerceIn(min, 100) else default
        notifTint = read(ConfigManager.KEY_NOTIFICATION_TINT, 0, -100)
        notifBlur = read(ConfigManager.KEY_SHADE_BLUR, 100, 0)
        ctrlTint = read(ConfigManager.KEY_CONTROL_CENTER_TINT, 0, -100)
        ctrlBlur = read(ConfigManager.KEY_CONTROL_CENTER_BLUR, 100, 0)
        lockscreenBackdrop = glassEnabled && prefs.getBoolean(ConfigManager.KEY_NOTIFICATION_LOCKSCREEN_BACKDROP, false)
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

    private fun combinedShadeContainer(): View? {
        shadeViews.entries.firstOrNull { it.value == ShadeProviderKind.COMBINED }?.key?.let { return it }
        val ctrlObj = shadeController ?: return null
        return unwrapLazy(runCatching { fShadeWindowView?.get(ctrlObj) }.getOrNull()) as? View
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

    private fun pollShadeStateFromController() {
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

    private fun syncCoverSheetAndBackdrop() {
        val ctrlObj = shadeController ?: return
        val isKg = readKeyguardShowing(ctrlObj)
        val kgChanged = isKg != lastIsKeyguard
        lastIsKeyguard = isKg

        // Attach CoverSheet to NotificationShadeWindowView (stationary root window, right before NotificationPanelView)
        // so horizontal Notification <-> Control Center swipes crossfade cleanly without sideways shift.
        val hostParent = (unwrapLazy(runCatching { fShadeWindowView?.get(ctrlObj) }.getOrNull()) as? ViewGroup)
            ?: (unwrapLazy(runCatching { fNotifPanelView?.get(ctrlObj) }.getOrNull()) as? ViewGroup)
        val appCtx = runCatching { fAppContext?.get(ctrlObj) as? Context }.getOrNull()
        val prevCoverBacking = coverSheet.isBackingNotifications
        coverSheet.update(
            panelView = hostParent,
            appContext = appCtx,
            notifRatio = lastNotifRatio,
            ctrlRatio = lastCtrlRatio,
            isSwitching = lastIsSwitching,
            switchProgress = lastSwitchProgress,
            isKeyguard = isKg,
            enabled = lockscreenBackdrop,
            notifBlurPercent = notifBlur,
        )
        if ((prevCoverBacking != coverSheet.isBackingNotifications) || kgChanged) {
            rebindNotificationCards()
        }

        // Keep combined BlurProviderView synchronized during horizontal Notification <-> Control Center swipes
        // even when combinedBlurRatio stays constant at 1.0f.
        val newScale = CoverSheetMath.combinedBackdropScale(
            notifRatio = lastNotifRatio,
            ctrlRatio = lastCtrlRatio,
            isSwitching = lastIsSwitching,
            switchProgress = lastSwitchProgress,
            notifBlurPercent = notifBlur,
            ctrlBlurPercent = ctrlBlur,
            lockscreenBackdrop = lockscreenBackdrop && coverSheet.isWallpaperReady,
            isKeyguard = isKg,
        )
        if (lastIsSwitching) combinedShadeContainer()?.let { cardBlur?.applyShadeScale(it) }
        if (kotlin.math.abs(newScale - lastShadeScale) > 0.004f) {
            lastShadeScale = newScale
            reapplyCombinedShadeBlur()
        }
    }

    private fun rebindNotificationCards() {
        val active = glassEnabled
        val useCover = active && isCoverSheetActive()
        val notifNeedsShared = useCover || (active && (notifTint < 0 || notifBlur < 100))
        if (!notifNeedsShared) {
            runCatching {
                cardBlur?.restoreSharedContainers { it.javaClass.name.contains("Notification") }
            }
        } else {
            runCatching {
                cardBlur?.reconfigureNotificationSharedContainers(
                    clearMode = active && notifTint < 0,
                    tintPercent = notifTint,
                    inWindowBackdrop = useCover,
                )
            }
        }
        originals.keys.toList().forEach { view ->
            if (panelKind(view) == PanelKind.NOTIFICATION) {
                runCatching { cardBlur?.apply(view, active) }
            }
        }
    }

    private fun reapplyCombinedShadeBlur() {
        val setter = setBgBlurRadiusMethod ?: return
        shadeViews.toList().forEach { (view, kind) ->
            if (kind == ShadeProviderKind.COMBINED) {
                val base = shadeBaseRadii[view] ?: return@forEach
                runCatching { setter.invoke(view, base[0]) }
            }
        }
    }

    private fun effectiveShadeScale(kind: ShadeProviderKind): Float = when (kind) {
        ShadeProviderKind.NOTIFICATION ->
            if (lockscreenBackdrop && coverSheet.isWallpaperReady && !lastIsKeyguard) 0f else notifBlur.coerceIn(0, 100) / 100f
        ShadeProviderKind.CONTROL_CENTER ->
            ctrlBlur.coerceIn(0, 100) / 100f
        ShadeProviderKind.COMBINED ->
            CoverSheetMath.combinedBackdropScale(
                notifRatio = lastNotifRatio,
                ctrlRatio = lastCtrlRatio,
                isSwitching = lastIsSwitching,
                switchProgress = lastSwitchProgress,
                notifBlurPercent = notifBlur,
                ctrlBlurPercent = ctrlBlur,
                lockscreenBackdrop = lockscreenBackdrop && coverSheet.isWallpaperReady,
                isKeyguard = lastIsKeyguard,
            )
    }

    private val controlCenterMaterials = java.util.WeakHashMap<ClassLoader, FloatArray>()
    private val notificationMaterials = java.util.WeakHashMap<android.content.res.Resources, FloatArray>()

    private fun panelMaterial(view: View, kind: PanelKind, profile: FloatArray): FloatArray? = runCatching {
        when {
            view in headsUpCards -> notificationMaterials.getOrPut(view.resources) {
                val resources = view.resources
                val id = resources.getIdentifier("notification_glass_params_normal", "array", "com.android.systemui")
                val values = resources.obtainTypedArray(id)
                try {
                    FloatArray(values.length()) { values.getFloat(it, Float.NaN) }
                } finally {
                    values.recycle()
                }
            }
            kind == PanelKind.VOLUME && isCompactVolumeCard(view) -> {
                // Keep active (bright white) Mute / DND button fill intact, matching active
                // Control Center tiles, while aligning inactive dark buttons to Control Center glass.
                if (isCompactVolumeRingerButton(view) && profile.size == 42 && profile[14] >= 0.55f) {
                    return@runCatching null
                }
                val loader = view.context.classLoader
                controlCenterMaterials.getOrPut(loader) {
                    val style = loader.loadClass("miui.systemui.util.MiBackgroundStyle")
                    val instance = style.getField("INSTANCE").get(null)
                    val token = style.getMethod("getDEFAULT_GLASS_TOKEN").invoke(instance)
                    (token.javaClass.getMethod("getToBionicsParams").invoke(token) as FloatArray).copyOf()
                }
            }
            else -> null
        }
    }.getOrNull()

    private fun installHeadsUpTracking(api: XposedInterface, loader: ClassLoader) {
        val row = loader.loadClass("com.android.systemui.statusbar.notification.row.ExpandableNotificationRow")
        val injector = row.getMethod("getInjector")
        val background = injector.returnType.getMethod("getBackgroundNormal")
        for (name in listOf("HeadsUpNotificationGlassEffect", "HeadsUpNotificationGlassDarkEffect")) {
            runCatching {
                val effect = loader.loadClass("com.android.systemui.statusbar.notification.style.vieweffect.$name")
                val apply = effect.getDeclaredMethod("apply", Any::class.java, Context::class.java)
                val clear = effect.getDeclaredMethod("clear", Any::class.java)

                fun card(target: Any?): View? = runCatching {
                    background.invoke(injector.invoke(target)) as? View
                }.getOrNull()

                HookRegistry.intercept(api, apply) { chain ->
                    val view = if (main.looper.isCurrentThread) card(chain.getArg(0)) else null
                    if (view != null && view !in headsUpCards) {
                        runCatching { cardBlur?.apply(view, false) }
                        headsUpCards[view] = true
                    }
                    chain.proceed()
                }
                HookRegistry.intercept(api, clear) { chain ->
                    val view = if (main.looper.isCurrentThread) card(chain.getArg(0)) else null
                    if (view != null && view in headsUpCards) {
                        runCatching { cardBlur?.apply(view, false) }
                        headsUpCards.remove(view)
                        floatingBackgroundRadii.remove(view)
                    }
                    chain.proceed()
                }
            }
        }
    }

    fun install(api: XposedInterface, loader: ClassLoader) {
        runCatching { installHeadsUpTracking(api, loader) }
        val prefs = ConfigManager.hookPreferences()
        if (prefs != null) refreshSettings(prefs)
        setBgBlurRadiusMethod = runCatching {
            View::class.java.getDeclaredMethod("setMiBackgroundBlurRadius", Integer.TYPE)
        }.getOrNull()

        val method = View::class.java.getDeclaredMethod("setMiGlass", FloatArray::class.java)
        HookRegistry.intercept(api, method) { chain ->
            val view = chain.thisObject as? View ?: return@intercept chain.proceed()
            val profile = chain.getArg(0) as? FloatArray
            if (profile?.size != 42 || !main.looper.isCurrentThread) {
                if (main.looper.isCurrentThread && originals.remove(view) != null)
                    runCatching { cardBlur?.apply(view, false) }
                return@intercept chain.proceed()
            }
            val kind = panelKind(view)
            if (kind == null) return@intercept chain.proceed()
            bypassedBlendViews.remove(view)
            if (originals[view] !== profile) originals[view] = profile.copyOf()
            val next = runCatching {
                val active = glassEnabled
                val material = if (active) panelMaterial(view, kind, profile) else null
                NotificationGlass.adjust(
                    profile = material?.let { NotificationGlass.alignMaterial(profile, it) } ?: profile,
                    percent = tintFor(kind),
                    dark = android.content.res.Resources.getSystem().configuration.isNightModeActive,
                    softenEdge = active,
                )
            }.getOrDefault(profile)
            val result = if (next === profile) chain.proceed() else chain.proceed(arrayOf<Any?>(next))
            runCatching { cardBlur?.apply(view, glassEnabled) }
            result
        }

        val refreshBlur = listOf("setMiGlassBlurRadius" to 2, "setMiBackgroundBlurRadius" to 1)
            .mapNotNull { (name, count) -> installBlur(api, name, count) }

        // Capture ShadeBlendBlurControllerImpl singleton & hook ShadeBlurController$combinedBlurRatio$1
        // + BlurProvider for true 120Hz Notification/ControlCenter ratios and smooth horizontal switches.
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

            // Hook start() to reliably capture ShadeBlendBlurControllerImpl & register all 3 BlurProvider views.
            runCatching {
                val startMethod = ctrlClass.getDeclaredMethod("start")
                HookRegistry.intercept(api, startMethod) { chain ->
                    shadeController = chain.thisObject
                    val res = chain.proceed()
                    chain.thisObject?.let { registerAllProviderViews(it) }
                    res
                }
            }

            // Hook ShadeBlurController$combinedBlurRatio$1.invoke(notifRatio, ctrlRatio, isSwitching, switchProgress, cont)
            // — fires at 120Hz for ALL unlocked & keyguard Notification pull-down, Control Center pull-down,
            // AND horizontal Notification <-> Control Center swipes!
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
                                runCatching { syncCoverSheetAndBackdrop() }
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
                    (viewField.get(provider) as? View)?.let { shadeViews[it] = kind }
                    runCatching { pollShadeStateFromController() }
                }
                chain.proceed()
            }

            // Fallback capture of ShadeBlendBlurControllerImpl from BlendBackground.this$0.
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

        // Redirect non-MiGlass Control Center blend views (specifically Brightness & Volume slider
        // white progress fills using setMiViewBlurMode(1)) directly to NotificationShadeWindowView
        // so they bypass our ControlCenterWindowViewImpl MiGlass container and fade cleanly like stock.
        runCatching {
            val setVbm = View::class.java.getDeclaredMethod("setMiViewBlurMode", Integer.TYPE)
            HookRegistry.intercept(api, setVbm) { chain ->
                val res = chain.proceed()
                val view = chain.thisObject as? View
                val vbm = chain.getArg(0) as? Int ?: 0
                if (view != null && vbm > 0 && !applying && main.looper.isCurrentThread &&
                    view !in originals && panelKind(view) == PanelKind.CONTROL_CENTER) {
                    runCatching { cardBlur?.ensureBlendViewBypassesSharedContainer(view) }
                }
                res
            }
        }

        // Prevent ROM tiles (e.g. ToggleSliderViewHolder) from re-pointing away from our
        // shared panel blur container while independent/clear glass or Cover Sheet is active,
        // and keep non-MiGlass Control Center blend views (slider progress bars) pointed at the
        // stock NotificationShadeWindowView when the ROM passes null.
        runCatching {
            val choose = View::class.java.getDeclaredMethod("chooseBackgroundBlurContainer", View::class.java)
            HookRegistry.intercept(api, choose) { chain ->
                val view = chain.thisObject as? View ?: return@intercept chain.proceed()
                if (applying || !main.looper.isCurrentThread) {
                    return@intercept chain.proceed()
                }
                if (view !in originals) {
                    if (chain.getArg(0) == null &&
                        (view in bypassedBlendViews || panelKind(view) == PanelKind.CONTROL_CENTER) &&
                        sharedContainers.keys.any { it.javaClass.name.contains("ControlCenter") }) {
                        val stockShade = combinedShadeContainer()
                        if (stockShade != null && view !in shadeViews && view !in sharedContainers) {
                            bypassedBlendViews[view] = true
                            return@intercept chain.proceed(arrayOf<Any?>(stockShade))
                        }
                    }
                    return@intercept chain.proceed()
                }
                // Always allow ROM to detach container (null) during close/fade-out transitions.
                if (chain.getArg(0) == null) return@intercept chain.proceed()
                val kind = panelKind(view) ?: return@intercept chain.proceed()
                if (kind == PanelKind.VOLUME || view in headsUpCards) return@intercept chain.proceed()
                val useCoverSheet = kind == PanelKind.NOTIFICATION && isCoverSheetActiveFor(view)
                if (!useCoverSheet && tintFor(kind) >= 0 && backgroundBlurFor(kind) >= 100) {
                    return@intercept chain.proceed()
                }
                val shared = findSharedContainer(view) ?: return@intercept chain.proceed()
                if (chain.getArg(0) === shared) chain.proceed() else chain.proceed(arrayOf<Any?>(shared))
            }
        }

        // Remote preferences may dispatch several callbacks for one transaction. Read from the
        // subscribed instance and commit only the newest values before the next frame.
        val watched = setOf(ConfigManager.KEY_SHADE_BLUR, ConfigManager.KEY_NOTIFICATION_TINT,
            ConfigManager.KEY_CONTROL_CENTER_BLUR, ConfigManager.KEY_CONTROL_CENTER_TINT,
            ConfigManager.KEY_NOTIFICATION_LOCKSCREEN_BACKDROP, ConfigManager.KEY_ENABLED)
        val pending = java.util.concurrent.atomic.AtomicBoolean()
        val rebindOnAttach = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                v.removeOnAttachStateChangeListener(this)
                originals[v]?.let { profile -> runCatching { method.invoke(v, profile) } }
            }

            override fun onViewDetachedFromWindow(v: View) = Unit
        }
        if (prefs != null) {
            listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if ((key == null || key in watched) && pending.compareAndSet(false, true)) main.post {
                    Choreographer.getInstance().postFrameCallback {
                        pending.set(false)
                        val started = SystemClock.uptimeMillis()
                        val previousEnabled = glassEnabled
                        val previousNotifTint = notifTint
                        val previousCtrlTint = ctrlTint
                        val previousNotifBlur = notifBlur
                        val previousCtrlBlur = ctrlBlur
                        val previousCover = lockscreenBackdrop
                        refreshSettings(prefs)
                        val enabledChanged = previousEnabled != glassEnabled
                        val notifColor = enabledChanged || previousNotifTint != notifTint
                        val ctrlColor = enabledChanged || previousCtrlTint != ctrlTint
                        val notifChanged = notifColor || previousNotifBlur != notifBlur || previousCover != lockscreenBackdrop
                        val ctrlChanged = ctrlColor || previousCtrlBlur != ctrlBlur
                        if (!notifChanged && !ctrlChanged) return@postFrameCallback
                        if (previousNotifBlur != notifBlur || previousCtrlBlur != ctrlBlur ||
                            previousCover != lockscreenBackdrop) {
                            runCatching { pollShadeStateFromController() }
                        }
                        runCatching {
                            cardBlur?.restoreSharedContainers { container ->
                                val name = container.javaClass.name
                                (notifChanged && name.contains("Notification") && !isCoverSheetActive() &&
                                    notifTint >= 0 && notifBlur == 100) ||
                                    (ctrlChanged && name.contains("ControlCenter") && ctrlTint >= 0 && ctrlBlur == 100)
                            }
                        }
                        refreshBlur.forEach { it(notifChanged, ctrlChanged) }
                        var updated = 0
                        originals.toList().forEach { (view, profile) ->
                            val kind = panelKind(view) ?: return@forEach
                            val notification = kind == PanelKind.NOTIFICATION
                            if (!(if (notification) notifChanged else ctrlChanged)) return@forEach
                            if (view.isAttachedToWindow) {
                                if (if (notification) notifColor else ctrlColor) {
                                    runCatching { method.invoke(view, profile) }
                                } else {
                                    runCatching { cardBlur?.apply(view, glassEnabled) }
                                }
                                updated++
                            } else {
                                view.removeOnAttachStateChangeListener(rebindOnAttach)
                                view.addOnAttachStateChangeListener(rebindOnAttach)
                            }
                        }
                        android.util.Log.i("SukaGlass", "updated=$updated notifications=$notifChanged " +
                            "controlCenter=$ctrlChanged tint=$notifTint/$ctrlTint blur=$notifBlur/$ctrlBlur " +
                            "elapsedMs=${SystemClock.uptimeMillis() - started}")
                    }
                }
            }
            prefs.registerOnSharedPreferenceChangeListener(listener)
        }
    }

    private fun installBlur(api: XposedInterface, name: String, count: Int): ((Boolean, Boolean) -> Unit)? {
        val method = runCatching {
            View::class.java.getDeclaredMethod(name, *Array(count) { Int::class.javaPrimitiveType!! })
        }.getOrNull() ?: return null
        val radii = java.util.WeakHashMap<View, IntArray>()
        HookRegistry.intercept(api, method) { chain ->
            val view = chain.thisObject as? View ?: return@intercept chain.proceed()
            if (applying || !main.looper.isCurrentThread || view in sharedContainers) {
                return@intercept chain.proceed()
            }
            val shadeKind = shadeViews[view]
            if (shadeKind != null) {
                val base = IntArray(count) { chain.getArg(it) as Int }
                radii[view] = base
                if (count == 1) shadeBaseRadii[view] = base
                runCatching { cardBlur?.applyShadeScale(view) }
                val scale = effectiveShadeScale(shadeKind)
                if (scale >= 0.999f) return@intercept chain.proceed()
                return@intercept chain.proceed(
                    Array<Any?>(count) { if (base[it] <= 0) base[it] else (base[it] * scale).roundToInt() },
                )
            }

            val kind = panelKind(view)
            if (kind == null) return@intercept chain.proceed()

            val base = IntArray(count) { chain.getArg(it) as Int }
            radii[view] = base
            val tint = tintFor(kind)
            if (kind == PanelKind.VOLUME && !isCompactVolumeCard(view) && view !in originals && count == 1) {
                runCatching { cardBlur?.applyVolumeBackdrop(view) }
            }
            val floatingBlur = when {
                view in headsUpCards -> notifBlur
                kind == PanelKind.VOLUME && isCompactVolumeCard(view) -> ctrlBlur
                else -> null
            }
            if (count == 1 && floatingBlur != null) {
                floatingBackgroundRadii[view] = base[0]
                val radius = NotificationGlass.radius(base[0], floatingBlur - 100, shade = true)
                return@intercept if (radius == base[0]) chain.proceed()
                    else chain.proceed(arrayOf<Any?>(radius))
            }
            val useCover = kind == PanelKind.NOTIFICATION && isCoverSheetActiveFor(view)
            // MiGlass cards use setMiGlassBlurRadius exclusively; zero out redundant
            // setMiBackgroundBlurRadius passes when clear/independent glass or Cover Sheet is active.
            if (count == 1 && view in originals &&
                (tint < 0 || useCover || (kind != PanelKind.VOLUME && backgroundBlurFor(kind) < 100))) {
                return@intercept chain.proceed(arrayOf<Any?>(0))
            }
            val percent = tint.coerceIn(-100, 0)
            if (percent >= 0) chain.proceed() else chain.proceed(
                Array<Any?>(count) { NotificationGlass.radius(base[it], percent, shade = false) },
            )
        }
        return { notificationChanged, controlChanged ->
            radii.toList().forEach { (view, base) ->
                val affected = when (shadeViews[view]) {
                    ShadeProviderKind.COMBINED -> notificationChanged || controlChanged
                    ShadeProviderKind.NOTIFICATION -> notificationChanged
                    ShadeProviderKind.CONTROL_CENTER -> controlChanged
                    null -> when (panelKind(view)) {
                        PanelKind.NOTIFICATION -> notificationChanged
                        PanelKind.CONTROL_CENTER, PanelKind.VOLUME -> controlChanged
                        null -> false
                    }
                }
                if (affected && view.isAttachedToWindow) {
                    runCatching { method.invoke(view, *base.toTypedArray()) }
                }
            }
        }
    }

    private fun findSharedContainer(view: View): View? {
        var fallback: View? = null
        var node: View? = view.parent as? View
        while (node != null) {
            val name = node.javaClass.name
            if (isSharedContainerClass(name)) return node
            if (fallback == null && isFallbackContainerClass(name)) fallback = node
            node = node.parent as? View
        }
        return fallback
    }

    internal fun isSharedContainerClass(name: String) =
        name == "miui.systemui.controlcenter.windowview.ControlCenterWindowViewImpl" ||
            name == "com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout"

    internal fun isFallbackContainerClass(name: String) =
        name == "com.miui.systemui.controlcenter.container.ControlCenterContainer" ||
            name == "com.android.systemui.shade.NotificationPanelView"

    private fun panelKind(view: View): PanelKind? {
        if (view in headsUpCards) return PanelKind.NOTIFICATION
        var node: View? = view
        while (node != null) {
            panelKindForClass(node.javaClass.name)?.let { return it }
            node = node.parent as? View
        }
        if (!view.isAttachedToWindow) {
            Throwable().stackTrace.forEach { frame ->
                panelKindForClass(frame.className)?.let { return it }
            }
        }
        return null
    }

    internal fun panelKindForClass(name: String): PanelKind? = when {
        isVolumeClass(name) -> PanelKind.VOLUME
        isControlCenterClass(name) -> PanelKind.CONTROL_CENTER
        isNotificationClass(name) -> PanelKind.NOTIFICATION
        else -> null
    }

    internal fun isVolumeClass(name: String) = name.startsWith("com.android.systemui.miui.volume.") ||
        name.startsWith("com.android.systemui.volume.")

    internal fun isControlCenterClass(name: String) = name.startsWith("miui.systemui.controlcenter.") ||
        name.startsWith("com.miui.systemui.controlcenter.")

    internal fun isNotificationClass(name: String) = name.startsWith("com.android.systemui.statusbar.notification.")

    internal fun isPanelClass(name: String) = panelKindForClass(name) != null
}
