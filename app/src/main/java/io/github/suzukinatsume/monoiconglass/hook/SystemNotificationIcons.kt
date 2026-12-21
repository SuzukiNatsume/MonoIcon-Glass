package io.github.suzukinatsume.monoiconglass.hook

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.service.notification.StatusBarNotification
import android.view.View
import android.widget.ImageView
import io.github.libxposed.api.XposedInterface
import io.github.suzukinatsume.monoiconglass.config.ConfigManager
import io.github.suzukinatsume.monoiconglass.config.IconScheme
import io.github.suzukinatsume.monoiconglass.logging.logw
import io.github.suzukinatsume.monoiconglass.theme.render.GlassDrawable
import io.github.suzukinatsume.monoiconglass.theme.render.GlassMode
import io.github.suzukinatsume.monoiconglass.theme.render.ThemedIconBuilder
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.Executors

/**
 * System notifications (e.g. USB charging, `android:drawable/ic_miui_usb`) can carry custom
 * artwork even when they share the `android` package and channel. Draw only in the notification's
 * app icon slot, following the active icon scheme / Liquid Glass appearance (`Original`, `Dark`,
 * `Clear Light`, `Clear Dark`, `Auto Wallpaper`, `Auto Time`) independently of system accent color.
 */
internal object SystemNotificationIcons {
    private const val TAG = "MonoIcon.SystemNotif"

    private class Binding(
        val icon: Icon,
        val iconKey: String,
        val side: Int,
        val styleKey: String,
        var bitmap: Bitmap? = null,
    )

