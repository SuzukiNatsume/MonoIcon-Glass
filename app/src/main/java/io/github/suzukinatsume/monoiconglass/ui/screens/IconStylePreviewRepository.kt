package io.github.suzukinatsume.monoiconglass.ui.screens

import android.content.ComponentName
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.util.LruCache
import io.github.suzukinatsume.monoiconglass.config.IconSource
import io.github.suzukinatsume.monoiconglass.config.IconSourceChain
import io.github.suzukinatsume.monoiconglass.hook.HyperOs4ApkIcons
import io.github.suzukinatsume.monoiconglass.hook.HyperOs4DefaultThemeIcons
import io.github.suzukinatsume.monoiconglass.theme.render.GlassDrawable
import io.github.suzukinatsume.monoiconglass.theme.render.GlassMode
import io.github.suzukinatsume.monoiconglass.theme.color.dynamic.IconThemeColors
import io.github.suzukinatsume.monoiconglass.theme.mask.AospMonochromeMaskStrategy
import io.github.suzukinatsume.monoiconglass.theme.mask.LawniconsAssetSource
import io.github.suzukinatsume.monoiconglass.theme.mask.MaskStrategy
import io.github.suzukinatsume.monoiconglass.theme.mask.PackageIconEligibility
import io.github.suzukinatsume.monoiconglass.theme.mask.PerfectIcons
import io.github.suzukinatsume.monoiconglass.theme.render.ColoredMonochromeDrawable
import io.github.suzukinatsume.monoiconglass.theme.render.adjustsGeneratedBorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Source pixels are a mask for a resolved source, or the original color image when none resolves. */
data class IconStyleExample(
    val identity: String,
    val label: String?,
    val bitmap: Bitmap,
    val source: Int?,
    val bundledSample: Boolean = false,
    val tonal: Boolean = false,
) {
    val iconSource: IconSource? get() = source?.let { MaskStrategy.iconSource(it) }
    val generatedBorderSupported: Boolean get() = source?.let(::adjustsGeneratedBorder) == true
}

/** Worker-only package and mask loading for the small settings preview. */
object IconStylePreviewRepository {
    private const val SIZE = 192
    private const val COUNT = 6
    private data class PreviewKey(
        val identity: String,
        val chain: IconSourceChain,
        val appVersion: Long,
        val perfectRevision: Long?,
    )
    private val previews = object : LruCache<PreviewKey, IconStyleExample>(4 * 1024 * 1024) {
        override fun sizeOf(key: PreviewKey, value: IconStyleExample): Int = value.bitmap.allocationByteCount
    }

    private val preferredPackages = listOf(
        "com.android.settings", "com.android.camera", "com.android.deskclock",
        "com.android.calendar", "com.android.contacts", "com.android.fileexplorer",
        "com.google.android.apps.photos", "com.android.chrome",
    )
    private val frameworkIcons = listOf(
        android.R.drawable.ic_menu_camera,
        android.R.drawable.ic_menu_recent_history,
        android.R.drawable.ic_menu_manage,
        android.R.drawable.ic_menu_agenda,
        android.R.drawable.ic_menu_compass,
        android.R.drawable.ic_menu_gallery,
    )

