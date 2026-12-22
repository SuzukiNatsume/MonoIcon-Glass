package io.github.suzukinatsume.monoiconglass.theme.archive

import android.content.Context
import android.content.om.FabricatedOverlay
import android.content.om.OverlayIdentifier
import android.content.om.OverlayManagerTransaction
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import android.os.IBinder
import android.os.Looper
import android.util.TypedValue
import io.github.suzukinatsume.monoiconglass.config.SystemAccent
import io.github.suzukinatsume.monoiconglass.config.SystemAccentPalette
import java.io.File
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.util.concurrent.TimeUnit

/**
 * Root-side system accent applier executed inside [RootThemeArchive]'s `app_process` helper.
 *
 * - For HyperOS & AOSP system apps (all installed system packages exposing MIUIX / HyperOS accent
 *   blue resources, plus `android` framework accent tokens): fabricates and enables native Android
 *   `.frro` [FabricatedOverlay]s via `OverlayManagerTransaction` (zero LSPosed scope expansion,
 *   persists across reboots, cleanly unregistered on [SystemAccent.BLUE] or restore).
 * - For AOSP / Google Material You apps: writes `Settings.Secure.theme_customization_overlay_packages`
 *   with a preset palette matching the chosen [SystemAccent] (using `MONOCHROMATIC` neutral grey for Graphite),
 *   backing up the original value so restore leaves zero traces.
 */
internal object RootSystemAccent {
    // Use "android" instead of "com.android.shell" so OverlayManagerService preserves fabricated
    // overlays across reboots rather than purging transient ADB shell overlays on boot.
    private const val OVERLAY_OWNER = "android"
    private val LEGACY_OWNERS = setOf("com.android.shell", OVERLAY_OWNER)
    private const val OVERLAY_PREFIX = "suka_accent_"
    private const val MONET_KEY = "theme_customization_overlay_packages"
    private const val MONET_BACKUP = "accent-monet-backup"
    private const val OVERLAYS_RECORD = "accent-overlays.txt"
    private const val ACTIVE_RECORD = "accent-active"
    private const val MAX_BATCH_OVERLAYS = 4
    private const val MAX_BATCH_ENTRIES = 400
    private const val UNREGISTER_BATCH_SIZE = 24

    private val frameworkAccentColors = listOf(
        "accent_device_default_light",
        "accent_device_default_dark",
        "accent_device_default_50",
        "accent_device_default_700",
        "accent_material_light",
        "accent_material_dark",
        "link_text_material_light",
        "link_text_material_dark",
    )

    private val colorProbeNames = listOf(
        "miuix_color_blue_light_primary_default",
        "miuix_color_blue_dark_primary_default",
        "miuix_appcompat_accent_color_light",
        "miuix_default_color_primary_light",
        "qs_icon_enabled_color",
        "accent_color",
        "colorAccent",
    )

    private data class BuiltOverlay(
        val name: String,
        val overlay: FabricatedOverlay,
        val entryCount: Int,
    )

    private class OverlayReflect {
        val fbCls: Class<*> = Class.forName("android.content.om.FabricatedOverlay\$Builder")
        val fbCtor: Constructor<*> = fbCls.getConstructor(String::class.java, String::class.java, String::class.java)
        val fbSet3: Method = fbCls.getMethod("setResourceValue", String::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
        val fbSet4: Method? = runCatching {
            fbCls.getMethod("setResourceValue", String::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, String::class.java)
        }.getOrNull()
        val fbBuild: Method = fbCls.getMethod("build")

        val txBuilderCls: Class<*> = Class.forName("android.content.om.OverlayManagerTransaction\$Builder")
        val txBuilderCtor: Constructor<*> = txBuilderCls.getDeclaredConstructor()
        val txReg: Method = txBuilderCls.getMethod("registerFabricatedOverlay", FabricatedOverlay::class.java)
        val txUnreg: Method = txBuilderCls.getMethod("unregisterFabricatedOverlay", OverlayIdentifier::class.java)
        val txEnable: Method = txBuilderCls.getMethod("setEnabled", OverlayIdentifier::class.java, Boolean::class.javaPrimitiveType, Int::class.javaPrimitiveType)
        val txBuild: Method = txBuilderCls.getMethod("build")
    }

    private var cachedSystemContext: Context? = null

