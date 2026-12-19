package io.github.suzukinatsume.monoiconglass.logging

import android.util.Log

internal fun logw(tag: String, message: String, error: Throwable? = null) {
    Log.w(tag, message, error)
}
internal inline fun logd(tag: String, message: () -> String) {
    if (Log.isLoggable(tag, Log.DEBUG)) Log.d(tag, message())
}