    suspend fun loadExamples(
        context: Context,
        sourceChain: IconSourceChain,
        generatedBorderOnly: Boolean = false,
    ): List<IconStyleExample> = withContext(Dispatchers.IO) {
        if (generatedBorderOnly && IconSource.GENERATED !in sourceChain.enabled) return@withContext emptyList()
        val appContext = context.applicationContext
        val pm = appContext.packageManager
        val maskStrategy = previewStrategy(appContext, sourceChain)
        val prefersLawnicons = sourceChain.enabledInOrder.firstOrNull() == IconSource.LAWNICONS
        val available = if (prefersLawnicons) LawniconsAssetSource.availablePackages() else emptySet()
        val entries = LawniconsAppsRepository.queryLauncherEntries(pm).sortedWith(compareBy(
            { if (it.activityInfo.packageName in available) 0 else 1 },
            { preferredPackageRank(it.activityInfo.packageName) },
            { it.activityInfo.packageName },
        ))
        val examples = mutableListOf<IconStyleExample>()
        for (entry in entries) {
            currentCoroutineContext().ensureActive()
            val activity = entry.activityInfo
            val pkg = activity.packageName
            val identity = ComponentName(pkg, activity.name).flattenToString()
            if (examples.size == COUNT && LawniconsAssetSource.hasAvailableMask(identity)) continue
            val label = runCatching { entry.loadLabel(pm).toString() }.getOrDefault(pkg)
            val example = runCatching {
                loadPackageExample(appContext, maskStrategy, sourceChain, pkg, identity, label, activity)
            }.getOrNull() ?: continue
            // The border preview shows only installed apps actually using a generated icon.
            if (generatedBorderOnly && !example.generatedBorderSupported) continue
            if (examples.size == COUNT) examples[COUNT - 1] = example else examples += example
            if (examples.size == COUNT && (!prefersLawnicons || examples.any { it.iconSource != IconSource.LAWNICONS })) break
        }
        if (generatedBorderOnly) return@withContext examples

        // Show one clearly labelled bundle example if the first source has no installed match.
        if (prefersLawnicons && examples.none { it.iconSource == IconSource.LAWNICONS }) {
            val sample = available.sortedWith(compareBy({ preferredPackageRank(it) }, { it }))
                .firstNotNullOfOrNull { identity ->
                    LawniconsAssetSource.lookupMask(identity, SIZE)?.let {
                        IconStyleExample(identity, null, it, MaskStrategy.SOURCE_LAWNICONS, bundledSample = true)
                    }
                }
            if (sample != null) {
                if (examples.size == COUNT) examples.removeAt(examples.lastIndex)
                examples += sample
            }
        }

        for (resource in frameworkIcons) {
            if (examples.size == COUNT) break
            currentCoroutineContext().ensureActive()
            val original = appContext.getDrawable(resource) ?: continue
            val identity = "framework:$resource"
            val key = PreviewKey(identity, sourceChain, 0, null)
            examples += previews.get(key) ?: resolveExample(maskStrategy, original, identity, null, packageDefault = false)
                .also { previews.put(key, it) }
        }
        examples
    }

