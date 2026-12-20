package io.github.suzukinatsume.monoiconglass.theme.render

import kotlin.math.pow
import kotlin.math.roundToInt

/** Linear-light exposure shared across a mark. Ignore near-transparent fringe pixels. */
internal object Exposure {
    private val linear = FloatArray(256) {
        val x = it / 255f
        if (x <= .04045f) x / 12.92f else ((x + .055f) / 1.055f).pow(2.4f)
    }

    fun luminance(pixel: Int) =
        .2126f * linear[pixel.r()] + .7152f * linear[pixel.g()] + .0722f * linear[pixel.b()]

    fun encode(value: Float): Int {
        val clamped = value.coerceIn(0f, 1f)
        val index = linear.binarySearch(clamped)
        return if (index >= 0) index else (-index - 1).coerceAtMost(255)
    }

    /** Gamut-safe, hue-preserving linear-light exposure lift. */
    fun liftPixel(c: Int, reference: Float, gain: Float): Int {
        val y = luminance(c)
        val peak = linear[maxOf(c.r(), c.g(), c.b())]
        val goal = if (y <= reference) y * gain else
            y + reference * (gain - 1f) * (1f - y) / (1f - reference)
        val scale = if (y > 0f) goal / y else 1f
        val chroma = if (peak * scale > 1f && peak > y) (1f - goal) / (peak - y) else scale
        fun channel(v: Int) = encode((goal + (linear[v] - y) * chroma).coerceIn(0f, 1f))
        return rgb(channel(c.r()), channel(c.g()), channel(c.b()))
    }

    /** Smoothly lift genuinely dark saturated pixels (dark navy, deep crimson, forest green) using relative HSV saturation so neutral blacks stay untouched. */
    private fun liftChromaticShadow(c: Int, toeStrength: Float): Int {
        val ch = c.chroma()
        val maxCh = maxOf(c.r(), c.g(), c.b())
        if (ch < 18 || maxCh < 20 || maxCh >= 205) return c
        val relSat = ch.toFloat() / maxCh
        if (relSat < .32f) return c
        val y = luminance(c)
        if (y >= .24f) return c
        val satWeight = ((relSat - .32f) / .38f).coerceIn(0f, 1f) * ((205f - maxCh) / 65f).coerceIn(0f, 1f)
        val shadow = 1f - y / .24f
        val goal = (y + toeStrength * satWeight * shadow * shadow).coerceIn(0f, 1f)
        if (goal <= y + 1e-4f) return c
        val scale = if (y > 1e-4f) goal / y else 1f
        val peak = linear[maxCh]
        val chroma = if (peak * scale > 1f && peak > y) (1f - goal) / (peak - y) else scale
        fun channel(v: Int) = encode((goal + (linear[v] - y) * chroma).coerceIn(0f, 1f))
        return rgb(channel(c.r()), channel(c.g()), channel(c.b()))
    }

    fun forGraphite(colors: IntArray, coverage: IntArray, minContrast: Float = 3.4f): IntArray {
        val bins = IntArray(512)
        var total = 0L
        var darkChromatic = 0L
        for (i in colors.indices) {
            val weight = coverage[i]
            if (weight < 32) continue
            val c = colors[i]
            val y = luminance(c)
            bins[(y * bins.lastIndex).roundToInt()] += weight
            total += weight
            val ch = c.chroma()
            val maxCh = maxOf(c.r(), c.g(), c.b())
            if (ch >= 18 && maxCh in 20..185 && ch.toFloat() / maxCh >= .35f && y < .15f) {
                darkChromatic += weight
            }
        }
        if (total == 0L) return colors
        var cumulative = 0L
        // Anchor at 75th percentile so a small white highlight does not block lifting a dark body.
        val anchor = bins.indices.first { cumulative += bins[it]; cumulative * 4 >= total * 3 }
        val reference = anchor.toFloat() / bins.lastIndex
        val target = minContrast * (luminance(0x212122) + .05f) - .05f
        val needsGlobal = reference < target && reference > 0f
        val needsToe = darkChromatic * 14 >= total
        if (!needsGlobal && !needsToe) return colors
        val gain = if (needsGlobal) (target / reference).coerceAtMost(6.5f) else 1f
        val toe = if (needsToe) .095f else 0f
        return IntArray(colors.size) { i ->
            val c = colors[i]
            if (coverage[i] == 0) c else {
                val lifted = if (needsGlobal) liftPixel(c, reference, gain) else c
                if (toe > 0f) liftChromaticShadow(lifted, toe) else lifted
            }
        }
    }

