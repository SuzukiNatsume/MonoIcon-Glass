package io.github.suzukinatsume.monoiconglass.hook

import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import io.github.suzukinatsume.monoiconglass.config.EffectiveIconStyle
import io.github.suzukinatsume.monoiconglass.config.IconSource
import io.github.suzukinatsume.monoiconglass.logging.logw
import io.github.suzukinatsume.monoiconglass.theme.archive.ThemeArchiveInstaller
import io.github.suzukinatsume.monoiconglass.ui.settings.InstalledAppsPermission
import io.github.suzukinatsume.monoiconglass.theme.archive.ThemeIconZip
import io.github.suzukinatsume.monoiconglass.theme.mask.MaskStrategy
import io.github.suzukinatsume.monoiconglass.theme.mask.PackageIconEligibility
import io.github.suzukinatsume.monoiconglass.theme.mask.PerfectIcons
import io.github.suzukinatsume.monoiconglass.theme.render.GlassCompute
import io.github.suzukinatsume.monoiconglass.theme.render.GlassDrawable
import io.github.suzukinatsume.monoiconglass.theme.render.GlassTile
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.util.HexFormat
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

internal object HyperOs4ThemeRenderer {
    private const val MATERIAL_SIZE = 192
    private const val TAG = "MonoIcon.ThemeArchive"

    /** Changes affecting any installed icon, including per-app overrides. */
    fun signature(context: Context, settings: HyperOs4RenderSettings = HyperOs4RenderSettings.current(context)): String =
        digest(environment(context, settings), if (settings.glassMode == null) settings.style.signature() else "")

