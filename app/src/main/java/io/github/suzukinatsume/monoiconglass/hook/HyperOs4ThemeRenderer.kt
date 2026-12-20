package io.github.suzukinatsume.monoiconglass.hook

import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import io.github.suzukinatsume.monoiconglass.config.EffectiveIconStyle
import io.github.suzukinatsume.monoiconglass.config.IconSource
import io.github.suzukinatsume.monoiconglass.logging.logw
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
import java.util.concurrent.atomic.AtomicReference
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
     * A null selection reconciles the entire launcher catalog, reusing current PNGs.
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
        val catalog = if (packages == null) launcherActivities(pm).groupBy { it.packageName }
            else packages.associateWith { launcherActivities(pm, it) }
        check(packages != null || catalog.isNotEmpty()) { "Launcher catalog unavailable" }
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
        val firstSourceFailure = AtomicReference<IOException?>()
        fun renderPackage(pkg: String, activities: List<ActivityInfo>): Map<String, File>? {
            if (!isCurrent()) return null
            if (activities.isEmpty()) {
                cache.retain(pkg, emptySet())
                return emptyMap()
            }
            val app = activities.first().applicationInfo
            val apk = pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
            val appearance = settings.appearance(pkg)
            val usesPerfectIcons = glassMode == null && IconSource.PERFECT_ICONS in appearance.sourceChain.enabled &&
                PerfectIcons.isSupported(context, pkg)
            val perfectRevision = PerfectIcons.UPSTREAM_COMMIT.takeIf { usesPerfectIcons && pkg in perfectPackages }.orEmpty()
            val stamp = if (glassMode == null) {
                apkStamp(environment, appearance, apk.longVersionCode, apk.lastUpdateTime,
                    app.publicSourceDir, app.splitPublicSourceDirs)
            } else apkStamp(environment, apk.longVersionCode, apk.lastUpdateTime,
                app.publicSourceDir, app.splitPublicSourceDirs)
            val main = pm.getLaunchIntentForPackage(pkg)?.component?.className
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
                        firstSourceFailure.compareAndSet(null, IOException(reason, failure))
                        logw(TAG, "$reason: ${failure.message ?: failure.javaClass.simpleName}")
                        runCatching(recover).getOrNull()
                    }
                    val drawable = if (glassMode != null) {
                        settings.buildGlass(raw, iconSize) {
                            runCatching { pm.getApplicationLabel(app).toString() }.getOrDefault(pkg.substringAfterLast('.'))
                        }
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
            val primary = activities.firstOrNull { it.name == main } ?: activities.first()
            val packageIcon: File?
            try {
                // An explicit launcher activity can have different artwork from the application.
                // Keep its usual package fallback until Perfect Icons actually resolves.
                packageIcon = if (usesPerfectIcons && !PackageIconEligibility.usesApplicationIcon(primary)) {
                    val key = digest(pkg, "package", stamp, perfectRevision, app.icon.toString(), app.theme.toString())
                    renderPng(pkg, key, packageDefault = true, perfectOnly = true) { icons.value.applicationDrawable() }
                } else null
                for (activity in activities) {
                    if (!isCurrent()) return null
                    val cls = activity.name
                    val packageDefault = PackageIconEligibility.usesApplicationIcon(activity)
                    val revision = if (packageDefault) perfectRevision else ""
                    val stock = glassMode?.let { HyperOs4DefaultThemeIcons.locateForActivity(activity, main, activities.size) }
                    val key = digest(pkg, cls, stamp, revision, activity.iconResource.toString(),
                        activity.themeResource.toString(), stock?.stamp.orEmpty())
                    val png = renderPng("$pkg/$cls", key, packageDefault,
                        recover = { pm.getDrawable(pkg, activity.iconResource, app) }) {
                        stock?.let { HyperOs4DefaultThemeIcons.load(it, context.resources) }
                            ?: icons.value.drawable(activity)
                    }
                        ?: continue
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
        // dynamic archive and merges results in launcher order after workers finish.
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
            val reason = if (firstSourceFailure.get() == null) "No launcher icon produced a usable glyph"
                else "No icons were rendered for the ${catalog.size} launcher apps"
            throw IOException(reason, firstSourceFailure.get())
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
        val common = digest("monoicon-dual-192-v2", Build.FINGERPRINT, module.longVersionCode.toString(),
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