    /**
     * Lift a colored backplate transferred onto a monochrome glyph in Dark mode.
     * Supports both white-on-color glyphs (preserving dark inner features like eyes/lines)
     * and black-on-color glyphs (inverting fgTone so the dark glyph inherits full brand color).
     */
    fun forColoredBackplate(
        field: IntArray, color: IntArray, coverage: IntArray, size: Int, darkGlyph: Boolean = false,
    ): IntArray {
        val transferred = IntArray(field.size)
        for (i in field.indices) {
            if (coverage[i] == 0) {
                transferred[i] = field[i]
                continue
            }
            val base = field[i]
            val c = color[i]
            val t = ((i / size) + .5f) / size
            val rawTone = if (darkGlyph) (1f - c.y() / 255f) else (c.y() / 255f)
            val fgTone = rawTone.coerceIn(0f, 1f).pow(1.25f)
            val shade = (1.02f - .10f * t * t) * (.14f + .88f * fgTone)
            val rLin = (linear[base.r()] * shade).coerceIn(0f, 1f)
            val gLin = (linear[base.g()] * shade).coerceIn(0f, 1f)
            val bLin = (linear[base.b()] * shade).coerceIn(0f, 1f)
            // Compute pastel lift smoothly from base color (before vertical shade) so saturated
            // low-luminance hues (pure red, deep blue) stay vibrant without any top/bottom hue cliff.
            val basePeak = linear[maxOf(base.r(), base.g(), base.b())]
            val baseL = luminance(base)
            val peakW = ((basePeak - .52f) / .34f).coerceIn(0f, 1f)
            val lumW = ((.30f - baseL) / .30f).coerceIn(0f, 1f)
            val lift = (peakW * lumW * .32f * fgTone).coerceIn(0f, .22f)
            transferred[i] = rgb(
                encode((rLin + (1f - rLin) * lift).coerceIn(0f, 1f)),
                encode((gLin + (1f - gLin) * lift).coerceIn(0f, 1f)),
                encode((bLin + (1f - bLin) * lift).coerceIn(0f, 1f)),
            )
        }
        return forGraphite(transferred, coverage, minContrast = 4.0f)
    }

