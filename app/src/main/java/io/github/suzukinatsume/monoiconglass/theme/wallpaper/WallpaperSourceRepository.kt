package io.github.suzukinatsume.monoiconglass.theme.wallpaper

import android.annotation.SuppressLint
import android.app.WallpaperInfo
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import io.github.suzukinatsume.monoiconglass.logging.logw
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors

/** A published preview bitmap is repository owned. Consumers must never recycle it. */
data class WallpaperSnapshot(
    val bitmap: Bitmap?,
    val status: WallpaperStatus,
)

enum class WallpaperStatus { LOADING, READY, THUMBNAIL, UNAVAILABLE }

/** Reads the home wallpaper preview bitmap and notifies Auto Wallpaper consumers on change. */
object WallpaperSourceRepository {
    private const val HOME = WallpaperManager.FLAG_SYSTEM
    private const val ROOT_RETRY_MS = 5_000L
    private val lock = Any()
    private val rootLock = Any()
    private val listeners = CopyOnWriteArraySet<(WallpaperSnapshot) -> Unit>()
    private val previewWorker = Executors.newSingleThreadExecutor { task ->
        Thread(task, "MonoIcon-WallpaperPreview").apply { isDaemon = true }
    }
    private val mutableState = MutableStateFlow(WallpaperSnapshot(null, WallpaperStatus.LOADING))
    val state = mutableState.asStateFlow()
    @Volatile private var appContext: Context? = null
    private var previewOwner: Any? = null
    private var previewRequested = false
    private var previewRunning = false
    private var lastImage: SavedPreview? = null // Owned by previewWorker.
    private var lastRoot: RootRead? = null // Guarded by rootLock.

    private data class WallpaperIdentity(val id: Int?, val liveComponent: ComponentName?) {
        val canReuseImage: Boolean get() = id != null && (id >= 0 || liveComponent != null)
    }
    private data class HomeWallpaper(val identity: WallpaperIdentity, val liveInfo: WallpaperInfo?)
    private data class Preview(val bitmap: Bitmap, val status: WallpaperStatus = WallpaperStatus.READY)
    private data class SavedPreview(val identity: WallpaperIdentity, val preview: Preview)
    private data class RootRead(val identity: WallpaperIdentity, val bitmap: Bitmap?, val readAt: Long)

    fun init(context: Context) {
        val app = context.applicationContext ?: context
        val first = synchronized(lock) {
            if (appContext != null) false else {
                appContext = app
                true
            }
        }
        if (first) {
            registerObservers(app)
            requestPreview()
        }
    }

    fun refresh(force: Boolean = false) {
        if (force) requestPreview()
    }

    fun invalidate() {
        requestPreview()
        val snapshot = state.value
        listeners.forEach { listener -> runCatching { listener(snapshot) } }
    }

    /** Preview image retrieval runs only while the settings activity is visible. */
    fun setPreviewActive(owner: Any, active: Boolean) {
        synchronized(lock) {
            if (active) previewOwner = owner
            else if (previewOwner === owner) previewOwner = null
        }
        if (active) requestPreview()
    }

    fun onPreviewFocus() {
        if (state.value.status != WallpaperStatus.READY) requestPreview()
    }

    fun addListener(listener: (WallpaperSnapshot) -> Unit) { listeners.add(listener) }

    private fun requestPreview() = synchronized(lock) {
        val context = appContext ?: return@synchronized
        if (previewOwner == null) return@synchronized
        previewRequested = true
        if (!previewRunning) {
            previewRunning = true
            previewWorker.execute { drainPreviews(context) }
        }
    }

    private fun drainPreviews(context: Context) {
        while (true) {
            synchronized(lock) {
                if (!previewRequested || previewOwner == null) {
                    previewRequested = false
                    previewRunning = false
                    return
                }
                previewRequested = false
            }
            val preview = try {
                loadPreview(context)
            } catch (failure: Exception) {
                logw("MonoIcon.Wallpaper", "Wallpaper preview unavailable: ${failure.javaClass.simpleName}")
                null
            }
            mutableState.update { it.copy(bitmap = preview?.bitmap, status = preview?.status ?: WallpaperStatus.UNAVAILABLE) }
        }
    }

