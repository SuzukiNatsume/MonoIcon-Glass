package io.github.suzukinatsume.monoiconglass.theme.render

import org.junit.Assert.assertEquals
import org.junit.Test

class ArtworkKindTest {
    @Test fun whiteCardWithMulticolorPrintSurvivesResampling() {
        for (n in listOf(192, 384)) {
            val base = rgb(30, 65, 235)
            val pixels = IntArray(n * n) { i ->
                val x = i % n * 100 / n
                val y = i / n * 100 / n
                when {
                    x in 32..67 && y in 15..37 -> -1
                    x in 41..46 && y in 66..81 -> base
                    x in 47..59 && y in 66..81 -> rgb(240, 80, 30)
                    x in 9..90 && y in 54..92 -> -1
                    else -> base
                }
            }
            val mask = requireNotNull(GlassMask.analyze(pixels, n))
            val out = GlassTile.render(mask, GlassMode.COLOR_DARK, n, n)
            fun sample(x: Int, y: Int) = out[(n * y / 100) * n + n * x / 100]
            org.junit.Assert.assertTrue(sample(50, 26).chroma() > 100)
            org.junit.Assert.assertTrue(sample(28, 72).y() > 220)
            org.junit.Assert.assertTrue(sample(43, 72).b() > 170)
            org.junit.Assert.assertTrue(sample(54, 72).r() > 170)
        }
    }

    @Test fun translucentInsetRimDoesNotCreateBands() {
        val n = 192
        val pixels = IntArray(n * n) { i ->
            val x = i % n
            val y = i / n
            val gap = minOf(x, y, n - 1 - x, n - 1 - y)
            when {
                gap < 6 -> 0
                gap < 9 -> 0x55000000
                x in 65..125 && y in 65..125 -> -1
                else -> rgb(145 + y / 20, 165 + y / 20, 185 + y / 20)
            }
        }
        val mask = requireNotNull(GlassMask.analyze(pixels, n))
        for (y in listOf(12, 178)) assertEquals(0, mask.coverage[y * n + 96])
        assertEquals(255, mask.coverage[96 * n + 96])
    }

    @Test fun paleCornerLabelDoesNotExtendIntoPastelField() {
        val n = 192
        val pixels = IntArray(n * n) { i ->
            val x = i % n
            val y = i / n
            when {
                x + y < 54 -> rgb(250, 247, 246)
                x in 60..130 && y in 55..140 -> rgb(60, 45, 30)
                x > 150 -> rgb(255, 241, 224)
                else -> rgb(255, 235, 211)
            }
        }
        val mask = requireNotNull(GlassMask.analyze(pixels, n))
        assertEquals(0, mask.coverage[10 * n + 70])
    }

    @Test fun identicalGeometryWithDifferentLayerStructure() {
        fun kind(bg: Int, ink: Int) = requireNotNull(GlassMask.analyze(IntArray(10000) {
            if (it % 100 in 30..69 && it / 100 in 30..69) ink else bg
        }, 100)).kind
        assertEquals(ArtworkKind.SILHOUETTE, kind(0, -1))
        assertEquals(ArtworkKind.DARK_INK, kind(-1, 0xff000000.toInt()))
        assertEquals(ArtworkKind.DARK_TILE, kind(0xff101010.toInt(), -1))
        assertEquals(ArtworkKind.MULTICOLOR, kind(-1, 0xff0066cc.toInt()))
        for (bg in listOf(0xffdd0022, 0xff22bb33, 0xff0033dd)) {
            assertEquals(ArtworkKind.COLOR_BACKPLATE, kind(bg.toInt(), -1))
        }
    }

    @Test fun embeddedLightDetailStaysDistinctFromAllHues() {
        for (ink in listOf(0xffe51a39, 0xff00b652, 0xff2270ff, 0xffffda00)) {
            val mask = requireNotNull(GlassMask.analyze(IntArray(10000) {
                val radius = maxOf(kotlin.math.abs(it%100-50), kotlin.math.abs(it/100-50))
                when {
                    radius < 9 -> -1
                    radius < 31 -> ink.toInt()
                    else -> 0
                }
            },100))
            assertEquals(true, mask.hasWhiteDetail)
            for (mode in listOf(GlassMode.DARK, GlassMode.LIGHT)) {
                val output = GlassTile.render(mask,mode,100,100)
                fun composited(pixel: Int) = mix(0x304255, pixel, (pixel ushr 24)/255f).y()
                org.junit.Assert.assertTrue(composited(output[5050]) - composited(output[5030]) > 30)
            }
        }
    }

