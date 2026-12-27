package com.chezley.onepiecetcg.domain

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

// Picks the art (printing) of a scanned card by comparing the camera picture with
// each printing's art. Same logic as web/src/lib/artMatch.ts on the web and
// OnePieceTCG/OnePieceTCG/Catalog/ArtMatch.swift on iOS: change them together, and
// keep ArtMatchTest.kt, artMatch.test.ts and ArtMatchTests.swift on the same cases.
//
// Once the scanner has read a card number (CardScan.kt), only that card's
// printings are candidates, so a coarse comparison is enough: each image becomes
// an 8 × 11 grid of average colours, each channel normalised (mean 0, spread 1)
// so lighting and white balance matter little. The camera picture is cropped to
// the on-screen card guide, tried at a few sizes and positions (the card is
// rarely exactly in the guide; in a slab it is smaller and lower), and the
// closest printing wins — but only when it is clearly closer than any other art.
// Otherwise the scanner asks. Reprints usually share an art: printings whose
// arts are nearly identical count as one, and the first of them is picked.

object ArtMatch {
    const val GRID_W = 8
    const val GRID_H = 11
    /** The guide or art is first averaged down to this size (about the card's 63:88 shape). */
    private const val WORK_W = 48
    private const val WORK_H = 66

    /** Added to each colour before taking shares. */
    private const val DARK = 8.0

    /** The card guide drawn on the camera view: inset from the view's edges by these fractions. */
    const val GUIDE_INSET_X = 0.12
    const val GUIDE_INSET_Y = 0.1

    /** Pick only when the best art is at most this far … */
    const val MAX_DISTANCE = 0.65
    /** … and at least this much closer than the next different art. */
    const val MIN_MARGIN = 0.15
    /** Printings whose arts are this close are the same art (a reprint). */
    const val SAME_ART = 0.12

    data class Rect(val x: Double, val y: Double, val width: Double, val height: Double)

    /** Pixels as packed ARGB ints (as `Bitmap.getPixels` gives them), row by row. */
    class Pixels(val argb: IntArray, val width: Int, val height: Int)

    data class Reference(val printing: String, val descriptor: DoubleArray?)

    /** [printing] is null when nothing could be compared; [confident] says it's safe to add without asking. */
    data class Pick(val printing: String?, val confident: Boolean)

    /**
     * The guide's rectangle in camera-frame pixels. The frame fills a view of
     * [viewW] × [viewH] scaled to cover it (centred, the overflow cut off); the
     * guide is inset from the view's edges.
     */
    fun guideRect(frameW: Double, frameH: Double, viewW: Double, viewH: Double): Rect {
        val scale = max(viewW / frameW, viewH / frameH)
        val offX = (frameW * scale - viewW) / 2
        val offY = (frameH * scale - viewH) / 2
        return Rect(
            x = (viewW * GUIDE_INSET_X + offX) / scale,
            y = (viewH * GUIDE_INSET_Y + offY) / scale,
            width = viewW * (1 - 2 * GUIDE_INSET_X) / scale,
            height = viewH * (1 - 2 * GUIDE_INSET_Y) / scale,
        )
    }

    /** Averages a rectangle of the pixels down to WORK_W × WORK_H RGB values. */
    private fun resample(px: Pixels, r: Rect): DoubleArray {
        val out = DoubleArray(WORK_W * WORK_H * 3)
        for (oy in 0 until WORK_H) {
            val y0 = max(0, floor(r.y + r.height * oy / WORK_H).toInt())
            val y1 = min(px.height, max(y0 + 1, ceil(r.y + r.height * (oy + 1) / WORK_H).toInt()))
            for (ox in 0 until WORK_W) {
                val x0 = max(0, floor(r.x + r.width * ox / WORK_W).toInt())
                val x1 = min(px.width, max(x0 + 1, ceil(r.x + r.width * (ox + 1) / WORK_W).toInt()))
                var red = 0.0
                var green = 0.0
                var blue = 0.0
                var n = 0
                for (y in y0 until y1) {
                    for (x in x0 until x1) {
                        val c = px.argb[y * px.width + x]
                        red += (c shr 16) and 0xFF
                        green += (c shr 8) and 0xFF
                        blue += c and 0xFF
                        n++
                    }
                }
                val o = (oy * WORK_W + ox) * 3
                if (n > 0) {
                    out[o] = red / n
                    out[o + 1] = green / n
                    out[o + 2] = blue / n
                }
            }
        }
        return out
    }

