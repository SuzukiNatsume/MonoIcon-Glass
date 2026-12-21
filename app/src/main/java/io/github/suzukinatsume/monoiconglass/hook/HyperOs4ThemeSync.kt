package io.github.suzukinatsume.monoiconglass.hook

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.app.job.JobWorkItem
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import androidx.core.content.edit
import io.github.suzukinatsume.monoiconglass.config.ConfigManager
import io.github.suzukinatsume.monoiconglass.config.IconScheme
import io.github.suzukinatsume.monoiconglass.config.GlassAppearance
import io.github.suzukinatsume.monoiconglass.logging.logw
import io.github.suzukinatsume.monoiconglass.theme.archive.ThemeArchiveConflictException
import io.github.suzukinatsume.monoiconglass.theme.archive.ThemeArchiveFailureKind
import io.github.suzukinatsume.monoiconglass.theme.archive.ThemeArchiveOperationException
import io.github.suzukinatsume.monoiconglass.theme.archive.ThemeArchiveInstaller
import io.github.suzukinatsume.monoiconglass.theme.archive.ThemeArchiveResult
import io.github.suzukinatsume.monoiconglass.theme.archive.ThemeArchiveStatus
import io.github.suzukinatsume.monoiconglass.theme.mask.PerfectIcons
import io.github.suzukinatsume.monoiconglass.theme.wallpaper.WallpaperSourceRepository
import io.github.suzukinatsume.monoiconglass.ui.restartSystemUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/** App-process owner. Job work items survive process death and are acknowledged after commit. */
internal object HyperOs4ThemeSync {
    const val SCAN = "scan"
    const val STYLE = "style"
    const val REFRESH_ICONS = "refresh-icons"
    const val WALLPAPER = "wallpaper"
    const val PACKAGE = "package"
    const val VALIDATION = "validation"
    const val CHECK = "integrity"
    const val LARGE = "large-icons"
    const val VALIDATION_RESULT = "validation-result"
    private const val MODULE_SWITCH = "module-switch"
    private const val RECOVER = "recover"
    private const val ADOPT = "adopt"
    private const val PERFECT_ICONS = "perfect-icons"
    private const val APPLIED_PERFECT_ICONS = "appliedPerfectIcons"
    private const val PREFS = "hyperos4-theme-sync"
    private const val PENDING_ICON_REFRESH = "pendingIconRefresh"
    private const val APPLY_PHASE = "applyPhase"
    private val gate = IconApplyGate()
    val applyState = gate.state
    private val mutableRestartingSystemUi = MutableStateFlow(false)
    val restartingSystemUi = mutableRestartingSystemUi.asStateFlow()
    private val applyScope = CoroutineScope(Dispatchers.IO)

    fun applyPrepared(ticket: ApplyState, onResult: (Boolean) -> Unit) {
        if (!gate.claim(ticket)) return
        applyScope.launch {
            val success = synchronized(transactionLock) {
                if (applyState.value != ticket.copy(phase = ApplyPhase.APPLYING)) return@launch
                restartSystemUi().also {
                    if (it) lastSwitchAt = android.os.SystemClock.elapsedRealtime()
                    gate.finish(ticket, it)
                }
            }
            Handler(Looper.getMainLooper()).post { onResult(success) }
        }
    }

    /** Manually restarts SystemUI at any time, independently of icon preparation or accent switches. */
    fun restartSystemUiNow(onResult: (Boolean) -> Unit) {
        if (!mutableRestartingSystemUi.compareAndSet(false, true)) return
        applyScope.launch {
            val success = try {
                synchronized(transactionLock) {
                    val ticket = applyState.value
                    val claimed = ticket.phase == ApplyPhase.READY && gate.claim(ticket)
                    restartSystemUi().also { ok ->
                        if (ok) lastSwitchAt = android.os.SystemClock.elapsedRealtime()
                        if (claimed) gate.finish(ticket, ok)
                    }
                }
            } finally {
                mutableRestartingSystemUi.value = false
            }
            Handler(Looper.getMainLooper()).post { onResult(success) }
        }
    }