    private fun loadPreview(context: Context): Preview? {
        val manager = WallpaperManager.getInstance(context)
        repeat(2) {
            val wallpaper = readHomeWallpaper(manager)
            val cached = lastImage?.takeIf { wallpaper.identity.canReuseImage && it.identity == wallpaper.identity }
            if (cached == null) {
                mutableState.update { it.copy(bitmap = null, status = WallpaperStatus.LOADING) }
            }
            val preview = resolvePreview(context, manager, wallpaper, cached?.preview)
            if (wallpaper.identity == readHomeWallpaper(manager).identity) {
                lastImage = if (preview != null && wallpaper.identity.canReuseImage) {
                    SavedPreview(wallpaper.identity, preview)
                } else null
                return preview
            }
        }
        lastImage = null
        return null
    }

    private fun readHomeWallpaper(manager: WallpaperManager): HomeWallpaper {
        val id = runCatching { manager.getWallpaperId(HOME) }.getOrNull()
        val live = runCatching { manager.wallpaperInfo }.getOrNull()
        return HomeWallpaper(WallpaperIdentity(id, live?.component), live)
    }

    @SuppressLint("MissingPermission")
    private fun resolvePreview(
        context: Context,
        manager: WallpaperManager,
        wallpaper: HomeWallpaper,
        cached: Preview?,
    ): Preview? {
        if (wallpaper.liveInfo == null) {
            if (cached != null) return cached
            val bitmap = runCatching { manager.getWallpaperFile(HOME)?.use(WallpaperPreviewImages::decode) }.getOrNull()
            if (bitmap != null) return Preview(bitmap)
        }
        if (isPreviewActive()) {
            rootPreview(context, manager, wallpaper)?.let { return it }
        }
        if (cached != null) return cached
        if (wallpaper.liveInfo == null && wallpaper.identity.id?.let { it < 0 } == true) {
            return readBuiltInPreview(context, manager)?.let(::Preview)
        }
        val metrics = context.resources.displayMetrics
        return runCatching {
            wallpaper.liveInfo?.loadThumbnail(context.packageManager)?.let { drawable ->
                Preview(WallpaperPreviewImages.render(drawable, metrics.widthPixels.coerceAtLeast(1),
                    metrics.heightPixels.coerceAtLeast(1)), WallpaperStatus.THUMBNAIL)
            }
        }.getOrNull()
    }

    private fun isPreviewActive(): Boolean = synchronized(lock) { previewOwner != null }

    private fun rootPreview(context: Context, manager: WallpaperManager, wallpaper: HomeWallpaper): Preview? =
        resolveRoot(context, manager, wallpaper)?.bitmap?.let(::Preview)

    private fun resolveRoot(
        context: Context,
        manager: WallpaperManager,
        wallpaper: HomeWallpaper,
    ): RootRead? = synchronized(rootLock) {
        if (!isPreviewActive()) return@synchronized null
        val cached = lastRoot?.takeIf { it.identity == wallpaper.identity }
        val reuse = cached != null && (SystemClock.elapsedRealtime() - cached.readAt < ROOT_RETRY_MS ||
            (cached.bitmap != null && wallpaper.identity.canReuseImage && wallpaper.liveInfo == null))
        if (reuse) return@synchronized cached
        val bitmap = RootWallpaperPreview.read(context, liveWallpaper = wallpaper.liveInfo != null)
        val image = bitmap ?: cached?.bitmap
        if (wallpaper.identity != readHomeWallpaper(manager).identity) {
            bitmap?.recycle()
            return@synchronized null
        }
        RootRead(wallpaper.identity, image, SystemClock.elapsedRealtime()).also { lastRoot = it }
    }

    private fun readBuiltInPreview(context: Context, manager: WallpaperManager): Bitmap? = runCatching {
        val metrics = context.resources.displayMetrics
        val (width, height) = WallpaperImagePolicy.previewDimensions(metrics.widthPixels.coerceAtLeast(1),
            metrics.heightPixels.coerceAtLeast(1))
        manager.getBuiltInDrawable(width, height, true, 0.5f, 0.5f, HOME)?.let {
            WallpaperPreviewImages.render(it, width, height)
        }
    }.getOrNull()

    private fun registerObservers(context: Context) {
        val handler = Handler(Looper.getMainLooper())
        runCatching {
            WallpaperManager.getInstance(context).addOnColorsChangedListener({ _, which ->
                if (which and HOME != 0) invalidate()
            }, handler)
        }
        runCatching {
            @Suppress("DEPRECATION")
            context.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = invalidate()
            }, IntentFilter().apply {
                addAction(Intent.ACTION_WALLPAPER_CHANGED)
                addAction("miui.gallery.action.WALLPAPER_CHANGED")
                addAction("android.intent.action.UPDATE_DESKTOP_VIDEO_WALLPAPER")
            }, Context.RECEIVER_EXPORTED)
        }
    }
}
