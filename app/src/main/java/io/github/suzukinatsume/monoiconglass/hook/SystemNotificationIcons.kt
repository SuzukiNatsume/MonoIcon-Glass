package io.github.suzukinatsume.monoiconglass.hook

import android.app.Notification
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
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
import java.io.File
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.Executors
import java.util.zip.ZipFile

/**
 * System notifications (e.g. Android System USB debugging, USB charging, VPN, keyboard picker,
 * `android:drawable/ic_miui_usb`, Safemode, and Android System group summary / wrench icons)
 * can carry custom framework artwork or stale cached `AppIconsManager` bitmaps even when they
 * share the `android` package.
 *
 * This hook covers:
 * 1. `NotifImageUtil.getCustomAppIcon(Notification, Context)` — HyperOS 4's central factory for
 *    `miui.appIcon` across notification shade, status bar, shelf, AOD, flip-row, and folded cards.
 * 2. `ImageView.onDraw(Canvas)` inside `ExpandableNotificationRow` — live-updates already-posted
 *    ongoing Android System notifications (both `miui.appIcon` and `android.png` fallback) on
 *    every glass appearance or tint change without restarting SystemUI.
 */
internal object SystemNotificationIcons {
    private const val TAG = "MonoIcon.SystemNotif"
    private const val THEME_ICONS_PATH = "/data/system/theme/icons"
    private const val ANDROID_ICON_ENTRY = "res/drawable-xxhdpi/android.png"
    private const val STAT_THROTTLE_MS = 500L

    private class Binding(
        val icon: Icon?,
        val iconKey: String,
        val side: Int,
        val styleKey: String,
        val useThemeArchiveAndroidIcon: Boolean,
        var bitmap: Bitmap? = null,
    )