    private const val JOB = 0x4d495448
    private val mutableStatus = MutableStateFlow("waiting")
    private val mutableConflict = MutableStateFlow(false)
    private val mutableRecoverable = MutableStateFlow(false)
    private val perfectIconsSyncQueued = AtomicBoolean(false)
    val canRecoverOriginal = mutableRecoverable.asStateFlow()
    val status = mutableStatus.asStateFlow()
    val conflict = mutableConflict.asStateFlow()

    fun init(app: Context) {
        if (!HyperOs4Environment.isSupported(app)) return
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit { remove("pendingSystemUiRestart") }
        gate.restore(prefs.getString(APPLY_PHASE, null)) { phase ->
            prefs.edit { putString(APPLY_PHASE, phase.name) }
        }
        mutableStatus.value = prefs.getString("status", "waiting") ?: "waiting"
        mutableConflict.value = prefs.getBoolean("conflict", false)
        mutableRecoverable.value = prefs.getBoolean("recoverable", false)
        ConfigManager.addOnConfigChangedListener { key ->
            val moduleSwitch = key == "enabled"
            if (key != "ui_language" && key != "notification_icons" && key != ConfigManager.KEY_SYSTEM_ACCENT &&
                (ConfigManager.xposedService() != null || moduleSwitch && !ConfigManager.isEnabledFromUi())) {
                enqueue(app, if (moduleSwitch) MODULE_SWITCH else STYLE,
                    foreground = key != null)
            }
        }
        WallpaperSourceRepository.addListener {
            if (ConfigManager.xposedService() != null && (ConfigManager.iconSchemeFromUi() == IconScheme.MATERIAL ||
                    ConfigManager.glassAppearance() == GlassAppearance.AUTO_WALLPAPER)) {
                enqueue(app, STYLE)
            }
        }
        PerfectIcons.addListener {
            if (ConfigManager.xposedService() != null && ConfigManager.isEnabledFromUi() && !conflict.value &&
                ConfigManager.iconSchemeFromUi() == IconScheme.MATERIAL &&
                perfectIconsSyncQueued.compareAndSet(false, true)
            ) {
                // Coalesce nearby downloads into one archive transaction.
                Handler(Looper.getMainLooper()).postDelayed({
                    perfectIconsSyncQueued.set(false)
                    enqueue(app, PERFECT_ICONS)
                }, 1500L)
            }
        }
        if (ConfigManager.xposedService() != null) enqueue(app, STYLE)
    }

    // After JobScheduler's bounded retry window, the next event (or return from a root
    // permission prompt) must reconcile all packages, including the failed batch.
    fun needsReconcile(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("needsScan", false)

    fun markForReconcile(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).save { putBoolean("needsScan", true) }
    }

    fun acceptCurrentTheme(context: Context) {
        if (conflict.value) enqueue(context, ADOPT, foreground = true)
    }

    fun recoverOriginal(context: Context) {
        if (canRecoverOriginal.value) enqueue(context, RECOVER, foreground = true)
    }

    fun requestIconRefresh(context: Context): Boolean =
        HyperOs4Environment.isSupported(context) && ConfigManager.isEnabledFromUi() &&
            ConfigManager.xposedService() != null && (!conflict.value || ConfigManager.forceIconSync()) &&
            enqueue(context, REFRESH_ICONS, foreground = true)

