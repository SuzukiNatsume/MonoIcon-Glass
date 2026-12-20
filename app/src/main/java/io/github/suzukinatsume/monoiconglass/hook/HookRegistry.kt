package io.github.suzukinatsume.monoiconglass.hook

import android.os.SystemClock
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/** Process-local installation evidence. The settings process reads [HookDiagnostics], never this map. */
object HookRegistry {
    enum class Status { INSTALLED, FAILED, SKIPPED, UNKNOWN }

    data class HookEntry(
        val name: String,
        val group: String,
        val member: String,
        val required: Boolean,
        val status: Status = Status.UNKNOWN,
        val detail: String = "No installation report",
        val hitObserved: Boolean = false,
        val firstHitElapsedMs: Long = 0L,
    ) {
        val installed: Boolean get() = status == Status.INSTALLED
    }

    private val entries = ConcurrentHashMap<String, HookEntry>()
    private val installationGroup = ThreadLocal<String?>()
    val size: Int get() = entries.size
    val installedCount: Int get() = entries.values.count { it.installed }

    internal fun configure(packageName: String) {
        entries.clear()
        expectedPoints(packageName).forEach { entries[it.name] = it }
    }

    internal fun skipPending(reason: String) {
        entries.replaceAll { _, entry ->
            if (entry.status == Status.UNKNOWN) entry.copy(status = Status.SKIPPED, detail = reason) else entry
        }
        HookDiagnostics.changed()
    }

    /** A group is an exception boundary, not evidence that every method in it installed. */
    fun install(name: String, required: Boolean, install: () -> Unit): Boolean {
        val previous = installationGroup.get()
        installationGroup.set(name)
        return try {
            install()
            true
        } catch (t: Throwable) {
            failPending(name, required, t)
            android.util.Log.w(TAG, "$name: ${t.javaClass.simpleName} — ${t.message}")
            false
        } finally {
            installationGroup.set(previous)
            HookDiagnostics.changed()
        }
    }

    private fun failPending(group: String, required: Boolean, failure: Throwable) {
        val detail = "${failure.javaClass.simpleName}: ${failure.message.orEmpty()}".take(320)
        val interrupted = entries.values.any { (it.group == group || it.name == group) && it.status == Status.FAILED }
        var recorded = false
        entries.replaceAll { _, entry ->
            if ((entry.group == group || entry.name == group) && entry.status == Status.UNKNOWN) {
                recorded = true
                entry.copy(status = if (interrupted) Status.SKIPPED else Status.FAILED,
                    detail = if (interrupted) "Installation group interrupted: $detail" else detail)
            } else entry
        }
        if (!recorded && entries.values.none { it.group == group || it.name == group }) {
            entries[group] = HookEntry(group, group, "Method discovery unavailable", required, Status.FAILED, detail)
        }
    }

    /** Discovery failures for independent overloads must not disappear behind a successful sibling. */
    internal fun discoveryFailed(id: String, failure: Throwable) {
        entries.computeIfPresent(id) { _, entry ->
            if (entry.installed) entry else entry.copy(status = Status.FAILED,
                detail = "${failure.javaClass.simpleName}: ${failure.message.orEmpty()}".take(320))
        }
        HookDiagnostics.changed()
    }

    /** Shared static description only; reading this never touches the process-local installation map. */
    internal fun expectedPoints(packageName: String): List<HookEntry> = when (packageName) {
        "com.android.systemui" -> systemUiPoints()
        else -> emptyList()
    }

    /** Records success only after libxposed accepts the interceptor. Protection is always enabled. */
    fun intercept(api: XposedInterface, method: Method, callback: (XposedInterface.Chain) -> Any?) {
        val member = member(method)
        val group = installationGroup.get() ?: "RuntimeSupport"
        val candidates = entries.values.filter { it.group == group || it.name == group }
        val known = candidates.firstOrNull { it.member == member }
            ?: candidates.singleOrNull { it.status == Status.UNKNOWN }
        val id = known?.name ?: "$group/$member"
        val entry = known?.copy(member = member) ?: HookEntry(id, group, member, required = false)
        entries[id] = entry
        try {
            api.hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    runCatching { observed(id) }
                    callback(chain)
                }
            entries.compute(id) { _, current ->
                (current ?: entry).copy(member = member, status = Status.INSTALLED, detail = "Interceptor installed")
            }
        } catch (t: Throwable) {
            entries.compute(id) { _, current ->
                (current ?: entry).copy(status = Status.FAILED,
                    detail = "${t.javaClass.simpleName}: ${t.message.orEmpty()}".take(320))
            }
            throw t
        } finally {
            HookDiagnostics.changed()
        }
    }

    private fun observed(id: String) {
        val current = entries[id] ?: return
        if (current.hitObserved) return
        var changed = false
        entries.computeIfPresent(id) { _, entry ->
            if (entry.hitObserved) entry else {
                changed = true
                entry.copy(hitObserved = true, firstHitElapsedMs = SystemClock.elapsedRealtime())
            }
        }
        if (changed) HookDiagnostics.changed()
    }

    fun snapshot(): List<HookEntry> = entries.values.sortedBy { it.name }

    fun statusReport(): String = buildString {
        append("Hook status:")
        snapshot().forEach { entry ->
            append("\n  ").append(entry.name).append(" ").append(entry.status)
                .append(" ").append(entry.member).append(" — ").append(entry.detail)
        }
        append("\n  total=$installedCount/$size")
    }

    internal fun member(method: Method): String =
        "${method.declaringClass.name}#${method.name}(${method.parameterTypes.joinToString(",") { it.name }})"

    private fun point(id: String, member: String, required: Boolean = false, group: String = id) =
        HookEntry(id, group, member, required)

    private fun systemUiPoints(): List<HookEntry> = listOf(
        point("DiagnosticsPublisher", "android.app.Application#attach(android.content.Context)"),
        point("HyperOs4SystemEvents", "android.app.Application#attach(android.content.Context)"),
        point("SystemUiDrawable", "com.miui.systemui.graphics.AppIconsManager#getAppIconInner(java.lang.String,int,android.content.pm.ApplicationInfo,android.content.pm.PackageManager)", group = "SystemUiNotificationIcons"),
        point("SystemUiBitmap", "com.miui.systemui.graphics.AppIconsManager#getAppIconBitmap(int,java.lang.String)", group = "SystemUiNotificationIcons"),
        point("SystemUiStyleDrawable", "miui.content.res.IconCustomizer#generateIconStyleDrawable(android.graphics.drawable.Drawable)", group = "SystemUiStyledIconGuard"),
        point("SystemUiStyleDrawableBoolean", "miui.content.res.IconCustomizer#generateIconStyleDrawable(android.graphics.drawable.Drawable,boolean)", group = "SystemUiStyledIconGuard"),
    )

    private const val TAG = "MonoIcon.Hook"
}