    /**
     * When a colored backplate carries a flat pure-white primary glyph plus small colored accents
     * (e.g. promo badge, corner fold, dot), tint only standalone white glyph components standing
     * on the removed backplate. White containers holding colored text/logos (e.g. bottom white pill)
     * or white outlines bordering a colored drop shadow stay white so figure-ground contrast is never lost.
     */
    fun tintFlatWhiteFromField(color: IntArray, field: IntArray, coverage: IntArray, size: Int): IntArray {
        val brand = forColoredBackplate(field, IntArray(color.size) { -1 }, coverage, size, darkGlyph = false)
        val n = size
        val area = color.size
        val coreWhite = BooleanArray(area) { i ->
            coverage[i] >= 100 && color[i].y() > 200 && color[i].chroma() < 46
        }
        val tintMask = BooleanArray(area)
        val shelfMask = BooleanArray(area)
        val visited = BooleanArray(area)
        val comp = IntArray(area)
        val dx4 = intArrayOf(-1, 1, 0, 0)
        val dy4 = intArrayOf(0, 0, -1, 1)
        for (start in 0 until area) {
            if (!coreWhite[start] || visited[start]) continue
            var head = 0; var tail = 0
            visited[start] = true
            comp[tail++] = start
            var bgBorder = 0
            var chromBorder = 0
            var totalBorder = 0
            while (head < tail) {
                val u = comp[head++]
                val x = u % n; val y = u / n
                for (d in 0 until 4) {
                    val nx = x + dx4[d]; val ny = y + dy4[d]
                    if (nx !in 0 until n || ny !in 0 until n) continue
                    val v = ny * n + nx
                    if (coreWhite[v]) {
                        if (!visited[v]) {
                            visited[v] = true
                            comp[tail++] = v
                        }
                    } else {
                        totalBorder++
                        if (coverage[v] < 100) {
                            bgBorder++
                        } else {
                            fun isAaRamp(idx: Int): Boolean {
                                val ci = color[idx]; val fi = field[idx]
                                return GlassMask.offBackplateRamp(ci, fi) < 32f && ci.y() > fi.y() + 15
                            }
                            fun isConflictingFg(idx: Int): Boolean {
                                if (coverage[idx] < 140 || isAaRamp(idx)) return false
                                val ci = color[idx]; val bi = brand[idx]
                                if (ci.chroma() <= 45) return false
                                val distBrand = maxOf(
                                    kotlin.math.abs(ci.r() - bi.r()),
                                    kotlin.math.abs(ci.g() - bi.g()),
                                    kotlin.math.abs(ci.b() - bi.b()),
                                )
                                return distBrand < 85
                            }
                            // Walk up to 3px outward past anti-aliased ramp pixels to see what really borders this component.
                            var seenBg = false
                            var seenConflict = false
                            for (step in 1..3) {
                                val sx = (x + dx4[d] * step).coerceIn(0, n - 1)
                                val sy = (y + dy4[d] * step).coerceIn(0, n - 1)
                                val sv = sy * n + sx
                                if (coverage[sv] < 100) {
                                    seenBg = true
                                    break
                                }
                                if (isConflictingFg(sv)) {
                                    seenConflict = true
                                    break
                                }
                                if (!isAaRamp(sv)) break
                            }
                            if (seenConflict) chromBorder++
                            else if (seenBg || isAaRamp(v)) bgBorder++
                        }
                    }
                }
            }
            // Tint only standalone white glyphs sitting on removed backplate, not white pills holding colored text
            // or white outlines sitting directly on top of a colored drop shadow.
            // A wide white component enclosing printed color is a card. Measure
            // interior ink area, independent of the length of the antialiased border.
            if (tail > area / 12) {
                val left = IntArray(n) { n }
                val right = IntArray(n)
                var minX = n; var maxX = -1; var minY = n; var maxY = -1
                for (k in 0 until tail) {
                    val x = comp[k] % n
                    val y = comp[k] / n
                    left[y] = minOf(left[y], x)
                    right[y] = maxOf(right[y], x)
                    if (x < minX) minX = x; if (x > maxX) maxX = x
                    if (y < minY) minY = y; if (y > maxY) maxY = y
                }
                var ink = 0
                var spanArea = 0
                for (y in 0 until n) {
                    spanArea += maxOf(0, right[y] - left[y] + 1)
                    if (right[y] - left[y] < n / 2) continue
                    for (x in left[y]..right[y]) {
                        val i = y * n + x
                        if (coverage[i] >= 140 && (
                                (color[i].chroma() > 45 && GlassMask.offBackplateRamp(color[i], field[i]) > 45f) ||
                                (color[i].y() < 75 && color[i].chroma() < 40)
                            )) ink++
                    }
                }
                if (tail > spanArea * .55f && ink > tail / 40) {
                    // Edge-spanning bottom/top white banner shelves (e.g. wordmark or badge footer)
                    // become sleek dark frosted slate shelves in Dark mode like iOS 27 instead of
                    // glaring white slabs, while centered white bubbles/badges stay crisp white.
                    val edgeShelf = minX <= n * .14f && maxX >= n * .86f &&
                        (maxY >= n * .82f || minY <= n * .18f)
                    if (edgeShelf) {
                        for (k in 0 until tail) shelfMask[comp[k]] = true
                    }
                    continue
                }
            }
            if (totalBorder > 0 && bgBorder > totalBorder * .45f && chromBorder <= totalBorder * .05f) {
                for (k in 0 until tail) tintMask[comp[k]] = true
            }
        }
        // Dilate tintMask by 2px into on-ramp anti-aliased fringe pixels so strokes have zero pink/white halo.
        val expanded = tintMask.copyOf()
        for (pass in 0 until 2) {
            val prev = expanded.copyOf()
            for (y in 0 until n) {
                val row = y * n
                for (x in 0 until n) {
                    val i = row + x
                    if (prev[i] || coverage[i] == 0) continue
                    val near = (x > 0 && prev[i - 1]) || (x + 1 < n && prev[i + 1]) ||
                        (y > 0 && prev[i - n]) || (y + 1 < n && prev[i + n])
                    if (!near) continue
                    val c = color[i]; val base = field[i]
                    if (GlassMask.offBackplateRamp(c, base) < 32f && c.y() > 125) {
                        expanded[i] = true
                    }
                }
            }
        }
        val out = color.copyOf()
        // Expand shelfMask into adjacent pastel/on-ramp seam pixels and text anti-aliasing fringes
        // so white-to-slate conversion leaves zero bright pink/cyan seam scars or letter halos.
        val shelfExpanded = shelfMask.copyOf()
        val hasShelf = shelfMask.any { it }
        if (hasShelf) {
            // Determine whether the shelf sits along the bottom edge (trace seam upward) or top edge (trace downward),
            // and capture its vertical band so disconnected white counters inside shelf letters (e.g. 'o','d','a')
            // also become uniform dark slate instead of glaring white dots.
            var sumShelfY = 0L; var cntShelf = 0
            var shelfMinY = n; var shelfMaxY = -1
            for (i in 0 until area) if (shelfMask[i]) {
                val y = i / n
                sumShelfY += y; cntShelf++
                if (y < shelfMinY) shelfMinY = y
                if (y > shelfMaxY) shelfMaxY = y
            }
            for (y in shelfMinY..shelfMaxY) {
                val row = y * n
                for (x in 0 until n) {
                    val i = row + x
                    if (shelfMask[i] || coverage[i] < 100) continue
                    val c = color[i]
                    if (c.y() > 195 && c.chroma() < 52) {
                        shelfMask[i] = true
                        shelfExpanded[i] = true
                        tintMask[i] = false
                        expanded[i] = false
                    }
                }
            }
            val isBottomShelf = cntShelf > 0 && (sumShelfY / cntShelf) >= n / 2
            val seamDir = if (isBottomShelf) -1 else 1
            val maxSeamReach = maxOf(14, n / 6)
            val seamWave = BooleanArray(area)
            // Trace strictly toward the removed backplate from each column's outer shelf boundary:
            // any continuous non-background pixels sitting directly on the shelf's outer border
            // (stopping at the removed backplate gap) belong to the shelf's decorative seam wave,
            // never to the main glyph above/below the gap or to text printed inside the shelf.
            for (x in 0 until n) {
                var edgeY = -1
                if (isBottomShelf) {
                    for (y in 0 until n) if (shelfMask[y * n + x]) { edgeY = y; break }
                } else {
                    for (y in n - 1 downTo 0) if (shelfMask[y * n + x]) { edgeY = y; break }
                }
                if (edgeY < 0) continue
                var y = edgeY + seamDir
                var steps = 0
                while (y in 0 until n && steps < maxSeamReach) {
                    val idx = y * n + x
                    if (coverage[idx] < 100) break
                    if (tintMask[idx]) break
                    seamWave[idx] = true
                    shelfExpanded[idx] = true
                    y += seamDir
                    steps++
                }
            }
            // Also sweep 3px horizontally from seamWave into corner-curving wave tips that hug the side edges.
            for (pass in 0 until 4) {
                val prev = seamWave.copyOf()
                for (y in 0 until n) {
                    val row = y * n
                    for (x in 0 until n) {
                        val i = row + x
                        if (prev[i] || coverage[i] < 40 || tintMask[i] || shelfMask[i]) continue
                        val near = (x > 0 && prev[i - 1]) || (x + 1 < n && prev[i + 1]) ||
                            (y > 0 && prev[i - n]) || (y + 1 < n && prev[i + n])
                        if (near) {
                            seamWave[i] = true
                            shelfExpanded[i] = true
                        }
                    }
                }
            }
            // Include pixels within 2px of shelfExpanded (anti-aliased fringes around printed letters
            // and inside closed letter counters on the white shelf) for exact white-to-slate recompositing.
            val nearShelf = shelfExpanded.copyOf()
            for (pass in 0 until 2) {
                val prev = nearShelf.copyOf()
                for (y in 0 until n) {
                    val row = y * n
                    for (x in 0 until n) {
                        val i = row + x
                        if (prev[i] || coverage[i] == 0) continue
                        val near = (x > 0 && prev[i - 1]) || (x + 1 < n && prev[i + 1]) ||
                            (y > 0 && prev[i - n]) || (y + 1 < n && prev[i + n])
                        if (near) nearShelf[i] = true
                    }
                }
            }
            val slateR = 48; val slateG = 54; val slateB = 66
            val slate = rgb(slateR, slateG, slateB)
            for (i in color.indices) {
                if (coverage[i] == 0 || !nearShelf[i]) continue
                val c = color[i]
                if (seamWave[i] || (shelfExpanded[i] && c.chroma() < 55)) {
                    out[i] = slate
                } else {
                    // Exact linear white-to-slate anti-aliased recompositing:
                    // C = a*Ink + (1-a)*White -> replace White component wMin with Slate!
                    val wMin = minOf(c.r(), c.g(), c.b()) / 255f
                    if (wMin > .04f) {
                        out[i] = rgb(
                            (c.r() - wMin * (255 - slateR)).roundToInt().coerceIn(0, 255),
                            (c.g() - wMin * (255 - slateG)).roundToInt().coerceIn(0, 255),
                            (c.b() - wMin * (255 - slateB)).roundToInt().coerceIn(0, 255),
                        )
                    }
                }
            }
        }
        for (i in color.indices) {
            if (coverage[i] == 0 || (hasShelf && shelfExpanded[i])) continue
            if (!expanded[i]) continue
            val c = color[i]; val base = field[i]
            val off = GlassMask.offBackplateRamp(c, base)
            val w = if (tintMask[i]) {
                ((c.y() - 180f) / 40f).coerceIn(0f, 1f) * ((48f - c.chroma()) / 20f).coerceIn(0f, 1f)
            } else {
                ((32f - off) / 20f).coerceIn(0f, 1f) * ((c.y() - 120f) / 60f).coerceIn(0f, 1f)
            }
            if (w > 0f) out[i] = mix(c, brand[i], w)
        }
        return out
    }

