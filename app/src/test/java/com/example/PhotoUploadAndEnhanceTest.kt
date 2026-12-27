package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import com.example.media.LocalHdEnhancer
import com.example.media.PhotoProcessor
import com.example.model.EnhancementStage
import com.example.model.QualityTier
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
class PhotoUploadAndEnhanceTest {

    @Test
    fun detectFormatFromMagicBytes_recognizesJpgPngWebp() {
        val jpg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val webp = "RIFF1234WEBP".toByteArray(Charsets.US_ASCII)
        val unknown = "GIF89a".toByteArray(Charsets.US_ASCII)

        assertEquals("JPG", PhotoProcessor.detectFormatFromMagicBytes(jpg, jpg.size))
        assertEquals("PNG", PhotoProcessor.detectFormatFromMagicBytes(png, png.size))
        assertEquals("WEBP", PhotoProcessor.detectFormatFromMagicBytes(webp, webp.size))
        assertNull(PhotoProcessor.detectFormatFromMagicBytes(unknown, unknown.size))
    }

    @Test
    fun qualityTierTargetDimensions_preservesAspectRatio() {
        // 4:3 landscape
        assertEquals(1280 to 960, QualityTier.HD.targetDimensions(800, 600))
        assertEquals(1920 to 1440, QualityTier.FULL_HD.targetDimensions(800, 600))
        assertEquals(3840 to 2880, QualityTier.UHD_4K.targetDimensions(800, 600))

        // 3:4 portrait
        assertEquals(960 to 1280, QualityTier.HD.targetDimensions(600, 800))
        assertEquals(1440 to 1920, QualityTier.FULL_HD.targetDimensions(600, 800))
        assertEquals(2880 to 3840, QualityTier.UHD_4K.targetDimensions(600, 800))
    }

    @Test
    fun decodePhoto_readsValidJpgAndPngFromFileUriAndCleansTempDir() = runTest {
        val context: Context = ApplicationProvider.getApplicationContext()
        val testDir = File(context.cacheDir, "unit_test_photos").apply { mkdirs() }
        val jpgFile = File(testDir, "sample.jpg")
        val pngFile = File(testDir, "sample.png")

        val bmp = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(90, 140, 200))
        }
        FileOutputStream(jpgFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        FileOutputStream(pngFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }

        val jpgRes = PhotoProcessor.decodePhoto(context, Uri.fromFile(jpgFile))
        assertTrue("JPG should decode cleanly: ${jpgRes.exceptionOrNull()}", jpgRes.isSuccess)
        val jpgDecoded = jpgRes.getOrThrow()
        assertEquals("JPG", jpgDecoded.metrics.formatLabel)
        assertEquals(120, jpgDecoded.metrics.width)
        assertEquals(80, jpgDecoded.metrics.height)

        val pngRes = PhotoProcessor.decodePhoto(context, Uri.fromFile(pngFile))
        assertTrue("PNG should decode cleanly: ${pngRes.exceptionOrNull()}", pngRes.isSuccess)
        assertEquals("PNG", pngRes.getOrThrow().metrics.formatLabel)

        // Verify decode_tmp left zero stale temp copies behind
        val tmpFiles = File(context.cacheDir, "decode_tmp").listFiles().orEmpty()
        assertEquals(0, tmpFiles.size)

        testDir.deleteRecursively()
        bmp.recycle()
    }

    @Test
    fun decodePhoto_rejectsCorruptFileGracefully() = runTest {
        val context: Context = ApplicationProvider.getApplicationContext()
        val corrupt = File(context.cacheDir, "corrupt.jpg")
        corrupt.writeText("not-a-real-image")

        val result = PhotoProcessor.decodePhoto(context, Uri.fromFile(corrupt))
        assertTrue(result.isFailure)
        assertNotNull(result.exceptionOrNull()?.message)
        corrupt.delete()
    }

    @Test
    fun localHdEnhancer_producesValidEnhancedBitmapAndAllStages() = runTest {
        val bmp = Bitmap.createBitmap(120, 90, Bitmap.Config.ARGB_8888)
        for (y in 0 until 90) {
            for (x in 0 until 120) {
                val base = ((x * 2 + y) % 255)
                val edge = if (x in 55..65) 40 else 0
                val c = (base + edge).coerceIn(0, 255)
                bmp.setPixel(x, y, Color.rgb(c, (c * 0.9f).toInt(), (c * 0.8f).toInt()))
            }
        }

        val stages = mutableListOf<EnhancementStage>()
        val enhanced = LocalHdEnhancer.enhance(
            source = bmp,
            originalWidth = 120,
            originalHeight = 90,
            tier = QualityTier.HD,
            onStageChanged = { stages.add(it) }
        )

        assertTrue(stages.contains(EnhancementStage.ANALYZING))
        assertTrue(stages.contains(EnhancementStage.DENOISING))
        assertTrue(stages.contains(EnhancementStage.RESTORING))
        assertTrue(stages.contains(EnhancementStage.UPSCALING))
        assertEquals(1280, enhanced.width)
        assertEquals(960, enhanced.height)
        enhanced.recycle()
        bmp.recycle()
    }
}
