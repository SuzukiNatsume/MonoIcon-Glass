package io.github.suzukinatsume.monoiconglass.hook

import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import io.github.suzukinatsume.monoiconglass.logging.logw
import io.github.suzukinatsume.monoiconglass.theme.archive.ThemeArchiveInstaller
import io.github.suzukinatsume.monoiconglass.theme.archive.ThemeIconZip
import io.github.suzukinatsume.monoiconglass.theme.render.GlassCompute
import io.github.suzukinatsume.monoiconglass.theme.render.GlassDrawable
import io.github.suzukinatsume.monoiconglass.theme.render.GlassTile
import io.github.suzukinatsume.monoiconglass.ui.settings.InstalledAppsPermission
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.util.HexFormat
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

internal object HyperOs4ThemeRenderer {
    private const val TAG = "MonoIcon.ThemeArchive"

    fun signature(context: Context, settings: HyperOs4RenderSettings = HyperOs4RenderSettings.current(context)): String =
        digest(environment(context, settings))

    /**
     * A null selection reconciles the entire installed APK catalog, reusing current PNGs.
     * A package event forces those packages only, even when the APK timestamp is unchanged.
     * An absent package has an empty entry map, so the installer can remove all its old entries.
     */
    @Synchronized
    fun render(
        context: Context, directory: File, packages: Set<String>?,
        settings: HyperOs4RenderSettings = HyperOs4RenderSettings.current(context),
        isCurrent: () -> Boolean = { true },
        forceRender: Boolean = packages != null,
        progress: (Int, Int) -> Unit = { _, _ -> },
    ): Map<String, Map<String, File>>? {
        if (!isCurrent()) return null
        check(!settings.original) { "Original appearance must restore the theme rather than export icons" }
        val glassMode = checkNotNull(settings.glassMode)
        require(packages == null || packages.all { ThemeIconEntries.validPackage(it) }) {
            "Sync request contains an invalid package name"
        }
        val pm = context.packageManager
        val flags = PackageManager.PackageInfoFlags.of(PackageManager.MATCH_DISABLED_COMPONENTS.toLong())
        val installed = if (packages == null) {
            try {
                pm.getInstalledPackages(flags).associateBy { it.packageName }
            } catch (denied: SecurityException) {
                logw(TAG, "Installed package list unavailable", denied)
                emptyMap()
            }
        } else emptyMap()
        val catalog = if (packages == null) {
            val launchers = launcherActivities(pm).groupBy { it.packageName }
            val extra = if (InstalledAppsPermission.isGranted(context)) {
                ThemeArchiveInstaller.packageCatalog()
            } else emptySet()
            check(launchers.isNotEmpty() || installed.size > 1 || extra.isNotEmpty()) { "Installed APK catalog unavailable" }
            (installed.keys + launchers.keys + extra).filter(ThemeIconEntries::validPackage)
                .sorted().associateWith { launchers[it].orEmpty() }
        } else packages.associateWith { launcherActivities(pm, it) }
        val iconSize = GlassDrawable.ICON_SIZE
        val environment = environment(context, settings)
        check(directory.mkdirs() || directory.isDirectory) { "Could not access the icon rendering workspace" }
        val batchDir = Files.createTempDirectory(directory.toPath(), "icons-").toFile()
        val cacheName = "hyperos-theme-png-" + checkNotNull(settings.iconSet).name.lowercase()
        val cache = ThemePngCache(File(context.cacheDir, cacheName), batchDir)
        val dynamicDir = File(batchDir, "dynamic")
        val output = mutableMapOf<String, Map<String, File>>()
        val fallback by lazy {
            File(batchDir, "android-fallback.png").also {
                settings.fallback(iconSize).writeHyperOsPng(it, iconSize, iconSize)
            }
        }
        fun hasIcon(id: Int) = id != 0 && id != android.R.drawable.sym_def_app_icon
        fun renderPackage(pkg: String, activities: List<ActivityInfo>): Map<String, File>? {
            if (!isCurrent()) return null
            val apk = installed[pkg] ?: try {
                pm.getPackageInfo(pkg, flags)
            } catch (_: PackageManager.NameNotFoundException) {
                null
            }
            val app = apk?.applicationInfo
            if (apk == null || app == null) {
                cache.retain(pkg, emptySet())
                return emptyMap()
            }
            val stamp = apkStamp(environment, apk.longVersionCode, apk.lastUpdateTime,
                app.publicSourceDir, app.splitPublicSourceDirs)
            val main = if (activities.isEmpty()) null else pm.getLaunchIntentForPackage(pkg)?.component?.className
            val icons = lazy { HyperOs4ApkIcons(context, app, settings.configuration) }
            val byActivity = linkedMapOf<String, File>()
            val keep = mutableSetOf<String>()
            fun renderPng(
                identity: String, key: String,
                recover: () -> Drawable? = { null },
                load: () -> Drawable,
            ): File? {
                return cache.png(pkg, key, force = forceRender) { file ->
                    val raw = try {
                        load()
                    } catch (failure: Exception) {
                        val reason = "Could not load the APK icon for $identity"
                        logw(TAG, "$reason: ${failure.message ?: failure.javaClass.simpleName}")
                        runCatching(recover).getOrNull()
                    } ?: return@png false
                    val drawable = settings.buildGlass(raw, iconSize)
                    try {
                        drawable.writeHyperOsPng(file, iconSize, iconSize)
                    } catch (failure: Exception) {
                        throw IOException("Could not write the PNG for $identity", failure)
                    }
                    true
                }?.also { keep += key }
            }
            try {
                if (activities.isEmpty()) {
                    val stock = HyperOs4DefaultThemeIcons.locate(pkg, null, true)
                    if (stock == null && !hasIcon(app.icon)) {
                        cache.retain(pkg, emptySet())
                        return ThemeIconEntries.entries(pkg, null, emptyMap(), fallback)
                    }
                    val key = digest(pkg, "application", stamp, stock?.stamp.orEmpty(), app.icon.toString(), app.theme.toString())
                    val image = renderPng(pkg, key, recover = { pm.getDrawable(pkg, app.icon, app) }) {
                        stock?.let { HyperOs4DefaultThemeIcons.load(it, context.resources) }
                            ?: icons.value.applicationDrawable()
                    } ?: fallback
                    cache.retain(pkg, keep)
                    return ThemeIconEntries.entries(pkg, null, emptyMap(), image)
                }
                for (activity in activities) {
                    if (!isCurrent()) return null
                    val cls = activity.name
                    val stock = HyperOs4DefaultThemeIcons.locateForActivity(activity, main, activities.size)
                    if (stock == null && !hasIcon(activity.iconResource)) {
                        byActivity[cls] = fallback
                        continue
                    }
                    val key = digest(pkg, cls, stamp, activity.iconResource.toString(),
                        activity.themeResource.toString(), stock?.stamp.orEmpty())
                    val png = renderPng("$pkg/$cls", key, recover = { pm.getDrawable(pkg, activity.iconResource, app) }) {
                        stock?.let { HyperOs4DefaultThemeIcons.load(it, context.resources) }
                            ?: icons.value.drawable(activity)
                    } ?: fallback
                    byActivity[cls] = png
                }
            } finally {
                if (icons.isInitialized()) icons.value.close()
            }
            cache.retain(pkg, keep)
            return ThemeIconEntries.entries(pkg, main, byActivity)
        }

        val entries = catalog.entries.toList()
        val workers = minOf(
            4, Runtime.getRuntime().availableProcessors(),
            (Runtime.getRuntime().maxMemory() / (64L * 1024 * 1024)).toInt().coerceAtLeast(1),
            entries.size,
        )
        val results = arrayOfNulls<Map<String, File>>(entries.size)
        val completed = AtomicInteger()
        progress(0, entries.size)
        fun process(index: Int): Boolean {
            val (pkg, activities) = entries[index]
            results[index] = renderPackage(pkg, activities) ?: return false
            progress(completed.incrementAndGet(), entries.size)
            return true
        }
        if (workers <= 1) {
            for (index in entries.indices) if (!process(index)) return null
        } else {
            val batch = GlassTile.Batch(glassMode)
            val next = AtomicInteger()
            val gpu = if (entries.size >= 12) GlassCompute(batch) { name ->
                context.assets.open("glass/$name.glsl").bufferedReader().use { it.readText() }
            } else null
            android.util.Log.i("SukaSync", "render backend=${if (gpu != null) "CPU+GPU" else "CPU"} packages=${entries.size}")
            gpu.use {
                if (gpu != null) batch.accelerate = gpu::render
                val pool = Executors.newFixedThreadPool(workers) { task ->
                    Thread({
                        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                        task.run()
                    }, "SukaIcon-render")
                }
                pool.asCoroutineDispatcher().use { dispatcher ->
                    runBlocking {
                        repeat(workers) {
                            launch(dispatcher) {
                                GlassTile.withScratch(batch) {
                                    while (isActive) {
                                        val index = next.getAndIncrement()
                                        if (index >= entries.size || !process(index)) break
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (!isCurrent() || results.any { it == null }) return null
        HyperOs4DynamicIcons.Catalog.open().use { dynamic ->
            for ((index, entry) in entries.withIndex()) {
                if (!isCurrent()) return null
                val extra = if (entry.value.isNotEmpty()) {
                    dynamic.generate(entry.key, glassMode, dynamicDir, settings.tintFilter)
                } else emptyMap()
                output[entry.key] = checkNotNull(results[index]) + extra
            }
        }
        if (packages == null && output.values.all { it.isEmpty() }) {
            throw IOException("No installed APK produced a usable icon")
        }
        if (packages == null) cache.retainPackages(catalog.keys)
        return output.takeIf { isCurrent() }
    }

    private fun environment(context: Context, settings: HyperOs4RenderSettings): String {
        val module = context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
        val qualifiers = with(settings.configuration) {
            listOf(mcc, mnc, locales.toLanguageTags(), layoutDirection, densityDpi, screenLayout,
                screenWidthDp, screenHeightDp, smallestScreenWidthDp, orientation, uiMode, colorMode,
                touchscreen, keyboard, keyboardHidden, hardKeyboardHidden, navigation, navigationHidden,
                fontScale, fontWeightAdjustment, grammaticalGender).joinToString("/")
        }
        val common = digest("suka-installed-apks-v3", InstalledAppsPermission.isGranted(context).toString(),
            Build.FINGERPRINT, module.longVersionCode.toString(),
            module.lastUpdateTime.toString(), qualifiers)
        if (settings.original) return digest(common, "original")
        val base = digest(common, "glass-v8", GlassDrawable.ICON_SIZE.toString(), checkNotNull(settings.iconSet).name)
        return settings.tintRenderKey?.let { digest(base, it) } ?: base
    }

    internal fun apkStamp(environment: String, version: Long, updated: Long, base: String, splits: Array<String>?): String =
        digest(environment, version.toString(), updated.toString(), base, *splits.orEmpty())

    private fun digest(vararg parts: String): String {
        val bytes = parts.joinToString("") { "${it.length}:$it" }.toByteArray(Charsets.UTF_8)
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
    }
}

/** Case-sensitive Xiaomi IconCustomizer ZIP lookup, including activities outside their app namespace. */
internal object ThemeIconEntries {
    private val packagePattern = Regex("[A-Za-z_][A-Za-z0-9_]*(?:\\.[A-Za-z_][A-Za-z0-9_]*)*")

    fun validPackage(pkg: String): Boolean = pkg.length <= 255 && packagePattern.matches(pkg)

    fun entries(
        pkg: String, main: String?, rendered: Map<String, File>, packageIcon: File? = null,
    ): Map<String, File> = buildMap {
        val fallback = packageIcon ?: rendered[main] ?: rendered.values.firstOrNull() ?: return@buildMap
        val prefix = ThemeIconZip.DRAWABLES
        put("$prefix$pkg.png", fallback)
        for ((activity, file) in rendered) {
            val cls = if (activity.startsWith('.')) pkg + activity else activity
            val name = if (cls.startsWith("$pkg.")) cls else "$pkg#$cls"
            val path = "$prefix$name.png"
            if (ThemeIconZip.isValidIconPath(pkg, path)) put(path, file)
        }
    }
}

/** The installer owns the staged hard links. Replacing or pruning the cache leaves them readable. */
internal class ThemePngCache(root: File, batch: File) {
    private val root = root
    private val batch = batch

    fun png(pkg: String, key: String, force: Boolean, render: (File) -> Boolean): File? {
        val directory = File(root, pkg)
        check(directory.mkdirs() || directory.isDirectory) { "Could not create the icon cache for $pkg" }
        val cached = File(directory, "$key.png")
        if (force || !ThemeIconZip.isRenderedPng(cached)) {
            val temp = File.createTempFile(".render-", ".tmp", directory)
            try {
                if (!render(temp)) return null
                check(ThemeIconZip.isRenderedPng(temp)) { "Incomplete rendered icon" }
                Files.move(temp.toPath(), cached.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            } finally {
                temp.delete()
            }
        }
        val staged = File(batch, cached.name)
        try {
            Files.createLink(staged.toPath(), cached.toPath())
        } catch (_: IOException) {
            cached.copyTo(staged)
        }
        return staged
    }

    fun retain(pkg: String, keys: Set<String>) {
        val directory = File(root, pkg)
        directory.listFiles()?.forEach { if (it.nameWithoutExtension !in keys) it.delete() }
        if (keys.isEmpty()) directory.delete()
    }

    fun retainPackages(packages: Set<String>) {
        root.listFiles()?.filter { it.name !in packages }?.forEach { it.deleteRecursively() }
    }
}
