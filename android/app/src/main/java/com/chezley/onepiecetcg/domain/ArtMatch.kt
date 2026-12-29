package com.chezley.onepiecetcg.domain

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

// Picks the art (printing) of a scanned card by comparing the camera picture with
// each printing's art. Same logic as web/src/lib/artMatch.ts on the web and
// OnePieceTCG/OnePieceTCG/Catalog/ArtMatch.swift on iOS: change them together, and
// keep ArtMatchTest.kt, artMatch.test.ts and ArtMatchTests.swift on the same cases.
//
// Once the scanner has read a card number (CardScan.kt), only that card's
// printings are candidates. Images are compared by their outlines: each becomes a
// 32 × 44 grid of how much lighter or darker every cell is than the cells around
// it. Brightness and colour drop out, so shadows, a light stripe, or a coloured
// box around the card matter little. The camera picture is cropped to
// the on-screen card guide, tried at a few sizes and many positions (the card is
// rarely exactly in the guide; in a slab it is smaller and lower), and the
// closest printing wins — but only when it is clearly closer than any other art.
// Otherwise the scanner asks. Reprints usually share an art: printings whose
// arts are nearly identical count as one, and the first of them is picked.

object ArtMatch {
    /** The card guide drawn on the camera view: inset from the view's edges by these fractions. */
    const val GUIDE_INSET_X = 0.12
    const val GUIDE_INSET_Y = 0.1

    /** Pick only when the best art is at most this far … */
    const val MAX_DISTANCE = 0.8
    /** … and at least this much closer than the next different art. */
    const val MIN_MARGIN = 0.08
    /** Printings whose arts are this close are the same art (a reprint). */
    const val SAME_ART = 0.25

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

    /** Sums of red, green and blue over everything above and left of each pixel ((width + 1) × (height + 1) × 3), so the mean of any rectangle is quick to get. */
    private class Sums(val width: Int, val height: Int, val data: DoubleArray)

    /** Averages a rectangle of the pixels down to [w] × [h] and sums it up. */
    private fun resample(px: Pixels, r: Rect, w: Int, h: Int): Sums {
        val row = (w + 1) * 3
        val data = DoubleArray(row * (h + 1))
        for (oy in 0 until h) {
            val y0 = max(0, floor(r.y + r.height * oy / h).toInt())
            val y1 = min(px.height, max(y0 + 1, ceil(r.y + r.height * (oy + 1) / h).toInt()))
            for (ox in 0 until w) {
                val x0 = max(0, floor(r.x + r.width * ox / w).toInt())
                val x1 = min(px.width, max(x0 + 1, ceil(r.x + r.width * (ox + 1) / w).toInt()))
                var red = 0
                var green = 0
                var blue = 0
                for (y in y0 until y1) {
                    for (x in x0 until x1) {
                        val p = px.argb[y * px.width + x]
                        red += (p shr 16) and 0xFF
                        green += (p shr 8) and 0xFF
                        blue += p and 0xFF
                    }
                }
                val n = max(1, max(0, y1 - y0) * max(0, x1 - x0)).toDouble()
                val o = (oy + 1) * row + (ox + 1) * 3
                data[o] = red / n + data[o - 3] + data[o - row] - data[o - row - 3]
                data[o + 1] = green / n + data[o - 2] + data[o - row + 1] - data[o - row - 2]
                data[o + 2] = blue / n + data[o - 1] + data[o - row + 2] - data[o - row - 1]
            }
        }
        return Sums(w, h, data)
    }

    /** Average red, green and blue of each cell of a [cols] × [rows] grid over a crop, cell after cell. */
    private fun cells(sums: Sums, cx: Double, cy: Double, cw: Double, ch: Double, cols: Int, rows: Int): DoubleArray {
        val data = sums.data
        val row = (sums.width + 1) * 3
        val stride = (cols + 1) * 3
        // The sums at the grid's corners, between pixels in proportion.
        val corners = DoubleArray(stride * (rows + 1))
        var k = 0
        for (gy in 0..rows) {
            val y = min(sums.height.toDouble(), max(0.0, cy + ch * gy / rows))
            val y0 = min(sums.height - 1, y.toInt())
            val fy = y - y0
            for (gx in 0..cols) {
                val x = min(sums.width.toDouble(), max(0.0, cx + cw * gx / cols))
                val x0 = min(sums.width - 1, x.toInt())
                val fx = x - x0
                for (c in 0 until 3) {
                    val o = y0 * row + x0 * 3 + c
                    corners[k++] = (data[o] * (1 - fx) + data[o + 3] * fx) * (1 - fy) +
                        (data[o + row] * (1 - fx) + data[o + row + 3] * fx) * fy
                }
            }
        }
        val area = cw / cols * ch / rows
        val out = DoubleArray(cols * rows * 3)
        for (gy in 0 until rows) for (gx in 0 until cols) for (c in 0 until 3) {
            val o = gy * stride + gx * 3 + c
            out[(gy * cols + gx) * 3 + c] = (corners[o] + corners[o + stride + 3] - corners[o + 3] - corners[o + stride]) / area
        }
        return out
    }

