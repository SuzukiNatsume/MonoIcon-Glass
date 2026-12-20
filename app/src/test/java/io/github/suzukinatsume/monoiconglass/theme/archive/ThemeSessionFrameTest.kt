package io.github.suzukinatsume.monoiconglass.theme.archive

import java.io.ByteArrayInputStream
import java.io.EOFException
import org.junit.Assert.*
import org.junit.Test

class ThemeSessionFrameTest {
    @Test fun bufferedReadersNeverConsumeNextCommand() {
        val bytes = ByteArray(65539) { it.toByte() }
        val source = ByteArrayInputStream(bytes + byteArrayOf(1, 2))
        val frame = ThemeSessionFrame(source, bytes.size.toLong())
        assertArrayEquals(bytes, frame.buffered().use { it.readBytes() })
        assertEquals(0L, frame.remaining)
        assertEquals(1, source.read())
        assertEquals(2, source.read())
    }

    @Test fun emptyCommandDoesNotBlockOrConsumeFollowingData() {
        val source = ByteArrayInputStream(byteArrayOf(42))
        val frame = ThemeSessionFrame(source, 0)
        assertEquals(-1, frame.read())
        assertEquals(-1, frame.read(ByteArray(8)))
        assertEquals(42, source.read())
    }

    @Test fun brokenAndOversizedPatchesAreRejected() {
        val input = ByteArrayInputStream(byteArrayOf(0))
        assertThrows(IllegalArgumentException::class.java) { ThemeSessionFrame(input, -1) }
        assertThrows(IllegalArgumentException::class.java) { ThemeSessionFrame(input, Long.MAX_VALUE) }
        assertThrows(EOFException::class.java) { ThemeSessionFrame(input, 2).readBytes() }
    }
}