    /**
     * The grid descriptor of a crop of the working image (in working-image pixels):
     * the shares of red and blue in each cell's light. Shares, not brightness, so a
     * shadow, a bright stripe or glare on the card changes little.
     */
    private fun grid(work: DoubleArray, cx: Double, cy: Double, cw: Double, ch: Double): DoubleArray {
        val reds = DoubleArray(GRID_W * GRID_H)
        val blues = DoubleArray(GRID_W * GRID_H)
        for (gy in 0 until GRID_H) {
            val y0 = floor(cy + ch * gy / GRID_H).toInt()
            val y1 = min(WORK_H, max(y0 + 1, ceil(cy + ch * (gy + 1) / GRID_H).toInt()))
            for (gx in 0 until GRID_W) {
                val x0 = floor(cx + cw * gx / GRID_W).toInt()
                val x1 = min(WORK_W, max(x0 + 1, ceil(cx + cw * (gx + 1) / GRID_W).toInt()))
                var red = 0.0
                var green = 0.0
                var blue = 0.0
                var n = 0
                for (y in y0 until y1) {
                    for (x in x0 until x1) {
                        val o = (y * WORK_W + x) * 3
                        red += work[o]
                        green += work[o + 1]
                        blue += work[o + 2]
                        n++
                    }
                }
                n = max(1, n)
                // DARK keeps the noise of nearly black cells small.
                val light = (red + green + blue) / n + 3 * DARK
                reds[gy * GRID_W + gx] = (red / n + DARK) / light
                blues[gy * GRID_W + gx] = (blue / n + DARK) / light
            }
        }
        return normalized(reds) + normalized(blues)
    }

    /** Mean 0, spread 1; a plain picture (no spread but rounding) stays flat. */
    private fun normalized(values: DoubleArray): DoubleArray {
        val mean = values.sum() / values.size
        val sd = sqrt(values.sumOf { (it - mean) * (it - mean) } / values.size)
        return DoubleArray(values.size) { if (sd < 1e-6) 0.0 else (values[it] - mean) / sd }
    }

    /** The descriptor of a whole image (a printing's art), or of [rect] of it. */
    fun artDescriptor(px: Pixels, rect: Rect = Rect(0.0, 0.0, px.width.toDouble(), px.height.toDouble())): DoubleArray =
        grid(resample(px, rect), 0.0, 0.0, WORK_W.toDouble(), WORK_H.toDouble())

    // Crops tried inside the guide: size, x positions, y positions (positions as a
    // fraction of the leftover room: 0 = left/top, 1 = right/bottom).
    private class Crops(val size: Double, val xs: List<Double>, val ys: List<Double>)

    private val RAW_CROPS = listOf(
        Crops(1.0, listOf(0.5), listOf(0.5)),
        Crops(0.92, listOf(0.0, 0.5, 1.0), listOf(0.0, 0.5, 1.0)),
        Crops(0.84, listOf(0.0, 0.25, 0.5, 0.75, 1.0), listOf(0.0, 0.25, 0.5, 0.75, 1.0)),
        Crops(0.78, listOf(0.0, 0.25, 0.5, 0.75, 1.0), listOf(0.0, 0.25, 0.5, 0.75, 1.0)),
    )
    // In a slab the card is about two thirds of the guide's width, below the label.
    private val SLAB_CROPS = listOf(0.76, 0.72, 0.68, 0.64, 0.6).map { Crops(it, listOf(0.25, 0.5, 0.75), listOf(0.5, 0.75, 1.0)) }

    /** Descriptors of the crops of the guide [rect] to compare (raw card, or card in a slab). */
    fun scanDescriptors(px: Pixels, rect: Rect, slab: Boolean = false): List<DoubleArray> {
        val work = resample(px, rect)
        val out = mutableListOf<DoubleArray>()
        for (crop in if (slab) SLAB_CROPS else RAW_CROPS) {
            val cw = WORK_W * crop.size
            val ch = WORK_H * crop.size
            for (fy in crop.ys) for (fx in crop.xs) out += grid(work, (WORK_W - cw) * fx, (WORK_H - ch) * fy, cw, ch)
        }
        return out
    }

    /** Mean squared difference of two descriptors: 0 for the same picture, about 2 for unrelated ones. */
    fun descriptorDistance(a: DoubleArray, b: DoubleArray): Double {
        var sum = 0.0
        for (i in a.indices) sum += (a[i] - b[i]) * (a[i] - b[i])
        return sum / a.size
    }

