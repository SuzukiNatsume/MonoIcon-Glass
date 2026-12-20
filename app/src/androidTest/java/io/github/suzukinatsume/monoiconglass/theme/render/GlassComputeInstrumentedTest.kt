package io.github.suzukinatsume.monoiconglass.theme.render

import android.app.ActivityManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class GlassComputeInstrumentedTest {
    private val n = 384
    private val base = GlassMask(
        n, IntArray(n*n) { rgb(it % 256, it/n % 256, (it/13) % 256) },
        IntArray(n*n) { if (it%n in 64..320 && it/n in 64..320) 255 else (it%19)*12 },
        IntArray(n*n) { rgb(178, 168, 120) }, false, false, false, false, false, 1f,
    )

    @Test fun computeMatchesReferenceAcrossModes() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = context.getSystemService(ActivityManager::class.java)!!
        assumeTrue(manager.deviceConfigurationInfo.reqGlEsVersion >= 0x30001)
        val cases = listOf(base, base.copy(multicolor = true, hasWhiteDetail = true),
            base.copy(fullBleed = true, continuousTone = true), base.copy(invertDark = true),
            base.copy(coloredField = true), base.copy(continuousTone = true, shadedNeutral = true),
            base.copy(retainField = true, sparseSource = true, lightField = true), Sampling.fit(base, 768))
        for (mode in listOf(GlassMode.LIGHT, GlassMode.DARK, GlassMode.COLOR_DARK)) {
            val batch = GlassTile.Batch(mode)
            GlassCompute(batch) { name ->
                context.assets.open("glass/$name.glsl").bufferedReader().use { it.readText() }
            }.use { gpu ->
                for (source in cases) {
                    val expected = GlassTile.render(source, mode, n, n)
                    batch.accelerate = { checkNotNull(gpu.render(it)) }
                    GlassTile.withScratch(batch) {
                        val actual = GlassTile.render(source, mode, n, n)
                        var changed = 0
                        for (i in expected.indices) {
                            if (expected[i] == actual[i]) continue
                            changed++
                            for (bit in 0..24 step 8) {
                                val error = abs((actual[i] ushr bit and 255) - (expected[i] ushr bit and 255))
                                assertTrue("$mode ${source.kind} pixel $i error $error", error <= 2)
                            }
                        }
                        assertTrue("$mode ${source.kind} changed $changed pixels", changed < n*n/1000)
                    }
                }
            }
        }
    }

    @Test fun missingShaderFallsBackAndDisablesFurtherAttemptsForBatch() {
        val batch = GlassTile.Batch(GlassMode.DARK)
        val expected = GlassTile.render(base, batch.mode, n, n)
        var attempts = 0
        GlassCompute(batch) { attempts++; error("Missing test shader") }.use { gpu ->
            batch.accelerate = gpu::render
            GlassTile.withScratch(batch) {
                repeat(2) { assertArrayEquals(expected, GlassTile.render(base, batch.mode, n, n)) }
            }
            assertTrue(attempts <= 1)
        }
    }
}
