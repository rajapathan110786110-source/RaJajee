package com.example.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.media.ExifInterface
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.example.model.OutputFormat
import com.example.model.PhotoMetrics
import com.example.model.QualityTier
import com.example.model.SavedExportResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class DecodedPhoto(
    val bitmap: Bitmap,
    val metrics: PhotoMetrics
)

object PhotoProcessor {

    private val SUPPORTED_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
    private val SUPPORTED_MIMES = setOf("image/jpeg", "image/jpg", "image/png", "image/webp")
    private const val MAX_DECODE_EDGE = 2048
    private const val MAX_AI_INPUT_EDGE = 1536

    fun createCameraCaptureFile(context: Context): Pair<File, Uri> {
        val dir = File(context.cacheDir, "camera_captures").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val file = File(dir, "capture_$stamp.jpg")
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        return file to uri
    }

    fun isSupportedFormat(context: Context, uri: Uri): Boolean {
        val mime = context.contentResolver.getType(uri)?.lowercase(Locale.US)
        if (mime != null && mime in SUPPORTED_MIMES) return true
        val ext = resolveExtension(context, uri, mime)
        return ext == null || ext in SUPPORTED_EXTENSIONS
    }

    suspend fun decodePhoto(context: Context, uri: Uri): Result<DecodedPhoto> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resolver = context.contentResolver
                val mime = resolver.getType(uri)?.lowercase(Locale.US)
                val ext = resolveExtension(context, uri, mime)
                if (mime != null && mime !in SUPPORTED_MIMES && (ext == null || ext !in SUPPORTED_EXTENSIONS)) {
                    throw IllegalArgumentException("Unsupported format. Please select JPG, JPEG, PNG, or WEBP.")
                }

                val fileSize = queryFileSize(context, uri)

