package io.github.suzukinatsume.monoiconglass.ui

import org.junit.Assert.*
import org.junit.Test

class RestartCooldownTest {
    @Test fun bootAndRepeatedExitsUseTheThemeRefresh() {
        assertFalse(automaticRestartAllowed(30_000L, 0L))
        assertTrue(automaticRestartAllowed(600_000L, 0L))
        assertFalse(automaticRestartAllowed(659_000L, 600_000L))
        assertFalse(automaticRestartAllowed(899_999L, 600_000L))
        assertTrue(automaticRestartAllowed(900_000L, 600_000L))
    }

    @Test fun elapsedTimeFromEarlierBootDoesNotBlockLaterRestarts() {
        assertTrue(automaticRestartAllowed(600_000L, 5_000_000L))
    }
}
