package com.example.media

import android.graphics.Bitmap
import android.graphics.Color
import com.example.model.EnhancementStage
import com.example.model.QualityTier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 100% on-device optical HD image enhancer.
 *
 * Strictly enhances image quality ONLY using deterministic pixel-aligned signal processing:
 * - Adaptive YCbCr edge-preserving bilateral denoising (removes ISO grain & chroma blockiness)
 * - Subtle luminance shadow/highlight balancing (preserves natural skin tone & colors)
 * - Multi-scale unsharp mask with noise-coring threshold (sharpens details without halos/face changes)
 * - High-precision Catmull-Rom bicubic scaling preserving exact original aspect ratio
 *
 * Zero network calls. Zero face generation or object replacement.
 */
object LocalHdEnhancer {

    private data class ImageProfile(
        val shadowLevel: Float,
        val highlightLevel: Float,
        val noiseEstimate: Float,
        val sharpnessEstimate: Float,
        val isDark: Boolean,
        val isSoft: Boolean
    )

    suspend fun enhance(
        source: Bitmap,
        originalWidth: Int,
        originalHeight: Int,
        tier: QualityTier,
        onStageChanged: (EnhancementStage) -> Unit
    ): Bitmap = withContext(Dispatchers.Default) {
        require(!source.isRecycled && source.width > 0 && source.height > 0) {
            "Source image is empty or invalid."
        }

        // STAGE 1: Analyze luminance histogram, noise floor, and optical sharpness
        onStageChanged(EnhancementStage.ANALYZING)
        currentCoroutineContext().ensureActive()

        val working = if (source.config != Bitmap.Config.ARGB_8888) {
            source.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            source
        }
        val w = working.width
        val h = working.height
        val count = w * h
        val pixels = IntArray(count)
        working.getPixels(pixels, 0, w, 0, 0, w, h)
        if (working !== source) working.recycle()

        // Convert to YCbCr planes for color-safe, skin-tone-preserving processing
        val yPlane = FloatArray(count)
        val cbPlane = FloatArray(count)
        val crPlane = FloatArray(count)
        for (i in 0 until count) {
            val c = pixels[i]
            val r = ((c shr 16) and 0xFF).toFloat()
            val g = ((c shr 8) and 0xFF).toFloat()
            val b = (c and 0xFF).toFloat()
            yPlane[i] = 0.299f * r + 0.587f * g + 0.114f * b
            cbPlane[i] = 128f - 0.168736f * r - 0.331264f * g + 0.5f * b
            crPlane[i] = 128f + 0.5f * r - 0.418688f * g - 0.081312f * b
        }

        val profile = analyzeProfile(yPlane, w, h)
        currentCoroutineContext().ensureActive()

        // STAGE 2: Edge-preserving bilateral denoise (stronger on chroma, adaptive on luma)
        onStageChanged(EnhancementStage.DENOISING)
        val lumaSigma = (6.0f + profile.noiseEstimate * 1.15f).coerceIn(7.0f, 18.0f)
        val chromaSigma = (14.0f + profile.noiseEstimate * 1.6f).coerceIn(16.0f, 28.0f)
        val lumaStrength = (0.38f + (profile.noiseEstimate / 16f) * 0.42f).coerceIn(0.35f, 0.78f)

        val denoisedY = bilateralDenoise1Pass(yPlane, w, h, sigmaRange = lumaSigma, blend = lumaStrength)
        currentCoroutineContext().ensureActive()
        val denoisedCb = bilateralDenoise1Pass(cbPlane, w, h, sigmaRange = chromaSigma, blend = 0.72f)
        val denoisedCr = bilateralDenoise1Pass(crPlane, w, h, sigmaRange = chromaSigma, blend = 0.72f)
        currentCoroutineContext().ensureActive()

        // STAGE 3: Conservative lighting balance + multi-scale optical sharpening
        onStageChanged(EnhancementStage.RESTORING)

        // Subtle dynamic-range stretch (blended 35% to guarantee exact original color/identity look)
        val balancedY = applyNaturalToneBalance(denoisedY, profile)
        currentCoroutineContext().ensureActive()

        // Multi-scale unsharp mask: fine detail + broad micro-contrast clarity
        val fineBlur = separableBoxBlur(balancedY, w, h, radius = 1)
        val broadBlur = separableBoxBlur(balancedY, w, h, radius = 3)
        currentCoroutineContext().ensureActive()

        val fineAmount = if (profile.isSoft) 0.95f else 0.62f
        val clarityAmount = if (profile.isDark) 0.28f else 0.20f
        val coringThreshold = (1.6f + profile.noiseEstimate * 0.35f).coerceIn(1.6f, 5.5f)

        val outPixels = IntArray(count)
        for (i in 0 until count) {
            val origA = pixels[i] and 0xFF000000.toInt()
            val yVal = balancedY[i]

            // Fine edge detail with adaptive coring so smooth skin/sky stays noise-free
            val fineDiff = yVal - fineBlur[i]
            val fineBoost = if (abs(fineDiff) > coringThreshold) {
                val attenuated = fineDiff * (1f - (coringThreshold / (abs(fineDiff) + 0.001f)) * 0.55f)
                attenuated * fineAmount
            } else {
                0f
            }

            // Broad optical clarity boost (clamped gently to prevent halos)
            val broadDiff = (yVal - broadBlur[i]).coerceIn(-22f, 22f)
            val enhancedY = (yVal + fineBoost + broadDiff * clarityAmount).coerceIn(0f, 255f)

            // Recombine Y + denoised Cb/Cr back to sRGB preserving exact original hue/skin tone
            val cb = denoisedCb[i] - 128f
            val cr = denoisedCr[i] - 128f
            val r = (enhancedY + 1.402f * cr).roundToInt().coerceIn(0, 255)
            val g = (enhancedY - 0.344136f * cb - 0.714136f * cr).roundToInt().coerceIn(0, 255)
            val b = (enhancedY + 1.772f * cb).roundToInt().coerceIn(0, 255)
            outPixels[i] = origA or (r shl 16) or (g shl 8) or b
        }

        val restoredBitmap = Bitmap.createBitmap(outPixels, w, h, Bitmap.Config.ARGB_8888)
        currentCoroutineContext().ensureActive()

        // STAGE 4: Exact aspect-ratio-preserving Catmull-Rom HD/FHD/4K resolution scaling
        onStageChanged(EnhancementStage.UPSCALING)
        val (targetW, targetH) = tier.targetDimensions(originalWidth, originalHeight)
        // Preview cap at 2048px keeps smooth 60fps zoom/pan in comparison viewer; full 4K is rendered on save!
        val previewLongEdge = minOf(maxOf(targetW, targetH), 2048)
        val previewScale = previewLongEdge.toDouble() / maxOf(targetW, targetH).toDouble()
        val previewW = (targetW * previewScale).roundToInt().coerceAtLeast(1)
        val previewH = (targetH * previewScale).roundToInt().coerceAtLeast(1)

        if (previewW == w && previewH == h) {
            restoredBitmap
        } else {
            val upscaled = scaleBicubicCatmullRom(restoredBitmap, previewW, previewH)
            if (upscaled !== restoredBitmap) restoredBitmap.recycle()
            upscaled
        }
    }