    /**
     * Darken a pastel multi-region map/scene background into iOS 27's dark-map palette:
     * white roads become deep charcoal, gray fields stay slightly lighter, and pastel parks
     * and rivers deepen into rich dark green/teal hues.
     */
    fun forDarkMapBackground(colors: IntArray, size: Int): IntArray {
        val half = size * .5f
        return IntArray(colors.size) { i ->
            val c = colors[i]
            val a = c ushr 24
            if (a == 0) c else {
                val x = (i % size + .5f - half) / half
                val y = (i / size + .5f - half) / half
                val edge = maxOf(kotlin.math.abs(x), kotlin.math.abs(y)).coerceIn(0f, 1f)
                val vig = 1f - .16f * edge * edge
                val cy = c.y(); val ch = c.chroma()
                val road = ((cy - 185f) / 45f).coerceIn(0f, 1f) * ((36f - ch) / 24f).coerceIn(0f, 1f)
                // Deepen pastel colored regions (parks, water) with richer saturation and dark-mode exposure.
                val minC = minOf(c.r(), c.g(), c.b())
                val satR = ((c.r() - minC * .55f) * .48f * vig).roundToInt().coerceIn(0, 255)
                val satG = ((c.g() - minC * .55f) * .48f * vig).roundToInt().coerceIn(0, 255)
                val satB = ((c.b() - minC * .55f) * .48f * vig).roundToInt().coerceIn(0, 255)
                val darkChrom = rgb(satR, satG, satB)
                val neutralDepth = ((cy - 235f) / 20f).coerceIn(0f, 1f)
                val roadTone = mix(rgb(52, 58, 66), rgb(22, 26, 32), neutralDepth)
                val darkRoad = rgb((roadTone.r() * vig).roundToInt(), (roadTone.g() * vig).roundToInt(),
                    (roadTone.b() * vig).roundToInt())
                (a shl 24) or (mix(darkChrom, darkRoad, road) and 0xffffff)
            }
        }
    }