    @Test fun shadedNeutralObjectPreservesTonalHierarchyInDarkMode() {
        val n = 100
        val pixels = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            when {
                x !in 20..79 || y !in 20..79 -> -1
                y < 40 -> 0xff262626.toInt()
                y < 60 -> 0xff5a5a5a.toInt()
                else -> 0xffb8b8b8.toInt()
            }
        }
        val mask = requireNotNull(GlassMask.analyze(pixels, n)).framed(GlassMode.COLOR_DARK)
        org.junit.Assert.assertTrue(mask.shadedNeutral)
        val out = GlassTile.render(mask, GlassMode.COLOR_DARK, n, n)
        // Dark, mid, and light faces stay strictly ordered rather than collapsing to flat white.
        org.junit.Assert.assertTrue(out[30 * n + 50].y() < out[50 * n + 50].y() - 15)
        org.junit.Assert.assertTrue(out[50 * n + 50].y() < out[70 * n + 50].y() - 15)
    }

    @Test fun darkColorBackplateGlyphIsLiftedForGraphiteContrast() {
        val n = 100
        for (bg in listOf(0xff002570.toInt(), 0xff8c0814.toInt(), 0xff095228.toInt())) {
            val pixels = IntArray(n * n) { i ->
                if (i % n in 30..69 && i / n in 30..69) -1 else bg
            }
            val mask = requireNotNull(GlassMask.analyze(pixels, n)).framed(GlassMode.COLOR_DARK)
            assertEquals(ArtworkKind.COLOR_BACKPLATE, mask.kind)
            val out = GlassTile.render(mask, GlassMode.COLOR_DARK, n, n)
            val inkLum = Exposure.luminance(out[50 * n + 50])
            val plateLum = Exposure.luminance(out[50 * n + 10])
            val contrast = (inkLum + 0.05f) / (plateLum + 0.05f)
            org.junit.Assert.assertTrue("contrast=$contrast for bg=${bg.toUInt().toString(16)}", contrast > 2.8f)
        }
    }

    @Test fun coloredObjectOnColoredBackplateKeepsOwnHue() {
        val n = 100
        // Yellow mark sitting on a blue backplate must not be overwritten with blue.
        val pixels = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            when {
                x in 30..69 && y in 30..50 -> 0xffffcc00.toInt()
                x in 30..69 && y in 51..69 -> -1
                else -> 0xff1678f2.toInt()
            }
        }
        val mask = requireNotNull(GlassMask.analyze(pixels, n)).framed(GlassMode.COLOR_DARK)
        org.junit.Assert.assertNotEquals(ArtworkKind.COLOR_BACKPLATE, mask.kind)
        val out = GlassTile.render(mask, GlassMode.COLOR_DARK, n, n)
        val sun = out[40 * n + 50]
        org.junit.Assert.assertTrue(sun.r() > 180 && sun.g() > 140 && sun.b() < 80)
    }

    @Test fun thinDarkTextInMulticolorLogoOnWhiteTurnsLegibleInDarkMode() {
        val n = 100
        val pixels = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            when {
                x in 30..69 && y in 22..56 -> 0xffdd1122.toInt()
                x in 35..65 && y in 72..75 -> 0xff111111.toInt() // thin black stroke below red logo
                else -> -1
            }
        }
        val mask = requireNotNull(GlassMask.analyze(pixels, n)).framed(GlassMode.COLOR_DARK)
        assertEquals(ArtworkKind.MULTICOLOR, mask.kind)
        org.junit.Assert.assertTrue(mask.invertDarkStrokes)
        val out = GlassTile.render(mask, GlassMode.COLOR_DARK, n, n)
        org.junit.Assert.assertTrue(out[73 * n + 50].y() > 160)
        org.junit.Assert.assertTrue(out[40 * n + 50].r() > out[40 * n + 50].b() + 100)
    }

    @Test fun clearGlassPlateIsNeutralAcrossWallpapers() {
        val n = 96
        val mask = requireNotNull(GlassMask.analyze(IntArray(n * n) {
            if (it % n in 36..59 && it / n in 36..59) -1 else 0
        }, n))
        for (mode in listOf(GlassMode.LIGHT, GlassMode.DARK)) {
            val out = GlassTile.render(mask, mode, n, n)
            val plate = out[48 * n + 14]
            org.junit.Assert.assertTrue("plate should be achromatic: ${plate.toUInt().toString(16)}", plate.chroma() <= 12)
        }
    }

    @Test fun internalDarkDetailsInsideWhiteOnColorGlyphStayDistinct() {
        val n = 100
        // White badge on pink backplate with a small dark center feature (like mascot eyes/symbol).
        val pixels = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            when {
                x in 46..53 && y in 46..53 -> 0xff181818.toInt()
                x in 24..75 && y in 24..75 -> -1
                else -> 0xffe81068.toInt()
            }
        }
        val mask = requireNotNull(GlassMask.analyze(pixels, n)).framed(GlassMode.COLOR_DARK)
        assertEquals(ArtworkKind.COLOR_BACKPLATE, mask.kind)
        val out = GlassTile.render(mask, GlassMode.COLOR_DARK, n, n)
        // The dark inner detail must remain much darker than the brand-colored body.
        org.junit.Assert.assertTrue(out[35 * n + 50].r() - out[50 * n + 50].r() > 90)
    }

    @Test fun darkTileUsesUnifiedGraphitePlateInsteadOfDeadBlack() {
        val n = 96
        val pixels = IntArray(n * n) { i ->
            if (i % n in 36..59 && i / n in 36..59) -1 else 0xff000000.toInt()
        }
        val mask = requireNotNull(GlassMask.analyze(pixels, n)).framed(GlassMode.COLOR_DARK)
        assertEquals(ArtworkKind.DARK_TILE, mask.kind)
        val out = GlassTile.render(mask, GlassMode.COLOR_DARK, n, n)
        // Background top of dark tile should match the graphite plate (> 22), not pure #000000.
        org.junit.Assert.assertTrue(out[12 * n + 48].y() >= 22)
        org.junit.Assert.assertTrue(out[48 * n + 48].y() > 240)
    }

    @Test fun darkSaturatedGradientShadowGetsLiftedWithoutWashingOutNeutralBlack() {
        val n = 100
        // Top half vivid sky blue, bottom half very dark navy; plus a neutral black dot.
        val colors = IntArray(n * n) { i ->
            when {
                i < n * n / 2 -> 0xff2299ff.toInt()
                i % n in 45..54 && i / n in 70..79 -> 0xff080808.toInt()
                else -> 0xff0a1a3a.toInt()
            }
        }
        val coverage = IntArray(n * n) { 255 }
        val lifted = Exposure.forGraphite(colors, coverage)
        // Dark navy must be lifted clearly, while neutral black stays near black.
        org.junit.Assert.assertTrue(lifted[75 * n + 20].b() > colors[75 * n + 20].b() + 35)
        org.junit.Assert.assertTrue(lifted[75 * n + 50].y() < 16)
    }

    @Test fun blackGlyphOnColoredBackplateKeepsBackplateBrandColor() {
        val n = 100
        // Black symbol on bright yellow backplate must render bright yellow in Dark mode, not white.
        val pixels = IntArray(n * n) { i ->
            if (i % n in 32..67 && i / n in 32..67) 0xff101010.toInt() else 0xffffd100.toInt()
        }
        val mask = requireNotNull(GlassMask.analyze(pixels, n)).framed(GlassMode.COLOR_DARK)
        assertEquals(ArtworkKind.COLOR_BACKPLATE, mask.kind)
        org.junit.Assert.assertTrue(mask.darkGlyphOnColor)
        val out = GlassTile.render(mask, GlassMode.COLOR_DARK, n, n)
        val center = out[50 * n + 50]
        org.junit.Assert.assertTrue("expected yellow brand ink, got ${center.toUInt().toString(16)}",
            center.r() > 180 && center.g() > 140 && center.b() < 60)
    }

    @Test fun whiteGlyphWithColoredAccentOnColoredBackplateKeepsBothBrandAndAccentColors() {
        val n = 100
        // White primary mark + small cyan corner accent on blue backplate.
        val pixels = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            when {
                x in 52..72 && y in 26..46 -> 0xff00e5ff.toInt()
                x in 26..72 && y in 26..74 -> -1
                else -> 0xff1060f0.toInt()
            }
        }
        val mask = requireNotNull(GlassMask.analyze(pixels, n)).framed(GlassMode.COLOR_DARK)
        org.junit.Assert.assertTrue(mask.tintWhiteFromField)
        val out = GlassTile.render(mask, GlassMode.COLOR_DARK, n, n)
        // Primary white mark inherits blue brand color; cyan accent retains high green channel.
        val main = out[55 * n + 40]
        val accent = out[33 * n + 65]
        org.junit.Assert.assertTrue(main.b() > main.r() + 70)
        org.junit.Assert.assertTrue(accent.g() > 170 && accent.b() > 190)
    }

    @Test fun whiteFringeDecontaminationRemovesAntiAliasingHaloOnDarkPlate() {
        val n = 100
        // Solid dark green square on white with a 1px 50%-blended pale mint anti-aliasing border.
        val pixels = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            when {
                x in 26..73 && y in 26..73 -> 0xff008844.toInt()
                x in 25..74 && y in 25..74 -> 0xff80c4a2.toInt() // 50% mix with white
                else -> -1
            }
        }
        val mask = requireNotNull(GlassMask.analyze(pixels, n)).framed(GlassMode.COLOR_DARK)
        val out = GlassTile.render(mask, GlassMode.COLOR_DARK, n, n)
        val edgePixel = out[50 * n + 25]
        val interiorPixel = out[50 * n + 50]
        // Decontaminated edge must not be brighter/whiter than the green interior on a dark plate.
        org.junit.Assert.assertTrue("white fringe detected: edge.r=${edgePixel.r()} interior.r=${interiorPixel.r()}",
            edgePixel.r() <= interiorPixel.r() + 18)
    }

    @Test fun brightFullBleedTileIsDarkenedInDarkMode() {
        val n = 96
        // Diagonal 2-color bright pastel full-bleed tile
        val pixels = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            if (x + y < n) 0xffff9070.toInt() else 0xff50e0e0.toInt()
        }
        val mask = requireNotNull(GlassMask.analyze(pixels, n)).framed(GlassMode.COLOR_DARK)
        assertEquals(ArtworkKind.FULL_BLEED, mask.kind)
        val out = GlassTile.render(mask, GlassMode.COLOR_DARK, n, n)
        org.junit.Assert.assertTrue("bright full-bleed should darken, got y=${out[20 * n + 20].y()}",
            out[20 * n + 20].y() < 135)
    }

    @Test fun sparseAdaptiveWhiteGlyphWithAccentInheritsColoredBacking() {
        val n = 100
        // Transparent adaptive foreground with white main body + cyan corner accent over a blue backing.
        val fg = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            when {
                x in 54..72 && y in 26..44 -> 0xff00e5ff.toInt()
                x in 26..72 && y in 26..74 -> -1
                else -> 0
            }
        }
        val bg = IntArray(n * n) { 0xff0d61f2.toInt() }
        val mask = requireNotNull(GlassMask.analyze(fg, n, bg)).framed(GlassMode.COLOR_DARK)
        org.junit.Assert.assertTrue(mask.tintWhiteFromField)
        val out = GlassTile.render(mask, GlassMode.COLOR_DARK, n, n)
        val main = out[58 * n + 40]
        val accent = out[34 * n + 64]
        org.junit.Assert.assertTrue(main.b() > main.r() + 70)
        org.junit.Assert.assertTrue(accent.g() > 170 && accent.b() > 190)
    }

    @Test fun hollowLineArtCounterHolesStayTransparentOnWhiteField() {
        val n = 100
        // Thin green hollow square frame (like a Chinese character counter) on white background.
        val pixels = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            val inOuter = x in 20..79 && y in 20..79
            val inHole = x in 28..71 && y in 28..71
            if (inOuter && !inHole) 0xff00764a.toInt() else -1
        }
        val mask = requireNotNull(GlassMask.analyze(pixels, n))
        // Center counter hole must stay transparent (0), NOT flooded white!
        assertEquals(0, mask.coverage[50 * n + 50])
        assertEquals(255, mask.coverage[24 * n + 50])
    }

    @Test fun pastelBoundedPortraitPreservesPaleSkinWithoutEatingHoles() {
        val n = 100
        // Pale sky-blue circle enclosing pale peach skin on pure white background.
        val pixels = IntArray(n * n) { i ->
            val dx = i % n - 50; val dy = i / n - 50
            val r2 = dx * dx + dy * dy
            when {
                r2 < 18 * 18 -> 0xfff6e6e0.toInt() // pale peach skin
                r2 < 38 * 38 -> 0xffd6e8ff.toInt() // pale sky-blue circle
                else -> -1
            }
        }
        val mask = requireNotNull(GlassMask.analyze(pixels, n))
        assertEquals(0, mask.coverage[5 * n + 5])
        assertEquals(255, mask.coverage[50 * n + 50])
        assertEquals(255, mask.coverage[50 * n + 20])
    }

    @Test fun hollowColoredRingAndBadgeCutoutsStayCleanlyHollowLikeIos() {
        val n = 100
        // Hollow thick orange ring whose empty interior is wider than its wall thickness.
        val ring = IntArray(n * n) { i ->
            val dx = i % n - 50; val dy = i / n - 50
            val r2 = dx * dx + dy * dy
            if (r2 in (21 * 21)..(35 * 35)) 0xffff6600.toInt() else -1
        }
        val ringMask = requireNotNull(GlassMask.analyze(ring, n))
        assertEquals("hollow ring center must stay transparent", 0, ringMask.coverage[50 * n + 50])
        assertEquals(255, ringMask.coverage[50 * n + 22])

        // Solid blue badge with a white symbol cutout inside stays cleanly hollow like iOS 27 (YouTube/WeType)
        // with zero stray white corner shards.
        val badge = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            val dx = x - 50; val dy = y - 50
            when {
                x in 44..56 && y in 36..64 -> -1
                dx * dx + dy * dy < 38 * 38 -> 0xff2850e8.toInt()
                else -> -1
            }
        }
        val badgeMask = requireNotNull(GlassMask.analyze(badge, n))
        assertEquals("cutout symbol inside solid badge stays cleanly hollow", 0, badgeMask.coverage[50 * n + 50])
    }

    @Test fun tintedCreamLightFieldSegmentsCleanlyWithoutFillingBackground() {
        val n = 100
        val cream = 0xffffebd3.toInt()
        val pixels = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            val dx = x - 50; val dy = y - 50
            when {
                x + y < 22 -> -1 // white top-left corner ribbon
                dx * dx + dy * dy < 26 * 26 -> 0xff6e3b26.toInt() // brown center subject
                else -> cream
            }
        }
        val mask = requireNotNull(GlassMask.analyze(pixels, n))
        assertEquals("cream background must stay transparent", 0, mask.coverage[15 * n + 80])
        assertEquals("top-left area next to corner ribbon must stay transparent", 0, mask.coverage[10 * n + 40])
        assertEquals(255, mask.coverage[50 * n + 50])
    }

    @Test fun coolGrayLightFieldDoesNotTurnWhiteOuterHaloIntoSubject() {
        val n = 100
        val pixels = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            val dx = x - 50; val dy = y - 50
            val r2 = dx * dx + dy * dy
            when {
                r2 < 24 * 24 -> 0xff18181a.toInt() // dark lens
                r2 < 30 * 30 -> -1 // pure white outer bevel ring
                else -> {
                    val t = (x + y) / (2f * n)
                    rgb((245 - 40 * t).toInt(), (248 - 34 * t).toInt(), (252 - 26 * t).toInt())
                }
            }
        }
        val mask = requireNotNull(GlassMask.analyze(pixels, n))
        // White outer bevel ring on the darker cool-gray side must not be solidified as a pastel subject.
        assertEquals(0, mask.coverage[77 * n + 50])
        assertEquals(255, mask.coverage[50 * n + 50])
    }

    @Test fun whiteCardHoldingSameHueTextOnColoredBackplateStaysWhite() {
        val n = 100
        val red = 0xfffc081c.toInt()
        val orangeRed = 0xffff4418.toInt()
        val pixels = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            when {
                // Standalone white glyph at top on red backplate
                x in 30..70 && y in 18..42 -> -1
                // Contrasting cyan ribbon accent above the bottom pill
                x in 14..86 && y in 57..62 -> 0xff60e8f8.toInt()
                // Red-orange text inside bottom white pill
                x in 34..66 && y in 72..82 -> orangeRed
                // Bottom white pill
                x in 14..86 && y in 63..90 -> -1
                else -> red
            }
        }
        val mask = requireNotNull(GlassMask.analyze(pixels, n))
        val out = GlassTile.render(mask, GlassMode.COLOR_DARK, n, n)
        val topGlyph = out[30 * n + 50]
        val bottomPill = out[66 * n + 50]
        org.junit.Assert.assertTrue("top white glyph should inherit red brand color, got ${topGlyph.toUInt().toString(16)}",
            topGlyph.r() > 200 && topGlyph.r() - topGlyph.g() > 110)
        org.junit.Assert.assertTrue("bottom white pill holding red text must stay white, got ${bottomPill.toUInt().toString(16)}",
            bottomPill.r() > 200 && bottomPill.g() > 200 && bottomPill.b() > 200)
    }

    @Test fun whiteOutlineBorderingSameHueDropShadowStaysWhiteForContrast() {
        val n = 100
        val yellowBg = IntArray(n * n) { 0xffffd820.toInt() }
        val orangeShadow = 0xfff5a800.toInt()
        // Sparse adaptive foreground: white mark sitting directly on top of a golden-orange drop shadow.
        val fg = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            when {
                x in 26..64 && y in 26..56 -> -1
                x in 34..84 && y in 42..86 -> orangeShadow
                else -> 0
            }
        }
        val mask = requireNotNull(GlassMask.analyze(fg, n, yellowBg))
        val out = GlassTile.render(mask, GlassMode.COLOR_DARK, n, n)
        val whiteMark = out[36 * n + 44]
        org.junit.Assert.assertTrue("white mark bordering golden shadow must stay white for contrast, got ${whiteMark.toUInt().toString(16)}",
            whiteMark.r() > 200 && whiteMark.g() > 200 && whiteMark.b() > 195)
    }

    @Test fun insetRoundedRectNormalizesFlushWithNoTransparentBorder() {
        val n = 100
        // Inset green rounded-rect (6px transparent margin on all 4 sides) with white center emblem.
        val pixels = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            val dx = minOf(x - 6, 93 - x); val dy = minOf(y - 6, 93 - y)
            when {
                dx < 0 || dy < 0 -> 0
                dx < 14 && dy < 14 && (14 - dx) * (14 - dx) + (14 - dy) * (14 - dy) > 14 * 14 -> 0
                x in 38..62 && y in 30..70 -> -1
                else -> 0xff00c864.toInt()
            }
        }
        val norm = GlassMask.normalizeSourceShape(pixels, n)
        // Outer edge and corners must be fully opaque green after flush normalization + corner bleed.
        assertEquals(255, norm[0] ushr 24)
        assertEquals(255, norm[50 * n + 1] ushr 24)
        org.junit.Assert.assertTrue("corner should bleed green", norm[2 * n + 2].g() > 160 && norm[2 * n + 2].r() < 40)
    }

    @Test fun circularIconWithArtworkInscribesAndBleedsBackgroundIntoCorners() {
        val n = 100
        // Circular blue icon (radius 42, transparent outside) with white center glyph.
        val pixels = IntArray(n * n) { i ->
            val dx = i % n - 50; val dy = i / n - 50
            val r2 = dx * dx + dy * dy
            when {
                r2 > 42 * 42 -> 0
                r2 < 16 * 16 -> -1
                else -> 0xff1678f0.toInt()
            }
        }
        val norm = GlassMask.normalizeSourceShape(pixels, n)
        // Circle must be inscribed tangent to edges (diameter = n) and blue rim bled into corners.
        assertEquals(255, norm[0] ushr 24)
        assertEquals(255, norm[n * n - 1] ushr 24)
        org.junit.Assert.assertTrue("corner should bleed blue rim", norm[2 * n + 2].b() > 200 && norm[2 * n + 2].r() < 60)
        org.junit.Assert.assertTrue("center white glyph preserved", norm[50 * n + 50].y() > 230)
    }

    @Test fun coloredGradientTileWithLongDropShadowStaysFullBleedLikeIos() {
        val n = 100
        // Blue gradient backplate with white centered glyph and long darker-blue diagonal drop shadow to bottom-right.
        val pixels = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            val bg = rgb(10, (120 + y * 0.7f).toInt().coerceAtMost(210), 245)
            val shadow = rgb(0, 58, 168)
            when {
                x in 30..62 && y in 26..58 -> -1
                x >= 36 && y >= 40 && x - y in -18..36 -> shadow
                else -> bg
            }
        }
        val mask = requireNotNull(GlassMask.analyze(pixels, n))
        assertEquals(ArtworkKind.FULL_BLEED, mask.kind)
    }

    @Test fun edgeBleedingBannerNeverShrinksIntoFloatingBox() {
        val n = 100
        // Red backplate with yellow centered arch and yellow bottom banner bleeding flush to bottom/left/right.
        val pixels = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            when {
                y >= 74 -> 0xffffc000.toInt()
                x in 30..70 && y in 20..65 -> 0xffffc000.toInt()
                else -> 0xffdc0000.toInt()
            }
        }
        val mask = requireNotNull(GlassMask.analyze(pixels, n)).framed(GlassMode.COLOR_DARK)
        // Bottom banner must stay flush at y = n - 2 (not shrunk inward leaving a dark bottom gap).
        assertEquals(255, mask.coverage[(n - 2) * n + n / 2])
    }

    @Test fun whiteTextInsideColoredFooterRibbonOnWhiteFieldRecoversCrisply() {
        val n = 100
        // White background with hollow blue upper ring + solid blue bottom ribbon containing white strokes.
        val pixels = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            val dx = x - 50; val dy = y - 40
            val r2 = dx * dx + dy * dy
            when {
                y >= 78 && x in 46..50 && y in 82..94 -> -1 // white vertical text stroke inside blue footer
                y >= 78 -> 0xff2080ff.toInt()
                r2 in (16 * 16)..(24 * 24) -> 0xff2080ff.toInt()
                else -> -1
            }
        }
        val mask = requireNotNull(GlassMask.analyze(pixels, n))
        // White text stroke inside the blue footer must recover (255), while the upper ring center stays hollow (0).
        assertEquals(255, mask.coverage[88 * n + 48])
        assertEquals(0, mask.coverage[40 * n + 50])
    }

    @Test fun lowContrastSameHueWatermarkBehindWhiteTextStaysFullBleed() {
        val n = 100
        // Pink background with a faint lighter-pink TV-frame watermark and crisp pure-white centered text.
        val pixels = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            val bg = rgb(255, 80, 140)
            val watermark = rgb(255, 130, 175)
            when {
                x in 26..74 && y in 44..56 -> -1 // crisp white wordmark
                x in 16..84 && y in 20..80 && (x !in 24..76 || y !in 28..72) -> watermark
                else -> bg
            }
        }
        val mask = requireNotNull(GlassMask.analyze(pixels, n))
        assertEquals(ArtworkKind.FULL_BLEED, mask.kind)
    }

    @Test fun largeWhiteMascotWithDarkEyesOnColorStaysFullBleed() {
        val n = 100
        // Crimson background with a large white mascot head enclosing black eyes/nose.
        val pixels = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            val dx = x - 50; val dy = y - 58
            when {
                (x - 36) * (x - 36) + (y - 48) * (y - 48) < 25 -> 0xff141414.toInt()
                (x - 64) * (x - 64) + (y - 48) * (y - 48) < 25 -> 0xff141414.toInt()
                (x - 50) * (x - 50) + (y - 62) * (y - 62) < 30 -> 0xff141414.toInt()
                dx * dx + dy * dy < 40 * 40 -> -1
                else -> rgb(245, 10, 75)
            }
        }
        val mask = requireNotNull(GlassMask.analyze(pixels, n))
        assertEquals(ArtworkKind.FULL_BLEED, mask.kind)
        val dark = GlassTile.render(mask.framed(GlassMode.COLOR_DARK), GlassMode.COLOR_DARK, n, n)
        // Mascot forehead stays bright white rather than being tinted crimson.
        val forehead = dark[34 * n + 50]
        org.junit.Assert.assertTrue("mascot should stay white, got chroma=${forehead.chroma()} y=${forehead.y()}",
            forehead.y() > 190 && forehead.chroma() < 30)
    }

    @Test fun warmCreamIllustratedCardStaysFullBleed() {
        val n = 100
        // Warm cream card (chroma ~32) with white corner tab and detailed brown/black centered character.
        val pixels = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            val dx = x - 50; val dy = y - 52
            when {
                x + y < 24 -> -1 // white top-left page-curl tab
                (x - 42) * (x - 42) + (y - 50) * (y - 50) < 20 -> 0xff1e1816.toInt()
                (x - 58) * (x - 58) + (y - 50) * (y - 50) < 20 -> 0xff1e1816.toInt()
                dx * dx + dy * dy < 28 * 28 -> rgb(140, 88, 52)
                else -> rgb(255, 241, 223)
            }
        }
        val mask = requireNotNull(GlassMask.analyze(pixels, n))
        assertEquals(ArtworkKind.FULL_BLEED, mask.kind)
    }

    @Test fun coloredTopWithMultiHueBottomBannerStaysFullBleedWhileMonochromeSplitDarkens() {
        val n = 100
        // Multi-hue bottom banner (red top + white mark + white bottom with navy & teal badges).
        val multiHue = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            when {
                y < 64 && x in 24..76 && y in 18..48 -> -1
                y < 64 -> rgb(245, 36, 28)
                x in 30..48 && y in 72..90 -> rgb(20, 60, 150)
                x in 52..70 && y in 72..90 -> rgb(0, 145, 130)
                else -> -1
            }
        }
        assertEquals(ArtworkKind.FULL_BLEED, requireNotNull(GlassMask.analyze(multiHue, n)).kind)

        // Single-brand-hue split card (flat red top + white mark + white bottom with same red text) still darkens.
        val monoSplit = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            when {
                y < 68 && x in 24..76 && y in 18..48 -> -1
                y < 68 -> rgb(245, 10, 26)
                x in 28..72 && y in 78..88 -> rgb(245, 10, 26)
                else -> -1
            }
        }
        org.junit.Assert.assertNotEquals(ArtworkKind.FULL_BLEED, requireNotNull(GlassMask.analyze(monoSplit, n)).kind)
    }

    @Test fun fullBleedClearGlassKeepsBlackAndRedDarkAgainstWhite() {
        val n = 100
        // Red full-bleed card with white center badge containing crisp black inner mark.
        val pixels = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            when {
                x in 42..58 && y in 42..58 -> 0xff101010.toInt()
                x in 24..76 && y in 24..76 -> -1
                else -> rgb(225, 18, 28)
            }
        }
        val mask = GlassMask(n, pixels, IntArray(n * n) { 255 }, pixels, false, false, true, false, false,
            1f, continuousTone = true, fullBleed = true, sparseSource = false, lightField = false)
        val clearDark = GlassTile.render(mask, GlassMode.DARK, n, n)
        val whitePx = clearDark[30 * n + 50]
        val redPx = clearDark[12 * n + 50]
        val blackPx = clearDark[50 * n + 50]
        // Clear Dark alpha must clearly separate white badge > red background > black ink.
        org.junit.Assert.assertTrue("white should be bright frosted white", (whitePx ushr 24) > 200 && whitePx.y() > 190)
        org.junit.Assert.assertTrue("black ink must stay dark and translucent, not milky gray", blackPx.y() < 90)
        org.junit.Assert.assertTrue("red background must be much darker than white badge", redPx.y() + 65 < whitePx.y())
    }

    @Test fun uniformRedBackplateHasNoTopBottomHueShiftInDarkMode() {
        val n = 100
        // Uniform deep red (r=214 sits right near the old 0.68 linear cliff) with tall white vertical bar.
        val bg = rgb(214, 0, 15)
        val pixels = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            if (x in 42..58 && y in 14..86) -1 else bg
        }
        val mask = requireNotNull(GlassMask.analyze(pixels, n)).framed(GlassMode.COLOR_DARK)
        val dark = GlassTile.render(mask, GlassMode.COLOR_DARK, n, n)
        val topPx = dark[20 * n + 50]
        val botPx = dark[80 * n + 50]
        // Green and blue channels must remain consistent between top and bottom (no salmon-pink top vs deep-red bottom).
        org.junit.Assert.assertTrue("top/bot green shift too large: top=${topPx.g()} bot=${botPx.g()}",
            kotlin.math.abs(topPx.g() - botPx.g()) < 22)
        org.junit.Assert.assertTrue("top/bot blue shift too large: top=${topPx.b()} bot=${botPx.b()}",
            kotlin.math.abs(topPx.b() - botPx.b()) < 22)
    }

    @Test fun smoothVerticalGradientBackplateDoesNotLeaveBottomSmudge() {
        val n = 100
        // Smooth lime-to-forest-green vertical gradient (span > 100) with centered white bubble.
        val pixels = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            val t = y / (n - 1f)
            val bg = rgb((200 - 110 * t).toInt(), (250 - 100 * t).toInt(), (50 - 25 * t).toInt())
            val dx = x - 50; val dy = y - 46
            if (dx * dx + dy * dy < 24 * 24) -1 else bg
        }
        val mask = requireNotNull(GlassMask.analyze(pixels, n))
        // Bottom gradient rows (y = 85) must remain clean background (coverage = 0), not a dark green smudge.
        assertEquals(0, mask.coverage[85 * n + 50])
    }

    @Test fun thinDarkInkOnYellowBackplateDecontaminatesOliveFringe() {
        val n = 100
        val yellow = rgb(252, 250, 1)
        val dark = rgb(30, 30, 30)
        val oliveFringe = mix(dark, yellow, .45f)
        // Yellow backplate with a thin 3px dark stroke bordered by 1px olive anti-aliasing + colored lower badge.
        val pixels = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            when {
                y in 26..28 && x in 24..76 -> dark
                (y == 25 || y == 29) && x in 24..76 -> oliveFringe
                y in 52..76 && x in 26..74 -> rgb(255, 175, 0)
                else -> yellow
            }
        }
        val mask = requireNotNull(GlassMask.analyze(pixels, n))
        // Olive fringe pixel must be decontaminated to clean dark neutral (chroma < 20), not left muddy olive.
        val fringeColor = mask.color[25 * n + 50]
        org.junit.Assert.assertTrue("olive fringe should be decontaminated, got chroma=${fringeColor.chroma()}",
            fringeColor.chroma() < 20)
    }

    @Test fun sweepingWhiteOnStrongGradientStaysFullBleedLikeIos() {
        val n = 100
        // Diagonal orange-to-crimson gradient with sweeping pure-white ribbons reaching left & bottom margins.
        val pixels = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            val t = y / (n - 1f)
            val bg = rgb((242 - 35 * t).toInt(), (74 - 70 * t).toInt(), (43 - 11 * t).toInt())
            val inRibbon = (y >= 88 && x in 10..84) || (x <= 14 && y in 40..92) || (x in 25..75 && y in 28..88 && (x - y) in -28..14)
            if (inRibbon) -1 else bg
        }
        val mask = requireNotNull(GlassMask.analyze(pixels, n))
        assertEquals(ArtworkKind.FULL_BLEED, mask.kind)
    }

    @Test fun cornerRibbonBadgeStaysFlushWithoutShrinking() {
        val n = 100
        // White background with centered teal ring + top-right green corner badge bleeding into corner.
        val pixels = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            val dx = x - 50; val dy = y - 50
            val r2 = dx * dx + dy * dy
            when {
                (x - 100) * (x - 100) + y * y < 34 * 34 -> rgb(90, 210, 40)
                r2 in (26 * 26)..(36 * 36) -> rgb(30, 170, 150)
                else -> -1
            }
        }
        val mask = requireNotNull(GlassMask.analyze(pixels, n)).framed(GlassMode.COLOR_DARK)
        // Top-right corner badge must remain flush along the squircle contour (not shrunk inward).
        assertEquals(255, mask.coverage[10 * n + 90])
    }

    @Test fun strongVerticalGradientWithWhiteBubbleAndColoredIllustrationStaysFullBleed() {
        val n = 100
        // Bright lime-to-deep-green vertical gradient (span > 120) with large white bubble enclosing golden icon.
        val pixels = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            val t = y / (n - 1f)
            val bg = rgb((199 - 133 * t).toInt(), (251 - 129 * t).toInt(), (51 - 33 * t).toInt())
            val dx = x - 50; val dy = y - 42
            val r2 = dx * dx + dy * dy
            when {
                r2 < 14 * 14 -> rgb(255, 175, 20)
                r2 < 28 * 28 -> -1
                else -> bg
            }
        }
        val mask = requireNotNull(GlassMask.analyze(pixels, n))
        assertEquals(ArtworkKind.FULL_BLEED, mask.kind)
    }

    @Test fun darkMapNeutralRoadsStayDarkerThanGrayFields() {
        val n = 100
        val pixels = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            if (x in 48..52 || y in 48..52) -1 else rgb(235, 242, 242)
        }
        val out = Exposure.forDarkMapBackground(pixels, n)
        val grayField = out[25 * n + 25]
        val whiteRoad = out[50 * n + 50]
        org.junit.Assert.assertTrue("gray=${grayField.toUInt().toString(16)} road=${whiteRoad.toUInt().toString(16)}",
            whiteRoad.y() + 12 < grayField.y())
        org.junit.Assert.assertTrue("gray field Y=${grayField.y()}", grayField.y() < 100)
    }

    @Test fun mapScenePreservesVividFacetContrast() {
        val n = 100
        val pixels = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            when {
                x in 30..49 && y in 35..75 -> rgb(25, 55, 190)
                x in 50..75 && y in 35..75 -> rgb(60, 150, 255)
                x < n / 2 && y < n / 2 -> rgb(190, 240, 180)
                x >= n / 2 && y < n / 2 -> rgb(230, 240, 240)
                x < n / 2 -> rgb(245, 245, 245)
                else -> rgb(160, 230, 240)
            }
        }
        val mask = mapScene(pixels, n)
        val out = GlassTile.render(mask, GlassMode.LIGHT, n, n)
        val genericOut = GlassTile.render(mask.copy(lightField = false), GlassMode.LIGHT, n, n)
        val opaqueOut = GlassTile.render(mask, GlassMode.COLOR_DARK, n, n)
        val darkFacet = out[55 * n + 40]
        val brightFacet = out[55 * n + 65]
        val genericBrightFacet = genericOut[55 * n + 65]
        val mapBackground = out[25 * n + 25]
        org.junit.Assert.assertTrue("dark facet alpha=${darkFacet ushr 24}, bright facet alpha=${brightFacet ushr 24}",
            (darkFacet ushr 24) + 40 < (brightFacet ushr 24))
        org.junit.Assert.assertTrue("hybrid alpha=${brightFacet ushr 24}, generic alpha=${genericBrightFacet ushr 24}",
            (brightFacet ushr 24) > (genericBrightFacet ushr 24) + 20)
        org.junit.Assert.assertTrue("map background alpha=${mapBackground ushr 24}",
            (mapBackground ushr 24) < 120)
        org.junit.Assert.assertTrue("opaque marker should be lifted above the source blue",
            opaqueOut[55 * n + 65].y() > pixels[55 * n + 65].y() + 15)
    }

    @Test fun mapSceneRulesGeneralizeAcrossMarkerHues() {
        val n = 100
        val markers = listOf(
            rgb(25, 55, 190) to rgb(60, 150, 255),
            rgb(25, 190, 55) to rgb(60, 255, 150),
            rgb(190, 25, 55) to rgb(255, 150, 60),
        )
        for ((darkMarker, brightMarker) in markers) {
            val pixels = IntArray(n * n) { i ->
                val x = i % n; val y = i / n
                when {
                    x in 30..49 && y in 35..75 -> darkMarker
                    x in 50..75 && y in 35..75 -> brightMarker
                    x < n / 2 && y < n / 2 -> rgb(190, 240, 180)
                    x >= n / 2 && y < n / 2 -> rgb(230, 240, 240)
                    x < n / 2 -> rgb(245, 245, 245)
                    else -> rgb(160, 230, 240)
                }
            }
            val mask = mapScene(pixels, n)
            for (mode in listOf(GlassMode.LIGHT, GlassMode.DARK)) {
                val out = GlassTile.render(mask, mode, n, n)
                val darkFacet = out[55 * n + 40] ushr 24
                val brightFacet = out[55 * n + 65] ushr 24
                val background = out[25 * n + 25] ushr 24
                org.junit.Assert.assertTrue("mode=$mode dark=$darkFacet bright=$brightFacet",
                    darkFacet + 40 < brightFacet)
                val backgroundLimit = if (mode == GlassMode.LIGHT) 120 else 170
                org.junit.Assert.assertTrue("mode=$mode background=$background", background < backgroundLimit)
            }
            val opaque = GlassTile.render(mask, GlassMode.COLOR_DARK, n, n)
            val renderedMarker = opaque[55 * n + 65]
            org.junit.Assert.assertTrue("marker=${renderedMarker.toUInt().toString(16)}",
                minOf(renderedMarker.r(), renderedMarker.g(), renderedMarker.b()) >
                    minOf(brightMarker.r(), brightMarker.g(), brightMarker.b()) + 15)
        }
    }

    @Test fun appleMapMarkerKeepsWhiteDetailAndRoadsVisible() {
        val n = 100
        val pixels = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            val dx = x - 50; val dy = y - 50
            when {
                x in 49..50 && y in 35..60 -> -1
                dx * dx + dy * dy < 22 * 22 -> rgb(0, 130, 245)
                x in 8..11 -> -1
                x < n / 2 && y < n / 2 -> rgb(190, 240, 180)
                x >= n / 2 && y < n / 2 -> rgb(230, 240, 240)
                x < n / 2 -> rgb(245, 245, 245)
                else -> rgb(160, 230, 240)
            }
        }
        val out = GlassTile.render(mapScene(pixels, n), GlassMode.DARK, n, n)
        val opaqueOut = GlassTile.render(mapScene(pixels, n), GlassMode.COLOR_DARK, n, n)
        val whiteDetail = out[50 * n + 50]
        val blueMarker = out[50 * n + 40]
        val whiteRoad = out[80 * n + 10]
        val opaqueDetail = opaqueOut[50 * n + 50]
        val opaqueRoad = opaqueOut[80 * n + 10]
        org.junit.Assert.assertTrue("detail alpha=${whiteDetail ushr 24}, marker alpha=${blueMarker ushr 24}",
            (whiteDetail ushr 24) > (blueMarker ushr 24) + 10)
        org.junit.Assert.assertTrue("road alpha=${whiteRoad ushr 24}, marker alpha=${blueMarker ushr 24}",
            (whiteRoad ushr 24) > (blueMarker ushr 24) + 10)
        org.junit.Assert.assertTrue("detail alpha=${whiteDetail ushr 24}, road alpha=${whiteRoad ushr 24}",
            kotlin.math.abs((whiteDetail ushr 24) - (whiteRoad ushr 24)) < 25)
        org.junit.Assert.assertTrue("opaque detail Y=${opaqueDetail.y()}", opaqueDetail.y() > 180)
        org.junit.Assert.assertTrue("opaque road Y=${opaqueRoad.y()}", opaqueRoad.y() < 120)
        org.junit.Assert.assertTrue("opaque detail Y=${opaqueDetail.y()}, road Y=${opaqueRoad.y()}",
            opaqueDetail.y() > opaqueRoad.y() + 80)
    }

    private fun mapScene(pixels: IntArray, n: Int) = GlassMask(
        n, pixels, IntArray(n * n) { 255 }, pixels,
        coloredField = false, darkField = false, multicolor = true,
        retainField = false, invertDark = false, toneScale = 1f,
        continuousTone = true, fullBleed = true, sparseSource = false, lightField = true,
    )
}
