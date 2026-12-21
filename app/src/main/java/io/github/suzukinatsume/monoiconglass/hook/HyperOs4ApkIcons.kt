package io.github.suzukinatsume.monoiconglass.hook

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.Resources
import android.content.res.loader.ResourcesLoader
import android.content.res.loader.ResourcesProvider
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.core.graphics.drawable.toDrawable
import android.graphics.drawable.Drawable
import android.os.ParcelFileDescriptor
import android.util.TypedValue
import io.github.suzukinatsume.monoiconglass.config.ConfigManager
import io.github.suzukinatsume.monoiconglass.config.IconScheme
import io.github.suzukinatsume.monoiconglass.theme.render.AndroidFallback
import io.github.suzukinatsume.monoiconglass.theme.mask.MaskStrategy
import io.github.suzukinatsume.monoiconglass.theme.render.GlassDrawable
import io.github.suzukinatsume.monoiconglass.theme.render.GlassMode
import io.github.suzukinatsume.monoiconglass.config.AppIconOverrides
import io.github.suzukinatsume.monoiconglass.config.EffectiveIconStyle
import io.github.suzukinatsume.monoiconglass.theme.color.dynamic.PixelMonetColorEngine
import io.github.suzukinatsume.monoiconglass.theme.mask.AospMonochromeMaskStrategy
import io.github.suzukinatsume.monoiconglass.theme.mask.LawniconsAssetSource
import io.github.suzukinatsume.monoiconglass.theme.mask.PackageIconEligibility
import io.github.suzukinatsume.monoiconglass.theme.render.ColoredMonochromeDrawable
import io.github.suzukinatsume.monoiconglass.theme.render.ThemedIconBuilder
import java.io.Closeable
import java.io.File

/** Mount the declared base/split APKs at highest priority in a private Resources instance. */
internal class HyperOs4ApkIcons(context: Context, private val app: ApplicationInfo, config: Configuration) : Closeable {
    private val resources = (context.applicationContext ?: context).createPackageContext("android", 0)
        .createConfigurationContext(config).resources
    private val loader = ResourcesLoader()
    private val providers = mutableListOf<ResourcesProvider>()
    private var attached = false

    init {
        try {
            for (path in listOf(app.publicSourceDir) + app.splitPublicSourceDirs.orEmpty()) {
                val provider = ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY).use {
                    ResourcesProvider.loadFromApk(it)
                }
                providers += provider
                loader.addProvider(provider)
            }
            resources.addLoaders(loader)
            attached = true
        } catch (failure: Throwable) {
            close()
            throw failure
        }
    }

    fun drawable(activity: ActivityInfo): Drawable = drawable(activity.iconResource, activity.themeResource)

    fun applicationDrawable(): Drawable = drawable(app.icon, app.theme)

    private fun drawable(icon: Int, themeResource: Int): Drawable {
        val theme = resources.newTheme()
        if (themeResource != 0) theme.applyStyle(themeResource, true)
        if (icon == 0) return AndroidFallback.drawable()
        val id = icon
        val value = TypedValue()
        resources.getValue(id, value, true)
        if (value.type in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT) {
            return value.data.toDrawable()
        }
        val path = value.string?.toString() ?: throw Resources.NotFoundException("No icon asset for $id")
        // Inflate the selected APK entry directly, bypassing the OEM's icon drawable lookup.
        return if (path.endsWith(".xml")) {
            resources.assets.openXmlResourceParser(value.assetCookie, path).use {
                Drawable.createFromXml(resources, it, theme)
            }
        } else {
            resources.openRawResource(id, value).use {
                Drawable.createFromResourceStream(resources, value, it, path)
                    ?: throw Resources.NotFoundException("Cannot decode $path")
            }
        }.mutate()
    }

    override fun close() {
        try {
            if (attached) resources.removeLoaders(loader)
        } finally {
            loader.clearProviders()
            providers.forEach { it.close() }
        }
    }
}