    /**
     * High-precision Catmull-Rom bicubic resampler for crisp final HD / Full HD / 4K export.
     */
    suspend fun scaleBicubicCatmullRom(
        source: Bitmap,
        targetW: Int,
        targetH: Int
    ): Bitmap = withContext(Dispatchers.Default) {
        val srcW = source.width
        val srcH = source.height
        if (srcW == targetW && srcH == targetH) return@withContext source

        // For massive 4K exports, run separable bicubic pass (horizontal then vertical) for speed + crispness
        val srcPixels = IntArray(srcW * srcH)
        source.getPixels(srcPixels, 0, srcW, 0, 0, srcW, srcH)

        // Pass 1: Horizontal (srcW x srcH -> targetW x srcH)
        val hPass = IntArray(targetW * srcH)
        val xScale = srcW.toDouble() / targetW.toDouble()
        val xIndices = IntArray(targetW * 4)
        val xWeights = FloatArray(targetW * 4)
        for (x in 0 until targetW) {
            val gx = (x + 0.5) * xScale - 0.5
            val ix = floor(gx).toInt()
            val t = (gx - ix).toFloat()
            val base = x * 4
            for (k in -1..2) {
                xIndices[base + (k + 1)] = (ix + k).coerceIn(0, srcW - 1)
                xWeights[base + (k + 1)] = catmullRomWeight(k - t)
            }
        }

        for (y in 0 until srcH) {
            val srcRow = y * srcW
            val dstRow = y * targetW
            for (x in 0 until targetW) {
                val base = x * 4
                var a = 0f; var r = 0f; var g = 0f; var b = 0f
                for (k in 0..3) {
                    val p = srcPixels[srcRow + xIndices[base + k]]
                    val wt = xWeights[base + k]
                    a += ((p ushr 24) and 0xFF) * wt
                    r += ((p shr 16) and 0xFF) * wt
                    g += ((p shr 8) and 0xFF) * wt
                    b += (p and 0xFF) * wt
                }
                hPass[dstRow + x] = Color.argb(
                    a.roundToInt().coerceIn(0, 255),
                    r.roundToInt().coerceIn(0, 255),
                    g.roundToInt().coerceIn(0, 255),
                    b.roundToInt().coerceIn(0, 255)
                )
            }
        }
        currentCoroutineContext().ensureActive()

        // Pass 2: Vertical (targetW x srcH -> targetW x targetH)
        val outPixels = IntArray(targetW * targetH)
        val yScale = srcH.toDouble() / targetH.toDouble()
        val yIndices = IntArray(targetH * 4)
        val yWeights = FloatArray(targetH * 4)
        for (y in 0 until targetH) {
            val gy = (y + 0.5) * yScale - 0.5
            val iy = floor(gy).toInt()
            val t = (gy - iy).toFloat()
            val base = y * 4
            for (k in -1..2) {
                yIndices[base + (k + 1)] = (iy + k).coerceIn(0, srcH - 1)
                yWeights[base + (k + 1)] = catmullRomWeight(k - t)
            }
        }

        for (y in 0 until targetH) {
            val base = y * 4
            val r0 = yIndices[base] * targetW
            val r1 = yIndices[base + 1] * targetW
            val r2 = yIndices[base + 2] * targetW
            val r3 = yIndices[base + 3] * targetW
            val w0 = yWeights[base]
            val w1 = yWeights[base + 1]
            val w2 = yWeights[base + 2]
            val w3 = yWeights[base + 3]
            val dstRow = y * targetW
            for (x in 0 until targetW) {
                val p0 = hPass[r0 + x]
                val p1 = hPass[r1 + x]
                val p2 = hPass[r2 + x]
                val p3 = hPass[r3 + x]
                val a = ((p0 ushr 24) and 0xFF) * w0 + ((p1 ushr 24) and 0xFF) * w1 +
                    ((p2 ushr 24) and 0xFF) * w2 + ((p3 ushr 24) and 0xFF) * w3
                val r = ((p0 shr 16) and 0xFF) * w0 + ((p1 shr 16) and 0xFF) * w1 +
                    ((p2 shr 16) and 0xFF) * w2 + ((p3 shr 16) and 0xFF) * w3
                val g = ((p0 shr 8) and 0xFF) * w0 + ((p1 shr 8) and 0xFF) * w1 +
                    ((p2 shr 8) and 0xFF) * w2 + ((p3 shr 8) and 0xFF) * w3
                val b = (p0 and 0xFF) * w0 + (p1 and 0xFF) * w1 +
                    (p2 and 0xFF) * w2 + (p3 and 0xFF) * w3
                outPixels[dstRow + x] = Color.argb(
                    a.roundToInt().coerceIn(0, 255),
                    r.roundToInt().coerceIn(0, 255),
                    g.roundToInt().coerceIn(0, 255),
                    b.roundToInt().coerceIn(0, 255)
                )
            }
            if (y and 63 == 0) currentCoroutineContext().ensureActive()
        }

        Bitmap.createBitmap(outPixels, targetW, targetH, Bitmap.Config.ARGB_8888)
    }