    /**
     * A null selection reconciles the entire installed APK catalog, reusing current PNGs.
     * A package event forces those packages only, even when the APK timestamp is unchanged.
     * An absent package has an empty entry map, so the installer can remove all its old entries.
     */
    @Synchronized
    fun render(
        context: Context, directory: File, packages: Set<String>?,
        perfectPackages: Set<String> = PerfectIcons.cachedPackages(context),
        settings: HyperOs4RenderSettings = HyperOs4RenderSettings.current(context),
        isCurrent: () -> Boolean = { true },
    ): Map<String, Map<String, File>>? {
        if (!isCurrent()) return null
        check(!settings.original) { "Original appearance must restore the theme rather than export icons" }
        require(packages == null || packages.all { ThemeIconEntries.validPackage(it) }) {
            "Sync request contains an invalid package name"
        }
        val pm = context.packageManager
        val flags = PackageManager.PackageInfoFlags.of(PackageManager.MATCH_DISABLED_COMPONENTS.toLong())
        // HyperOS can filter installed-package queries independently of launcher queries.
        // Keep launcher icons working even if the user restricts app-list visibility.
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
        val glassMode = settings.glassMode
        val iconSize = if (glassMode == null) MATERIAL_SIZE else GlassDrawable.ICON_SIZE
        val environment = environment(context, settings)
        check(directory.mkdirs() || directory.isDirectory) { "Could not access the icon rendering workspace" }
        val batchDir = Files.createTempDirectory(directory.toPath(), "icons-").toFile()
        // Each resolved appearance prunes only its own stale revisions.
        val cacheName = when (glassMode) {
            null -> "hyperos-material-png"
            else -> "hyperos-theme-png-" + glassMode.name.lowercase()
        }
        val cache = ThemePngCache(File(context.cacheDir, cacheName), batchDir)
        val dynamicDir = File(batchDir, "dynamic")
        val output = mutableMapOf<String, Map<String, File>>()
        // One staged image for the entire settings snapshot. Lazy initialization is
        // synchronized because Glass workers may encounter missing icons concurrently.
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
                null // Removed packages must delete old entries, not create a fallback.
            }
            val app = apk?.applicationInfo
            if (apk == null || app == null) {
                cache.retain(pkg, emptySet())
                return emptyMap()
            }
            val appearance = settings.appearance(pkg)
            val usesPerfectIcons = glassMode == null && IconSource.PERFECT_ICONS in appearance.sourceChain.enabled &&
                PerfectIcons.isSupported(context, pkg)
            val perfectRevision = PerfectIcons.UPSTREAM_COMMIT.takeIf { usesPerfectIcons && pkg in perfectPackages }.orEmpty()
            val stamp = if (glassMode == null) {
                apkStamp(environment, appearance, apk.longVersionCode, apk.lastUpdateTime,
                    app.publicSourceDir, app.splitPublicSourceDirs)
            } else apkStamp(environment, apk.longVersionCode, apk.lastUpdateTime,
                app.publicSourceDir, app.splitPublicSourceDirs)
            val main = if (activities.isEmpty()) null else pm.getLaunchIntentForPackage(pkg)?.component?.className
            val icons = lazy { HyperOs4ApkIcons(context, app, settings.configuration) }
            val byActivity = linkedMapOf<String, File>()
            val keep = mutableSetOf<String>()
            fun renderPng(
                identity: String, key: String, packageDefault: Boolean, perfectOnly: Boolean = false,
                recover: () -> Drawable? = { null },
                load: () -> Drawable,
            ): File? {
                val retryPerfect = packageDefault && usesPerfectIcons && perfectRevision.isEmpty()
                return cache.png(pkg, key, force = packages != null || retryPerfect) { file ->
                    val raw = try {
                        load()
                    } catch (failure: Exception) {
                        val reason = "Could not load the APK icon for $identity"
                        logw(TAG, "$reason: ${failure.message ?: failure.javaClass.simpleName}")
                        runCatching(recover).getOrNull()
                    }
                    if (raw == null && !perfectOnly) return@png false
                    val drawable = if (glassMode != null) {
                        settings.buildGlass(raw, iconSize)
                    } else {
                        val themed = settings.build(context, raw, identity, packageDefault, iconSize)
                        if (perfectOnly && themed?.source != MaskStrategy.SOURCE_PERFECT_ICONS) return@png false
                        themed?.drawable ?: raw ?: return@png false
                    }
                    try {
                        drawable.writeHyperOsPng(file, iconSize, iconSize)
                    } catch (failure: Exception) {
                        throw IOException("Could not write the PNG for $identity", failure)
                    }
                    true
                }?.also { keep += key }
            }
            val packageIcon: File?
            try {
                if (activities.isEmpty()) {
                    val stock = HyperOs4DefaultThemeIcons.locate(pkg, null, true)
                    if (stock == null && !hasIcon(app.icon)) {
                        cache.retain(pkg, emptySet())
                        return ThemeIconEntries.entries(pkg, null, emptyMap(), fallback)
                    }
                    val key = digest(pkg, "application", stamp, stock?.stamp.orEmpty(), perfectRevision, app.icon.toString(), app.theme.toString())
                    val image = renderPng(pkg, key, packageDefault = true,
                        recover = { pm.getDrawable(pkg, app.icon, app) }) {
                        stock?.let { HyperOs4DefaultThemeIcons.load(it, context.resources) }
                            ?: icons.value.applicationDrawable()
                    } ?: fallback
                    cache.retain(pkg, keep)
                    return ThemeIconEntries.entries(pkg, null, emptyMap(), image)
                }
                val primary = activities.firstOrNull { it.name == main } ?: activities.first()
                // An explicit launcher activity can have different artwork from the application.
                // Keep its usual package fallback until Perfect Icons actually resolves.
                packageIcon = if (usesPerfectIcons && !PackageIconEligibility.usesApplicationIcon(primary)) {
                    val key = digest(pkg, "package", stamp, perfectRevision, app.icon.toString(), app.theme.toString())
                    renderPng(pkg, key, packageDefault = true, perfectOnly = true) { icons.value.applicationDrawable() }
                } else null
                for (activity in activities) {
                    if (!isCurrent()) return null
                    val cls = activity.name
                    val stock = glassMode?.let { HyperOs4DefaultThemeIcons.locateForActivity(activity, main, activities.size) }
                    if (stock == null && !hasIcon(activity.iconResource)) {
                        byActivity[cls] = fallback
                        continue
                    }
                    val packageDefault = PackageIconEligibility.usesApplicationIcon(activity)
                    val revision = if (packageDefault) perfectRevision else ""
                    val key = digest(pkg, cls, stamp, revision, activity.iconResource.toString(),
                        activity.themeResource.toString(), stock?.stamp.orEmpty())
                    val png = renderPng("$pkg/$cls", key, packageDefault,
                        recover = { pm.getDrawable(pkg, activity.iconResource, app) }) {
                        stock?.let { HyperOs4DefaultThemeIcons.load(it, context.resources) }
                            ?: icons.value.drawable(activity)
                    }
                        ?: fallback
                    byActivity[cls] = png
                }
            } finally {
                if (icons.isInitialized()) icons.value.close()
            }
            cache.retain(pkg, keep)
            return ThemeIconEntries.entries(pkg, main, byActivity, packageIcon)
        }

        val entries = catalog.entries.toList()
        val workers = if (glassMode == null) 1 else minOf(
            4, Runtime.getRuntime().availableProcessors(),
            (Runtime.getRuntime().maxMemory() / (64L * 1024 * 1024)).toInt().coerceAtLeast(1),
            entries.size,
        )
        // Each package owns its cache directory. Only the caller touches the shared
        // dynamic archive and merges results in package order after workers finish.
        val results = arrayOfNulls<Map<String, File>>(entries.size)
        fun process(index: Int): Boolean {
            val (pkg, activities) = entries[index]
            results[index] = renderPackage(pkg, activities) ?: return false
            return true
        }
        if (workers <= 1) {
            for (index in entries.indices) if (!process(index)) return null
        } else {
            val batch = GlassTile.Batch(checkNotNull(glassMode))
            val next = AtomicInteger()
            // Avoid shader compilation for small incremental updates.
            val gpu = if (entries.size >= 12) GlassCompute(batch) { name ->
                context.assets.open("glass/$name.glsl").bufferedReader().use { it.readText() }
            } else null
            gpu.use {
                if (gpu != null) batch.accelerate = gpu::render
                runBlocking {
                    repeat(workers) {
                        launch(Dispatchers.Default) {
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
        if (!isCurrent() || results.any { it == null }) return null
        val dynamicCatalog = if (glassMode != null) HyperOs4DynamicIcons.Catalog.open() else null
        dynamicCatalog.use { dynamic ->
            for ((index, entry) in entries.withIndex()) {
                if (!isCurrent()) return null
                val extra = if (glassMode != null && entry.value.isNotEmpty()) {
                    checkNotNull(dynamic).generate(entry.key, glassMode, dynamicDir)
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
        // Exclude theme/configuration sequence counters. Applying our own ZIP changes them.
        val qualifiers = with(settings.configuration) {
            listOf(mcc, mnc, locales.toLanguageTags(), layoutDirection, densityDpi, screenLayout,
                screenWidthDp, screenHeightDp, smallestScreenWidthDp, orientation, uiMode, colorMode,
                touchscreen, keyboard, keyboardHidden, hardKeyboardHidden, navigation, navigationHidden,
                fontScale, fontWeightAdjustment, grammaticalGender).joinToString("/")
        }
        val common = digest("suka-installed-apks-v3", InstalledAppsPermission.isGranted(context).toString(),
            Build.FINGERPRINT, module.longVersionCode.toString(),
            module.lastUpdateTime.toString(), qualifiers)
        val glassMode = settings.glassMode
        if (settings.original) return digest(common, "original")
        return if (glassMode != null) digest(common, "glass-v8", GlassDrawable.ICON_SIZE.toString(), glassMode.name)
        else digest(common, "material", settings.style.theme, settings.style.engine,
            settings.style.variant, settings.foreground.toString(), settings.background.toString())
    }

    internal fun apkStamp(environment: String, appearance: EffectiveIconStyle, version: Long, updated: Long,
                          base: String, splits: Array<String>?): String =
        digest(environment, appearance.sourceChain.encode(), appearance.roundnessPercent.toString(),
            appearance.sizePercent.toString(), appearance.borderPercent.toString(),
            appearance.generatedArtworkRoundnessPercent.toString(),
            appearance.generatedArtworkFollowIconRoundness.toString(),
            apkStamp(environment, version, updated, base, splits))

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