                // Read original bounds without allocating full pixels
                val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                resolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, boundsOpts)
                } ?: throw IllegalStateException("Could not open selected image.")

                val rawWidth = boundsOpts.outWidth
                val rawHeight = boundsOpts.outHeight
                if (rawWidth <= 0 || rawHeight <= 0) {
                    throw IllegalStateException("Unable to decode image dimensions.")
                }

                val orientation = resolver.openInputStream(uri)?.use { stream ->
                    runCatching {
                        ExifInterface(stream).getAttributeInt(
                            ExifInterface.TAG_ORIENTATION,
                            ExifInterface.ORIENTATION_NORMAL
                        )
                    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
                } ?: ExifInterface.ORIENTATION_NORMAL

                val sampleSize = calculateInSampleSize(rawWidth, rawHeight, MAX_DECODE_EDGE)
                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val rawBitmap = resolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, decodeOpts)
                } ?: throw IllegalStateException("Unable to decode image bitmap.")

                val rotatedBitmap = applyExifOrientation(rawBitmap, orientation)
                if (rotatedBitmap !== rawBitmap) rawBitmap.recycle()

                val isQuarterTurn = orientation == ExifInterface.ORIENTATION_ROTATE_90 ||
                    orientation == ExifInterface.ORIENTATION_ROTATE_270 ||
                    orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
                    orientation == ExifInterface.ORIENTATION_TRANSVERSE

                val originalWidth = if (isQuarterTurn) rawHeight else rawWidth
                val originalHeight = if (isQuarterTurn) rawWidth else rawHeight
                val formatLabel = resolveFormatLabel(ext, mime, boundsOpts.outMimeType)
                val metrics = analyzeBitmapMetrics(
                    bitmap = rotatedBitmap,
                    originalWidth = originalWidth,
                    originalHeight = originalHeight,
                    formatLabel = formatLabel,
                    fileSizeBytes = fileSize
                )

                DecodedPhoto(bitmap = rotatedBitmap, metrics = metrics)
            }
        }

    /**
     * Immediately removes any temporary camera capture file after decoding into memory.
     */
    fun deleteTempFileSafely(file: File?) {
        if (file == null) return
        runCatching {
            if (file.exists()) {
                file.delete()
            }
        }
    }

    /**
     * Purges any leftover ephemeral camera captures and legacy history cache directories
     * so no uploaded or enhanced photos persist inside app storage.
     */
    suspend fun wipeEphemeralStorage(context: Context) = withContext(Dispatchers.IO) {
        runCatching {
            val captureDir = File(context.cacheDir, "camera_captures")
            if (captureDir.exists()) captureDir.deleteRecursively()
        }
        runCatching {
            val legacyHistoryDir = File(context.filesDir, "history")
            if (legacyHistoryDir.exists()) legacyHistoryDir.deleteRecursively()
        }
        runCatching {
            val legacyDb = context.getDatabasePath("clarity_hd_history.db")
            if (legacyDb.exists()) context.deleteDatabase("clarity_hd_history.db")
        }
    }

    fun prepareInputForAi(source: Bitmap): Bitmap {
        return scaleForMaxEdge(source, MAX_AI_INPUT_EDGE)
    }

    /**
     * Ensures the enhanced bitmap strictly preserves the original photo's exact aspect ratio
     * without stretching faces or distorting geometry.
     */
    fun alignToExactAspectRatio(
        enhanced: Bitmap,
        originalWidth: Int,
        originalHeight: Int
    ): Bitmap {
        if (originalWidth <= 0 || originalHeight <= 0) return enhanced
        val targetRatio = originalWidth.toFloat() / originalHeight.toFloat()
        val currentRatio = enhanced.width.toFloat() / enhanced.height.toFloat()
        if (abs(targetRatio - currentRatio) < 0.008f) return enhanced

        val cropWidth: Int
        val cropHeight: Int
        if (currentRatio > targetRatio) {
            cropHeight = enhanced.height
            cropWidth = (cropHeight * targetRatio).roundToInt().coerceIn(1, enhanced.width)
        } else {
            cropWidth = enhanced.width
            cropHeight = (cropWidth / targetRatio).roundToInt().coerceIn(1, enhanced.height)
        }
        val left = (enhanced.width - cropWidth) / 2
        val top = (enhanced.height - cropHeight) / 2
        return Bitmap.createBitmap(enhanced, left, top, cropWidth, cropHeight)
    }

    fun scaleToTargetTier(
        bitmap: Bitmap,
        originalWidth: Int,
        originalHeight: Int,
        tier: QualityTier
    ): Bitmap {
        val (targetW, targetH) = tier.targetDimensions(originalWidth, originalHeight)
        if (bitmap.width == targetW && bitmap.height == targetH) return bitmap
        val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        val srcRect = Rect(0, 0, bitmap.width, bitmap.height)
        val dstRect = Rect(0, 0, targetW, targetH)
        canvas.drawBitmap(bitmap, srcRect, dstRect, paint)
        return out
    }

    suspend fun saveToGallery(
        context: Context,
        enhancedBitmap: Bitmap,
        originalWidth: Int,
        originalHeight: Int,
        tier: QualityTier,
        format: OutputFormat
    ): Result<SavedExportResult> = withContext(Dispatchers.IO) {
        runCatching {
            val aligned = alignToExactAspectRatio(enhancedBitmap, originalWidth, originalHeight)
            val scaled = scaleToTargetTier(aligned, originalWidth, originalHeight, tier)
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val displayName = "ClarityHD_${stamp}_${tier.shortLabel}.${format.extension}"

            val compressFormat = when (format) {
                OutputFormat.JPG -> Bitmap.CompressFormat.JPEG
                OutputFormat.PNG -> Bitmap.CompressFormat.PNG
                OutputFormat.WEBP -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    @Suppress("DEPRECATION")
                    Bitmap.CompressFormat.WEBP
                }
            }
            val quality = if (format == OutputFormat.PNG) 100 else 95

            var bytesWritten = 0L
            val savedUri: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Images.Media.MIME_TYPE, format.mimeType)
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/ClarityHD")
                    put(MediaStore.Images.Media.WIDTH, scaled.width)
                    put(MediaStore.Images.Media.HEIGHT, scaled.height)
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Could not create MediaStore entry.")
                try {
                    resolver.openOutputStream(uri)?.use { stream ->
                        scaled.compress(compressFormat, quality, stream)
                    } ?: throw IllegalStateException("Could not write image file.")
                    bytesWritten = queryFileSize(context, uri)
                    val publishValues = ContentValues().apply {
                        put(MediaStore.Images.Media.IS_PENDING, 0)
                    }
                    resolver.update(uri, publishValues, null, null)
                    uri
                } catch (e: Exception) {
                    resolver.delete(uri, null, null)
                    throw e
                }
            } else {
                @Suppress("DEPRECATION")
                val picturesDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    "ClarityHD"
                ).apply { mkdirs() }
                val outFile = File(picturesDir, displayName)
                FileOutputStream(outFile).use { stream ->
                    scaled.compress(compressFormat, quality, stream)
                }
                bytesWritten = outFile.length()
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(outFile.absolutePath),
                    arrayOf(format.mimeType),
                    null
                )
                Uri.fromFile(outFile)
            }

            val finalWidth = scaled.width
            val finalHeight = scaled.height
            if (scaled !== aligned && scaled !== enhancedBitmap) scaled.recycle()
            if (aligned !== enhancedBitmap) aligned.recycle()

            val sizeLabel = when {
                bytesWritten >= 1_048_576L -> String.format(Locale.US, "%.1f MB", bytesWritten / 1_048_576.0)
                bytesWritten >= 1024L -> "${bytesWritten / 1024L} KB"
                else -> "Saved"
            }

            SavedExportResult(
                uri = savedUri,
                displayName = displayName,
                width = finalWidth,
                height = finalHeight,
                format = format,
                tier = tier,
                fileSizeLabel = sizeLabel
            )
        }
    }

    fun analyzeBitmapMetrics(
        bitmap: Bitmap,
        originalWidth: Int,
        originalHeight: Int,
        formatLabel: String,
        fileSizeBytes: Long
    ): PhotoMetrics {
        val sample = scaleForMaxEdge(bitmap, 240)
        val w = sample.width
        val h = sample.height
        val pixels = IntArray(w * h)
        sample.getPixels(pixels, 0, w, 0, 0, w, h)

        val luma = FloatArray(w * h)
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            luma[i] = 0.299f * r + 0.587f * g + 0.114f * b
        }

        // Laplacian variance for optical sharpness estimate
        var lapSum = 0.0
        var lapSqSum = 0.0
        var noiseSum = 0.0
        var count = 0
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val idx = row + x
                val center = luma[idx]
                val lap = (4f * center - luma[idx - 1] - luma[idx + 1] - luma[idx - w] - luma[idx + w]).toDouble()
                lapSum += lap
                lapSqSum += lap * lap
                val avgNeighbor = (luma[idx - 1] + luma[idx + 1] + luma[idx - w] + luma[idx + w]) * 0.25f
                noiseSum += abs(center - avgNeighbor)
                count++
            }
        }
        if (sample !== bitmap) sample.recycle()

        val variance = if (count > 0) {
            val mean = lapSum / count
            (lapSqSum / count) - (mean * mean)
        } else 0.0
        val avgNoise = if (count > 0) noiseSum / count else 0.0

        val sharpnessScore = (sqrt(variance.coerceAtLeast(0.0)) * 2.2)
            .roundToInt()
            .coerceIn(12, 98)

        val sharpnessLabel = when {
            sharpnessScore < 35 -> "Soft / Blurry"
            sharpnessScore < 62 -> "Moderate"
            sharpnessScore < 82 -> "Good"
            else -> "Crisp"
        }
        val noiseLabel = when {
            avgNoise > 11.5 -> "High Grain"
            avgNoise > 6.5 -> "Moderate"
            else -> "Low"
        }

        return PhotoMetrics(
            width = originalWidth,
            height = originalHeight,
            formatLabel = formatLabel,
            fileSizeBytes = fileSizeBytes,
            sharpnessScore = sharpnessScore,
            sharpnessLabel = sharpnessLabel,
            noiseLabel = noiseLabel,
            aspectRatioLabel = computeAspectRatioLabel(originalWidth, originalHeight)
        )
    }

    private fun scaleForMaxEdge(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val currentLong = maxOf(bitmap.width, bitmap.height)
        if (currentLong <= maxEdge) return bitmap
        val ratio = maxEdge.toFloat() / currentLong.toFloat()
        val w = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
        val h = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, w, h, true)
    }

    private fun calculateInSampleSize(width: Int, height: Int, maxEdge: Int): Int {
        var sample = 1
        val longEdge = maxOf(width, height)
        while ((longEdge / sample) > maxEdge * 1.5f) {
            sample *= 2
        }
        return sample
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.preScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.preScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun queryFileSize(context: Context, uri: Uri): Long {
        if (uri.scheme == "file") {
            return uri.path?.let { File(it).length() } ?: 0L
        }
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (idx >= 0) cursor.getLong(idx) else 0L
                    } else 0L
                } ?: 0L
        }.getOrDefault(0L)
    }

    private fun resolveExtension(context: Context, uri: Uri, mime: String?): String? {
        val fromMime = mime?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
        if (!fromMime.isNullOrBlank()) return fromMime.lowercase(Locale.US)
        val path = uri.lastPathSegment.orEmpty()
        val dot = path.lastIndexOf('.')
        return if (dot >= 0 && dot < path.length - 1) {
            path.substring(dot + 1).lowercase(Locale.US)
        } else null
    }

    private fun resolveFormatLabel(ext: String?, mime: String?, outMime: String?): String {
        val candidate = (outMime ?: mime ?: ext).orEmpty().lowercase(Locale.US)
        return when {
            candidate.contains("png") -> "PNG"
            candidate.contains("webp") -> "WEBP"
            candidate.contains("jpeg") || candidate.contains("jpg") -> "JPG"
            else -> "IMG"
        }
    }

    private fun computeAspectRatioLabel(w: Int, h: Int): String {
        if (w <= 0 || h <= 0) return "—"
        val ratio = w.toFloat() / h.toFloat()
        val common = listOf(
            1f to "1:1",
            4f / 3f to "4:3",
            3f / 4f to "3:4",
            16f / 9f to "16:9",
            9f / 16f to "9:16",
            3f / 2f to "3:2",
            2f / 3f to "2:3",
            4f / 5f to "4:5",
            5f / 4f to "5:4"
        )
        val closest = common.minByOrNull { abs(it.first - ratio) }
        if (closest != null && abs(closest.first - ratio) < 0.045f) {
            return closest.second
        }
        val d = gcd(w, h)
        val rw = w / d
        val rh = h / d
        return if (rw <= 32 && rh <= 32) "$rw:$rh" else String.format(Locale.US, "%.2f:1", ratio)
    }

    private fun gcd(a: Int, b: Int): Int {
        var x = a
        var y = b
        while (y != 0) {
            val t = y
            y = x % y
            x = t
        }
        return x.coerceAtLeast(1)
    }
}
