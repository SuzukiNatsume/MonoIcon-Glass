package io.github.suzukinatsume.monoiconglass.hook

import org.junit.Assert.assertEquals
import org.junit.Test

class PreparedIconSetsTest {
    @Test fun incrementalSelectionOnlyIncludesAddedRemovedAndUpdatedPackages() {
        val before = mapOf("com.same" to "7", "com.removed" to "1", "com.updated" to "4")
        val now = mapOf("com.same" to "7", "com.new" to "1", "com.updated" to "5")
        assertEquals(setOf("com.removed", "com.updated", "com.new"), PreparedIconSets.changedPackages(before, now))
        assertEquals(emptySet<String>(), PreparedIconSets.changedPackages(now, now))
    }

    @Test fun iconAndAccentRequestsAreMutuallyExclusive() {
        val gate = UserThemeOperation
        try {
            assertEquals(true, gate.acquire(UserThemeOperation.Kind.ICONS))
            assertEquals(false, gate.acquire(UserThemeOperation.Kind.ICONS))
            assertEquals(false, gate.acquire(UserThemeOperation.Kind.ACCENT))
            gate.release(UserThemeOperation.Kind.ACCENT)
            assertEquals(UserThemeOperation.Kind.ICONS, gate.busy.value)
            gate.release(UserThemeOperation.Kind.ICONS)
            assertEquals(true, gate.acquire(UserThemeOperation.Kind.ACCENT))
        } finally {
            gate.release(UserThemeOperation.Kind.ICONS)
            gate.release(UserThemeOperation.Kind.ACCENT)
        }
    }
}