    private fun systemContext(): Context {
        cachedSystemContext?.let { return it }
        if (Looper.getMainLooper() == null) {
            @Suppress("DEPRECATION")
            Looper.prepareMainLooper()
        }
        val at = Class.forName("android.app.ActivityThread")
        val main = at.getMethod("systemMain").invoke(null)
        return (at.getMethod("getSystemContext").invoke(main) as Context).also {
            cachedSystemContext = it
        }
    }

    private fun overlayManager(): Any {
        val sm = Class.forName("android.os.ServiceManager")
        val binder = sm.getMethod("getService", String::class.java).invoke(null, "overlay") as IBinder
        val stub = Class.forName("android.content.om.IOverlayManager\$Stub")
        return stub.getMethod("asInterface", IBinder::class.java).invoke(null, binder)!!
    }

    private fun commitTransaction(om: Any, tx: OverlayManagerTransaction) {
        om.javaClass.getMethod("commit", OverlayManagerTransaction::class.java).invoke(om, tx)
    }

    private fun overlayId(owner: String, name: String): OverlayIdentifier {
        val ctor = OverlayIdentifier::class.java.getDeclaredConstructor(String::class.java, String::class.java)
        return ctor.newInstance(owner, name)
    }

    private fun discoverLiveOverlays(om: Any): Set<Pair<String, String>> {
        val ids = linkedSetOf<Pair<String, String>>()
        runCatching {
            val all = om.javaClass.getMethod("getAllOverlays", Int::class.javaPrimitiveType).invoke(om, 0) as? Map<*, *>
            all?.values?.forEach { list ->
                (list as? List<*>)?.forEach { info ->
                    if (info == null) return@forEach
                    val pkg = info.javaClass.getField("packageName").get(info) as? String
                    val name = info.javaClass.getField("overlayName").get(info) as? String
                    if (pkg in LEGACY_OWNERS && name != null && name.startsWith(OVERLAY_PREFIX)) {
                        ids.add(pkg!! to name)
                    }
                }
            }
        }
        return ids
    }

    private fun discoverExistingOverlays(om: Any, stateDir: File): Set<Pair<String, String>> {
        val ids = linkedSetOf<Pair<String, String>>()
        val record = File(stateDir, OVERLAYS_RECORD)
        if (record.isFile) {
            record.readLines().map(String::trim).filter { it.isNotEmpty() }.forEach { line ->
                if (':' in line) {
                    val owner = line.substringBefore(':')
                    val name = line.substringAfter(':')
                    if (name.startsWith(OVERLAY_PREFIX)) ids.add(owner to name)
                } else if (line.startsWith(OVERLAY_PREFIX)) {
                    ids.add(OVERLAY_OWNER to line)
                    ids.add("com.android.shell" to line)
                }
            }
        }
        ids.addAll(discoverLiveOverlays(om))
        return ids
    }

    private fun unregisterOverlays(om: Any, reflect: OverlayReflect, targets: Collection<Pair<String, String>>) {
        if (targets.isEmpty()) return
        for (chunk in targets.chunked(UNREGISTER_BATCH_SIZE)) {
            val tx = reflect.txBuilderCtor.newInstance()
            for ((owner, name) in chunk) {
                val id = overlayId(owner, name)
                reflect.txEnable.invoke(tx, id, false, 0)
                reflect.txUnreg.invoke(tx, id)
            }
            val ok = runCatching { commitTransaction(om, reflect.txBuild.invoke(tx) as OverlayManagerTransaction) }.isSuccess
            if (!ok) {
                for ((owner, name) in chunk) {
                    runCatching {
                        val single = reflect.txBuilderCtor.newInstance()
                        val id = overlayId(owner, name)
                        reflect.txEnable.invoke(single, id, false, 0)
                        reflect.txUnreg.invoke(single, id)
                        commitTransaction(om, reflect.txBuild.invoke(single) as OverlayManagerTransaction)
                    }
                }
            }
        }
    }