    private fun catmullRomWeight(x: Float): Float {
        val ax = abs(x)
        return when {
            ax <= 1f -> (1.5f * ax * ax * ax - 2.5f * ax * ax + 1f)
            ax < 2f -> (-0.5f * ax * ax * ax + 2.5f * ax * ax - 4f * ax + 2f)
            else -> 0f
        }
    }

    private fun analyzeProfile(y: FloatArray, w: Int, h: Int): ImageProfile {
        val hist = IntArray(256)
        val step = maxOf(1, (w * h) / 40_000)
        var samples = 0
        var sum = 0.0
        for (i in y.indices step step) {
            val v = y[i].roundToInt().coerceIn(0, 255)
            hist[v]++
            sum += v
            samples++
        }
        val lowTarget = (samples * 0.015).roundToInt()
        val highTarget = (samples * 0.985).roundToInt()
        var acc = 0
        var shadow = 0
        var highlight = 255
        for (i in 0..255) {
            acc += hist[i]
            if (shadow == 0 && acc >= lowTarget) shadow = i
            if (acc >= highTarget) {
                highlight = i
                break
            }
        }
        val meanLuma = if (samples > 0) (sum / samples).toFloat() else 128f

        var noiseSum = 0.0
        var lapSum = 0.0
        var lapSq = 0.0
        var edgeCount = 0
        val yStep = maxOf(1, h / 180)
        val xStep = maxOf(1, w / 180)
        var yy = 1
        while (yy < h - 1) {
            val row = yy * w
            var xx = 1
            while (xx < w - 1) {
                val idx = row + xx
                val c = y[idx]
                val avgN = (y[idx - 1] + y[idx + 1] + y[idx - w] + y[idx + w]) * 0.25f
                noiseSum += abs(c - avgN)
                val lap = (4f * c - y[idx - 1] - y[idx + 1] - y[idx - w] - y[idx + w]).toDouble()
                lapSum += lap
                lapSq += lap * lap
                edgeCount++
                xx += xStep
            }
            yy += yStep
        }
        val noise = if (edgeCount > 0) (noiseSum / edgeCount).toFloat() else 4f
        val lapVar = if (edgeCount > 0) {
            val m = lapSum / edgeCount
            (lapSq / edgeCount) - (m * m)
        } else 100.0
        val sharpness = sqrt(lapVar.coerceAtLeast(0.0)).toFloat()

        return ImageProfile(
            shadowLevel = shadow.toFloat(),
            highlightLevel = highlight.toFloat(),
            noiseEstimate = noise,
            sharpnessEstimate = sharpness,
            isDark = meanLuma < 102f,
            isSoft = sharpness < 24f
        )
    }

