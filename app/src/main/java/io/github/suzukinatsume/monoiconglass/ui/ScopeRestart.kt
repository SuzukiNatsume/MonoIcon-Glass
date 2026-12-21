package io.github.suzukinatsume.monoiconglass.ui

import io.github.suzukinatsume.monoiconglass.logging.loge
import io.github.suzukinatsume.monoiconglass.hook.SettingsTargets
import java.util.concurrent.TimeUnit

internal fun restartSystemUi(): Boolean = try {
    // A manual Apply must also evict hooks installed by the previous scheme.
    // Never stop system_server or the launcher. Only use compile-time host names.
    val stop = SettingsTargets.hosts.joinToString("\n") {
        "if pm path $it >/dev/null 2>&1; then am force-stop --user 0 $it || failed=1; fi"
    }
    val process = ProcessBuilder("su", "-c",
        "failed=0\n$stop\nkillall com.android.systemui || failed=1\nexit \$failed")
        .redirectOutput(java.io.File("/dev/null"))
        .redirectError(java.io.File("/dev/null")).start()
    try {
        process.waitFor(30, TimeUnit.SECONDS) && process.exitValue() == 0
    } finally {
        if (process.isAlive) process.destroyForcibly()
    }
} catch (e: Exception) {
    loge("SukaIcon.Apply", "System UI restart failed", e)
    false
}

/**
 * Gently refreshes Settings and linked MIUIX hosts without killing `com.android.systemui`.
 * Killing SystemUI repeatedly trips LSPosed's crash-loop safe mode, while SystemUI and
 * Control Center accents update live in-process via `SystemAccentHooks`.
 */
internal fun restartSettingsHosts(): Boolean = try {
    val stop = SettingsTargets.hosts.joinToString("\n") {
        "if pm path $it >/dev/null 2>&1; then am force-stop --user 0 $it || failed=1; fi"
    }
    val process = ProcessBuilder("su", "-c", "failed=0\n$stop\nexit \$failed")
        .redirectOutput(java.io.File("/dev/null"))
        .redirectError(java.io.File("/dev/null")).start()
    try {
        process.waitFor(15, TimeUnit.SECONDS) && process.exitValue() == 0
    } finally {
        if (process.isAlive) process.destroyForcibly()
    }
} catch (e: Exception) {
    loge("SukaIcon.Apply", "Settings host refresh failed", e)
    false
}
