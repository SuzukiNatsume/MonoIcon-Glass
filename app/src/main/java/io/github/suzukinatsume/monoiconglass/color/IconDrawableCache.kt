package io.github.suzukinatsume.monoiconglass.color

import android.graphics.drawable.Drawable
import java.util.LinkedHashMap

/**
 * Thread-safe LRU cache storing raw APK [Drawable] references
 * for monochrome mask generation.
 *
 * Populated by SystemUI and theme renderers before mask generation.
 *
 * Consumed in [io.github.suzukinatsume.monoiconglass.theme.mask.AospMonochromeMaskStrategy]
 * (raw-APK tier) to feed the original drawable into the AOSP mask pipeline.
 *
 * ## Key format
 * `"pkg/full.ClassName"`, or a bare package name for application-level icons.
 *
 * ## Drawable lifecycle
 * Stored drawables are not cloned. Callers isolate mutable instances at capture
 * time and retain ownership of the source drawables.
 *
 * ## Capacity
 * LRU eviction at [MAX_ENTRIES] (access-order [LinkedHashMap], all access
 * synchronized). Evicted entries are re-captured on the next app icon load.
 */
object IconDrawableCache {

    /** Maximum retained raw drawables (LRU eviction beyond this). */
    private const val MAX_ENTRIES = 256

    private val lock = Any()

    private val store = object : LinkedHashMap<String, Drawable>(MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Drawable>?): Boolean {
            return size > MAX_ENTRIES
        }
    }

    /** Number of cached entries. */
    val size: Int get() = synchronized(lock) { store.size }

    fun put(identity: String, drawable: Drawable) {
        synchronized(lock) {
            store[identity] = drawable
        }
    }

    fun get(identity: String): Drawable? = synchronized(lock) {
        store[identity]
    }

    fun remove(identity: String) {
        synchronized(lock) {
            store.remove(identity)
        }
    }

    /**
     * Phase 4.0-A: removes every entry whose key starts with [prefix]
     * (e.g. `"com.pkg/"` invalidates all `com.pkg/`-prefixed identities).
     */
    fun removeByPrefix(prefix: String) {
        synchronized(lock) {
            val stale = store.keys.filter { it.startsWith(prefix) }
            stale.forEach { store.remove(it) }
        }
    }

    /**
     * Phase 10: first cached raw drawable for [packageName] — either the bare
     * package key (SystemUI notification icons, Phase 11) or a
     * `"<packageName>/<class>"` entry (task/launcher identities) — or null.
     *
     * Recents hands us the *task's* top component, which is frequently not the
     * launcher activity captured by the RawIconProvider hook — this
     * package-level fallback keeps the raw-APK mask tier working there.
     */
    fun getByPackage(packageName: String): Drawable? {
        if (packageName.isEmpty()) return null
        val prefix = packageName + "/"
        return synchronized(lock) {
            store[packageName] ?: store.entries.firstOrNull { it.key.startsWith(prefix) }?.value
        }
    }

    fun clear() {
        synchronized(lock) {
            store.clear()
        }
    }
}
