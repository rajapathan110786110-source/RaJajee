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
     * Computes exact output dimensions preserving the original aspect ratio.
     */
    fun targetDimensions(originalWidth: Int, originalHeight: Int): Pair<Int, Int> {
        if (originalWidth <= 0 || originalHeight <= 0) return longEdgePx to longEdgePx
        val longEdge = maxOf(originalWidth, originalHeight)
        val targetLong = maxOf(longEdgePx, minOf(longEdge, longEdgePx))
        val scale = targetLong.toDouble() / longEdge.toDouble()
        val w = (originalWidth * scale).roundToInt().coerceAtLeast(1)
        val h = (originalHeight * scale).roundToInt().coerceAtLeast(1)
        return w to h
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

enum class EnhancementStage {
    ANALYZING,
    DENOISING,
    RESTORING,
    UPSCALING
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
        val enhancedBitmap: Bitmap,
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
