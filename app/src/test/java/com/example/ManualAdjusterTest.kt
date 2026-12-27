package com.example

import android.graphics.Bitmap
import android.graphics.Color
import com.example.media.AdjustmentSession
import com.example.model.ManualAdjustments
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
class ManualAdjusterTest {

    private fun createSyntheticPortraitBitmap(width: Int = 40, height: Int = 40): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val color = when {
                    // Top-left quadrant: warm skin face with blemish, under-eye trough, eye catchlight, and teeth inside warm lip surround
                    x < 24 && y < 24 -> when {
                        // Localized reddish pimple / acne spot
                        x in 3..5 && y in 3..5 -> Color.rgb(220, 128, 108)
                        // Soft under-eye dark circle region
                        x in 9..13 && y in 11..13 -> Color.rgb(168, 122, 98)
                        // Eye region: dark iris with crisp bright catchlight inside skin surround
                        x == 11 && y == 8 -> Color.rgb(240, 240, 240)
                        x in 10..12 && y in 7..9 -> Color.rgb(42, 42, 46)
                        // Warm lip context around yellowish teeth patch
                        x in 5..12 && y == 17 -> Color.rgb(198, 118, 112)
                        x in 5..12 && y == 20 -> Color.rgb(198, 118, 112)
                        x in 6..11 && y in 18..19 -> Color.rgb(212, 200, 165) // yellowish teeth
                        else -> {
                            val grain = if ((x + y) % 2 == 0) 6 else -6
                            Color.rgb(
                                (205 + grain).coerceIn(0, 255),
                                (150 + grain).coerceIn(0, 255),
                                (120 + grain).coerceIn(0, 255)
                            )
                        }
                    }
                    // Top-right quadrant: high-contrast vertical stripes (edge test for sharpness)
                    x >= 24 && y < 24 -> {
                        if (x % 2 == 0) Color.rgb(230, 230, 230) else Color.rgb(35, 35, 35)
                    }
                    // Bottom-left quadrant: cool blue background / clothes (non-skin region)
                    x < 24 -> {
                        Color.rgb(30, 65, 115)
                    }
                    // Bottom-right quadrant: bright highlight region
                    else -> {
                        Color.rgb(235, 195, 130)
                    }
                }
                bmp.setPixel(x, y, color)
            }
        }
        return bmp
    }

    private fun pixelDiffCount(a: Bitmap, b: Bitmap): Int {
        assertEquals(a.width, b.width)
        assertEquals(a.height, b.height)
        var diff = 0
        for (y in 0 until a.height) {
            for (x in 0 until a.width) {
                if (a.getPixel(x, y) != b.getPixel(x, y)) diff++
            }
        }
        return diff
    }

    private fun regionAverageLuma(bmp: Bitmap, xRange: IntRange, yRange: IntRange): Double {
        var sum = 0.0
        var count = 0
        for (y in yRange) {
            for (x in xRange) {
                val c = bmp.getPixel(x, y)
                sum += 0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)
                count++
            }
        }
        return sum / count
    }

    private fun regionAverageBlueMinusRed(bmp: Bitmap, xRange: IntRange, yRange: IntRange): Double {
        var sum = 0.0
        var count = 0
        for (y in yRange) {
            for (x in xRange) {
                val c = bmp.getPixel(x, y)
                sum += (Color.blue(c) - Color.red(c)).toDouble()
                count++
            }
        }
        return sum / count
    }

    private fun averageChannel(bmp: Bitmap, channel: (Int) -> Int): Double {
        var sum = 0.0
        for (y in 0 until bmp.height) {
            for (x in 0 until bmp.width) {
                sum += channel(bmp.getPixel(x, y))
            }
        }
        return sum / (bmp.width * bmp.height)
    }

    private fun averageLuma(bmp: Bitmap): Double = averageChannel(bmp) { c ->
        (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)).toInt()
    }

    @Test
    fun beautyAndSkinToneLabels_andPresets_matchSpecBoundaries() {
        assertTrue(ManualAdjustments.DEFAULT.isIdentity)
        assertFalse(ManualAdjustments.DEFAULT.hasSkinToneEdits)
        assertEquals(0, ManualAdjustments.DEFAULT.activeCount)

        assertFalse(ManualAdjustments.NATURAL_BEAUTY.isIdentity)
        assertTrue(ManualAdjustments.NATURAL_BEAUTY.activeCount >= 8)
        assertFalse(ManualAdjustments.CLEAR_HD_BEAUTY.isIdentity)
        assertTrue(ManualAdjustments.CLEAR_HD_BEAUTY.beauty > ManualAdjustments.NATURAL_BEAUTY.beauty)

        assertEquals("Original", ManualAdjustments(beauty = 0).beautyLevelLabel)
        assertEquals("Very Light", ManualAdjustments(beauty = 20).beautyLevelLabel)
        assertEquals("Natural", ManualAdjustments(beauty = 40).beautyLevelLabel)
        assertEquals("Moderate", ManualAdjustments(beauty = 60).beautyLevelLabel)
        assertEquals("Strong", ManualAdjustments(beauty = 80).beautyLevelLabel)
        assertEquals("Strong", ManualAdjustments(beauty = 100).beautyLevelLabel)

        assertEquals("Original", ManualAdjustments(skinTone = 0).skinToneLevelLabel)
        assertEquals("Subtle", ManualAdjustments(skinTone = 20).skinToneLevelLabel)
        assertEquals("Balanced", ManualAdjustments(skinTone = 55).skinToneLevelLabel)
        assertEquals("Full Correction", ManualAdjustments(skinTone = 90).skinToneLevelLabel)
    }

    @Test
    fun defaultAdjustments_leavesPixelsIdentical_andApplyOnceReturnsSameInstance() {
        val src = createSyntheticPortraitBitmap()
        val session = AdjustmentSession(src)
        val rendered = session.render(ManualAdjustments.DEFAULT)

        assertEquals(0, pixelDiffCount(src, rendered))
        assertSame(src, AdjustmentSession.applyOnce(src, ManualAdjustments.DEFAULT))
    }

    @Test
    fun allBeautyAndManualSliders_produceActualPixelChanges_withoutMutatingSource() {
        val src = createSyntheticPortraitBitmap()
        val snapshot = src.copy(Bitmap.Config.ARGB_8888, false)
        val session = AdjustmentSession(src)

        val cases = listOf(
            "beauty" to ManualAdjustments(beauty = 60),
            "skinSmoothness" to ManualAdjustments(skinSmoothness = 75),
            "skinTone" to ManualAdjustments(skinTone = 70),
            "skinWarmth+" to ManualAdjustments(skinWarmth = 45),
            "skinBrightness+" to ManualAdjustments(skinBrightness = 40),
            "faceBrightness" to ManualAdjustments(faceBrightness = 65),
            "faceDetails" to ManualAdjustments(faceDetails = 70),
            "eyeEnhancement" to ManualAdjustments(eyeEnhancement = 75),
            "teethWhitening" to ManualAdjustments(teethWhitening = 80),
            "darkCircleRemoval" to ManualAdjustments(darkCircleRemoval = 75),
            "brightness+" to ManualAdjustments(brightness = 40),
            "contrast+" to ManualAdjustments(contrast = 45),
            "sharpness+" to ManualAdjustments(sharpness = 60),
            "sharpness-" to ManualAdjustments(sharpness = -60),
            "saturation+" to ManualAdjustments(saturation = 50),
            "warmth+" to ManualAdjustments(warmth = 50),
            "highlights" to ManualAdjustments(highlights = -50),
            "shadows" to ManualAdjustments(shadows = 60),
            "denoise" to ManualAdjustments(denoise = 70),
            "presetNatural" to ManualAdjustments.NATURAL_BEAUTY,
            "presetClearHd" to ManualAdjustments.CLEAR_HD_BEAUTY
        )

        for ((name, adj) in cases) {
            val out = session.render(adj)
            val diffs = pixelDiffCount(src, out)
            assertTrue("Expected control '$name' to modify pixels, but diffs=$diffs", diffs > 0)
            out.recycle()
        }

        // Source bitmap must remain untouched
        assertEquals(0, pixelDiffCount(snapshot, src))

        val applied = AdjustmentSession.applyOnce(src, ManualAdjustments.NATURAL_BEAUTY)
        assertNotSame(src, applied)
        assertTrue(pixelDiffCount(src, applied) > 0)
    }

    @Test
    fun targetedBeautyEffects_preserveClothesAndWorkIndependently() {
        val src = createSyntheticPortraitBitmap()
        val session = AdjustmentSession(src)
        val clothesPixelBefore = src.getPixel(5, 32)

        // Skin Tone must NOT auto-whiten complexion
        val skinCorrected = session.render(ManualAdjustments(skinTone = 80))
        val baseSkinLuma = regionAverageLuma(src, 0..17, 0..17)
        val correctedSkinLuma = regionAverageLuma(skinCorrected, 0..17, 0..17)
        assertTrue(
            "Expected skinTone not to auto-whiten (base=$baseSkinLuma, out=$correctedSkinLuma)",
            abs(correctedSkinLuma - baseSkinLuma) < 3.0
        )
        assertEquals(clothesPixelBefore, skinCorrected.getPixel(5, 32))

        // Face Brightness brightens face/skin without changing blue clothes
        val faceBright = session.render(ManualAdjustments(faceBrightness = 70))
        assertTrue(regionAverageLuma(faceBright, 0..17, 0..17) > baseSkinLuma + 5.0)
        assertEquals(clothesPixelBefore, faceBright.getPixel(5, 32))

        // Dark Circle Removal lifts soft under-eye trough without touching blue clothes
        val dcOut = session.render(ManualAdjustments(darkCircleRemoval = 80))
        val underEyeBefore = regionAverageLuma(src, 9..13, 11..13)
        val underEyeAfter = regionAverageLuma(dcOut, 9..13, 11..13)
        assertTrue("Expected darkCircleRemoval to lift under-eye shadow", underEyeAfter > underEyeBefore + 2.0)
        assertEquals(clothesPixelBefore, dcOut.getPixel(5, 32))

        // Teeth Whitening reduces yellow cast (higher B-R and brighter) on tooth patch inside warm lip context
        val teethOut = session.render(ManualAdjustments(teethWhitening = 85))
        val teethBeforeBR = regionAverageBlueMinusRed(src, 6..11, 18..19)
        val teethAfterBR = regionAverageBlueMinusRed(teethOut, 6..11, 18..19)
        assertTrue("Expected teethWhitening to reduce yellow cast", teethAfterBR > teethBeforeBR + 1.5)
        assertEquals(clothesPixelBefore, teethOut.getPixel(5, 32))
    }

    @Test
    fun directionalToneChecks_brightnessAndWarmthAndSharpnessBehaveCorrectly() {
        val src = createSyntheticPortraitBitmap()
        val session = AdjustmentSession(src)

        val baseLuma = averageLuma(src)
        val brighter = session.render(ManualAdjustments(brightness = 50))
        val darker = session.render(ManualAdjustments(brightness = -50))
        assertTrue(averageLuma(brighter) > baseLuma + 10.0)
        assertTrue(averageLuma(darker) < baseLuma - 10.0)

        val baseRB = averageChannel(src) { Color.red(it) - Color.blue(it) }
        val warmer = session.render(ManualAdjustments(warmth = 60))
        val cooler = session.render(ManualAdjustments(warmth = -60))
        assertTrue(averageChannel(warmer) { Color.red(it) - Color.blue(it) } > baseRB + 10.0)
        assertTrue(averageChannel(cooler) { Color.red(it) - Color.blue(it) } < baseRB - 10.0)

        fun edgeContrast(bmp: Bitmap): Double {
            var sum = 0.0
            var count = 0
            for (y in 2 until 22) {
                for (x in 25 until bmp.width - 2) {
                    val c1 = Color.red(bmp.getPixel(x, y))
                    val c2 = Color.red(bmp.getPixel(x + 1, y))
                    sum += abs(c1 - c2)
                    count++
                }
            }
            return sum / count
        }
        val baseEdge = edgeContrast(src)
        val sharpened = session.render(ManualAdjustments(sharpness = 80))
        val softened = session.render(ManualAdjustments(sharpness = -80))
        assertTrue("Expected sharpen > base", edgeContrast(sharpened) > baseEdge)
        assertTrue("Expected soften < base", edgeContrast(softened) < baseEdge)
    }
}