internal fun launcherActivities(pm: PackageManager, packageName: String? = null): List<ActivityInfo> =
    pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        .setPackage(packageName), PackageManager.ResolveInfoFlags.of(0))
        .mapNotNull { it.activityInfo }
        .distinctBy { it.packageName to it.name }
        .sortedWith(compareBy({ it.packageName }, { it.name }))

/** An export uses one snapshot even if preferences or the wallpaper change midway. */
internal data class HyperOs4RenderSettings(
    val style: HyperOs4IconStyle,
    val foreground: Int,
    val background: Int,
    val configuration: Configuration,
    val glassMode: GlassMode?,
    val original: Boolean = false,
) {
    private val defaults = EffectiveIconStyle(style.sourceChain, style.roundnessPercent,
        style.sizePercent, style.generatedBorderPercent, style.generatedArtworkRoundnessPercent,
        style.generatedArtworkFollowIconRoundness)

    fun appearance(pkg: String): EffectiveIconStyle =
        (style.appOverrides[pkg] ?: AppIconOverrides()).resolve(defaults)

    fun drawable(
        context: Context, apkIcons: HyperOs4ApkIcons, activity: ActivityInfo, size: Int,
    ): ColoredMonochromeDrawable? = build(context, apkIcons.drawable(activity),
        "${activity.packageName}/${activity.name}", PackageIconEligibility.usesApplicationIcon(activity), size)?.drawable

    fun build(
        context: Context, raw: Drawable?, identity: String, packageDefault: Boolean, size: Int,
    ): ThemedIconBuilder.Result? {
        val appearance = appearance(identity.substringBefore('/'))
        val strategy = AospMonochromeMaskStrategy(
            generatedBorderRatio = appearance.generatedBorderRatio,
            sourceChain = appearance.sourceChain,
            apkRenderSize = size,
            resourceContext = context,
        ).also { it.configureCache(style.theme, "desktop") }
        val generated = strategy.generate(raw, identity, packageDefault = packageDefault) ?: return null
        val mask = generated.mask ?: return null
        val recipe = ThemedIconBuilder.Recipe(mask, foreground, background, generated.source, generated.tonal, identity)
        return ThemedIconBuilder.drawable(recipe, appearance, dynamicColors = false)
    }

    fun fallback(size: Int): Drawable {
        if (glassMode != null) return GlassDrawable.fallback(size, glassMode)
        val recipe = ThemedIconBuilder.Recipe(AndroidFallback.mask, foreground, background, MaskStrategy.SOURCE_NATIVE)
        return ThemedIconBuilder.drawable(recipe, defaults, dynamicColors = false).drawable
    }

    fun buildGlass(raw: Drawable?, size: Int): GlassDrawable {
        val mode = checkNotNull(glassMode)
        val icon = try {
            raw?.let { GlassDrawable.from(it, size, mode) }
        } catch (failure: RuntimeException) {
            android.util.Log.w("GlassIcon", "Cannot rasterize icon", failure)
            null
        }
        return icon ?: GlassDrawable.fallback(size, mode)
    }

    companion object {
        fun current(context: Context): HyperOs4RenderSettings {
            val configuration = Configuration(context.resources.configuration)
            if (ConfigManager.iconSchemeFromUi() == IconScheme.LIQUID_GLASS) {
                val mode = ConfigManager.glassAppearance().resolve(context)
                return HyperOs4RenderSettings(
                    HyperOs4IconStyle.current(ConfigManager.getColorEngineIdFromUi()), 0, 0, configuration,
                    mode, original = mode == null,
                )
            }
            LawniconsAssetSource.init(context)
            PixelMonetColorEngine.init(context)
            val (request, colors) = PixelMonetColorEngine.getResolvedIconColors()
            return HyperOs4RenderSettings(HyperOs4IconStyle.current(request.engine.id), colors.foreground,
                colors.background, configuration, null)
        }
    }
}

internal fun Drawable.writeHyperOsPng(destination: File, width: Int, height: Int) {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    try {
        setBounds(0, 0, width, height)
        draw(Canvas(bitmap))
        destination.outputStream().buffered().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    } finally {
        bitmap.recycle()
    }
}