    private val pending = WeakHashMap<ImageView, Binding>()
    private val savedBackgrounds = WeakHashMap<ImageView, Drawable>()
    private val worker = Executors.newSingleThreadExecutor()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    fun install(api: XposedInterface, cl: ClassLoader) {
        val row = cl.loadClass("com.android.systemui.statusbar.notification.row.ExpandableNotificationRow")
        val entry = runCatching { row.getMethod("getEntry") }.getOrNull()
        val entryAdapter = runCatching { row.getMethod("getEntryAdapter") }.getOrNull()
        val adapterEntry = entryAdapter?.returnType?.let { runCatching { it.getMethod("getEntry") }.getOrNull() }
        val entryType = entry?.returnType ?: adapterEntry?.returnType
            ?: throw NoSuchMethodException("ExpandableNotificationRow exposes neither getEntry nor getEntryAdapter")
        val field = runCatching { entryType.getField("mSbn") }.getOrNull()
        val getter = if (field == null) entryType.getMethod("getSbn") else null
        val ids = mutableMapOf<Int, Boolean>()
        val draw = ImageView::class.java.getDeclaredMethod("onDraw", Canvas::class.java)
        HookRegistry.intercept(api, draw) { chain ->
            val used = runCatching {
                val view = chain.thisObject as ImageView
                if (view.id <= 0 || view.width == 0 || !ids.getOrPut(view.id) {
                        view.resources.getResourceEntryName(view.id) in setOf("app_icon", "icon")
                    }) return@runCatching false
                var parent = view.parent as? View
                while (parent != null && !row.isInstance(parent)) parent = parent.parent as? View
                if (parent == null) return@runCatching false
                val record = entry?.invoke(parent)
                    ?: entryAdapter?.invoke(parent)?.let { adapterEntry?.invoke(it) }
                    ?: return@runCatching false
                val item = (field?.get(record) ?: getter?.invoke(record)) as? StatusBarNotification
                    ?: return@runCatching false
                val notification = item.notification ?: return@runCatching false
                val miuiAppIcon = notification.extras?.getParcelable("miui.appIcon", Icon::class.java)
                val isSystemNotif = item.packageName == "android" || item.opPkg == "android" ||
                    (miuiAppIcon?.type == Icon.TYPE_RESOURCE && miuiAppIcon.resPackage == "android")
                if (!isSystemNotif) return@runCatching false

                if (!ConfigManager.isEnabled()) {
                    restoreOriginal(view)
                    return@runCatching false
                }
                val scheme = ConfigManager.iconSchemeForHooks()
                val resolveCtx = safeContext(view)
                val mode: GlassMode? = if (scheme == IconScheme.LIQUID_GLASS) {
                    ConfigManager.glassAppearanceForHooks().resolve(resolveCtx)
                } else null
                // In Liquid Glass Original mode, show the stock system notification icon untouched.
                if (scheme == IconScheme.LIQUID_GLASS && mode == null) {
                    restoreOriginal(view)
                    return@runCatching false
                }

                val icon = miuiAppIcon ?: notification.smallIcon ?: return@runCatching false
                val side = minOf(view.width, view.height)
                if (side <= 0) return@runCatching false
                val night = (view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
                val iconId = iconKey(icon)
                val styleKey = "${scheme.name}:${mode?.name ?: "MATERIAL"}:$night"
                val binding = pending[view]
                if (binding == null || binding.iconKey != iconId || binding.side != side || binding.styleKey != styleKey) {
                    val next = Binding(icon, iconId, side, styleKey)
                    pending[view] = next
                    prepare(view, next, scheme, mode)
                    return@runCatching false
                }
                val image = binding.bitmap ?: return@runCatching false
                // Clear any colored tile background so it cannot bleed under translucent Clear glass.
                val bg = view.background
                if (bg != null) {
                    savedBackgrounds.putIfAbsent(view, bg)
                    view.background = null
                }
                val x = (view.width - side) / 2
                val y = (view.height - side) / 2
                paint.alpha = view.imageAlpha
                (chain.getArg(0) as Canvas).drawBitmap(image, null, Rect(x, y, x + side, y + side), paint)
                true
            }.getOrDefault(false)
            if (used) null else chain.proceed()
        }
    }

    private fun restoreOriginal(view: ImageView) {
        pending.remove(view)
        savedBackgrounds.remove(view)?.let { view.background = it }
    }

    private fun iconKey(icon: Icon): String = when (icon.type) {
        Icon.TYPE_RESOURCE -> "res:${icon.resPackage}:${icon.resId}"
        Icon.TYPE_URI, Icon.TYPE_URI_ADAPTIVE_BITMAP -> "uri:${icon.uri}"
        else -> "id:${System.identityHashCode(icon)}"
    }

    private fun safeContext(view: ImageView): Context =
        view.context.applicationContext ?: currentApplication() ?: view.context

    private fun currentApplication(): Context? = runCatching {
        Class.forName("android.app.ActivityThread")
            .getDeclaredMethod("currentApplication")
            .invoke(null) as? Context
    }.getOrNull()

    private fun prepare(
        view: ImageView,
        binding: Binding,
        scheme: IconScheme,
        mode: GlassMode?,
    ) {
        // RemoteViews-inflated notification views often use a package Context whose
        // applicationContext is null; fall back cleanly to SystemUI's Application / view context.
        val viewCtx = view.context
        val appCtx = safeContext(view)
        val target = WeakReference(view)
        worker.execute {
            val image = runCatching {
                if (!ConfigManager.isEnabled()) return@execute
                val source = runCatching { binding.icon.loadDrawable(viewCtx) }.getOrNull()
                    ?: runCatching { binding.icon.loadDrawable(appCtx) }.getOrNull()
                    ?: return@execute
                val size = binding.side
                val dpi = appCtx.resources.displayMetrics.densityDpi
                val drawable = when {
                    scheme == IconScheme.LIQUID_GLASS && mode != null -> GlassDrawable.from(source, size, mode)
                    scheme == IconScheme.MATERIAL -> ThemedIconBuilder.build(source, null)?.drawable
                    else -> null
                } ?: return@execute
                SystemUiIconHooks.rasterize(drawable, size, size, dpi)
            }.onFailure {
                logw(TAG, "Failed to render system notification icon ${binding.iconKey}: ${it.message}")
            }.getOrNull() ?: return@execute
            target.get()?.post {
                val current = target.get() ?: return@post
                if (pending[current] === binding) {
                    binding.bitmap = image
                    current.invalidate()
                }
            }
        }
    }
}