    private fun bilateralDenoise1Pass(
        src: FloatArray,
        w: Int,
        h: Int,
        sigmaRange: Float,
        blend: Float
    ): FloatArray {
        val dst = FloatArray(src.size)
        val invTwoSigmaSq = 1f / (2f * sigmaRange * sigmaRange)
        val lut = FloatArray(256) { d -> exp(-(d * d) * invTwoSigmaSq) }
        val invBlend = 1f - blend

        // Fast 3x3 Gaussian-spatial x range-LUT bilateral filter
        for (y in 0 until h) {
            val row = y * w
            val yUp = if (y > 0) (y - 1) * w else row
            val yDn = if (y < h - 1) (y + 1) * w else row
            for (x in 0 until w) {
                val xL = if (x > 0) x - 1 else x
                val xR = if (x < w - 1) x + 1 else x
                val center = src[row + x]

                var wSum = 1.0f
                var vSum = center

                // Cross neighbors (spatial weight 0.5)
                val n1 = src[yUp + x]; val w1 = 0.5f * lut[abs(n1 - center).toInt().coerceAtMost(255)]
                val n2 = src[yDn + x]; val w2 = 0.5f * lut[abs(n2 - center).toInt().coerceAtMost(255)]
                val n3 = src[row + xL]; val w3 = 0.5f * lut[abs(n3 - center).toInt().coerceAtMost(255)]
                val n4 = src[row + xR]; val w4 = 0.5f * lut[abs(n4 - center).toInt().coerceAtMost(255)]

                // Diagonal neighbors (spatial weight 0.25)
                val d1 = src[yUp + xL]; val wd1 = 0.25f * lut[abs(d1 - center).toInt().coerceAtMost(255)]
                val d2 = src[yUp + xR]; val wd2 = 0.25f * lut[abs(d2 - center).toInt().coerceAtMost(255)]
                val d3 = src[yDn + xL]; val wd3 = 0.25f * lut[abs(d3 - center).toInt().coerceAtMost(255)]
                val d4 = src[yDn + xR]; val wd4 = 0.25f * lut[abs(d4 - center).toInt().coerceAtMost(255)]

                wSum += w1 + w2 + w3 + w4 + wd1 + wd2 + wd3 + wd4
                vSum += n1 * w1 + n2 * w2 + n3 * w3 + n4 * w4 +
                    d1 * wd1 + d2 * wd2 + d3 * wd3 + d4 * wd4

                val filtered = vSum / wSum
                dst[row + x] = center * invBlend + filtered * blend
            }
        }
        return dst
    }

