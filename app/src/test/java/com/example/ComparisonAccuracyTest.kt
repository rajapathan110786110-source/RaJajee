package com.example

import android.graphics.Bitmap
import android.graphics.Color
import com.example.media.LocalHdEnhancer
import com.example.model.QualityTier
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
class ComparisonAccuracyTest {

    @Test
    fun resolutionBadges_neverReportFake4K() {
        // Genuine 4K portrait & landscape & square
        assertTrue(QualityTier.isTrue4K(2160, 3840))
        assertEquals("4K", QualityTier.resolutionBadgeFor(2160, 3840))
        assertTrue(QualityTier.isTrue4K(3840, 2160))
        assertEquals("4K", QualityTier.resolutionBadgeFor(3840, 2160))
        assertTrue(QualityTier.isTrue4K(3840, 2880))
        assertEquals("4K", QualityTier.resolutionBadgeFor(3840, 2880))
        assertTrue(QualityTier.isTrue4K(3840, 3840))
        assertEquals("4K", QualityTier.resolutionBadgeFor(3840, 3840))

        // Must NOT show 4K for ultrawide, 2K, Full HD, HD, or small images
        assertFalse(QualityTier.isTrue4K(3840, 1600))
        assertEquals("Full HD", QualityTier.resolutionBadgeFor(3840, 1600))

        assertFalse(QualityTier.isTrue4K(1440, 2560))
        assertEquals("Full HD", QualityTier.resolutionBadgeFor(1440, 2560))

        assertFalse(QualityTier.isTrue4K(1920, 1080))
        assertEquals("Full HD", QualityTier.resolutionBadgeFor(1920, 1080))

        assertFalse(QualityTier.isTrue4K(1280, 720))
        assertEquals("HD", QualityTier.resolutionBadgeFor(1280, 720))

        assertFalse(QualityTier.isTrue4K(720, 1280))
        assertEquals("HD", QualityTier.resolutionBadgeFor(720, 1280))

        assertFalse(QualityTier.isTrue4K(800, 600))
        assertNull(QualityTier.resolutionBadgeFor(800, 600))
    }

    @Test
    fun targetDimensions_preservesAspectRatioAndNeverDownscalesHighRes() {
        val cases = listOf(
            "portrait 9:16" to (720 to 1280),
            "landscape 16:9" to (1280 to 720),
            "square 1:1" to (800 to 800),
            "ultrawide 21:9" to (2100 to 900),
            "high-res 3:4" to (3000 to 4000),
            "portrait 4:5" to (1080 to 1350)
        )

        for ((label, dims) in cases) {
            val (origW, origH) = dims
            val origRatio = origW.toDouble() / origH.toDouble()
            for (tier in QualityTier.entries) {
                val (outW, outH) = tier.targetDimensions(origW, origH)
                val outRatio = outW.toDouble() / outH.toDouble()
                assertTrue(
                    "Aspect ratio drifted for $label @ $tier: orig=$origRatio out=$outRatio ($outW x $outH)",
                    abs(outRatio - origRatio) < 0.01
                )
                assertTrue(
                    "Must never silently downscale $label @ $tier: orig=${origW}x$origH out=${outW}x$outH",
                    outW >= origW && outH >= origH
                )
                assertTrue(
                    "Output must respect OOM cap @ $tier",
                    maxOf(outW, outH) <= QualityTier.MAX_EXPORT_LONG_EDGE
                )
            }
        }

        // Exact 9:16 4K check matching 2160 x 3840
        assertEquals(2160 to 3840, QualityTier.UHD_4K.targetDimensions(720, 1280))
    }

    @Test
    fun enhance_producesGenuinelyDifferentImagesWithExactOrientationAndAspect() = runTest {
        val orientations = listOf(
            "portrait" to (90 to 160),
            "landscape" to (160 to 90),
            "square" to (120 to 120)
        )

        for ((name, dims) in orientations) {
            val (w, h) = dims
            val src = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val stripe = if ((x / 4 + y / 4) % 2 == 0) 20 else -20
                    val grain = if ((x * 7 + y * 13) % 3 == 0) 8 else -4
                    val r = (130 + stripe + grain).coerceIn(0, 255)
                    val g = (115 + stripe + grain).coerceIn(0, 255)
                    val b = (105 + stripe + grain).coerceIn(0, 255)
                    src.setPixel(x, y, Color.rgb(r, g, b))
                }
            }

            val enhanced = LocalHdEnhancer.enhance(
                source = src,
                originalWidth = w,
                originalHeight = h,
                tier = QualityTier.HD,
                onStageChanged = {}
            )

            val srcRatio = w.toDouble() / h.toDouble()
            val enhRatio = enhanced.width.toDouble() / enhanced.height.toDouble()
            assertTrue("Orientation/aspect preserved for $name", abs(srcRatio - enhRatio) < 0.01)

            // Compare resized original vs enhanced to ensure real pixel enhancement happened
            val scaledOrig = Bitmap.createScaledBitmap(src, enhanced.width, enhanced.height, true)
            var diffs = 0
            for (y in 0 until enhanced.height step 4) {
                for (x in 0 until enhanced.width step 4) {
                    if (scaledOrig.getPixel(x, y) != enhanced.getPixel(x, y)) diffs++
                }
            }
            assertTrue("Expected genuine pixel difference between Original and Enhanced ($name)", diffs > 0)
            scaledOrig.recycle()
            enhanced.recycle()
            src.recycle()
        }
    }
}