    /**
     * Picks the printing whose art the scan shows. [references] are the card's
     * printings in printing order (standard art first). Confident only when every
     * art could be compared, the best is close enough and clearly closer than any
     * other art. When it isn't clearly closer than the standard art, the standard
     * art is the guess. A card with one printing needs no picture at all.
     */
    fun pickArt(references: List<Reference>, scans: List<DoubleArray>): Pick {
        if (references.size == 1) return Pick(references[0].printing, true)
        val known = references.filter { it.descriptor != null }
        if (known.isEmpty() || scans.isEmpty()) return Pick(null, false)
        val scored = known.map { r -> r to scans.minOf { descriptorDistance(it, r.descriptor!!) } }
        val best = scored.minBy { it.second }
        fun sameArt(r: Reference) = descriptorDistance(r.descriptor!!, best.first.descriptor!!) <= SAME_ART
        // The first printing (in order) with the best art: the standard art over its reprints.
        val closest = known.first { sameArt(it) }.printing
        val second = scored.filter { !sameArt(it.first) }.minOfOrNull { it.second } ?: Double.POSITIVE_INFINITY
        val confident = known.size == references.size && best.second <= MAX_DISTANCE && second - best.second >= MIN_MARGIN
        val (standard, standardDistance) = scored[0]
        val isStandard = !confident && standard.printing == references[0].printing && standardDistance - best.second < MIN_MARGIN
        return Pick(if (isStandard) standard.printing else closest, confident)
    }

    // --- Another copy of the same card (CopyWatch)

    /** A picture of the guide for [CopyWatch]: its middle, and crops around it that allow for a small move. */
    class WatchView(val middle: DoubleArray, val crops: List<DoubleArray>)

    private val WATCH_SIZES = listOf(0.64, 0.7, 0.76)
    private val WATCH_POSITIONS = listOf(0.0, 0.25, 0.5, 0.75, 1.0)

    /** The guide [rect] of a camera picture, for [CopyWatch]. */
    fun watchView(px: Pixels, rect: Rect): WatchView {
        val work = resample(px, rect)
        fun crop(s: Double, fx: Double, fy: Double) =
            grid(work, WORK_W * (1 - s) * fx, WORK_H * (1 - s) * fy, WORK_W * s, WORK_H * s)
        return WatchView(
            middle = crop(0.7, 0.5, 0.5),
            crops = WATCH_SIZES.flatMap { s -> WATCH_POSITIONS.flatMap { fy -> WATCH_POSITIONS.map { fx -> crop(s, fx, fy) } } },
        )
    }

    /** How different a picture is from an earlier one, allowing for a small move. */
    fun watchDistance(earlier: WatchView, now: WatchView): Double = now.crops.minOf { descriptorDistance(earlier.middle, it) }
}

/**
 * Notices the next copy of a card put on top of (or in place of) the last one.
 * Its number never leaves the view for long, but the picture tells: the card is
 * covered, then the same picture is back and still. [see] gets a picture about
 * every 0.05 s, more often than text can be read.
 */
class CopyWatch {
    private var card: ArtMatch.WatchView? = null
    private var last: ArtMatch.WatchView? = null
    private var away = false
    private var streak = 0
    private var still = 0

    /** Watches a new card, from the next still picture on. */
    fun restart() {
        card = null
        away = false
        streak = 0
        still = 0
    }

    /** The next picture; true when another copy of the card has come. */
    fun see(now: ArtMatch.WatchView): Boolean {
        val isStill = last?.let { ArtMatch.watchDistance(it, now) <= STILL } ?: false
        last = now
        val watched = card
        if (watched == null) {
            if (isStill) card = now
            return false
        }
        val distance = ArtMatch.watchDistance(watched, now)
        if (!away) {
            streak = if (distance > AWAY) streak + 1 else 0
            if (streak >= COUNT || distance > GONE) {
                away = true
                streak = 0
                still = 0
            }
            return false
        }
        still = if (isStill) still + 1 else 0
        streak = if (isStill && distance <= BACK) streak + 1 else 0
        if (streak >= COUNT) {
            away = false
            streak = 0
            return true
        }
        // Something else stays (the card was moved, or the first picture had a hand in it): watch that.
        if (still >= RESTART) {
            restart()
            card = now
        }
        return false
    }

    private companion object {
        /** A picture further than this from the card's no longer shows it: a hand or another card is over it. */
        const val AWAY = 0.6
        /** So different that one picture is enough. */
        const val GONE = 1.0
        /** A picture at most this far shows the card again. On real footage a hand's shadow gives up to 0.51, a card dropped on top 1.2 or more. */
        const val BACK = 0.42
        /** Two pictures in a row at most this far apart: nothing moves. */
        const val STILL = 0.15
        /** Pictures (one per 0.05 s or so) in a row that decide the card went, or came back. */
        const val COUNT = 2
        /** Still pictures of something else until that becomes the picture to watch. */
        const val RESTART = 15
    }
}
