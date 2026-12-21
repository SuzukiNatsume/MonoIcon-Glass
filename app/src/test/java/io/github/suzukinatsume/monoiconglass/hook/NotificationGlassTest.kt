package io.github.suzukinatsume.monoiconglass.hook

import org.junit.Assert.*
import org.junit.Test

class NotificationGlassTest {
    @Test fun captureResolutionTracksOnlyTheVisiblePanel() {
        assertEquals(.25f, NotificationGlass.visibleTextureScale(1f, .25f, 0f, 1f), 0f)
        assertEquals(1f, NotificationGlass.visibleTextureScale(1f, .25f, 1f, 0f), 0f)
        assertEquals(.625f, NotificationGlass.visibleTextureScale(1f, .25f, .5f, .5f), 0f)
        assertEquals(.25f, NotificationGlass.visibleTextureScale(1f, .25f, 0f, 0f), 0f)
    }

    @Test fun importsPanelOpticsWithoutReplacingFloatingGeometry() {
        val floating = FloatArray(42) { it.toFloat() }
        val panel = FloatArray(42) { it / 100f }
        val aligned = NotificationGlass.alignMaterial(floating, panel)
        for (slot in aligned.indices) {
            val optics = slot in 0..18 || slot == 20 || slot in 23..36
            assertEquals(if (optics) panel[slot] else floating[slot], aligned[slot], 0f)
        }
        assertSame(floating, NotificationGlass.alignMaterial(floating, FloatArray(41)))
    }