    internal fun mapWhiteDetails(colors: IntArray, size: Int): BooleanArray {
        val area = colors.size
        val details = BooleanArray(area)
        val visited = BooleanArray(area)
        val component = IntArray(area)
        fun isWhite(c: Int) = c ushr 24 > 128 && c.y() > 205 && c.chroma() < 42
        fun isBlueMarker(c: Int) = c.chroma() > 60 && c.b() > c.r() + 30 && c.b() > c.g() + 5
        for (start in colors.indices) {
            if (visited[start] || !isWhite(colors[start])) continue
            var head = 0
            var tail = 0
            var borderBlue = 0
            var borderTotal = 0
            visited[start] = true
            component[tail++] = start
            while (head < tail) {
                val i = component[head++]
                val x = i % size
                val y = i / size
                val neighbours = intArrayOf(
                    if (x > 0) i - 1 else -1,
                    if (x + 1 < size) i + 1 else -1,
                    if (y > 0) i - size else -1,
                    if (y + 1 < size) i + size else -1,
                )
                for (j in neighbours) {
                    if (j < 0) continue
                    val c = colors[j]
                    if (isWhite(c)) {
                        if (!visited[j]) {
                            visited[j] = true
                            component[tail++] = j
                        }
                    } else {
                        borderTotal++
                        if (isBlueMarker(c)) borderBlue++
                    }
                }
            }
            if (tail <= area / 8 && borderTotal > 0 && borderBlue * 3 >= borderTotal * 2) {
                for (k in 0 until tail) details[component[k]] = true
            }
        }
        return details
    }

