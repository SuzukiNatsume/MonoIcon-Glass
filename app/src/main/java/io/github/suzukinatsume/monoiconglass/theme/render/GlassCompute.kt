package io.github.suzukinatsume.monoiconglass.theme.render

import android.opengl.EGL14 as EGL
import android.opengl.EGLConfig
import android.opengl.GLES31 as GL
import android.util.Log
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import kotlin.math.pow

/** One EGL owner per full sync. Workers can decode and encode while another icon is on the GPU. */
internal class GlassCompute(
    private val batch: GlassTile.Batch,
    private val readShader: (String) -> String,
) : Closeable {
    private val owner = Executors.newSingleThreadExecutor { Thread(it, "GlassCompute") }
    private var renderer: Renderer? = null
    @Volatile private var failed = false
    private var completed = 0

    fun render(source: GlassMask): IntArray? {
        if (failed || batch.side != 768 || (source.size != 384 && source.size != 768)) return null
        // These two analyses require the complete expanded image (fold density
        // and connected white map details). Do not approximate them in a shader.
        if (batch.mode != GlassMode.COLOR_DARK &&
            (source.darkField || source.fullBleed && source.lightField)) return null
        return owner.submit<IntArray?> {
            if (failed) return@submit null
            try {
                val engine = renderer ?: Renderer().also {
                    renderer = it
                    it.initialize(readShader, batch.plate)
                }
                engine.draw(source, batch.mode).also { completed++ }
            } catch (e: Exception) {
                failed = true
                Log.w("GlassGPU", "Falling back to CPU for this batch", e)
                null
            }
        }.get()
    }

    override fun close() {
        try {
            owner.submit {
                renderer?.close()
                if (completed > 0) Log.i("GlassGPU", "Rendered $completed icons")
            }.get()
        } finally {
            owner.shutdown()
        }
    }

    private class Renderer {
        private var display = EGL.EGL_NO_DISPLAY
        private var surface = EGL.EGL_NO_SURFACE
        private var context = EGL.EGL_NO_CONTEXT
        private val buffers = IntArray(4)
        private val programs = mutableListOf<Int>()
        private var fit = 0
        private var blur = 0
        private var raster = 0
        private var half = 0

        fun initialize(read: (String) -> String, plate: GlassTile.Plate) {
            display = EGL.eglGetDisplay(EGL.EGL_DEFAULT_DISPLAY)
            check(EGL.eglInitialize(display, null, 0, null, 0))
            val attributes = intArrayOf(EGL.EGL_SURFACE_TYPE, EGL.EGL_PBUFFER_BIT,
                EGL.EGL_RENDERABLE_TYPE, 0x40, EGL.EGL_NONE) // EGL_OPENGL_ES3_BIT_KHR
            val configs = arrayOfNulls<EGLConfig>(1)
            check(EGL.eglChooseConfig(display, attributes, 0, configs, 0, 1, IntArray(1), 0))
            val config = checkNotNull(configs[0])
            surface = EGL.eglCreatePbufferSurface(display, config,
                intArrayOf(EGL.EGL_WIDTH, 1, EGL.EGL_HEIGHT, 1, EGL.EGL_NONE), 0)
            context = EGL.eglCreateContext(display, config, EGL.EGL_NO_CONTEXT,
                intArrayOf(EGL.EGL_CONTEXT_CLIENT_VERSION, 3, EGL.EGL_NONE), 0)
            check(context != EGL.EGL_NO_CONTEXT && surface != EGL.EGL_NO_SURFACE)
            check(EGL.eglMakeCurrent(display, surface, surface, context))
            val version = IntArray(1)
            GL.glGetIntegerv(GL.GL_MINOR_VERSION, version, 0)
            check(version[0] >= 1) { "OpenGL ES 3.1 required" }

            val common = read("common")
            fun compile(name: String): Int {
                val shader = GL.glCreateShader(GL.GL_COMPUTE_SHADER)
                try {
                    GL.glShaderSource(shader, common + "\n" + read(name))
                    GL.glCompileShader(shader)
                    val ok = IntArray(1)
                    GL.glGetShaderiv(shader, GL.GL_COMPILE_STATUS, ok, 0)
                    check(ok[0] != 0) { "$name: ${GL.glGetShaderInfoLog(shader)}" }
                    val id = GL.glCreateProgram()
                    programs.add(id)
                    GL.glAttachShader(id, shader)
                    GL.glLinkProgram(id)
                    GL.glGetProgramiv(id, GL.GL_LINK_STATUS, ok, 0)
                    check(ok[0] != 0) { "$name: ${GL.glGetProgramInfoLog(id)}" }
                    return id
                } finally {
                    GL.glDeleteShader(shader)
                }
            }
            fit = compile("fit")
            blur = compile("blur")
            raster = compile("raster")
            half = compile("half")
            GL.glGenBuffers(4, buffers, 0)
            val n = 768 * 768
            val sizes = intArrayOf(3*n/4, 3*n, 2*n, 3*n + 2*768 + 256)
            for (i in buffers.indices) {
                GL.glBindBuffer(GL.GL_SHADER_STORAGE_BUFFER, buffers[i])
                GL.glBufferData(GL.GL_SHADER_STORAGE_BUFFER, sizes[i]*4, null, GL.GL_DYNAMIC_COPY)
                GL.glBindBufferBase(GL.GL_SHADER_STORAGE_BUFFER, i, buffers[i])
            }
            write(3, sizes[3]) { data ->
                data.asIntBuffer().put(plate.pixels)
                data.position(n*4)
                data.asFloatBuffer().put(plate.distance).put(plate.clip)
                data.position(3*n*4)
                data.asIntBuffer().put(plate.inks)
                data.position((3*n+768)*4)
                data.asFloatBuffer().put(plate.opacities).put(FloatArray(256) { (it/255f).pow(1.45f) })
            }
            checkGl()
        }

        private fun checkGl() {
            val error = GL.glGetError()
            check(error == GL.GL_NO_ERROR) { "GL error $error" }
        }

        private inline fun write(index: Int, count: Int, block: (ByteBuffer) -> Unit) {
            GL.glBindBuffer(GL.GL_SHADER_STORAGE_BUFFER, buffers[index])
            val data = GL.glMapBufferRange(GL.GL_SHADER_STORAGE_BUFFER, 0, count*4,
                GL.GL_MAP_WRITE_BIT or GL.GL_MAP_INVALIDATE_BUFFER_BIT) as ByteBuffer
            try {
                block(data.order(ByteOrder.nativeOrder()))
            } finally {
                check(GL.glUnmapBuffer(GL.GL_SHADER_STORAGE_BUFFER))
            }
        }

        private fun dispatch(program: Int, size: Int = 48) {
            GL.glUseProgram(program)
            GL.glDispatchCompute(size, size, 1)
            GL.glMemoryBarrier(GL.GL_SHADER_STORAGE_BARRIER_BIT or GL.GL_BUFFER_UPDATE_BARRIER_BIT)
        }

        private fun uniform(program: Int, name: String, value: Int) {
            GL.glUseProgram(program)
            val location = GL.glGetUniformLocation(program, name)
            check(location >= 0) { name }
            GL.glUniform1i(location, value)
        }

        fun draw(m: GlassMask, mode: GlassMode): IntArray {
            val expand = m.size == 384
            write(if (expand) 0 else 1, 3*m.size*m.size) {
                it.asIntBuffer().put(m.color).put(m.field).put(m.coverage)
            }
            if (expand) dispatch(fit)
            if (mode != GlassMode.COLOR_DARK && !m.fullBleed) {
                uniform(blur, "vertical", 0)
                dispatch(blur)
                uniform(blur, "vertical", 1)
                dispatch(blur)
            }
            val flags = booleanArrayOf(mode == GlassMode.COLOR_DARK, mode == GlassMode.LIGHT,
                m.multicolor, m.coloredField, m.invertDark, m.continuousTone, m.shadedNeutral,
                m.hasWhiteDetail, m.darkGlyphOnColor, m.retainField, m.sparseSource && m.lightField,
                m.darkField)
            uniform(raster, "flags", flags.indices.sumOf { if (flags[it]) 1 shl it else 0 })
            // Explicit IDs match raster.glsl even if the Kotlin enum is reordered.
            uniform(raster, "kind", when (m.kind) {
                ArtworkKind.FULL_BLEED -> 0
                ArtworkKind.DARK_TILE -> 1
                ArtworkKind.ILLUSTRATION -> 2
                ArtworkKind.COLOR_BACKPLATE -> 3
                ArtworkKind.DARK_INK -> 4
                ArtworkKind.MULTICOLOR -> 5
                ArtworkKind.SILHOUETTE -> 6
            })
            dispatch(raster)
            dispatch(half, 24)
            checkGl()
            val output = IntArray(384*384)
            GL.glBindBuffer(GL.GL_SHADER_STORAGE_BUFFER, buffers[0])
            val data = GL.glMapBufferRange(GL.GL_SHADER_STORAGE_BUFFER, 0, output.size*4,
                GL.GL_MAP_READ_BIT) as ByteBuffer
            try {
                data.order(ByteOrder.nativeOrder()).asIntBuffer().get(output)
            } finally {
                check(GL.glUnmapBuffer(GL.GL_SHADER_STORAGE_BUFFER))
            }
            checkGl()
            // A lost context may return a blank image without a driver exception.
            check(output[192 * 384 + 192] ushr 24 > 0 && output[0] == 0)
            return output
        }

        fun close() {
            if (display == EGL.EGL_NO_DISPLAY) return
            if (context != EGL.EGL_NO_CONTEXT && EGL.eglGetCurrentContext() == context) {
                GL.glUseProgram(0)
                GL.glDeleteBuffers(4, buffers, 0)
                programs.forEach { GL.glDeleteProgram(it) }
                EGL.eglMakeCurrent(display, EGL.EGL_NO_SURFACE, EGL.EGL_NO_SURFACE, EGL.EGL_NO_CONTEXT)
            }
            if (context != EGL.EGL_NO_CONTEXT) EGL.eglDestroyContext(display, context)
            if (surface != EGL.EGL_NO_SURFACE) EGL.eglDestroySurface(display, surface)
            EGL.eglTerminate(display)
            EGL.eglReleaseThread()
        }
    }
}