    /** Cells around a cell it is compared with, each way. */
    private const val AROUND = 3

    /** Added to the spread around a cell, so the noise of plain parts stays small. */
    private const val PLAIN = 4.0

    /** How much lighter or darker each cell is than those around it, without the outer [border] cells; mean 0, spread 1. */
    private fun outlines(rgb: DoubleArray, cols: Int, rows: Int, border: Int): DoubleArray {
        val w = cols + 1
        val sum = DoubleArray(w * (rows + 1))
        val squares = DoubleArray(w * (rows + 1))
        val grey = DoubleArray(cols * rows)
        for (y in 0 until rows) for (x in 0 until cols) {
            val i = y * cols + x
            val v = (rgb[i * 3] + rgb[i * 3 + 1] + rgb[i * 3 + 2]) / 3
            grey[i] = v
            val o = (y + 1) * w + x + 1
            sum[o] = v + sum[o - 1] + sum[o - w] - sum[o - w - 1]
            squares[o] = v * v + squares[o - 1] + squares[o - w] - squares[o - w - 1]
        }
        val out = DoubleArray((cols - 2 * border) * (rows - 2 * border))
        var k = 0
        for (y in border until rows - border) {
            val y0 = max(0, y - AROUND)
            val y1 = min(rows, y + AROUND + 1)
            for (x in border until cols - border) {
                val x0 = max(0, x - AROUND)
                val x1 = min(cols, x + AROUND + 1)
                val n = ((y1 - y0) * (x1 - x0)).toDouble()
                val mean = (sum[y1 * w + x1] - sum[y0 * w + x1] - sum[y1 * w + x0] + sum[y0 * w + x0]) / n
                val square = (squares[y1 * w + x1] - squares[y0 * w + x1] - squares[y1 * w + x0] + squares[y0 * w + x0]) / n
                out[k++] = (grey[y * cols + x] - mean) / (sqrt(max(0.0, square - mean * mean)) + PLAIN)
            }
        }
        return normalized(out)
    }

    /** Mean 0, spread 1; a plain picture (no spread but rounding) stays flat. */
    private fun normalized(values: DoubleArray): DoubleArray {
        val mean = values.sum() / values.size
        val sd = sqrt(values.sumOf { (it - mean) * (it - mean) } / values.size)
        return DoubleArray(values.size) { if (sd < 1e-6) 0.0 else (values[it] - mean) / sd }
    }

    /** The guide or art is first averaged down to this size (about the card's 63:88 shape). */
    private const val WORK_W = 96
    private const val WORK_H = 132
    private const val COLS = 32
    private const val ROWS = 44

    /** The card's edge and what's around it don't count. */
    private const val BORDER = 3

    private fun artCrop(work: Sums, x: Double, y: Double, w: Double, h: Double): DoubleArray =
        outlines(cells(work, x, y, w, h, COLS, ROWS), COLS, ROWS, BORDER)

    /** The descriptor of a whole image (a printing's art), or of [rect] of it. */
    fun artDescriptor(px: Pixels, rect: Rect = Rect(0.0, 0.0, px.width.toDouble(), px.height.toDouble())): DoubleArray =
        artCrop(resample(px, rect, WORK_W, WORK_H), 0.0, 0.0, WORK_W.toDouble(), WORK_H.toDouble())

    /** Sizes of the crops tried inside the guide, and the part of the leftover room they are tried over (0 = left/top, 1 = right/bottom). */
    private class Crops(val sizes: List<Double>, val x: Pair<Double, Double>, val y: Pair<Double, Double>)

    private val RAW_CROPS = Crops(listOf(1.0, 0.94, 0.88, 0.82, 0.76), 0.0 to 1.0, 0.0 to 1.0)

