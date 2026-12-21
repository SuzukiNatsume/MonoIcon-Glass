package io.github.suzukinatsume.monoiconglass.ui

import io.github.suzukinatsume.monoiconglass.hook.*
import org.junit.Assert.*
import org.junit.Test

class IconApplyGateTest {
    private val gate = IconApplyGate()
    private val state get() = gate.state.value

    @Test fun onlyLatestGenerationCanEnableApply() {
        gate.complete(state, true)
        assertEquals(ApplyPhase.IDLE, state.phase)
        gate.prepare()
        val first = state
        gate.prepare()
        gate.complete(first, true)
        assertFalse(gate.claim(state))
        gate.complete(state, false)
        assertFalse(gate.claim(state))
        gate.complete(state, true)
        val ready = state
        assertTrue(gate.claim(ready))
        assertFalse(gate.claim(ready))
        gate.finish(ready, false)
        assertTrue(gate.claim(ready))
        gate.finish(ready, true)
        assertEquals(ApplyPhase.IDLE, state.phase)
    }

    @Test fun clickCannotOverwriteNewerSettingsOrReplayOnStartup() {
        gate.restore("READY") {}
        val ready = state
        assertTrue(gate.claim(ready))
        gate.prepare()
        gate.finish(ready, true)
        assertEquals(ApplyPhase.PREPARING, state.phase)
        gate.restore("APPLYING") {}
        assertEquals(ApplyPhase.IDLE, state.phase)
    }
}
