package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.model.QualityTier
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AspectRatio
import com.google.firebase.ai.type.ImageConfig
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.ImageSize
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlin.math.abs

private const val TAG = "PhotoEnhancerRepo"
private const val ENHANCEMENT_MODEL_NAME = "gemini-nano-banana-2.1"
private const val ENHANCEMENT_TIMEOUT_MS = 90_000L

private val STRICT_IDENTITY_RESTORATION_PROMPT = """
TASK: Strict optical photo quality enhancement and HD restoration ONLY. This is a super-resolution restoration pass, NOT an image edit or redesign.

ENHANCE QUALITY ONLY:
- Convert this low-resolution, blurry, soft, noisy, or pixelated photo into crisp, clean, high-definition optical clarity.
- Improve natural sharpness, micro-contrast, focus acuity, and fine organic textures that are genuinely supported by the original image.
- Remove motion blur, defocus haze, ISO grain, color noise, and JPEG/compression blockiness.
- Balance exposure, shadow recovery, highlight control, and natural lighting subtly without changing the mood or colors.
- Restore natural details cleanly without inventing fictional facial features or synthetic textures.

CRITICAL 100% ORIGINAL IDENTITY & APPEARANCE PROTECTION RULES (ZERO EXCEPTIONS):
- Do NOT change the person's face in any way.
- Do NOT alter eyes, eyebrows, nose, lips, teeth, jawline, cheeks, ears, or facial structure/proportions.
- Do NOT change skin tone, skin color, moles, freckles, scars, or natural skin texture.
- Do NOT beautify, smooth, airbrush, add makeup, or apply glamour retouching.
- Do NOT change age, gender presentation, or facial expression.
- Do NOT change hairstyle, hair color, beard, mustache, or hairline.
- Do NOT change clothes, patterns, jewelry, glasses, accessories, posture, or body shape.
- Do NOT change, blur, replace, extend, or recolor the background.
- Do NOT add, remove, move, or invent any object, person, text, or watermark.
- Do NOT apply artistic filters, cinematic color grading, HDR halos, or stylization.

OUTPUT: Return the exact same photograph, identical framing, composition, identity, and natural colors—only dramatically cleaner, sharper, clearer, and higher resolution.
""".trimIndent()

class PhotoEnhancerRepository {

    private fun buildModel(
        aspectRatio: AspectRatio,
        tier: QualityTier
    ): GenerativeModel {
        val imageSize = when (tier) {
            QualityTier.HD -> ImageSize.SIZE_1K
            QualityTier.FULL_HD -> ImageSize.SIZE_2K
            QualityTier.UHD_4K -> ImageSize.SIZE_4K
        }
        val config = generationConfig {
            responseModalities = listOf(ResponseModality.IMAGE)
            imageConfig = ImageConfig.builder()
                .setAspectRatio(aspectRatio)
                .setImageSize(imageSize)
                .build()
        }
        return Firebase.ai.generativeModel(
            modelName = ENHANCEMENT_MODEL_NAME,
            generationConfig = config
        )
    }

    suspend fun enhancePhoto(
        inputBitmap: Bitmap,
        originalWidth: Int,
        originalHeight: Int,
        tier: QualityTier
    ): Bitmap {
        val aspectRatio = matchClosestAspectRatio(originalWidth, originalHeight)
        val model = buildModel(aspectRatio = aspectRatio, tier = tier)
        val promptContent = content {
            image(inputBitmap)
            text(STRICT_IDENTITY_RESTORATION_PROMPT)
        }

        val response = try {
            withTimeout(ENHANCEMENT_TIMEOUT_MS) {
                model.generateContent(promptContent)
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Enhancement timed out after ${ENHANCEMENT_TIMEOUT_MS}ms", e)
            throw e
        } catch (e: RequestTimeoutException) {
            Log.e(TAG, "Enhancement server timeout", e)
            throw e
        } catch (e: QuotaExceededException) {
            Log.e(TAG, "Enhancement quota exceeded", e)
            throw e
        } catch (e: ServerException) {
            Log.e(TAG, "Enhancement server error", e)
            throw e
        } catch (e: CancellationException) {
            throw e
        }

        val imagePart = response.candidates.firstOrNull()
            ?.content?.parts?.filterIsInstance<ImagePart>()
            ?.firstOrNull()

        return imagePart?.image
            ?: throw IllegalStateException("The AI enhancer did not return an enhanced image. Please try again.")
    }

    private fun matchClosestAspectRatio(width: Int, height: Int): AspectRatio {
        if (width <= 0 || height <= 0) return AspectRatio.SQUARE_1x1
        val ratio = width.toFloat() / height.toFloat()
        val candidates = listOf(
            1f to AspectRatio.SQUARE_1x1,
            3f / 4f to AspectRatio.PORTRAIT_3x4,
            4f / 3f to AspectRatio.LANDSCAPE_4x3,
            9f / 16f to AspectRatio.PORTRAIT_9x16,
            16f / 9f to AspectRatio.LANDSCAPE_16x9
        )
        return candidates.minByOrNull { abs(it.first - ratio) }?.second ?: AspectRatio.SQUARE_1x1
    }
}
