package com.example.model

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.Immutable
import kotlin.math.roundToInt

enum class QualityTier(
    val label: String,
    val shortLabel: String,
    val longEdgePx: Int,
    val description: String
) {
    HD(
        label = "HD",
        shortLabel = "HD",
        longEdgePx = 1280,
        description = "Fast crisp clarity · 1280px"
    ),
    FULL_HD(
        label = "Full HD",
        shortLabel = "FHD",
        longEdgePx = 1920,
        description = "Sharp balanced detail · 1920px"
    ),
    UHD_4K(
        label = "4K UHD",
        shortLabel = "4K",
        longEdgePx = 3840,
        description = "Maximum resolution · 3840px"
    );

    /**
     * Computes exact output dimensions preserving the original aspect ratio and orientation.
     * Never silently downscales a photo whose original resolution already exceeds this tier.
     */
    fun targetDimensions(originalWidth: Int, originalHeight: Int): Pair<Int, Int> {
        if (originalWidth <= 0 || originalHeight <= 0) return longEdgePx to longEdgePx
        val longEdge = maxOf(originalWidth, originalHeight)
        val targetLong = maxOf(longEdge, longEdgePx).coerceAtMost(MAX_EXPORT_LONG_EDGE)
        val scale = targetLong.toDouble() / longEdge.toDouble()
        val w = (originalWidth * scale).roundToInt().coerceAtLeast(1)
        val h = (originalHeight * scale).roundToInt().coerceAtLeast(1)
        return w to h
    }

    companion object {
        const val MAX_EXPORT_LONG_EDGE = 4096

        /**
         * Returns a resolution badge ONLY when the actual pixel dimensions genuinely meet it.
         * "4K" is strictly reserved for images with at least 3840 × 2160 (or 2160 × 3840 portrait) pixels.
         */
        fun resolutionBadgeFor(width: Int, height: Int): String? {
            if (width <= 0 || height <= 0) return null
            val longEdge = maxOf(width, height)
            val shortEdge = minOf(width, height)
            return when {
                longEdge >= 3840 && shortEdge >= 2160 -> "4K"
                longEdge >= 1920 && shortEdge >= 1080 -> "Full HD"
                longEdge >= 1280 && shortEdge >= 720 -> "HD"
                else -> null
            }
        }

        fun isTrue4K(width: Int, height: Int): Boolean =
            maxOf(width, height) >= 3840 && minOf(width, height) >= 2160
    }
}

enum class OutputFormat(
    val label: String,
    val extension: String,
    val mimeType: String,
    val subtitle: String
) {
    JPG("JPG", "jpg", "image/jpeg", "95% high quality"),
    PNG("PNG", "png", "image/png", "Lossless detail"),
    WEBP("WEBP", "webp", "image/webp", "95% crisp & compact")
}

enum class ComparisonMode {
    SLIDER,
    SIDE_BY_SIDE
}

enum class AdjustmentCategory {
    FACE,
    CORE,
    COLOR,
    DETAIL
}

enum class EnhancementStage {
    ANALYZING,
    DENOISING,
    RESTORING,
    UPSCALING
}

/**
 * Independent, non-destructive manual editing parameters.
 * Zero defaults guarantee the original photo appearance stays untouched.
 */