    /**
     * Darken overly bright full-bleed compositions (pastel tiles, bright red/green/white cards)
     * smoothly into a rich dark-mode exposure envelope so no icon blares like a daylight square.
     */
    fun forDarkFullBleed(colors: IntArray, size: Int, mapStyle: Boolean = false): IntArray {
        if (mapStyle) {
            val darkMap = forDarkMapBackground(colors, size)
            val whiteDetails = mapWhiteDetails(colors, size)
            val preserveMarker = whiteDetails.any { it }
            return IntArray(colors.size) { i ->
                val c = colors[i]
                val a = c ushr 24
                if (a == 0) c else if (whiteDetails[i]) c else {
                    // Keep vivid foreground map markers/arrows bright while darkening pastel map regions.
                    val vivid = ((c.chroma() - 135f) / 55f).coerceIn(0f, 1f)
                    val marker = if (preserveMarker) c else mix(c, 0xffffff, .25f)
                    (a shl 24) or (mix(darkMap[i], marker, vivid) and 0xffffff)
                }
            }
        }
        var sumY = 0.0
        var cnt = 0
        for (i in colors.indices) {
            if (colors[i] ushr 24 < 128) continue
            sumY += luminance(colors[i])
            cnt++
        }
        if (cnt == 0) return colors
        val meanY = (sumY / cnt).toFloat()
        if (meanY <= .18f) return colors
        // Gently darken bright colored gradient tiles into a rich iOS 27 dark-mode exposure envelope
        // while preserving crisp white foreground glyphs/logos on top of the gradient.
        val targetMean = .21f + .10f * ((meanY - .18f) / .82f).coerceIn(0f, 1f)
        val gain = (targetMean / meanY).coerceIn(.42f, .86f)
        val half = size * .5f
        return IntArray(colors.size) { i ->
            val c = colors[i]
            val a = c ushr 24
            if (a == 0) c else {
                val x = (i % size + .5f - half) / half
                val y = (i / size + .5f - half) / half
                val edge = maxOf(kotlin.math.abs(x), kotlin.math.abs(y)).coerceIn(0f, 1f)
                val vig = 1f - .20f * edge * edge
                val whiteness = ((c.y() - 205f) / 45f).coerceIn(0f, 1f) * ((42f - c.chroma()) / 32f).coerceIn(0f, 1f)
                val baseScale = gain * vig
                val scale = baseScale + (.90f - baseScale) * whiteness * (1f - .25f * edge * edge)
                val gamma = 1.08f - .08f * whiteness
                fun ch(v: Int) = encode((linear[v].pow(gamma) * scale).coerceIn(0f, 1f))
                (a shl 24) or (rgb(ch(c.r()), ch(c.g()), ch(c.b())) and 0xffffff)
            }
        }
    }

    /**
     * Lift a 3D/shaded dark neutral object (camera lens, dark clock dial, shaded cube)
     * so its darkest faces separate cleanly from the #181819 graphite plate without
     * flattening or inverting its internal 3D tonal structure.
     */
    fun forShadedDarkNeutral(colors: IntArray, coverage: IntArray): IntArray {
        val bins = IntArray(256)
        var total = 0L
        for (i in colors.indices) {
            val weight = coverage[i]
            if (weight < 48) continue
            bins[(luminance(colors[i]) * 255f).roundToInt()] += weight
            total += weight
        }
        if (total == 0L) return colors
        var cum = 0L
        var p50 = 0
        for (b in bins.indices) {
            cum += bins[b]
            if (cum * 2 >= total) { p50 = b; break }
        }
        val medianY = p50 / 255f
        val floorTarget = if (medianY < .14f) .024f else .012f
        val gamma = if (medianY < .14f) .86f else .92f
        return IntArray(colors.size) { i ->
            val c = colors[i]
            if (coverage[i] == 0) c else {
                val y = luminance(c)
                val mappedY = (floorTarget + (1f - floorTarget) * y.pow(gamma)).coerceIn(0f, 1f)
                val scale = if (y > 1e-4f) mappedY / y else 1f
                val peak = linear[maxOf(c.r(), c.g(), c.b())]
                val chroma = if (peak * scale > 1f && peak > y) (1f - mappedY) / (peak - y) else scale
                fun ch(v: Int) = encode((mappedY + (linear[v] - y) * chroma).coerceIn(0f, 1f))
                rgb(ch(c.r()), ch(c.g()), ch(c.b()))
            }
        }
    }

