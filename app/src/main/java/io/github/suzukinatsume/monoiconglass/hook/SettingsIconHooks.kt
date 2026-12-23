package io.github.suzukinatsume.monoiconglass.hook

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import io.github.libxposed.api.XposedInterface
import io.github.suzukinatsume.monoiconglass.config.ConfigManager
import io.github.suzukinatsume.monoiconglass.config.IconTint
import io.github.suzukinatsume.monoiconglass.hook.SettingsTargets.Page
import io.github.suzukinatsume.monoiconglass.theme.render.GlassMode
import io.github.suzukinatsume.monoiconglass.theme.render.IconTintFilter
import java.util.WeakHashMap
import java.util.zip.ZipFile

internal object SettingsIconHooks {
    private data class Screen(val page: Page, val mode: GlassMode, val night: Boolean, val tint: IconTint?)
    private val screens = WeakHashMap<Activity, Screen>()
    private val savedBackgrounds = WeakHashMap<ImageView, Drawable>()
    private val assets = mutableMapOf<String, Bitmap>()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val slots = setOf(
        "icon", "ringtone_icon", "item_icon", "iv_icon", "img_icon", "pref_icon",
        "menu_icon", "icon_view", "function_specific_icon", "card_icon", "iv_benefit_icon",
    )
    private val titles = listOf("tv_benefit_title", "tv_title", "ringtone_title", "title", "item_title", "name")

    fun install(api: XposedInterface, pkg: String) {
        val archive = lazy { ZipFile(api.moduleApplicationInfo.sourceDir) }
        HookRegistry.install("SettingsPages", false) {
            HookRegistry.intercept(api, Activity::class.java.getDeclaredMethod("onResume")) { chain ->
                val host = chain.thisObject as Activity
                val previous = screens.remove(host)
                runCatching {
                    if (host.packageName != pkg || !ConfigManager.isEnabled()) return@runCatching
                    val activity = host.javaClass.name
                    val fragment = if (activity == SettingsTargets.SUB_SETTINGS) {
                        host.intent?.getStringExtra(":settings:show_fragment")
                    } else null
                    val page = SettingsTargets.page(pkg, activity, fragment) ?: return@runCatching
                    val appearance = ConfigManager.glassAppearanceForHooks()
                    val mode = appearance.resolve(host) ?: return@runCatching
                    val tint = if (appearance.isTinted) ConfigManager.iconTintForHooks() else null
                    val night = (host.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                        Configuration.UI_MODE_NIGHT_YES
                    screens[host] = Screen(page, mode, night, tint)
                }
                if (previous != screens[host]) host.window?.decorView?.invalidate()
                chain.proceed()
            }
        }
        HookRegistry.install("SettingsMenuIcons", false) {
            val draw = ImageView::class.java.getDeclaredMethod("onDraw", Canvas::class.java)
            HookRegistry.intercept(api, draw) { chain ->
                val rendered = runCatching {
                    val view = chain.thisObject as ImageView
                    val screen = screens[owner(view.context)]
                    if (screen == null) return@runCatching false
                    val key = artwork(view, screen.page) ?: return@runCatching false
                    val variant = if (screen.mode == GlassMode.LIGHT && !screen.night) "LIGHT_DAY" else screen.mode.name
                    val path = "assets/menu/${variant}_$key.png"
                    val filter = IconTintFilter.create(screen.tint, screen.mode)
                    val cacheKey = if (filter != null) "$path#${screen.tint?.renderKey}" else path
                    val bitmap = assets.getOrPut(cacheKey) {
                        val zip = archive.value
                        val entry = checkNotNull(zip.getEntry(path)) { "Missing menu asset $path" }
                        val decoded = zip.getInputStream(entry).use { checkNotNull(BitmapFactory.decodeStream(it)) }
                        if (filter == null) decoded else {
                            val copy = decoded.copy(Bitmap.Config.ARGB_8888, true)
                            val pixels = IntArray(copy.width * copy.height)
                            copy.getPixels(pixels, 0, copy.width, 0, 0, copy.width, copy.height)
                            filter.apply(pixels)
                            copy.setPixels(pixels, 0, copy.width, 0, 0, copy.width, copy.height)
                            decoded.recycle()
                            copy
                        }
                    }
                    // Some HyperOS menu slots (notably Sound -> Notifications) place their colored
                    // icon tile in `view.background`, which View.draw paints before ImageView.onDraw.
                    // Clear and remember it so the original tile never bleeds under translucent glass.
                    val bg = view.background
                    if (bg != null) {
                        savedBackgrounds[view] = bg
                        view.background = null
                        view.invalidate()
                    }
                    val cw = view.width - view.paddingLeft - view.paddingRight
                    val ch = view.height - view.paddingTop - view.paddingBottom
                    val (x, y, side) = if (cw > 0 && ch > 0) {
                        val s = minOf(cw, ch)
                        Triple(view.paddingLeft + (cw - s) / 2, view.paddingTop + (ch - s) / 2, s)
                    } else {
                        val s = minOf(view.width, view.height)
                        Triple((view.width - s) / 2, (view.height - s) / 2, s)
                    }
                    paint.alpha = view.imageAlpha
                    (chain.getArg(0) as Canvas).drawBitmap(bitmap, null, Rect(x, y, x + side, y + side), paint)
                    true
                }.getOrDefault(false)
                if (rendered) null else {
                    val image = chain.thisObject as ImageView
                    savedBackgrounds.remove(image)?.let { if (image.background == null) image.background = it }
                    chain.proceed()
                }
            }
        }
    }

    private fun owner(context: Context): Activity? {
        var current = context
        repeat(12) {
            val host = current
            if (host is Activity) return host
            current = (host as? ContextWrapper)?.baseContext ?: return null
        }
        return null
    }

    private fun artwork(view: ImageView, page: Page): String? {
        if (view.id <= 0 || view.width <= 0 ||
            (view.drawable == null && view.background == null && !savedBackgrounds.containsKey(view))) return null
        val slot = view.resources.getResourceEntryName(view.id)
        if (slot !in slots || (page == Page.SOUND && slot != "ringtone_icon")) return null
        var row = view.parent as? ViewGroup
        repeat(5) {
            val parent = row ?: return null
            if (page == Page.SOUND) {
                if (parent.id > 0) {
                    MenuCatalog.ringtone(view.resources.getResourceEntryName(parent.id))?.let { return it }
                }
                row = parent.parent as? ViewGroup
                return@repeat
            }
            // Never search across adjacent rows, particularly the account header.
            if (parent.javaClass.name.contains("RecyclerView")) return null
            if (page != Page.LOCK && parent.height > view.height * 3) return null
            fun title(id: Int) = (parent.findViewById<android.view.View>(id) as? TextView)?.text?.toString()
            // The account header on Settings home uses android:id/icon too. Its
            // display name can be identical to a menu title, so exclude summary rows.
            if (page == Page.HOME && !title(android.R.id.summary).isNullOrBlank()) return null
            if (page == Page.LOCK && view.id != android.R.id.icon) {
                val label = title(view.resources.getIdentifier("text", "id", page.host))
                if (label != null) return if (MenuCatalog.lookup(page, label) == "LOCK_plus") "LOCK_plus" else "LOCK_print"
            }
            val text = title(android.R.id.title) ?: titles.firstNotNullOfOrNull {
                title(view.resources.getIdentifier(it, "id", page.host))
            }
            if (text != null) return MenuCatalog.lookup(page, text)
            row = parent.parent as? ViewGroup
        }
        return null
    }
}