    // In a slab the card is about two thirds of the guide's width, below the label.
    private val SLAB_CROPS = Crops(listOf(0.78, 0.72, 0.66, 0.6), 0.25 to 0.75, 0.5 to 1.0)

    /** Crops of one size are about this far apart, as a part of the guide. */
    private const val CROP_STEP = 0.03

    /** Descriptors of the crops of the guide [rect] to compare (raw card, or card in a slab). */
    fun scanDescriptors(px: Pixels, rect: Rect, slab: Boolean = false): List<DoubleArray> {
        val work = resample(px, rect, WORK_W, WORK_H)
        val crops = if (slab) SLAB_CROPS else RAW_CROPS
        val out = mutableListOf<DoubleArray>()
        for (s in crops.sizes) {
            val steps = ((1 - s) * (crops.x.second - crops.x.first) / CROP_STEP).roundToInt()
            fun at(range: Pair<Double, Double>, i: Int): Double =
                (1 - s) * (if (steps == 0) (range.first + range.second) / 2 else range.first + (range.second - range.first) * i / steps)
            for (iy in 0..steps) for (ix in 0..steps) {
                out += artCrop(work, WORK_W * at(crops.x, ix), WORK_H * at(crops.y, iy), WORK_W * s, WORK_H * s)
            }
        }
        return out
    }

    /** How different two descriptors are: 0 for the same picture, about 1 for unrelated ones. */
    fun descriptorDistance(a: DoubleArray, b: DoubleArray): Double {
        var sum = 0.0
        for (i in a.indices) sum += a[i] * b[i]
        return 1 - sum / a.size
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

    private const val GRID_W = 8
    private const val GRID_H = 11

    /** Added to each colour before taking shares: keeps the noise of nearly black cells small. */
    private const val DARK = 8.0

    /** The shares of red and blue in the light of each cell of a coarse grid over a crop. */
    private fun colours(work: Sums, x: Double, y: Double, w: Double, h: Double): DoubleArray {
        val rgb = cells(work, x, y, w, h, GRID_W, GRID_H)
        fun light(i: Int) = rgb[i * 3] + rgb[i * 3 + 1] + rgb[i * 3 + 2] + 3 * DARK
        val reds = DoubleArray(GRID_W * GRID_H) { (rgb[it * 3] + DARK) / light(it) }
        val blues = DoubleArray(GRID_W * GRID_H) { (rgb[it * 3 + 2] + DARK) / light(it) }
        return normalized(reds) + normalized(blues)
    }

    /**
     * A picture of the guide for [CopyWatch]. [rest]: the outlines of the whole guide, which show whether
     * anything moved, even slightly. [middle], [crops]: the coarse colours of its middle, and of crops
     * around it that allow for a small move.
     */
    class WatchView(val rest: DoubleArray, val middle: DoubleArray, val crops: List<DoubleArray>)

    private const val WATCH_W = 48
    private const val WATCH_H = 66
    private val WATCH_SIZES = listOf(0.64, 0.7, 0.76)
    private val WATCH_POSITIONS = listOf(0.0, 0.25, 0.5, 0.75, 1.0)

    /** The guide [rect] of a camera picture, for [CopyWatch]. */
    fun watchView(px: Pixels, rect: Rect): WatchView {
        val work = resample(px, rect, WATCH_W, WATCH_H)
        fun crop(s: Double, fx: Double, fy: Double) =
            colours(work, WATCH_W * (1 - s) * fx, WATCH_H * (1 - s) * fy, WATCH_W * s, WATCH_H * s)
        return WatchView(
            rest = outlines(cells(work, 0.0, 0.0, WATCH_W.toDouble(), WATCH_H.toDouble(), WATCH_W, WATCH_H), WATCH_W, WATCH_H, 0),
            middle = crop(0.7, 0.5, 0.5),
            crops = WATCH_SIZES.flatMap { s -> WATCH_POSITIONS.flatMap { fy -> WATCH_POSITIONS.map { fx -> crop(s, fx, fy) } } },
        )
    }

    /** How different a picture is from an earlier one, allowing for a small move: 0 the same, about 2 unrelated. */
    fun watchDistance(earlier: WatchView, now: WatchView): Double = now.crops.minOf { crop ->
        var sum = 0.0
        for (i in crop.indices) sum += (earlier.middle[i] - crop[i]) * (earlier.middle[i] - crop[i])
        sum / crop.size
    }
}

/**
 * Notices the next copy of a card put on top of (or in place of) the last one.
 * Its number never leaves the view for long, but the picture tells. [see] gets a
 * picture about every 0.05 s, more often than text can be read.
 *
 * With the phone on a stand every card comes to rest, never exactly where the
 * last one did: the picture changed a lot and what rests there now lies differently.
 * A phone held by hand never rests: there the card is covered, then the same
 * picture is back.
 */
class CopyWatch {
    /** COPY: another copy of the card has come. OTHER: something has that looks different. MOVED: what lay there was nudged. */
    enum class Event { COPY, OTHER, MOVED }