    /**
     * Recover thin dark strokes/text (black or warm dark-brown ink) sitting directly against a
     * removed bright background (white, yellow, lime, light cyan). Requires background on opposite
     * sides of the stroke so thick dark regions (portrait hair, character bodies) and enclosed
     * dark eyes are never touched.
     */
    fun recoverThinDarkInk(colors: IntArray, coverage: IntArray, size: Int, field: IntArray? = null): IntArray {
        val n = size
        val area = colors.size
        val r = maxOf(5, n / 20)
        val rHalf = maxOf(2, r / 2)
        val diag = maxOf(3, (r * 0.72f).roundToInt())
        val out = colors.copyOf()
        fun isBg(x: Int, y: Int): Boolean {
            if (x !in 0 until n || y !in 0 until n) return true
            return coverage[y * n + x] < 90
        }
        fun bgDir(x: Int, y: Int, dx: Int, dy: Int): Boolean =
            isBg(x + dx, y + dy) || isBg(x + dx / 2, y + dy / 2)
        // Group connected dark ink components (including anti-aliased outer edge pixels down to cov >= 12)
        // so standalone thin dark characters invert 100% uniformly (no dark holes at stroke junctions,
        // no dark fringe around edges), while enclosed dark eyes/eyebrows/hair on colored bodies stay black.
        val isDarkPx = BooleanArray(area) { i ->
            coverage[i] >= 12 && colors[i].y() < 76 && colors[i].chroma() < 76
        }
        val visited = BooleanArray(area)
        val comp = IntArray(area)
        val dx4 = intArrayOf(-1, 1, 0, 0)
        val dy4 = intArrayOf(0, 0, -1, 1)
        for (start in 0 until area) {
            if (!isDarkPx[start] || visited[start]) continue
            var head = 0; var tail = 0
            visited[start] = true
            comp[tail++] = start
            var thinCnt = 0
            var coreCnt = 0
            var bgBorder = 0
            var totalBorder = 0
            while (head < tail) {
                val u = comp[head++]
                val x = u % n; val y = u / n
                if (coverage[u] >= 100) {
                    coreCnt++
                    val thinStroke =
                        (bgDir(x, y, -r, 0) && bgDir(x, y, r, 0)) ||
                        (bgDir(x, y, 0, -r) && bgDir(x, y, 0, r)) ||
                        (bgDir(x, y, -diag, -diag) && bgDir(x, y, diag, diag)) ||
                        (bgDir(x, y, diag, -diag) && bgDir(x, y, -diag, diag)) ||
                        (isBg(x - rHalf, y) && isBg(x + rHalf, y)) ||
                        (isBg(x, y - rHalf) && isBg(x, y + rHalf))
                    if (thinStroke) thinCnt++
                }
                for (d in 0 until 4) {
                    val nx = x + dx4[d]; val ny = y + dy4[d]
                    if (nx !in 0 until n || ny !in 0 until n) continue
                    val v = ny * n + nx
                    if (isDarkPx[v]) {
                        if (!visited[v]) {
                            visited[v] = true
                            comp[tail++] = v
                        }
                    } else {
                        totalBorder++
                        if (coverage[v] < 90) bgBorder++
                    }
                }
            }
            if (coreCnt == 0 || totalBorder == 0) continue
            val standaloneThinGlyph = bgBorder > totalBorder * .62f && thinCnt > coreCnt * .48f
            if (!standaloneThinGlyph) continue
            for (k in 0 until tail) {
                val i = comp[k]
                val t = (i / n + .5f) / n
                val neutralInk = mix(0xf5f7fa, 0xd4dae0, t * t)
                val targetInk = if (field != null && field[i].chroma() > 80) {
                    mix(neutralInk, field[i], .28f)
                } else neutralInk
                val c = colors[i]
                val w = ((78f - c.y()) / 24f).coerceIn(0f, 1f) * ((78f - c.chroma()) / 20f).coerceIn(0f, 1f)
                out[i] = mix(c, targetInk, w)
            }
        }
        return out
    }
}
