package io.github.suzukinatsume.monoiconglass.ui

import android.content.Context
import android.content.Intent
import io.github.suzukinatsume.monoiconglass.logging.loge
import io.github.suzukinatsume.monoiconglass.logging.logi
import io.github.suzukinatsume.monoiconglass.logging.logw
import java.util.concurrent.TimeUnit

private const val TAG = "MonoIcon.ScopeRestart"

// LSPosed may count intentional SystemUI exits as crashes. Leave the initial
// boot and subsequent automatic restarts five minutes apart. Manual restarts
// remain explicit and also reset the cooldown.
internal fun automaticRestartAllowed(now: Long, previous: Long): Boolean {
    val interval = 5 * 60_000L
    return now >= interval && (previous !in 1..now || now - previous >= interval)
}

/**
 * Restarts the selected launcher and SystemUI processes. Android restarts these persistent
 * apps with the current module configuration.
 *
 * `killall` is used instead of `am force-stop` because force-stop marks the package as
 * *stopped*, which would leave a scoped system app dead until it is launched again.
 *
 * @param packages system apps to restart.
 * @return true when the scope was restarted (or at least killed).
 */
@Synchronized
fun restartScopedApps(context: Context, packages: List<String>, automatic: Boolean = false): Boolean {
    val scope = packages.filter { it.isNotBlank() }.distinct()
    if (scope.isEmpty()) return false
    val allowed = scope.filter { it in listOf("com.miui.home", "com.android.systemui") }
    if (allowed.size != scope.size) return false
    if ("com.android.systemui" in scope) {
        val prefs = context.getSharedPreferences("system-ui-restarts", Context.MODE_PRIVATE)
        val now = android.os.SystemClock.elapsedRealtime()
        if (automatic && !automaticRestartAllowed(now, prefs.getLong("lastAttempt", 0L))) {
            logi(TAG, "SystemUI restart suppressed during cooldown, using the theme refresh")
            return true
        }
        if (!prefs.edit().putLong("lastAttempt", now).commit() && automatic) return false
    }
    val killAll = scope.joinToString("\n") { "killall $it || exit 1" }
    val script = killAll
    for (cmd in listOf(arrayOf("su", "-M", "-c", script), arrayOf("su", "-c", script))) {
        try {
            val process = ProcessBuilder(*cmd).redirectOutput(java.io.File("/dev/null"))
                .redirectError(java.io.File("/dev/null")).start()
            val success = try { process.waitFor(10, TimeUnit.SECONDS) && process.exitValue() == 0 }
                finally { if (process.isAlive) process.destroyForcibly() }
            if (success) {
                logi(TAG, "restarted ${scope.joinToString()}")
                bringLauncherBack(context, scope)
                return true
            }
        } catch (t: Throwable) {
            loge(TAG, "restart attempt failed", t)
        }
    }
    logw(TAG, "killall unavailable for ${scope.joinToString()}")
    return false
}

/**
 * Killing the launcher can leave the home screen empty until something asks for HOME,
 * so nudge the system once the scope has been killed.
 */
private fun bringLauncherBack(context: Context, scope: List<String>): Boolean {
    if ("com.miui.home" !in scope) return true
    return try {
        context.startActivity(
            Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        logi(TAG, "HOME intent sent")
        true
    } catch (t: Throwable) {
        loge(TAG, "HOME intent failed", t)
        false
    }
}