    fun enqueue(
        context: Context,
        reason: String,
        packageName: String? = null,
        validationResult: String? = null,
        foreground: Boolean = false,
    ): Boolean {
        return try {
            if (reason == REFRESH_ICONS || foreground) {
                recordRefreshActions(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE),
                    refresh = reason == REFRESH_ICONS, prepare = foreground)
            }
            val intent = Intent(reason).putExtra("package", packageName).putExtra(VALIDATION_RESULT, validationResult)
            if (foreground) {
                try {
                    context.startForegroundService(Intent(context, ThemeSyncService::class.java).setAction(reason))
                        ?.let { return true }
                } catch (e: IllegalStateException) {
                    logw("MonoIcon.Theme", "Background launch restricted, scheduling sync instead", e)
                } catch (e: SecurityException) {
                    logw("MonoIcon.Theme", "Foreground service unavailable, scheduling sync instead", e)
                }
            }
            val info = JobInfo.Builder(JOB, ComponentName(context, HyperOs4ThemeJob::class.java))
                .setOverrideDeadline(1500).build()
            val scheduler = context.getSystemService(JobScheduler::class.java)
                ?: error("Android JobScheduler service unavailable")
            val result = scheduler.enqueue(info, JobWorkItem(intent))
            check(result == JobScheduler.RESULT_SUCCESS) { "Android JobScheduler rejected the $reason request (result $result)" }
            true
        } catch (failure: Exception) {
            reportException(context, ThemeSyncStage.SCHEDULE, failure)
            false
        }
    }

    @Synchronized
    fun reportDeliveryFailure(context: Context, failure: Exception) {
        if (mutableStatus.value.substringBefore('\n') in setOf("error", "refresh", "conflict", "rejected")) {
            logw("MonoIcon.Theme", "Theme sync job delivery failed", failure)
        } else {
            reportException(context, ThemeSyncStage.DELIVER_JOB, failure)
        }
    }

    private fun reportException(context: Context, stage: ThemeSyncStage, failure: Exception, contextDetail: String = "") {
        val rootFailure = (failure as? ThemeArchiveOperationException)?.kind in
            setOf(ThemeArchiveFailureKind.ROOT_UNAVAILABLE, ThemeArchiveFailureKind.ROOT_DENIED)
        val cause = generateSequence<Throwable>(failure) { it.cause }.take(4).map {
            it.message?.takeIf(String::isNotBlank) ?: it.javaClass.simpleName
        }.distinct().joinToString("\n")
        report(context, "error", stage, listOf(if (rootFailure) "ROOT_REQUIRED" else "", contextDetail, cause).filter(String::isNotBlank).joinToString("\n"), failure)
    }

    private fun report(
        context: Context, state: String, stage: ThemeSyncStage? = null, cause: String = "", failure: Exception? = null,
    ) {
        val message = ThemeSyncReport(state, stage, cause).encode()
        if (stage != null && (failure != null || message != mutableStatus.value)) {
            logw("MonoIcon.Theme", message, failure)
        }
        val recoverable = state == "conflict" && try {
            ThemeArchiveInstaller.canRecoverMissingOriginal(context)
        } catch (error: Exception) {
            logw("MonoIcon.Theme", "Could not check the original theme backup", error)
            false
        }
        publish(context, message, state == "conflict" || state == "rejected", recoverable,
            keepRecoveryActions = stage == ThemeSyncStage.SCHEDULE)
    }

    @Synchronized
    private fun publish(
        context: Context, message: String, conflict: Boolean, recoverable: Boolean, keepRecoveryActions: Boolean,
    ) {
        if (!keepRecoveryActions) {
            mutableConflict.value = conflict
            mutableRecoverable.value = recoverable
        }
        mutableStatus.value = message
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putString("status", message)
            putBoolean("conflict", mutableConflict.value)
            putBoolean("recoverable", mutableRecoverable.value)
        }
    }

    private fun reportRefresh(
        context: Context, icons: ThemeArchiveResult?, large: ThemeArchiveResult?, contextDetail: String = "",
        state: String = "refresh",
    ): Boolean {
        val iconsFailed = icons?.takeUnless { it.refreshSucceeded }
        val largeFailed = large?.takeUnless { it.refreshSucceeded }
        if (iconsFailed == null && largeFailed == null) return true
        val stage = if (iconsFailed != null) ThemeSyncStage.REFRESH_ICONS else ThemeSyncStage.REFRESH_LARGE_ICONS
        val cause = listOfNotNull(
            contextDetail.takeIf(String::isNotBlank),
            iconsFailed?.let { "App icons: ${it.refreshFailure ?: "HyperOS did not confirm the icon refresh"}" },
            largeFailed?.let { "Large icons: ${it.refreshFailure ?: "HyperOS did not confirm the icon refresh"}" },
        ).joinToString("\n")
        report(context, state, stage, cause)
        return false
    }

    private inline fun SharedPreferences.save(update: SharedPreferences.Editor.() -> Unit) {
        check(edit().apply(update).commit()) { "Could not commit the theme sync state" }
    }

    @Synchronized
    private fun recordRefreshActions(prefs: SharedPreferences, refresh: Boolean, prepare: Boolean) {
        if (refresh) prefs.save { putString(PENDING_ICON_REFRESH, UUID.randomUUID().toString()) }
        if (prepare) gate.prepare()
    }

    @Synchronized
    private fun finishIconRefresh(prefs: SharedPreferences, request: String?) {
        if (request != null && prefs.getString(PENDING_ICON_REFRESH, null) == request) {
            prefs.save { remove(PENDING_ICON_REFRESH) }
        }
    }

    private fun SharedPreferences.clearSyncState() = save {
        remove("signature")
        remove("needsScan")
        remove("pausedByValidation")
        remove(VALIDATION_RESULT)
        remove(APPLIED_PERFECT_ICONS)
    }

    // Never serialize on this object's monitor: the UI needs it to record new
    // apply/refresh requests even while the previous transaction is running.
    private val transactionLock = Any()
    private var lastSwitchAt: Long? = null

    fun run(context: Context, intents: List<Intent>, active: () -> Boolean): Boolean =
        synchronized(transactionLock) {
            if (!active()) return false
            val ticket = applyState.value
            ThemeArchiveInstaller.withSession(context) { sync(context, intents, active, ticket) }.also {
                if (active() && (!it || conflict.value)) gate.complete(ticket, false)
            }
        }

    private fun sync(context: Context, intents: List<Intent>, active: () -> Boolean, ticket: ApplyState): Boolean {
        var stage = ThemeSyncStage.CHECK_ARCHIVE
        fun <T> at(nextStage: ThemeSyncStage, action: () -> T): T {
            stage = nextStage
            val start = android.os.SystemClock.elapsedRealtime()
            return try { action() } finally {
                android.util.Log.i("SukaSync", "$nextStage ${android.os.SystemClock.elapsedRealtime() - start}ms")
            }
        }
        var validationDetail = ""
        return try {
            if (!HyperOs4Environment.isSupported(context)) return true
            val requests = intents.mapNotNull { it.action }.toSet()
            android.util.Log.i("SukaSync", "requests=$requests")
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val pendingApply = ticket.phase == ApplyPhase.PREPARING || ticket.phase == ApplyPhase.FAILED
            val pendingRefresh = prefs.getString(PENDING_ICON_REFRESH, null)
            val forceRefresh = pendingRefresh != null
            val original = ConfigManager.iconSchemeFromUi() == IconScheme.LIQUID_GLASS &&
                ConfigManager.glassAppearance() == GlassAppearance.ORIGINAL
            // A completed restore needs no more work for routine observer events.
            // Always inspect explicit recovery, validation, integrity and retry events.
            val settled = !pendingApply && !forceRefresh && !needsReconcile(context)
            val recentSwitch = lastSwitchAt?.let { android.os.SystemClock.elapsedRealtime() - it in 0..15000L } == true
            if (original && settled && prefs.getBoolean("restored", false) &&
                prefs.getString("status", null) == "inactive" && !prefs.contains("signature") &&
                requests.all { it in setOf(STYLE, PACKAGE, LARGE, WALLPAPER, PERFECT_ICONS) ||
                    (it == SCAN && recentSwitch) }) return true
            // Our SystemUI restart sends a startup scan plus config/wallpaper echoes.
            // Never suppress package changes, validation or archive integrity events.
            if (settled && recentSwitch && mutableStatus.value == "active" &&
                requests.all { it == SCAN || it == STYLE || it == WALLPAPER } &&
                ConfigManager.isEnabledFromUi() && ConfigManager.iconSchemeFromUi() == IconScheme.LIQUID_GLASS &&
                !original && ConfigManager.glassAppearance() != GlassAppearance.AUTO_WALLPAPER &&
                prefs.getString("signature", null) == HyperOs4ThemeRenderer.signature(context)) return true
            val state = at(ThemeSyncStage.CHECK_ARCHIVE) { ThemeArchiveInstaller.status(context) }
            if (!active()) return false
            if (ConfigManager.isEnabledFromUi() && (SCAN in requests || WALLPAPER in requests)) {
                runCatching {
                    ThemeArchiveInstaller.reconcileSystemAccent(context, ConfigManager.systemAccentFromUi())
                }.onFailure {
                    logw("MonoIcon.Theme", "System accent reconcile failed", it)
                }
            }
            fun publishCompletion(state: String) {
                if (!active()) return
                report(context, state)
                gate.complete(ticket, true)
            }
            val checkIconMode = forceRefresh || MODULE_SWITCH in requests || CHECK in requests
            fun shouldReconcileIconMode() =
                checkIconMode && state == ThemeArchiveStatus.ACTIVE && ConfigManager.isEnabledFromUi()
            fun reconcileIconMode(): Boolean {
                if (!active() || !ConfigManager.isEnabledFromUi()) return false
                val result = at(ThemeSyncStage.REFRESH_ICONS) {
                    ThemeArchiveInstaller.reconcileIconMode(context, forceRefresh)
                }
                return reportRefresh(context, result, null)
            }
            val forceSync = ConfigManager.forceIconSync() && ConfigManager.isEnabledFromUi() && !original &&
                RECOVER !in requests && VALIDATION !in requests
            val reapply = forceSync && (state != ThemeArchiveStatus.ACTIVE || prefs.getBoolean("pausedByValidation", false))
            val inspectOnly = !reapply && !forceRefresh && requests.all { it == CHECK || it == VALIDATION }
            val recover = RECOVER in requests && state == ThemeArchiveStatus.CONFLICT &&
                at(ThemeSyncStage.RECOVER_ORIGINAL) { ThemeArchiveInstaller.canRecoverMissingOriginal(context) }
            if (recover || !inspectOnly && (!ConfigManager.isEnabledFromUi() || original)) {
                if (recover) at(ThemeSyncStage.RECOVER_ORIGINAL) { ConfigManager.setEnabled(false) }
                val large = at(ThemeSyncStage.RESTORE_LARGE_ICONS) { ThemeArchiveInstaller.restoreLargeIcons(context) }
                val result = if (recover) {
                    at(ThemeSyncStage.RECOVER_ORIGINAL) { ThemeArchiveInstaller.recoverMissingOriginal(context) }
                } else at(ThemeSyncStage.RESTORE_ICONS) { ThemeArchiveInstaller.restore(context) }
                at(ThemeSyncStage.SAVE_SYNC_STATE) { prefs.clearSyncState() }
                if (!reportRefresh(context, result, large)) return false
                at(ThemeSyncStage.SAVE_SYNC_STATE) { finishIconRefresh(prefs, pendingRefresh) }
                prefs.save { putBoolean("restored", true) }
                publishCompletion("inactive")
                return true
            }
            if (ADOPT in requests || reapply) {
                if (!reapply && state == ThemeArchiveStatus.CONFLICT) {
                    at(ThemeSyncStage.ADOPT_THEME) { ThemeArchiveInstaller.acceptCurrentTheme(context) }
                }
                at(ThemeSyncStage.SAVE_SYNC_STATE) {
                    prefs.save {
                        remove("signature")
                        remove("pausedByValidation")
                        remove(VALIDATION_RESULT)
                    }
                }
            } else if (state == ThemeArchiveStatus.CONFLICT && VALIDATION in requests) {
                // ThemeReceiver has already rejected our exact managed ZIP. Restore only a
                // verified, now-missing baseline (or relinquish an already-restored baseline).
                // Persist the pause first so a process death cannot reinstall the rejected ZIP.
                val result = intents.asReversed().firstNotNullOfOrNull {
                    if (it.action == VALIDATION) it.getStringExtra(VALIDATION_RESULT) else null
                } ?: prefs.getString(VALIDATION_RESULT, null)
                validationDetail = describeValidationFailure(result)
                at(ThemeSyncStage.SAVE_SYNC_STATE) {
                    prefs.save {
                        putBoolean("pausedByValidation", true)
                        putString(VALIDATION_RESULT, result)
                        remove("signature")
                    }
                }
                val large = at(ThemeSyncStage.RESTORE_LARGE_ICONS) { ThemeArchiveInstaller.restoreLargeIcons(context) }
                val rollback = if (at(ThemeSyncStage.RECOVER_ORIGINAL) { ThemeArchiveInstaller.canRecoverMissingOriginal(context) }) {
                    at(ThemeSyncStage.RECOVER_ORIGINAL) { ThemeArchiveInstaller.recoverMissingOriginal(context) }
                } else at(ThemeSyncStage.RESTORE_ICONS) { ThemeArchiveInstaller.restore(context) }
                if (!reportRefresh(context, rollback, large, validationDetail, state = "rejected")) return false
                report(context, "rejected", ThemeSyncStage.VERIFY_SYSTEM_THEME, validationDetail)
                return true
            } else if (state == ThemeArchiveStatus.CONFLICT) {
                val large = at(ThemeSyncStage.RESTORE_LARGE_ICONS) { ThemeArchiveInstaller.restoreLargeIcons(context) }
                val reason = "The active archive is missing, changed, or does not match MonoIcon's saved state"
                if (!reportRefresh(context, null, large, reason, state = "conflict")) return false
                val previous = ThemeSyncReport.parse(mutableStatus.value)
                if (previous.state == "conflict" && previous.stage != ThemeSyncStage.REFRESH_LARGE_ICONS) {
                    report(context, "conflict", previous.stage ?: ThemeSyncStage.CHECK_ARCHIVE, previous.cause.ifBlank { reason })
                } else {
                    report(context, "conflict", ThemeSyncStage.CHECK_ARCHIVE, reason)
                }
                return true
            } else if (prefs.getBoolean("pausedByValidation", false)) {
                // Finish any pending refresh from a recovered transaction. An external new
                // theme stays untouched until the user asks to apply MonoIcon to it.
                validationDetail = describeValidationFailure(prefs.getString(VALIDATION_RESULT, null))
                val large = at(ThemeSyncStage.RESTORE_LARGE_ICONS) { ThemeArchiveInstaller.restoreLargeIcons(context) }
                val icons = if (large.refreshSucceeded && state == ThemeArchiveStatus.INACTIVE) {
                    at(ThemeSyncStage.RESTORE_ICONS) { ThemeArchiveInstaller.restore(context) }
                } else null
                if (!reportRefresh(context, icons, large, validationDetail, state = "rejected")) return false
                report(context, "rejected", ThemeSyncStage.VERIFY_SYSTEM_THEME, validationDetail)
                return true
            }
            if (inspectOnly) {
                val checkMode = shouldReconcileIconMode()
                if (checkMode && !reconcileIconMode()) return false
                // Keep failures from other stages when our own rename reaches the observer.
                val previous = ThemeSyncReport.parse(mutableStatus.value)
                val refreshedIcons = checkMode && previous.stage == ThemeSyncStage.REFRESH_ICONS
                if (refreshedIcons || previous.state !in setOf("error", "refresh")) {
                    report(context, if (state == ThemeArchiveStatus.ACTIVE) "active" else "inactive")
                }
                return true
            }
            if (ConfigManager.iconSchemeFromUi() == IconScheme.MATERIAL) {
                at(ThemeSyncStage.READ_WALLPAPER) { WallpaperSourceRepository.refreshAndAwait(context, force = WALLPAPER in requests) }
            }
            val settings = at(ThemeSyncStage.PREPARE_RENDER) { HyperOs4RenderSettings.current(context) }
            if (settings.original) return false
            val signature = HyperOs4ThemeRenderer.signature(context, settings)
            val perfectPackages = if (settings.glassMode == null) {
                at(ThemeSyncStage.PREPARE_RENDER) { PerfectIcons.cachedPackages(context) }
            } else emptySet()
            val previouslyAvailable = prefs.getStringSet(APPLIED_PERFECT_ICONS, emptySet()).orEmpty()
            // Compare persistent cache state so an interrupted process can recover a completed download.
            val packages = (intents.asSequence().filter { it.action == PACKAGE }
                .mapNotNull { it.getStringExtra("package") }.toSet()) +
                (perfectPackages - previouslyAvailable) + (previouslyAvailable - perfectPackages)
            val full = at(ThemeSyncStage.SAVE_SYNC_STATE) {
                needsReconcile(context) || state != ThemeArchiveStatus.ACTIVE || SCAN in requests ||
                    ADOPT in requests || forceRefresh ||
                    prefs.getString("signature", null) != signature
            }
            val updateArchive = full || packages.isNotEmpty() || mutableStatus.value != "active"
            if (!updateArchive && LARGE !in requests) {
                if (shouldReconcileIconMode() && !reconcileIconMode()) return false
                at(ThemeSyncStage.SAVE_SYNC_STATE) { finishIconRefresh(prefs, pendingRefresh) }
                if (pendingApply) publishCompletion("active")
                return true
            }
            if (!active()) return false
            val directory = File(context.cacheDir, "theme-archive-render-" + UUID.randomUUID())
            try {
                at(ThemeSyncStage.PREPARE_RENDER) {
                    check(directory.mkdir()) { "Could not create the icon rendering workspace in the app cache" }
                }
                // Do not perform a cross-process preferences read per activity.
                // Check enablement at the commit boundaries and cancellation per icon.
                fun current() = active() && ConfigManager.isEnabledFromUi()
                var archiveRefreshed = false
                if (updateArchive) {
                    val icons = at(ThemeSyncStage.RENDER_ICONS) {
                        HyperOs4ThemeRenderer.render(context, directory, if (full) null else packages, perfectPackages,
                            settings, active)
                    } ?: return false
                    if (!current() || signature != at(ThemeSyncStage.PREPARE_RENDER) { HyperOs4ThemeRenderer.signature(context) }) {
                        return false
                    }
                    // Invalidate before the root transaction so a crash after rename
                    // cannot make an unfinished restore look complete on next launch.
                    if (prefs.contains("restored")) prefs.save { remove("restored") }
                    val applied = at(ThemeSyncStage.INSTALL_ICONS) {
                        ThemeArchiveInstaller.apply(context, icons, full, force = forceSync && ConfigManager.forceIconSync())
                    }
                    if (!reportRefresh(context, applied, null)) return false
                    archiveRefreshed = applied.refreshSent
                }
                val catalog = at(ThemeSyncStage.READ_LARGE_ICON_CATALOG) { ThemeArchiveInstaller.largeIconCatalog(context) }
                val patch = at(ThemeSyncStage.RENDER_LARGE_ICONS) {
                    HyperOs4ThemeLargeIcons.renderPatch(context, directory, catalog, settings, ::current)
                } ?: return false
                if (!current() || signature != at(ThemeSyncStage.PREPARE_RENDER) { HyperOs4ThemeRenderer.signature(context) }) {
                    return false
                }
                val large = at(ThemeSyncStage.INSTALL_LARGE_ICONS) { ThemeArchiveInstaller.applyLargeIcons(context, patch) }
                if (!reportRefresh(context, null, large)) return false
                if (forceRefresh && !archiveRefreshed && !large.refreshSent && !reconcileIconMode()) return false
                at(ThemeSyncStage.SAVE_SYNC_STATE) {
                    prefs.save {
                        putString("signature", signature)
                        putStringSet(APPLIED_PERFECT_ICONS, perfectPackages)
                        if (full) remove("needsScan")
                    }
                    finishIconRefresh(prefs, pendingRefresh)
                }
                publishCompletion("active")
                true
            } finally {
                directory.deleteRecursively()
            }
        } catch (failure: ThemeArchiveConflictException) {
            val cause = listOf(validationDetail, failure.message.orEmpty()).filter(String::isNotBlank).joinToString("\n")
            report(context, "conflict", stage, cause, failure)
            !ConfigManager.forceIconSync()
        } catch (failure: Exception) {
            reportException(context, stage, failure, validationDetail)
            false
        }
    }

    private fun describeValidationFailure(result: String?): String = if (result.isNullOrBlank()) {
        "HyperOS did not authorize the installed icon archive"
    } else "HyperOS DRM rejected the installed icon archive ($result)"
}