    private val pending = WeakHashMap<ImageView, Binding>()
    private val savedBackgrounds = WeakHashMap<ImageView, Drawable>()
    private val renderedCache = LruCache<String, Bitmap>(96)
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var prefListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private val worker = Executors.newSingleThreadExecutor { task ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            task.run()
        }, "SukaNotificationArtwork")
    }
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val iconViewIds = setOf("app_icon", "icon", "miui_app_icon", "app_im_icon", "fliprow_app_icon")
    @Volatile private var lastThemeStatMs = 0L
    @Volatile private var cachedThemeStamp = 0L

    fun install(api: XposedInterface, cl: ClassLoader) {
        val row = cl.loadClass("com.android.systemui.statusbar.notification.row.ExpandableNotificationRow")
        val entry = runCatching { row.getMethod("getEntry") }.getOrNull()
        val entryAdapter = runCatching { row.getMethod("getEntryAdapter") }.getOrNull()
        val adapterEntry = entryAdapter?.returnType?.let { runCatching { it.getMethod("getEntry") }.getOrNull() }
        val adapterSbn = entryAdapter?.returnType?.let { runCatching { it.getMethod("getSbn") }.getOrNull() }
        val entryType = entry?.returnType ?: adapterEntry?.returnType
        val field = entryType?.let { runCatching { it.getField("mSbn") }.getOrNull() }
        val getter = if (field == null && entryType != null) {
            runCatching { entryType.getMethod("getSbn") }.getOrNull()
        } else null
        if (field == null && getter == null && adapterSbn == null) {
            throw NoSuchMethodException("ExpandableNotificationRow exposes no StatusBarNotification accessor")
        }

        // Key resource ID lookups by (Resources identity, viewId) so a matching 0x7f0bxxxx ID
        // from a third-party app's RemoteViews can never poison SystemUI's id/app_icon lookup.
        val ids = HashMap<Long, Boolean>()

        // Immediately invalidate all tracked Android System notification icons and clear
        // SystemUI's AppIconsManager custom/app icon caches whenever glass appearance, tint
        // hue/strength, or module enablement changes — no SystemUI restart needed.
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == ConfigManager.KEY_GLASS ||
                key == ConfigManager.KEY_ICON_TINT_HUE ||
                key == ConfigManager.KEY_ICON_TINT_STRENGTH ||
                key == ConfigManager.KEY_ENABLED) {
                cachedThemeStamp = 0L
                lastThemeStatMs = 0L
                clearAppIconsManagerCaches(cl)
                main.post {
                    pending.keys.toList().forEach { view ->
                        view.invalidate()
                    }
                }
            }
        }
        prefListener = listener
        ConfigManager.hookPreferences()?.registerOnSharedPreferenceChangeListener(listener)

        installCustomAppIconHook(api, cl)

        val draw = ImageView::class.java.getDeclaredMethod("onDraw", Canvas::class.java)
        HookRegistry.intercept(api, draw) { chain ->
            val used = runCatching {
                val view = chain.thisObject as ImageView
                if (view.id <= 0 || view.width == 0) return@runCatching false
                val res = view.resources ?: return@runCatching false
                val resKey = (System.identityHashCode(res).toLong() shl 32) or (view.id.toLong() and 0xffffffffL)
                val isIconView = ids.getOrPut(resKey) {
                    runCatching { res.getResourceEntryName(view.id) in iconViewIds }.getOrDefault(false)
                }
                if (!isIconView) return@runCatching false

                var parent = view.parent as? View
                while (parent != null && !row.isInstance(parent)) parent = parent.parent as? View
                if (parent == null) return@runCatching false

                val record = entry?.invoke(parent)
                    ?: entryAdapter?.invoke(parent)?.let { adapterEntry?.invoke(it) }
                val item = ((record?.let { field?.get(it) ?: getter?.invoke(it) })
                    ?: entryAdapter?.invoke(parent)?.let { adapterSbn?.invoke(it) }) as? StatusBarNotification
                    ?: return@runCatching false

                val notification = item.notification ?: return@runCatching false
                val miuiAppIcon = notification.extras?.getParcelable("miui.appIcon", Icon::class.java)
                val isSystemNotif = item.packageName == "android" || item.opPkg == "android" ||
                    (miuiAppIcon?.type == Icon.TYPE_RESOURCE &&
                        (miuiAppIcon.resPackage == "android" || miuiAppIcon.resPackage == "com.android.systemui"))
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

                val side = minOf(view.width, view.height)
                if (side <= 0) return@runCatching false
                val night = (res.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES

                // When miui.appIcon is absent on an `android` notification (e.g. group summary or
                // wrench icon), HyperOS displays the `android` app icon from /data/system/theme/icons
                // rather than the monochrome smallIcon. Load the fresh themed android.png directly
                // so ongoing notifications update immediately without stale AppIconsManager caches.
                val useThemeAndroid = miuiAppIcon == null && (item.packageName == "android" || item.opPkg == "android")
                val icon = miuiAppIcon ?: notification.smallIcon
                if (!useThemeAndroid && icon == null) return@runCatching false

                val iconId = if (useThemeAndroid) {
                    "theme-android:${themeIconsStamp()}"
                } else {
                    iconKey(icon!!)
                }
                val styleKey = "${mode.name}:$night:${tint?.renderKey.orEmpty()}"
                val cacheKey = "$iconId|$side|$styleKey"
                val binding = pending[view]
                if (binding == null || binding.iconKey != iconId || binding.side != side || binding.styleKey != styleKey) {
                    val cached = renderedCache.get(cacheKey)?.takeIf { !it.isRecycled }
                    val next = Binding(icon, iconId, side, styleKey, useThemeAndroid, bitmap = cached)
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
            }.onFailure {
                logw(TAG, "onDraw intercept failed: ${it.message}")
            }.getOrDefault(false)
            if (used) null else chain.proceed()
        }
    }

    /**
     * Hook HyperOS 4's `NotifImageUtil.getCustomAppIcon(Notification, Context)` so custom system
     * notification icons (`miui.appIcon`, e.g. `ic_miui_usb`, Safemode) are themed everywhere
     * SystemUI requests them: shade, status bar, AOD, shelf, flip-row, and folded notifications.
     */
    private fun installCustomAppIconHook(api: XposedInterface, cl: ClassLoader) {
        val util = runCatching {
            cl.loadClass("com.android.systemui.statusbar.notification.utils.NotifImageUtil")
        }.getOrNull() ?: return
        val method = runCatching {
            util.getDeclaredMethod("getCustomAppIcon", Notification::class.java, Context::class.java)
        }.getOrNull() ?: return

        HookRegistry.intercept(api, method) { chain ->
            val result = chain.proceed() as? Drawable ?: return@intercept null
            runCatching {
                if (!ConfigManager.isEnabled()) return@runCatching result
                val notification = chain.getArg(0) as? Notification ?: return@runCatching result
                val ctx = chain.getArg(1) as? Context ?: return@runCatching result
                val miuiAppIcon = notification.extras?.getParcelable("miui.appIcon", Icon::class.java)
                    ?: return@runCatching result
                val isSystemIcon = miuiAppIcon.type == Icon.TYPE_RESOURCE &&
                    (miuiAppIcon.resPackage == "android" || miuiAppIcon.resPackage == "com.android.systemui")
                if (!isSystemIcon) return@runCatching result

                val appCtx = ctx.applicationContext ?: currentApplication() ?: ctx
                val appearance = ConfigManager.glassAppearanceForHooks()
                val mode = appearance.resolve(appCtx) ?: return@runCatching miuiAppIcon.loadDrawable(ctx) ?: result
                val tint = if (appearance.isTinted) ConfigManager.iconTintForHooks() else null
                val night = (appCtx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
                val size = maxOf(result.intrinsicWidth, result.intrinsicHeight).takeIf { it > 0 }
                    ?: (48 * appCtx.resources.displayMetrics.density).toInt().coerceAtLeast(64)
                val cacheKey = "${iconKey(miuiAppIcon)}|$size|${mode.name}:$night:${tint?.renderKey.orEmpty()}"
                val bitmap = renderedCache.get(cacheKey)?.takeIf { !it.isRecycled } ?: run {
                    val source = runCatching { miuiAppIcon.loadDrawable(ctx) }.getOrNull()
                        ?: runCatching { miuiAppIcon.loadDrawable(appCtx) }.getOrNull()
                        ?: result
                    val filter = IconTintFilter.create(tint, mode)
                    val glass = GlassDrawable.from(source, size, mode, filter) ?: return@runCatching result
                    rasterize(glass, size, size, appCtx.resources.displayMetrics.densityDpi).also {
                        renderedCache.put(cacheKey, it)
                    }
                }
                BitmapDrawable(appCtx.resources, bitmap)
            }.onFailure {
                logw(TAG, "getCustomAppIcon intercept failed: ${it.message}")
            }.getOrDefault(result)
        }
    }

    private fun clearAppIconsManagerCaches(cl: ClassLoader) {
        runCatching {
            val interfacesMgr = cl.loadClass("com.miui.systemui.interfacesmanager.InterfacesImplManager")
            val appIconsMgrCls = cl.loadClass("com.miui.systemui.graphics.AppIconsManager")
            val mgr = interfacesMgr.getMethod("getImpl", Class::class.java).invoke(null, appIconsMgrCls)
                ?: return
            runCatching {
                val customCache = appIconsMgrCls.getDeclaredField("mCustomAppIconCache").apply {
                    isAccessible = true
                }.get(mgr) as? MutableMap<*, *>
                customCache?.let { synchronized(it) { it.clear() } }
            }
            for (fieldName in listOf("mIconsCache", "mIconStyledCache")) {
                runCatching {
                    val sparse = appIconsMgrCls.getDeclaredField(fieldName).apply {
                        isAccessible = true
                    }.get(mgr) as? android.util.SparseArray<*> ?: return@runCatching
                    for (i in 0 until sparse.size()) {
                        val map = sparse.valueAt(i) as? MutableMap<*, *> ?: continue
                        map.remove("android")
                        map.remove("com.android.systemui")
                    }
                }
            }
        }
    }

    private fun themeIconsStamp(): Long {
        val now = SystemClock.elapsedRealtime()
        if (now - lastThemeStatMs >= STAT_THROTTLE_MS) {
            lastThemeStatMs = now
            cachedThemeStamp = runCatching { File(THEME_ICONS_PATH).lastModified() }.getOrDefault(0L)
        }
        return cachedThemeStamp
    }

    private fun loadThemeArchiveAndroidIcon(side: Int): Bitmap? = runCatching {
        val file = File(THEME_ICONS_PATH)
        if (!file.isFile || !file.canRead()) return@runCatching null
        ZipFile(file).use { zip ->
            val entry = zip.getEntry(ANDROID_ICON_ENTRY) ?: return@use null
            zip.getInputStream(entry).use { input ->
                val raw = BitmapFactory.decodeStream(input) ?: return@use null
                if (raw.width == side && raw.height == side) raw
                else Bitmap.createScaledBitmap(raw, side, side, true).also {
                    if (it !== raw) raw.recycle()
                }
            }
        }
    }.getOrNull()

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
                val size = binding.side
                if (binding.useThemeArchiveAndroidIcon) {
                    loadThemeArchiveAndroidIcon(size)?.let { return@runCatching it }
                }
                val icon = binding.icon ?: return@execute
                val source = runCatching { icon.loadDrawable(viewCtx) }.getOrNull()
                    ?: runCatching { icon.loadDrawable(appCtx) }.getOrNull()
                    ?: return@execute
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
