package io.github.suzukinatsume.monoiconglass.theme.render

import android.util.Log
import androidx.annotation.Keep
import java.util.concurrent.Executors

@Keep
internal object SamplingLab {
    private external fun mode(): Int
    private external fun runKernel(gpu: Boolean, a: IntArray, b: IntArray?, c: IntArray?,
        x: IntArray, y: IntArray?, z: IntArray?): Boolean

    private val executor by lazy { Executors.newSingleThreadExecutor() }
    private val backend = runCatching {
        System.loadLibrary("samplinglab")
        mode()
    }.getOrDefault(0).also { Log.i("SamplingLab", "mode=$it") }
    private val verify = backend >= 3
    private val gpu = backend == 2 || backend == 4
    private fun run(a: IntArray, b: IntArray?, c: IntArray?, x: IntArray, y: IntArray?, z: IntArray?): Boolean {
        val ok = if (gpu) executor.submit<Boolean> { runKernel(true,a,b,c,x,y,z) }.get()
            else runKernel(false,a,b,c,x,y,z)
        if (!ok) Log.e("SamplingLab","kernel failed, using Kotlin")
        return ok
    }
    fun fit(m: GlassMask, side: Int): GlassMask? {
        if (backend == 0 || m.size != 384 || side != 768) return null
        val size = side*side
        val out = m.copy(size=side,color=IntArray(size),field=IntArray(size),coverage=IntArray(size))
        if (!run(m.color,m.field,m.coverage,out.color,out.field,out.coverage)) return null
        if (verify) {
            val ref = Sampling.fitReference(m,side)
            val same = ref.color.contentEquals(out.color) && ref.field.contentEquals(out.field) &&
                ref.coverage.contentEquals(out.coverage)
            Log.i("SamplingLab","fit equal=$same")
            return ref
        }
        return out
    }
    fun half(p: IntArray, w: Int, h: Int): IntArray? {
        if (backend == 0 || w != 384 || h != 384) return null
        val out = IntArray(w*h)
        if (!run(p,null,null,out,null,null)) return null
        if (verify) {
            val ref = Sampling.halfReference(p,w,h)
            Log.i("SamplingLab","half equal=${ref.contentEquals(out)}")
            return ref
        }
        return out
    }
}
