package io.github.suzukinatsume.monoiconglass.hook

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class ApplyPhase { IDLE, PREPARING, READY, APPLYING, FAILED }

internal data class ApplyState(val phase: ApplyPhase, val generation: Long = 0)

internal class IconApplyGate {
    private val current = MutableStateFlow(ApplyState(ApplyPhase.IDLE))
    val state = current.asStateFlow()
    private var save: (ApplyPhase) -> Unit = {}

    @Synchronized
    fun restore(saved: String?, persist: (ApplyPhase) -> Unit) {
        save = persist
        // Never replay a click after process death.
        val phase = ApplyPhase.entries.find { it.name == saved } ?: ApplyPhase.IDLE
        current.value = ApplyState(if (phase == ApplyPhase.APPLYING) ApplyPhase.IDLE else phase)
    }

    private fun update(next: ApplyState) {
        save(next.phase)
        current.value = next
    }

    @Synchronized
    fun prepare() = update(ApplyState(ApplyPhase.PREPARING, current.value.generation + 1))

    @Synchronized
    fun complete(ticket: ApplyState, success: Boolean) {
        if (current.value != ticket || ticket.phase == ApplyPhase.IDLE) return
        if (!success) update(ticket.copy(phase = ApplyPhase.FAILED))
        else if (ticket.phase == ApplyPhase.PREPARING || ticket.phase == ApplyPhase.FAILED)
            update(ticket.copy(phase = ApplyPhase.READY))
    }

    @Synchronized
    fun claim(ticket: ApplyState): Boolean {
        if (current.value != ticket || ticket.phase != ApplyPhase.READY) return false
        update(ticket.copy(phase = ApplyPhase.APPLYING))
        return true
    }

    @Synchronized
    fun finish(ticket: ApplyState, success: Boolean) {
        if (current.value == ticket.copy(phase = ApplyPhase.APPLYING))
            update(ticket.copy(phase = if (success) ApplyPhase.IDLE else ApplyPhase.READY))
    }
}
