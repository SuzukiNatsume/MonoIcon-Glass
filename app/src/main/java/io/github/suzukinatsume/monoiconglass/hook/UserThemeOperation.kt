package io.github.suzukinatsume.monoiconglass.hook

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Manual icon and accent operations share one gate across screens and services. */
internal object UserThemeOperation {
    enum class Kind { ICONS, ACCENT }
    data class Progress(val label: String, val set: Int = 0, val sets: Int = 0, val done: Int = 0, val total: Int = 0)
    private val owner = MutableStateFlow<Kind?>(null)
    val busy = owner.asStateFlow()
    private val report = MutableStateFlow<Progress?>(null)
    val progress = report.asStateFlow()

    fun acquire(kind: Kind) = owner.compareAndSet(null, kind)
    fun release(kind: Kind) { owner.compareAndSet(kind, null) }

    @Synchronized
    fun show(label: String, set: Int = 0, sets: Int = 0, done: Int = 0, total: Int = 0) {
        val previous = report.value
        if (previous != null && previous.label == label && previous.set == set && total > 0 && done < previous.done) return
        report.value = Progress(label, set, sets, done, total)
    }
}