    internal suspend fun loadGlassExamples(context: Context, mode: GlassMode?): List<IconStyleExample> =
        withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val configuration = Configuration(context.resources.configuration)
            val entries = LawniconsAppsRepository.queryLauncherEntries(pm).sortedWith(compareBy(
                { preferredPackageRank(it.activityInfo.packageName) }, { it.activityInfo.packageName },
            ))
            val activitiesPerPackage = entries.groupingBy { it.activityInfo.packageName }.eachCount()
            val result = mutableListOf<IconStyleExample>()
            for (entry in entries) {
                if (result.size == COUNT) break
                currentCoroutineContext().ensureActive()
                val activity = entry.activityInfo
                val pkg = activity.packageName
                val label = runCatching { entry.loadLabel(pm).toString() }.getOrDefault(pkg)
                val identity = ComponentName(pkg, activity.name).flattenToString()
                val sample = runCatching {
                    val primary = pm.getLaunchIntentForPackage(pkg)?.component?.className
                    val stock = HyperOs4DefaultThemeIcons.locateForActivity(
                        activity, primary, activitiesPerPackage.getValue(pkg),
                    )?.let { HyperOs4DefaultThemeIcons.load(it, context.resources) }
                    fun drawExample(raw: Drawable): IconStyleExample {
                        val icon = if (mode == null) raw
                            else GlassDrawable.from(raw, GlassDrawable.ICON_SIZE, mode) ?: GlassDrawable.initial(label, GlassDrawable.ICON_SIZE, mode)
                        return glassExample(identity, label, icon)
                    }
                    if (stock != null) drawExample(stock)
                    else HyperOs4ApkIcons(context, activity.applicationInfo, configuration).use {
                        drawExample(it.drawable(activity))
                    }
                }.getOrNull()
                if (sample != null) result += sample
            }
            for (id in frameworkIcons) {
                if (result.size == COUNT) break
                currentCoroutineContext().ensureActive()
                val raw = context.getDrawable(id) ?: continue
                val icon = if (mode == null) raw else GlassDrawable.from(raw, GlassDrawable.ICON_SIZE, mode) ?: continue
                result += glassExample("framework:$id", null, icon)
            }
            result
        }

    private fun glassExample(identity: String, label: String?, icon: Drawable): IconStyleExample {
        val side = if (icon is GlassDrawable) GlassDrawable.ICON_SIZE else SIZE
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        icon.setBounds(0, 0, side, side)
        icon.draw(Canvas(bitmap))
        return IconStyleExample(identity, label, bitmap, null)
    }

    suspend fun renderExamples(
        examples: List<IconStyleExample>,
        colors: IconThemeColors,
        roundnessPercent: Int,
        sizePercent: Int,
        generatedIconBorderRatio: Float = 1f,
        generatedArtworkRadiusFraction: Float = 0f,
    ): List<Bitmap> = withContext(Dispatchers.Default) {
        examples.map { example ->
            currentCoroutineContext().ensureActive()
            if (example.source == null) {
                return@map checkNotNull(example.bitmap.copy(Bitmap.Config.ARGB_8888, false))
            }
            val drawable = ColoredMonochromeDrawable(
                example.bitmap, colors.foreground, colors.background,
                roundnessPercent = roundnessPercent, sizePercent = sizePercent, dynamicColors = false,
                generatedBorderRatio = generatedIconBorderRatio,
                adjustGeneratedBorder = example.generatedBorderSupported,
                tonal = example.tonal,
                generatedArtworkRadiusFraction = generatedArtworkRadiusFraction,
            )
            Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888).also { bitmap ->
                drawable.setBounds(0, 0, SIZE, SIZE)
                drawable.draw(Canvas(bitmap))
            }
        }
    }

    /** The per-app page uses the same source resolver and renderer with no sample icons. */
    suspend fun loadAppExample(
        context: Context,
        app: LawniconsApp,
        sourceChain: IconSourceChain,
    ): List<IconStyleExample> = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        currentCoroutineContext().ensureActive()
        val activity = LawniconsAppsRepository.findActivityInfo(appContext.packageManager, app.identity)
        listOf(loadPackageExample(appContext, previewStrategy(appContext, sourceChain), sourceChain, app.packageName,
            app.identity, app.label, activity))
    }

    private fun loadPackageExample(
        context: Context,
        strategy: AospMonochromeMaskStrategy,
        chain: IconSourceChain,
        pkg: String,
        identity: String,
        label: String,
        activity: ActivityInfo?,
    ): IconStyleExample {
        val pm = context.packageManager
        val packageDefault = activity?.let(PackageIconEligibility::usesApplicationIcon) ?: (identity == pkg)
        val version = pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0)).lastUpdateTime
        val perfectIndex = if (packageDefault) chain.enabledInOrder.indexOf(IconSource.PERFECT_ICONS) else -1
        val perfectRevision = if (perfectIndex >= 0) PerfectIcons.revision(pkg) else null
        val key = PreviewKey(identity, chain, version, perfectRevision)
        val cached = previews.get(key)
        if (cached != null) return cached.copy(label = label)

        val original = LawniconsAppsRepository.loadSourceIcon(pm, pkg, activity)
        val example = resolveExample(strategy, original, identity, label, packageDefault)
        val selectedIndex = example.iconSource?.let(chain.enabledInOrder::indexOf) ?: -1
        val perfectMayReplace = perfectIndex >= 0 && (selectedIndex < 0 || selectedIndex > perfectIndex) &&
            PerfectIcons.isSupported(context, pkg)
        // Retry a supported pair on the next preview load if a download has yet to succeed.
        if (!perfectMayReplace) previews.put(key, example)
        return example
    }

    private fun resolveExample(
        strategy: AospMonochromeMaskStrategy,
        source: Drawable,
        identity: String,
        label: String?,
        packageDefault: Boolean,
    ): IconStyleExample {
        val mask = strategy.generate(source, identity, packageDefault)
        val bitmap = mask?.mask ?: Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888).also {
            val original = LawniconsAppsRepository.prepareOriginalIcon(source, SIZE)
            original.setBounds(0, 0, SIZE, SIZE)
            original.draw(Canvas(it))
        }
        return IconStyleExample(identity, label, bitmap, mask?.source, tonal = mask?.tonal == true)
    }

    private fun previewStrategy(context: Context, chain: IconSourceChain): AospMonochromeMaskStrategy {
        if (IconSource.LAWNICONS in chain.enabled) LawniconsAssetSource.init(context)
        // Global preview settings are explicit. Geometry is applied at draw time.
        return AospMonochromeMaskStrategy(
            generatedBorderRatio = 1f,
            sourceChain = chain,
            apkRenderSize = SIZE,
            resourceContext = context,
        )
    }

    private fun preferredPackageRank(packageName: String): Int =
        preferredPackages.indexOf(packageName).takeIf { it >= 0 } ?: Int.MAX_VALUE
}
