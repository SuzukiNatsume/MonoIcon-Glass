package io.github.suzukinatsume.monoiconglass.theme.archive

import java.io.EOFException
import java.io.InputStream

/** A patch reader sees EOF exactly at its boundary, never the next request header. */
internal class ThemeSessionFrame(private val input: InputStream, size: Long) : InputStream() {
    var remaining = size
        private set

    init {
        require(size in 0..ThemeIconZip.MAX_ARCHIVE + 4L * 1024 * 1024)
    }

    override fun read(): Int {
        if (remaining == 0L) return -1
        val value = input.read()
        if (value < 0) throw EOFException("Truncated theme request")
        remaining--
        return value
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (remaining == 0L) return -1
        val count = input.read(b, off, minOf(len.toLong(), remaining).toInt())
        if (count < 0) throw EOFException("Truncated theme request")
        remaining -= count
        return count
    }
}