    private var card: ArtMatch.WatchView? = null
    private var last: ArtMatch.WatchView? = null
    private var away = false
    private var streak = 0
    private var still = 0

    /** What came to rest since the card counted, the latest last. */
    private var rests = listOf<ArtMatch.WatchView>()
    private var resting = 0
    private var sinceRest = 0

    /** Watches a new card, from the next still picture on. */
    fun restart() {
        card = null
        away = false
        streak = 0
        still = 0
        rests = emptyList()
        resting = 0
        sinceRest = 0
    }

    /** What rests there now was read as the same card. */
    fun accept() {
        card = rests.lastOrNull() ?: card
    }

    /** Whether what lies there came to rest and nothing happened since: nothing new can be in the picture. */
    val unchanged: Boolean get() = rests.isNotEmpty() && sinceRest < REST_GAP && !away

    /** The next picture; what has come since the one before, if anything. */
    fun see(now: ArtMatch.WatchView): Event? {
        val previous = last
        last = now
        if (previous == null) return null
        resting = if (ArtMatch.descriptorDistance(previous.rest, now.rest) <= REST_SAME) resting + 1 else 0
        if (resting >= REST_COUNT) return rested(now)
        if (rests.isNotEmpty()) {
            if (++sinceRest < REST_LOST) {
                val watched = card
                if (!away && watched != null && ArtMatch.watchDistance(watched, now) > AWAY) away = true
                return null
            }
            rests = emptyList()
        }
        return if (held(now, ArtMatch.watchDistance(previous, now) <= STILL)) Event.COPY else null
    }

    /** Something lies still. */
    private fun rested(now: ArtMatch.WatchView): Event? {
        sinceRest = 0
        val first = rests.isEmpty()
        // Without anything over it, a small change is only a flicker of the light or the focus.
        val same = if (away) REST_SAME else REST_FLICKER
        val known = rests.indexOfLast { ArtMatch.descriptorDistance(it.rest, now.rest) <= same }
        val came = away && known < 0
        away = false
        streak = 0
        still = 0
        if (known >= 0) {
            // Nothing new, or the top card was taken off again. Follow slow changes of the light.
            rests = rests.take(known) + now
            return null
        }
        val watched = card ?: now
        card = watched
        // Moved without anything coming over it: the phone or the card was nudged.
        rests = if (came || first) (rests + now).takeLast(RESTS) else listOf(now)
        if (!came) return if (first) null else Event.MOVED
        if (ArtMatch.watchDistance(watched, now) > COPY) return Event.OTHER
        card = now
        return Event.COPY
    }

    /** The phone is held by hand; true when another copy has come. */
    private fun held(now: ArtMatch.WatchView, isStill: Boolean): Boolean {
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
        const val AWAY = 0.55
        /** So different that one picture is enough when the phone is held by hand. */
        const val GONE = 1.0
        /** A picture at most this far shows the card again. */
        const val BACK = 0.42
        /** Two pictures in a row at most this far apart: nothing moves much. */
        const val STILL = 0.15
        /** Pictures (one per 0.05 s or so) in a row that decide the card went, or came back. */
        const val COUNT = 2
        /** Still pictures of something else until that becomes the picture to watch. */
        const val RESTART = 15
        /**
         * Outlines at most this far apart: nothing moved at all. On real footage a card
         * lying still gives 0.01, also after a hand's shadow; another copy dropped on it 0.10 or more.
         */
        const val REST_SAME = 0.03
        /** The same while nothing came over it. */
        const val REST_FLICKER = 0.08
        /** Pictures in a row without any move: what lies there has come to rest. */
        const val REST_COUNT = 3
        /** Pictures a flicker may last. */
        const val REST_GAP = 10
        /** Pictures without a rest until the phone counts as held by hand. */
        const val REST_LOST = 100
        /** Something that came to rest at most this far from the card's picture is another copy; anything else must be read first. */
        const val COPY = 0.5
        /** Resting pictures remembered: taking the top card off the pile shows the one before. */
        const val RESTS = 4
    }
}