@Immutable
data class ManualAdjustments(
    val skinTone: Int = 0,           // 0..100% (natural correction, uneven tone, color cast reduction)
    val skinWarmth: Int = 0,         // -100..+100 (optional fine warmth inside skin regions)
    val skinBrightness: Int = 0,     // -100..+100 (optional subtle brighten/darken inside skin regions)
    val beauty: Int = 0,             // 0..100% (Face Beauty: smoothing, acne/spot reduction, texture kept)
    val faceBrightness: Int = 0,     // 0..100% (gentle natural brightness lift on face/skin)
    val faceDetails: Int = 0,        // 0..100% (micro-detail & natural facial texture clarity)
    val eyeEnhancement: Int = 0,     // 0..100% (eye clarity, iris contrast & catchlight crispness)
    val teethWhitening: Int = 0,     // 0..100% (reduces yellow cast & brightens tooth-like highlights)
    val darkCircleRemoval: Int = 0,  // 0..100% (lifts soft under-eye shadow troughs naturally)
    val brightness: Int = 0,         // -100..+100
    val contrast: Int = 0,           // -100..+100
    val sharpness: Int = 0,          // -100..+100
    val saturation: Int = 0,         // -100..+100
    val warmth: Int = 0,             // -100..+100
    val highlights: Int = 0,         // -100..+100
    val shadows: Int = 0,            // -100..+100
    val denoise: Int = 0,            // 0..100%
    val skinSmoothness: Int = 0      // 0..100%
) {
    val isIdentity: Boolean
        get() = skinTone == 0 &&
            skinWarmth == 0 &&
            skinBrightness == 0 &&
            beauty == 0 &&
            faceBrightness == 0 &&
            faceDetails == 0 &&
            eyeEnhancement == 0 &&
            teethWhitening == 0 &&
            darkCircleRemoval == 0 &&
            brightness == 0 &&
            contrast == 0 &&
            sharpness == 0 &&
            saturation == 0 &&
            warmth == 0 &&
            highlights == 0 &&
            shadows == 0 &&
            denoise == 0 &&
            skinSmoothness == 0

    val activeCount: Int
        get() = listOf(
            skinTone, skinWarmth, skinBrightness,
            beauty, faceBrightness, faceDetails,
            eyeEnhancement, teethWhitening, darkCircleRemoval,
            brightness, contrast, sharpness,
            saturation, warmth, highlights, shadows,
            denoise, skinSmoothness
        ).count { it != 0 }

    val beautyLevelLabel: String
        get() = when {
            beauty <= 0 -> "Original"
            beauty <= 30 -> "Very Light"
            beauty <= 50 -> "Natural"
            beauty <= 70 -> "Moderate"
            else -> "Strong"
        }

    val skinToneLevelLabel: String
        get() = when {
            skinTone <= 0 -> "Original"
            skinTone <= 35 -> "Subtle"
            skinTone <= 70 -> "Balanced"
            else -> "Full Correction"
        }

    val hasSkinToneEdits: Boolean
        get() = skinTone != 0 || skinWarmth != 0 || skinBrightness != 0

    companion object {
        val DEFAULT = ManualAdjustments()

        val NATURAL_BEAUTY = ManualAdjustments(
            beauty = 25,
            skinSmoothness = 20,
            skinTone = 18,
            faceBrightness = 16,
            faceDetails = 30,
            eyeEnhancement = 25,
            teethWhitening = 15,
            darkCircleRemoval = 22,
            sharpness = 20,
            contrast = 12
        )

        val CLEAR_HD_BEAUTY = ManualAdjustments(
            beauty = 45,
            skinSmoothness = 35,
            skinTone = 28,
            faceBrightness = 22,
            faceDetails = 55,
            eyeEnhancement = 45,
            teethWhitening = 25,
            darkCircleRemoval = 40,
            sharpness = 38,
            contrast = 20
        )
    }
}

@Immutable
data class PhotoMetrics(
    val width: Int,
    val height: Int,
    val formatLabel: String,
    val fileSizeBytes: Long,
    val sharpnessScore: Int,
    val sharpnessLabel: String,
    val noiseLabel: String,
    val aspectRatioLabel: String,
) {
    val megapixelsLabel: String
        get() {
            val mp = (width.toLong() * height.toLong()) / 1_000_000.0
            return String.format(java.util.Locale.US, "%.1f MP", mp)
        }

    val resolutionLabel: String
        get() = "$width × $height"

    val fileSizeLabel: String
        get() = when {
            fileSizeBytes >= 1_048_576L -> String.format(
                java.util.Locale.US,
                "%.1f MB",
                fileSizeBytes / 1_048_576.0
            )
            fileSizeBytes >= 1024L -> "${fileSizeBytes / 1024L} KB"
            fileSizeBytes > 0L -> "$fileSizeBytes B"
            else -> "—"
        }
}

@Immutable
data class SavedExportResult(
    val uri: Uri,
    val displayName: String,
    val width: Int,
    val height: Int,
    val format: OutputFormat,
    val tier: QualityTier,
    val fileSizeLabel: String
)

sealed interface EnhancerScreenState {
    data object Home : EnhancerScreenState

    data class PhotoReady(
        val originalBitmap: Bitmap,
        val metrics: PhotoMetrics,
        val selectedTier: QualityTier
    ) : EnhancerScreenState

    data class Enhancing(
        val originalBitmap: Bitmap,
        val metrics: PhotoMetrics,
        val tier: QualityTier,
        val stage: EnhancementStage
    ) : EnhancerScreenState

    data class Comparing(
        val originalBitmap: Bitmap,
        val enhancedBaseBitmap: Bitmap,
        val enhancedBitmap: Bitmap,
        val adjustments: ManualAdjustments = ManualAdjustments.DEFAULT,
        val originalMetrics: PhotoMetrics,
        val enhancedWidth: Int,
        val enhancedHeight: Int,
        val tier: QualityTier,
        val lastSaved: SavedExportResult? = null
    ) : EnhancerScreenState

    data class Adjusting(
        val originalBitmap: Bitmap,
        val enhancedBaseBitmap: Bitmap,
        val previousCommittedBitmap: Bitmap,
        val previousCommittedAdjustments: ManualAdjustments,
        val previewBitmap: Bitmap,
        val adjustments: ManualAdjustments,
        val canUndo: Boolean,
        val canRedo: Boolean,
        val originalMetrics: PhotoMetrics,
        val enhancedWidth: Int,
        val enhancedHeight: Int,
        val tier: QualityTier,
        val lastSaved: SavedExportResult? = null
    ) : EnhancerScreenState

    data class Error(
        val message: String,
        val originalBitmap: Bitmap? = null,
        val metrics: PhotoMetrics? = null,
        val tier: QualityTier = QualityTier.FULL_HD
    ) : EnhancerScreenState
}
