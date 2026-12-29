package com.chezley.onepiecetcg.domain

import com.chezley.onepiecetcg.domain.ArtMatch.Pick
import com.chezley.onepiecetcg.domain.ArtMatch.Pixels
import com.chezley.onepiecetcg.domain.ArtMatch.Rect
import com.chezley.onepiecetcg.domain.ArtMatch.Reference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// Same cases as web/src/lib/artMatch.test.ts and OnePieceTCGTests/ArtMatchTests.swift.
class ArtMatchTest {
    /** Test arts, 60 × 84 pixels: tiles of 6 × 6 in made-up colours. */
    private fun art(kind: Int, x: Int, y: Int): DoubleArray {
        val tile = x / 6 * 7 + y / 6 * 13
        fun shade(n: Int) = ((tile + n) * (tile + 3 * kind + n) % 11 * 23).toDouble()
        return doubleArrayOf(shade(1), shade(2 + kind), shade(5))
    }

    private fun image(width: Int, height: Int, color: (Int, Int) -> DoubleArray): Pixels {
        val argb = IntArray(width * height)
        for (y in 0 until height) for (x in 0 until width) {
            val c = color(x, y)
            argb[y * width + x] = (0xFF shl 24) or (c[0].roundToInt() shl 16) or (c[1].roundToInt() shl 8) or c[2].roundToInt()
        }
        return Pixels(argb, width, height)
    }

    private val artW = 60
    private val artH = 84
    private fun reference(kind: Int) = ArtMatch.artDescriptor(image(artW, artH) { x, y -> art(kind, x, y) })

    /** A camera frame 72 × 100: the art 2 px off the guide's centre, dimmer, on a grey background. */
    private fun cameraFrame(kind: Int) = image(72, 100) { x, y ->
        val ax = x - 8
        val ay = y - 10
        if (ax < 0 || ay < 0 || ax >= artW || ay >= artH) doubleArrayOf(90.0, 90.0, 90.0)
        else art(kind, ax, ay).map { it * 0.7 + 20 }.toDoubleArray()
    }

    private val guide = Rect(6.0, 8.0, 60.0, 84.0)

    @Test
    fun mapsTheOnScreenGuideIntoTheCameraFrame() {
        val same = ArtMatch.guideRect(720.0, 960.0, 300.0, 400.0)
        assertEquals(86.4, same.x, 1e-6)
        assertEquals(96.0, same.y, 1e-6)
        assertEquals(547.2, same.width, 1e-6)
        assertEquals(768.0, same.height, 1e-6)
        // A wider frame is cut off left and right.
        val wide = ArtMatch.guideRect(1280.0, 960.0, 300.0, 400.0)
        assertEquals(366.4, wide.x, 1e-6)
        assertEquals(96.0, wide.y, 1e-6)
        assertEquals(547.2, wide.width, 1e-6)
        assertEquals(768.0, wide.height, 1e-6)
    }

    @Test
    fun describesAnImageAsNormalisedOutlines() {
        assertEquals(26 * 38, reference(0).size)
        assertTrue(ArtMatch.artDescriptor(image(30, 40) { _, _ -> doubleArrayOf(120.0, 50.0, 200.0) }).all { it == 0.0 })
    }

    @Test
    fun ignoresLightingAndTellsDifferentArtsApart() {
        val lit = ArtMatch.artDescriptor(image(artW, artH) { x, y -> art(1, x, y).map { it * 0.6 + 40 }.toDoubleArray() })
        assertEquals(0.0, ArtMatch.descriptorDistance(reference(1), reference(1)), 1e-9)
        assertTrue(ArtMatch.descriptorDistance(reference(1), lit) < 0.2)
        // Half of the card in deep shadow.
        val shaded = ArtMatch.artDescriptor(
            image(artW, artH) { x, y -> art(1, x, y).map { if (x < 30) it else it * 0.35 }.toDoubleArray() },
        )
        assertTrue(ArtMatch.descriptorDistance(reference(1), shaded) < 0.2)
        assertTrue(ArtMatch.descriptorDistance(reference(0), reference(1)) > 0.5)
        assertTrue(ArtMatch.descriptorDistance(reference(1), reference(2)) > 0.5)
    }

    @Test
    fun tries165CropsOfARawCardAnd174OfASlab() {
        val frame = cameraFrame(0)
        assertEquals(165, ArtMatch.scanDescriptors(frame, guide).size)
        assertEquals(174, ArtMatch.scanDescriptors(frame, guide, slab = true).size)
    }

    @Test
    fun picksTheArtInTheCameraFrame() {
        val refs = (0..2).map { Reference("C_$it", reference(it)) }
        for (kind in 0..2) {
            assertEquals(Pick("C_$kind", true), ArtMatch.pickArt(refs, ArtMatch.scanDescriptors(cameraFrame(kind), guide)))
        }
    }

    @Test
    fun picksTheFirstPrintingOfAnArtSharedByAReprint() {
        val refs = listOf(Reference("C", reference(0)), Reference("C_p1", reference(1)), Reference("C_r1", reference(0)))
        assertEquals(Pick("C", true), ArtMatch.pickArt(refs, ArtMatch.scanDescriptors(cameraFrame(0), guide)))
    }

    @Test
    fun asksWhenAnArtIsMissingThePictureIsUnclearOrThereIsNothingToCompare() {
        val scans = ArtMatch.scanDescriptors(cameraFrame(1), guide)
        assertEquals(
            Pick("C_p1", false),
            ArtMatch.pickArt(listOf(Reference("C", reference(0)), Reference("C_p1", reference(1)), Reference("C_p2", null)), scans),
        )
        val blank = ArtMatch.scanDescriptors(image(72, 100) { _, _ -> doubleArrayOf(90.0, 90.0, 90.0) }, guide)
        assertFalse(ArtMatch.pickArt(listOf(Reference("C", reference(0)), Reference("C_p1", reference(1))), blank).confident)
        assertEquals(Pick(null, false), ArtMatch.pickArt(listOf(Reference("C", null), Reference("C_p1", null)), scans))
    }

    @Test
    fun guessesTheStandardArtWhenAnotherIsHardlyCloser() {
        // Two different arts, the second a little closer to the scan.
        fun at(angle: Double) = doubleArrayOf(sqrt(2.0) * cos(angle), sqrt(2.0) * sin(angle))
        val a = Reference("C", at(0.8))
        val b = Reference("C_p1", at(-0.78))
        val scans = listOf(at(0.0))
        assertEquals(Pick("C", false), ArtMatch.pickArt(listOf(a, b), scans))
        assertEquals(Pick("C_p1", false), ArtMatch.pickArt(listOf(b, a), scans))
    }

    @Test
    fun needsNoPictureForACardWithOnePrinting() {
        assertEquals(Pick("C", true), ArtMatch.pickArt(listOf(Reference("C", null)), emptyList()))
    }
}