    @Test fun passTextureScaleStaysDefaultAtNonNegativeAndRisesWithClarity() {
        assertEquals(0.25f, NotificationGlass.passTextureScale(0), 1e-4f)
        assertEquals(0.25f, NotificationGlass.passTextureScale(50), 1e-4f)
        assertEquals(0.625f, NotificationGlass.passTextureScale(-50), 1e-4f)
        assertEquals(1.0f, NotificationGlass.passTextureScale(-100), 1e-4f)
    }
    @Test fun backdropAndCardBlurAreIndependent() {
        for (background in 0..100) for (glass in -100..100) {
            assertEquals(background - 100, NotificationGlass.blurAdjustment(true, background, glass))
            assertEquals(minOf(0, glass), NotificationGlass.blurAdjustment(false, background, glass))
        }
    }
    @Test fun refractionPreservesOriginalProfileAcrossAllPercentages() {
        val profile = FloatArray(42).also { it[32] = 4f }
        assertSame(profile, NotificationGlass.adjust(profile, -100))
        assertSame(profile, NotificationGlass.adjust(profile, -50))
        assertSame(profile, NotificationGlass.adjust(profile, 0))
        assertEquals(4f, NotificationGlass.adjust(profile, 100)[32], 0f)
    }
    @Test fun softenEdgeWidensAndSoftensBevelWithoutBreakingThickness() {
        val profile = FloatArray(42).also {
            it[14] = .1f
            it[19] = 72f   // shapeEdgePx
            it[20] = 3.8f  // shapeEdgePow
            it[21] = 80f   // shapeThicknessPx
            it[23] = 1.2f  // reflectionLighten
            it[32] = 4.0f  // refractIOR
        }
        val softened = NotificationGlass.adjust(profile, -100, dark = true, softenEdge = true)
        assertTrue(softened[19] > profile[19] && softened[19] <= 140f)
        assertTrue(softened[20] in 1.8f..2.3f)
        assertTrue(softened[21] >= softened[19] * 1.10f)
        assertTrue(softened[23] < profile[23])
        assertTrue(softened[32] in 2.6f..3.6f)
        // Original profile untouched
        assertEquals(72f, profile[19], 0f)
        assertEquals(3.8f, profile[20], 0f)
    }
    @Test fun clarityScalesPositiveBlurRadii() {
        val profile = FloatArray(42) { .1f }
        for (step in -100..0) {
            assertSame(profile, NotificationGlass.adjust(profile, step))
            assertEquals(100 + step, NotificationGlass.radius(100, step, shade = true))
            assertEquals(-1, NotificationGlass.radius(-1, step))
            assertEquals(0, NotificationGlass.radius(0, step))
        }
        // Cards retain ~10% soft blur (~1.5dp) at -100% to match iOS 27 Clear limit.
        assertEquals(10, NotificationGlass.radius(100, -100))
        assertEquals(55, NotificationGlass.radius(100, -50))
        assertEquals(100, NotificationGlass.radius(100, 0))
        assertEquals(41, NotificationGlass.radius(41, 100))
        assertEquals(23, NotificationGlass.radius(41, -50))
    }
    @Test fun panelScopeIncludesControlCenterNotificationsAndVolume() {
        assertTrue(NotificationGlassHook.isPanelClass("miui.systemui.controlcenter.windowview.ControlCenterWindowViewController"))
        assertTrue(NotificationGlassHook.isPanelClass("com.android.systemui.miui.volume.VolumePanelView"))
        assertTrue(NotificationGlassHook.isVolumeClass("com.android.systemui.miui.volume.MiuiVolumeSeekBar"))
        assertFalse(NotificationGlassHook.isPanelClass("miui.systemui.util.MiBackgroundStyle"))
        assertTrue(NotificationGlassHook.isPanelClass("com.android.systemui.statusbar.notification.NotificationBackgroundView"))
        assertTrue(NotificationGlassHook.isSharedContainerClass("miui.systemui.controlcenter.windowview.ControlCenterWindowViewImpl"))
        assertTrue(NotificationGlassHook.isSharedContainerClass("com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout"))
        assertFalse(NotificationGlassHook.isSharedContainerClass("com.android.systemui.miui.volume.VolumePanelView"))
        assertEquals(PanelKind.NOTIFICATION, NotificationGlassHook.panelKindForClass("com.android.systemui.statusbar.notification.NotificationBackgroundView"))
        assertEquals(PanelKind.CONTROL_CENTER, NotificationGlassHook.panelKindForClass("miui.systemui.controlcenter.qs.tileview.QSTileItemIconView"))
        assertEquals(PanelKind.VOLUME, NotificationGlassHook.panelKindForClass("com.android.systemui.miui.volume.MiuiVolumeSeekBar"))
    }
    @Test fun coverSheetPullDownAndHorizontalSwitchTransitionsAreSmooth() {
        val h = 2712
        val corner = 90f
        // Hidden when disabled, idle, or on Keyguard
        assertFalse(CoverSheetMath.computeFrame(1f, 0f, false, 1f, isKeyguard = false, enabled = false, screenHeight = h, maxCornerPx = corner).visible)
        assertFalse(CoverSheetMath.computeFrame(1f, 0f, false, 1f, isKeyguard = true, enabled = true, screenHeight = h, maxCornerPx = corner).visible)
        assertFalse(CoverSheetMath.computeFrame(0f, 0f, false, 1f, isKeyguard = false, enabled = true, screenHeight = h, maxCornerPx = corner).visible)

        // Mid pull-down: reveals proportionally with rounded bottom corners & visible glass rim
        val mid = CoverSheetMath.computeFrame(0.5f, 0f, false, 1f, isKeyguard = false, enabled = true, screenHeight = h, maxCornerPx = corner)
        assertTrue(mid.visible)
        assertEquals(1f, mid.alpha, 1e-4f)
        assertEquals(h / 2, mid.revealHeight)
        assertEquals(corner, mid.cornerRadius, 1e-4f)
        assertTrue(mid.rimAlpha > 0.9f)
        assertTrue(mid.parallaxY < 0f)

        // Fully docked: full height, zero corner radius, zero parallax, rim faded cleanly
        val full = CoverSheetMath.computeFrame(1f, 0f, false, 1f, isKeyguard = false, enabled = true, screenHeight = h, maxCornerPx = corner)
        assertTrue(full.visible)
        assertEquals(1f, full.alpha, 1e-4f)
        assertEquals(h, full.revealHeight)
        assertEquals(0f, full.cornerRadius, 1e-4f)
        assertEquals(0f, full.parallaxY, 1e-4f)
        assertEquals(0f, full.rimAlpha, 1e-4f)

        // Horizontal switch Notification <-> Control Center: stays full height and crossfades alpha smoothly
        // In HyperOS ShadeBlurController, switchProgress == 1f on Notification side, 0f on Control Center side.
        val sw = CoverSheetMath.computeFrame(1f, 1f, isSwitching = true, switchProgress = 0.6f, isKeyguard = false, enabled = true, screenHeight = h, maxCornerPx = corner)
        assertTrue(sw.visible)
        assertEquals(h, sw.revealHeight)
        assertEquals(0f, sw.cornerRadius, 1e-4f)
        assertEquals(0.6f, sw.alpha, 1e-4f)

        // Fully on Control Center: Cover Sheet completely hidden
        assertFalse(CoverSheetMath.computeFrame(0f, 1f, false, 0f, isKeyguard = false, enabled = true, screenHeight = h, maxCornerPx = corner).visible)
        assertFalse(CoverSheetMath.computeFrame(1f, 1f, isSwitching = true, switchProgress = 0f, isKeyguard = false, enabled = true, screenHeight = h, maxCornerPx = corner).visible)

        // In-window notification blur must stay OFF when shade is closed (Heads-Up) or curtain too shallow/faint
        val idle = CoverSheetMath.computeFrame(0f, 0f, false, 1f, isKeyguard = false, enabled = true, screenHeight = h, maxCornerPx = corner)
        val shallow = CoverSheetMath.computeFrame(0.05f, 0f, false, 1f, isKeyguard = false, enabled = true, screenHeight = h, maxCornerPx = corner)
        val faintSwitch = CoverSheetMath.computeFrame(1f, 1f, isSwitching = true, switchProgress = 0.25f, isKeyguard = false, enabled = true, screenHeight = h, maxCornerPx = corner)
        assertFalse(CoverSheetMath.useInWindowNotificationBlur(idle, h))
        assertFalse(CoverSheetMath.useInWindowNotificationBlur(shallow, h))
        assertFalse(CoverSheetMath.useInWindowNotificationBlur(faintSwitch, h))
        assertTrue(CoverSheetMath.useInWindowNotificationBlur(mid, h))
        assertTrue(CoverSheetMath.useInWindowNotificationBlur(full, h))
        assertTrue(CoverSheetMath.useInWindowNotificationBlur(sw, h))
    }
    @Test fun combinedBackdropScaleDecouplesNotificationAndControlCenterBlur() {
        // Pure Notification vs pure Control Center with independent blur percentages
        assertEquals(0.2f, CoverSheetMath.combinedBackdropScale(1f, 0f, false, 1f, 20, 90, lockscreenBackdrop = false, isKeyguard = false), 1e-4f)
        assertEquals(0.9f, CoverSheetMath.combinedBackdropScale(0f, 1f, false, 0f, 20, 90, lockscreenBackdrop = false, isKeyguard = false), 1e-4f)
        // Midpoint horizontal switch blends smoothly between 20% and 90%
        assertEquals(0.55f, CoverSheetMath.combinedBackdropScale(1f, 1f, isSwitching = true, switchProgress = 0.5f, 20, 90, lockscreenBackdrop = false, isKeyguard = false), 1e-4f)
        // With Lockscreen Cover Sheet enabled: Notification leaves live screen below curtain unblurred (0.0),
        // while Control Center keeps its own 90% blur and transitions smoothly between them!
        assertEquals(0f, CoverSheetMath.combinedBackdropScale(1f, 0f, false, 1f, 100, 90, lockscreenBackdrop = true, isKeyguard = false), 1e-4f)
        assertEquals(0.9f, CoverSheetMath.combinedBackdropScale(0f, 1f, false, 0f, 100, 90, lockscreenBackdrop = true, isKeyguard = false), 1e-4f)
        assertEquals(0.45f, CoverSheetMath.combinedBackdropScale(1f, 1f, isSwitching = true, switchProgress = 0.5f, 100, 90, lockscreenBackdrop = true, isKeyguard = false), 1e-4f)
        // Idle (0, 0) never suppresses backdrop prematurely
        assertEquals(1f, CoverSheetMath.combinedBackdropScale(0f, 0f, false, 1f, 100, 90, lockscreenBackdrop = true, isKeyguard = false), 1e-4f)
        // On real Keyguard: Cover Sheet does not suppress Notification blur
        assertEquals(1f, CoverSheetMath.combinedBackdropScale(1f, 0f, false, 1f, 100, 90, lockscreenBackdrop = true, isKeyguard = true), 1e-4f)
    }
    @Test fun preservesSceneAndFocusProfiles() {
        for (dark in listOf(false, true)) for (base in listOf(.1f, .5f, .7f)) {
            val source = FloatArray(42) { it.toFloat() }.also {
                it[11] = if (dark) .12f else 1f
                it[12] = if (dark) .12f else 1f
                it[13] = if (dark) .12f else 1f
                it[14] = base
                it[16] = .3f
            }
            assertSame(source, NotificationGlass.adjust(source, 0, dark))
            var previous = base
            for (step in 1..100) {
                val next = NotificationGlass.adjust(source, step, dark)
                assertTrue(next[14] > previous && next[14] <= 1f)
                previous = next[14]
                if (dark) {
                    assertTrue(next[11] > source[11] && next[12] > source[12] && next[13] > source[13])
                    assertTrue(next[16] > source[16])
                } else {
                    assertEquals(source[11], next[11], 0f)
                    assertEquals(source[16], next[16], 0f)
                }
                next[11] = source[11]
                next[12] = source[12]
                next[13] = source[13]
                next[14] = base
                next[16] = source[16]
                assertArrayEquals(source, next, 0f)
                assertEquals(base, source[14], 0f)
            }
        }
    }
    @Test fun unexpectedProfilesPassThrough() {
        for (a in listOf(FloatArray(41), FloatArray(43), FloatArray(42) { Float.NaN }, FloatArray(42) { 3f })) {
            assertSame(a, NotificationGlass.adjust(a, 80))
        }
    }
}
