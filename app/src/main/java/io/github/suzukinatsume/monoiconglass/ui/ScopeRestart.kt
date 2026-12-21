package io.github.suzukinatsume.monoiconglass.ui

import io.github.suzukinatsume.monoiconglass.logging.loge
import java.util.concurrent.TimeUnit

internal fun restartSystemUi(): Boolean = try {
    val process = ProcessBuilder("su", "-c", "killall com.android.systemui")
        .redirectOutput(java.io.File("/dev/null"))
        .redirectError(java.io.File("/dev/null")).start()
    try {
        process.waitFor(10, TimeUnit.SECONDS) && process.exitValue() == 0
    } finally {
        if (process.isAlive) process.destroyForcibly()
    }
} catch (e: Exception) {
    loge("SukaIcon.Apply", "System UI restart failed", e)
    false
}