    private fun applyNaturalToneBalance(y: FloatArray, profile: ImageProfile): FloatArray {
        val out = FloatArray(y.size)
        val low = profile.shadowLevel.coerceIn(0f, 38f)
        val high = profile.highlightLevel.coerceIn(216f, 255f)
        val span = (high - low).coerceAtLeast(160f)
        val gamma = if (profile.isDark) 0.91f else 0.98f

        // Precompute 256-entry LUT blending 38% gentle auto-balance with 62% original luminance
        val lut = FloatArray(256) { i ->
            val orig = i.toFloat()
            val stretched = (((orig - low) / span) * 255f).coerceIn(0f, 255f)
            val gammaLift = (255.0 * (stretched / 255.0).pow(gamma.toDouble())).toFloat()
            (orig * 0.62f + gammaLift * 0.38f).coerceIn(0f, 255f)
        }
        for (i in y.indices) {
            out[i] = lut[y[i].roundToInt().coerceIn(0, 255)]
        }
        return out
    }

    private fun separableBoxBlur(src: FloatArray, w: Int, h: Int, radius: Int): FloatArray {
        val tmp = FloatArray(src.size)
        val dst = FloatArray(src.size)
        val invWindow = 1f / (radius * 2 + 1)

        // Horizontal pass with running sum
        for (y in 0 until h) {
            val row = y * w
            var sum = 0f
            for (k in -radius..radius) {
                sum += src[row + k.coerceIn(0, w - 1)]
            }
            tmp[row] = sum * invWindow
            for (x in 1 until w) {
                val addIdx = (x + radius).coerceAtMost(w - 1)
                val subIdx = (x - radius - 1).coerceAtLeast(0)
                sum += src[row + addIdx] - src[row + subIdx]
                tmp[row + x] = sum * invWindow
            }
        }

        // Vertical pass with running sum
        for (x in 0 until w) {
            var sum = 0f
            for (k in -radius..radius) {
                sum += tmp[k.coerceIn(0, h - 1) * w + x]
            }
            dst[x] = sum * invWindow
            for (y in 1 until h) {
                val addRow = (y + radius).coerceAtMost(h - 1) * w
                val subRow = (y - radius - 1).coerceAtLeast(0) * w
                sum += tmp[addRow + x] - tmp[subRow + x]
                dst[y * w + x] = sum * invWindow
            }
        }
        return dst
    }
}
