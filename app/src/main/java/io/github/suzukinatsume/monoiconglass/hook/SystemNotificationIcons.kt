package io.github.suzukinatsume.monoiconglass.hook

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.service.notification.StatusBarNotification
import android.util.LruCache
import android.view.View
import android.widget.ImageView
import io.github.libxposed.api.XposedInterface
import io.github.suzukinatsume.monoiconglass.config.ConfigManager
import io.github.suzukinatsume.monoiconglass.config.IconTint
import io.github.suzukinatsume.monoiconglass.logging.logw
import io.github.suzukinatsume.monoiconglass.theme.render.GlassDrawable
import io.github.suzukinatsume.monoiconglass.theme.render.GlassMode
import io.github.suzukinatsume.monoiconglass.theme.render.IconTintFilter
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.Executors

/**
 * System notifications (e.g. Android System USB debugging, USB charging, VPN, keyboard picker,
 * `android:drawable/ic_miui_usb`) can carry custom framework artwork even when they share the
 * `android` package and channel. Draw in the notification's app icon slot, following the active
 * Liquid Glass appearance (`Original`, `Dark`, `Clear Light`, `Clear Dark`, `Auto Wallpaper`,
 * `Auto Time`, `Tinted Light`, `Tinted Dark`) live on every switch without restarting SystemUI.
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
    private val renderedCache = LruCache<String, Bitmap>(64)
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var prefListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private val worker = Executors.newSingleThreadExecutor { task ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            task.run()
        }, "SukaNotificationArtwork")
    }
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val iconViewIds = setOf("app_icon", "icon", "miui_app_icon")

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

        // Immediately invalidate all tracked Android System notification icons whenever glass
        // appearance, tint hue/strength, or module enablement changes — no SystemUI restart needed.
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == ConfigManager.KEY_GLASS ||
                key == ConfigManager.KEY_ICON_TINT_HUE ||
                key == ConfigManager.KEY_ICON_TINT_STRENGTH ||
                key == ConfigManager.KEY_ENABLED) {
                main.post {
                    pending.keys.toList().forEach { view ->
                        view.invalidate()
                    }
                }
            }
        }
        prefListener = listener
        ConfigManager.hookPreferences()?.registerOnSharedPreferenceChangeListener(listener)

        val draw = ImageView::class.java.getDeclaredMethod("onDraw", Canvas::class.java)
        HookRegistry.intercept(api, draw) { chain ->
            val used = runCatching {
                val view = chain.thisObject as ImageView
                if (view.id <= 0 || view.width == 0 || !ids.getOrPut(view.id) {
                        view.resources.getResourceEntryName(view.id) in iconViewIds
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
                val resolveCtx = safeContext(view)
                val appearance = ConfigManager.glassAppearanceForHooks()
                val mode: GlassMode? = appearance.resolve(resolveCtx)
                // In Liquid Glass Original mode, show the stock system notification icon untouched.
                if (mode == null) {
                    restoreOriginal(view)
                    return@runCatching false
                }
                val tint = if (appearance.isTinted) ConfigManager.iconTintForHooks() else null

                val icon = miuiAppIcon ?: notification.smallIcon ?: return@runCatching false
                val side = minOf(view.width, view.height)
                if (side <= 0) return@runCatching false
                val night = (view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
                val iconId = iconKey(icon)
                val styleKey = "${mode.name}:$night:${tint?.renderKey.orEmpty()}"
                val cacheKey = "$iconId|$side|$styleKey"
                val binding = pending[view]
                if (binding == null || binding.iconKey != iconId || binding.side != side || binding.styleKey != styleKey) {
                    val cached = renderedCache.get(cacheKey)?.takeIf { !it.isRecycled }
                    val next = Binding(icon, iconId, side, styleKey, bitmap = cached)
                    pending[view] = next
                    if (cached == null) {
                        prepare(view, next, mode, tint, cacheKey)
                        return@runCatching false
                    }
                }
                val image = pending[view]?.bitmap ?: return@runCatching false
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
        mode: GlassMode,
        tint: IconTint?,
        cacheKey: String,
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
                val filter = IconTintFilter.create(tint, mode)
                val drawable = GlassDrawable.from(source, size, mode, filter) ?: return@execute
                rasterize(drawable, size, size, dpi)
            }.onFailure {
                logw(TAG, "Failed to render system notification icon ${binding.iconKey}: ${it.message}")
            }.getOrNull() ?: return@execute
            renderedCache.put(cacheKey, image)
            target.get()?.post {
                val current = target.get() ?: return@post
                if (pending[current] === binding) {
                    binding.bitmap = image
                    current.invalidate()
                }
            }
        }
    }

    private fun rasterize(drawable: Drawable, width: Int, height: Int, density: Int): Bitmap {
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        out.density = density
        val canvas = Canvas(out)
        drawable.setBounds(0, 0, width, height)
        drawable.draw(canvas)
        canvas.setBitmap(null)
        return out
    }
}