    private fun shouldScanPackage(app: ApplicationInfo): Boolean {
        val pkg = app.packageName
        // Exclude android (handled by buildFrameworkOverlay), self, and SystemUI / MIUISystemUIPlugin:
        // updating FRROs on miui.systemui.plugin triggers PluginManagerImpl to destroy & hot-reload
        // ControlCenter, freezing pull-down for ~30s. SystemUI & Control Center accent colors are
        // instead recolored live in-process via SystemAccentHooks with zero restart or freeze.
        if (pkg == "android" || pkg == "io.github.suzukinatsume.monoiconglass" ||
            pkg == "com.android.systemui" || pkg == "miui.systemui.plugin") return false
        // Google apps already follow Monet (theme_customization_overlay_packages) and have brand blues.
        if (pkg.startsWith("com.google.")) return false
        // Skip static RRO overlay APKs (cannot be overlaid themselves).
        if (pkg.endsWith(".overlay") || pkg.contains(".overlay.") || pkg.endsWith(".rro") || pkg.contains(".auto_generated_")) {
            return false
        }
        val isSystem = (app.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
        if (isSystem) return true
        // HyperOS pre-installed updatable system apps (Calendar, Notes, Weather, Calculator, etc.)
        // may have FLAG_SYSTEM cleared after GetApps updates while still using MIUIX system accent blue.
        return pkg in updatableAospSystemPackages ||
            pkg.startsWith("com.miui.") ||
            pkg.startsWith("com.xiaomi.") ||
            pkg.startsWith("miui.") ||
            pkg.startsWith("com.mi.") ||
            pkg == "com.lbe.security.miui"
    }

    private val updatableAospSystemPackages = setOf(
        "com.android.browser",
        "com.android.calendar",
        "com.android.camera",
        "com.android.contacts",
        "com.android.deskclock",
        "com.android.email",
        "com.android.fileexplorer",
        "com.android.mms",
        "com.android.providers.downloads.ui",
        "com.android.soundrecorder",
        "com.android.thememanager",
        "com.android.updater",
    )

    /** Apply one of the 8 accents to all HyperOS system apps + AOSP/Google Monet palette. Returns count of overlaid packages. */
    fun apply(stateDir: File, accent: SystemAccent): Int {
        val om = overlayManager()
        val reflect = OverlayReflect()
        val existing = discoverExistingOverlays(om, stateDir)

        val backup = File(stateDir, MONET_BACKUP)
        if (!backup.isFile) {
            val current = readSecureSetting(MONET_KEY)
            backup.writeText(current ?: "__ABSENT__")
        }

        val installedNames = mutableListOf<String>()
        if (accent == SystemAccent.BLUE) {
            unregisterOverlays(om, reflect, existing)
        } else {
            val ctx = systemContext()
            val pm = ctx.packageManager
            val batch = mutableListOf<BuiltOverlay>()
            var batchEntries = 0

            fun flushBatch() {
                if (batch.isEmpty()) return
                val tx = reflect.txBuilderCtor.newInstance()
                for (item in batch) {
                    reflect.txReg.invoke(tx, item.overlay)
                    reflect.txEnable.invoke(tx, item.overlay.identifier, true, 0)
                }
                val committed = runCatching {
                    commitTransaction(om, reflect.txBuild.invoke(tx) as OverlayManagerTransaction)
                }.isSuccess
                if (committed) {
                    batch.forEach { installedNames.add(it.name) }
                } else {
                    for (item in batch) {
                        val singleOk = runCatching {
                            val single = reflect.txBuilderCtor.newInstance()
                            reflect.txReg.invoke(single, item.overlay)
                            reflect.txEnable.invoke(single, item.overlay.identifier, true, 0)
                            commitTransaction(om, reflect.txBuild.invoke(single) as OverlayManagerTransaction)
                        }.isSuccess
                        if (singleOk) installedNames.add(item.name)
                    }
                }
                batch.clear()
                batchEntries = 0
            }

            fun enqueue(item: BuiltOverlay) {
                if (batch.isNotEmpty() && (batch.size >= MAX_BATCH_OVERLAYS || batchEntries + item.entryCount > MAX_BATCH_ENTRIES)) {
                    flushBatch()
                }
                batch.add(item)
                batchEntries += item.entryCount
            }

            buildFrameworkOverlay(ctx, reflect, accent)?.let(::enqueue)

            val apps = pm.getInstalledApplications(0).filter(::shouldScanPackage).sortedBy { it.packageName }
            for (app in apps) {
                val ov = runCatching { buildPackageOverlay(ctx, reflect, app, accent) }.getOrNull() ?: continue
                enqueue(ov)
            }
            flushBatch()

            // Remove only stale/legacy overlays (e.g. old com.android.shell:* or retired SystemUI overlays)
            // so active overlays are atomically replaced without double-churn.
            val activeIds = installedNames.mapTo(HashSet()) { OVERLAY_OWNER to it }
            val stale = existing.filterNot { it in activeIds }
            unregisterOverlays(om, reflect, stale)
        }

        File(stateDir, OVERLAYS_RECORD).writeText(installedNames.joinToString("\n") { "$OVERLAY_OWNER:$it" })
        File(stateDir, ACTIVE_RECORD).writeText(accent.name)

        // Align AOSP / Google Material You accent color via Monet preset overlay
        val monetJson = SystemAccentPalette.monetOverlayJson(accent, System.currentTimeMillis())
        writeSecureSetting(MONET_KEY, monetJson)

        return installedNames.size
    }

    /**
     * Fast idempotent check executed on boot (`SCAN`) and wallpaper changes (`WALLPAPER`).
     * Re-applies fabricated overlays if cleared by a reboot/safe-mode recovery, and keeps
     * Monet `theme_customization_overlay_packages` aligned if a wallpaper change reset it.
     */
    fun reconcile(stateDir: File, accent: SystemAccent): Int {
        val activeFile = File(stateDir, ACTIVE_RECORD)
        if (!activeFile.isFile && accent == SystemAccent.BLUE) return 0
        val om = overlayManager()
        val live = discoverLiveOverlays(om)
        if (accent == SystemAccent.BLUE) {
            val existing = discoverExistingOverlays(om, stateDir)
            if (existing.isNotEmpty()) {
                unregisterOverlays(om, OverlayReflect(), existing)
                File(stateDir, OVERLAYS_RECORD).writeText("")
            }
            ensureMonetSynced(stateDir, accent)
            return 0
        }
        val retiredSystemUi = live.filter { (_, name) ->
            name == "${OVERLAY_PREFIX}miui.systemui.plugin" || name == "${OVERLAY_PREFIX}com.android.systemui"
        }
        if (retiredSystemUi.isNotEmpty()) {
            unregisterOverlays(om, OverlayReflect(), retiredSystemUi)
        }
        val activeMatches = activeFile.isFile && activeFile.readText().trim() == accent.name
        val settingsPresent = (OVERLAY_OWNER to "${OVERLAY_PREFIX}com.android.settings") in live
        if (!activeMatches || !settingsPresent) {
            return apply(stateDir, accent)
        }
        ensureMonetSynced(stateDir, accent)
        return live.size - retiredSystemUi.size
    }

    private fun ensureMonetSynced(stateDir: File, accent: SystemAccent) {
        val backup = File(stateDir, MONET_BACKUP)
        if (!backup.isFile) {
            val current = readSecureSetting(MONET_KEY)
            backup.writeText(current ?: "__ABSENT__")
        }
        val current = readSecureSetting(MONET_KEY)
        val expectedPalette = "\"android.theme.customization.system_palette\":\"${accent.monetSeedHex}\""
        val expectedStyle = "\"android.theme.customization.theme_style\":\"${accent.monetStyle}\""
        if (current == null || expectedPalette !in current || expectedStyle !in current) {
            writeSecureSetting(MONET_KEY, SystemAccentPalette.monetOverlayJson(accent, System.currentTimeMillis()))
        }
    }

    /** Remove all fabricated accent overlays and restore the user's original Monet secure setting. */
    fun restore(stateDir: File) {
        runCatching {
            val om = overlayManager()
            val reflect = OverlayReflect()
            val existing = discoverExistingOverlays(om, stateDir)
            unregisterOverlays(om, reflect, existing)
        }
        val backup = File(stateDir, MONET_BACKUP)
        if (backup.isFile) {
            val orig = backup.readText()
            if (orig == "__ABSENT__" || orig.isBlank() || orig == "null") {
                deleteSecureSetting(MONET_KEY)
            } else {
                writeSecureSetting(MONET_KEY, orig)
            }
            backup.delete()
        }
        File(stateDir, OVERLAYS_RECORD).delete()
        File(stateDir, ACTIVE_RECORD).delete()
    }

    private fun buildFrameworkOverlay(ctx: Context, reflect: OverlayReflect, accent: SystemAccent): BuiltOverlay? {
        val res = ctx.resources
        val name = "${OVERLAY_PREFIX}android"
        val fb = reflect.fbCtor.newInstance(OVERLAY_OWNER, name, "android")
        var count = 0
        for (resName in frameworkAccentColors) {
            val id = res.getIdentifier(resName, "color", "android")
            if (id == 0) continue
            val color = when {
                resName.endsWith("_50") -> SystemAccentPalette.argb(0xFF, SystemAccentPalette.mixRgb(0xFFFFFF, accent.lightPrimaryRgb, 0.14f))
                resName.endsWith("_700") -> SystemAccentPalette.argb(0xFF, SystemAccentPalette.mixRgb(accent.lightPrimaryRgb, 0x000000, 0.14f))
                resName.contains("dark") -> SystemAccentPalette.argb(0xFF, accent.darkLevel1Rgb)
                else -> SystemAccentPalette.argb(0xFF, accent.lightPrimaryRgb)
            }
            reflect.fbSet3.invoke(fb, "android:color/$resName", TypedValue.TYPE_INT_COLOR_ARGB8, color)
            count++
        }
        // Keep framework notification text tokens pure neutral (defense-in-depth alongside
        // SystemAccentHooks' SystemUI Monet neutral text hook).
        val neutralTextColors = listOf(
            "notification_primary_text_color_dark" to 0xFFE8E8E8.toInt(),
            "notification_secondary_text_color_dark" to 0xFFE8E8E8.toInt(),
            "notification_primary_text_color_light" to 0xFF1C1C1C.toInt(),
            "notification_secondary_text_color_light" to 0xCC1C1C1C.toInt(),
        )
        for ((resName, neutralArgb) in neutralTextColors) {
            if (res.getIdentifier(resName, "color", "android") == 0) continue
            reflect.fbSet3.invoke(fb, "android:color/$resName", TypedValue.TYPE_INT_COLOR_ARGB8, neutralArgb)
            count++
        }
        if (reflect.fbSet4 != null) {
            for (resName in listOf("notification_primary_text_color_current", "notification_secondary_text_color_current")) {
                if (res.getIdentifier(resName, "color", "android") == 0) continue
                val lightCol = if (resName.contains("secondary")) 0xCC1C1C1C.toInt() else 0xFF1C1C1C.toInt()
                reflect.fbSet4.invoke(fb, "android:color/$resName", TypedValue.TYPE_INT_COLOR_ARGB8, lightCol, null)
                reflect.fbSet4.invoke(fb, "android:color/$resName", TypedValue.TYPE_INT_COLOR_ARGB8, 0xFFE8E8E8.toInt(), "night")
                count++
            }
        }
        return if (count > 0) BuiltOverlay(name, reflect.fbBuild.invoke(fb) as FabricatedOverlay, count) else null
    }

    private fun findColorTypeBase(res: Resources, pkg: String): Int {
        for (probe in colorProbeNames) {
            val id = res.getIdentifier(probe, "color", pkg)
            if (id != 0) return id and -0x10000
        }
        // Generic fallback for system APKs without standard MIUIX color names (e.g. com.miui.system, com.miui.home)
        for (pkgPrefix in intArrayOf(0x7f, 0x10, 0x11, 0x12, 0x02)) {
            for (typeId in 1..40) {
                val candidate = (pkgPrefix shl 24) or (typeId shl 16)
                val typeName = try {
                    res.getResourceTypeName(candidate)
                } catch (_: Resources.NotFoundException) {
                    continue
                }
                if (typeName == "color") {
                    val resPkg = runCatching { res.getResourcePackageName(candidate) }.getOrNull()
                    if (resPkg == pkg) return candidate
                }
            }
        }
        return 0
    }

    /**
     * Reads pristine base-APK colors through a fresh, overlay-free [AssetManager] so active FRROs
     * and `ResourcesManager` caches inside the persistent root helper can never mask stock blues
     * during atomic accent switches (e.g. Pink -> Green -> Purple).
     */
    private fun buildPackageOverlay(
        ctx: Context,
        reflect: OverlayReflect,
        app: ApplicationInfo,
        accent: SystemAccent,
    ): BuiltOverlay? {
        val pkg = app.packageName
        val sourceDir = app.sourceDir ?: return null
        val am = AssetManager::class.java.getDeclaredConstructor().newInstance()
        try {
            val addAssetPath = AssetManager::class.java.getMethod("addAssetPath", String::class.java)
            if ((addAssetPath.invoke(am, sourceDir) as? Int ?: 0) == 0) return null
            app.splitSourceDirs?.forEach { split ->
                if (!split.isNullOrBlank()) runCatching { addAssetPath.invoke(am, split) }
            }

            val dm = ctx.resources.displayMetrics
            val dayCfg = Configuration(ctx.resources.configuration).apply {
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_NO
            }
            val nightCfg = Configuration(ctx.resources.configuration).apply {
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
            }
            @Suppress("DEPRECATION")
            val res = Resources(am, dm, dayCfg)
            val typeBase = findColorTypeBase(res, pkg)
            if (typeBase == 0) return null

            val overlayName = "$OVERLAY_PREFIX$pkg"
            val fb = reflect.fbCtor.newInstance(OVERLAY_OWNER, overlayName, pkg)

            val tv = TypedValue()
            var count = 0
            var misses = 0
            // Pass 1 (day): apply explicit MIUIX blue tokens immediately and collect raw color entries.
            val dayEntries = ArrayList<Triple<Int, String, Int?>>(256)
            for (i in 0 until 8192) {
                val id = typeBase or i
                val name = try {
                    res.getResourceEntryName(id)
                } catch (_: Resources.NotFoundException) {
                    misses++
                    if (misses > 256) break
                    continue
                }
                misses = 0
                val full = "$pkg:color/$name"
                val tokenColor = SystemAccentPalette.miuixBlueToken(accent, name)
                if (tokenColor != null) {
                    reflect.fbSet3.invoke(fb, full, TypedValue.TYPE_INT_COLOR_ARGB8, tokenColor)
                    count++
                    continue
                }
                val dCol = try {
                    res.getValue(id, tv, true)
                    if (tv.type in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT) tv.data else null
                } catch (_: Throwable) {
                    null
                }
                if (dCol != null) {
                    dayEntries.add(Triple(id, name, dCol))
                }
            }

            // Pass 2 (night): switch the isolated AssetManager to night mode to read night variants.
            @Suppress("DEPRECATION")
            res.updateConfiguration(nightCfg, dm)
            for ((id, name, dColObj) in dayEntries) {
                val dCol = dColObj ?: continue
                try {
                    res.getValue(id, tv, true)
                    val nCol = if (tv.type in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT) tv.data else dCol
                    val dMatch = SystemAccentPalette.isHyperOsAccentBlue(dCol, name)
                    val nMatch = SystemAccentPalette.isHyperOsAccentBlue(nCol, name)
                    if (!dMatch && !nMatch) continue
                    val full = "$pkg:color/$name"
                    val nameDark = name.contains("dark", ignoreCase = true)
                    val mappedD = if (dMatch) SystemAccentPalette.recolorAccentBlue(dCol, accent, darkVariant = nameDark) else dCol
                    val mappedN = if (nMatch) SystemAccentPalette.recolorAccentBlue(nCol, accent, darkVariant = true) else nCol
                    if (mappedD == mappedN || reflect.fbSet4 == null) {
                        reflect.fbSet3.invoke(fb, full, TypedValue.TYPE_INT_COLOR_ARGB8, mappedD)
                    } else {
                        reflect.fbSet4.invoke(fb, full, TypedValue.TYPE_INT_COLOR_ARGB8, mappedD, null)
                        reflect.fbSet4.invoke(fb, full, TypedValue.TYPE_INT_COLOR_ARGB8, mappedN, "night")
                    }
                    count++
                } catch (_: Throwable) {}
            }
            return if (count > 0) BuiltOverlay(overlayName, reflect.fbBuild.invoke(fb) as FabricatedOverlay, count) else null
        } finally {
            runCatching { am.close() }
        }
    }

    private fun readSecureSetting(key: String): String? {
        val p = ProcessBuilder("/system/bin/settings", "get", "secure", key).start()
        return try {
            val out = p.inputStream.bufferedReader().use { it.readText().trim() }
            if (p.waitFor(5, TimeUnit.SECONDS) && p.exitValue() == 0 && out.isNotEmpty() && out != "null") out else null
        } finally {
            if (p.isAlive) p.destroyForcibly()
        }
    }

    private fun writeSecureSetting(key: String, value: String) {
        val p = ProcessBuilder("/system/bin/settings", "put", "secure", key, value).start()
        try {
            check(p.waitFor(5, TimeUnit.SECONDS) && p.exitValue() == 0) { "Failed to update secure setting $key" }
        } finally {
            if (p.isAlive) p.destroyForcibly()
        }
    }

    private fun deleteSecureSetting(key: String) {
        val p = ProcessBuilder("/system/bin/settings", "delete", "secure", key).start()
        try {
            p.waitFor(5, TimeUnit.SECONDS)
        } finally {
            if (p.isAlive) p.destroyForcibly()
        }
    }
}
