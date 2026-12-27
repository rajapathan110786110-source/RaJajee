package com.example.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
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
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.InputStream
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
    private const val MAX_SOURCE_COPY_BYTES = 100L * 1024L * 1024L // 100 MB safety cap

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

    /**
     * Copies any Android content:// or file:// image URI in a SINGLE streaming pass
     * into a temporary app-private cache file, decodes it safely with full EXIF rotation
     * and ImageDecoder (API 28+) / BitmapFactory fallback, and IMMEDIATELY deletes the
     * temporary copy before returning.
     *
     * Handles Gallery, Google Photos, Files, Downloads, DocumentsUI, and one-shot streams.
     */
    suspend fun decodePhoto(context: Context, uri: Uri): Result<DecodedPhoto> =
        withContext(Dispatchers.IO) {
            var tempCopy: File? = null
            try {
                val resolver = context.contentResolver
                val queriedMime = runCatching { resolver.getType(uri)?.lowercase(Locale.US) }.getOrNull()
                val queriedExt = resolveExtension(context, uri, queriedMime)
                val queriedSize = queryFileSize(context, uri)

                // Single-pass copy into seekable private temp file so one-shot content:// URIs never fail
                val decodeDir = File(context.cacheDir, "decode_tmp").apply { mkdirs() }
                val tmp = File(decodeDir, "sel_${System.nanoTime()}.tmp")
                tempCopy = tmp

                val bytesCopied = copyUriToTempFile(context, uri, tmp)
                if (bytesCopied <= 0L) {
                    return@withContext Result.failure(
                        IllegalStateException("The selected photo appears empty or could not be read.")
                    )
                }

                // Detect true image format from actual file header bytes (handles generic MIME providers)
                val detectedFormat = detectFormatFromMagicBytes(tmp)
                val actualFileSize = if (queriedSize > 0L) queriedSize else bytesCopied
                if (detectedFormat == null) {
                    val hint = detectOtherKnownFormat(tmp) ?: queriedExt?.uppercase(Locale.US)
                    val msg = if (hint != null && hint !in setOf("JPG", "JPEG", "PNG", "WEBP")) {
                        "Unsupported format ($hint). Please choose a JPG, JPEG, PNG, or WEBP photo."
                    } else {
                        "Unable to read this image. Please choose a valid JPG, JPEG, PNG, or WEBP photo."
                    }
                    return@withContext Result.failure(IllegalArgumentException(msg))
                }

                // Read dimensions reliably without allocating full pixel memory
                val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(tmp.absolutePath, boundsOpts)
                val rawWidth = boundsOpts.outWidth
                val rawHeight = boundsOpts.outHeight
                val outMime = boundsOpts.outMimeType?.lowercase(Locale.US)

                if (rawWidth <= 0 || rawHeight <= 0) {
                    return@withContext Result.failure(
                        IllegalArgumentException("Unable to decode image dimensions. Please try another JPG, JPEG, PNG, or WEBP photo.")
                    )
                }

                val decodedResult = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    decodeWithImageDecoder(tmp, MAX_DECODE_EDGE)
                        ?: decodeWithBitmapFactory(tmp, rawWidth, rawHeight, MAX_DECODE_EDGE)
                } else {
                    decodeWithBitmapFactory(tmp, rawWidth, rawHeight, MAX_DECODE_EDGE)
                }

                val (finalBitmap, originalWidth, originalHeight) = decodedResult
                    ?: return@withContext Result.failure(
                        IllegalStateException("Could not decode image pixels. The photo may be corrupted or too large.")
                    )

                val formatLabel = detectedFormat ?: resolveFormatLabel(queriedExt, queriedMime, outMime)
                val metrics = analyzeBitmapMetrics(
                    bitmap = finalBitmap,
                    originalWidth = originalWidth,
                    originalHeight = originalHeight,
                    formatLabel = formatLabel,
                    fileSizeBytes = actualFileSize
                )

                Result.success(DecodedPhoto(bitmap = finalBitmap, metrics = metrics))
            } catch (e: SecurityException) {
                Result.failure(
                    SecurityException("Permission to read the selected photo was denied. Please pick it again.", e)
                )
            } catch (e: FileNotFoundException) {
                Result.failure(
                    FileNotFoundException("The selected photo could not be found. It may have been moved or deleted.")
                )
            } catch (e: OutOfMemoryError) {
                System.gc()
                Result.failure(
                    IllegalStateException("This image is too large for available memory. Please try a smaller photo.", e)
                )
            } catch (e: Exception) {
                Result.failure(
                    IllegalStateException(
                        e.localizedMessage?.takeIf { it.isNotBlank() }
                            ?: "Could not open the selected image. Please try another photo.",
                        e
                    )
                )
            } finally {
                // ALWAYS delete temporary copy immediately after decoding
                deleteTempFileSafely(tempCopy)
            }
        }

    private fun copyUriToTempFile(context: Context, uri: Uri, destination: File): Long {
        val resolver = context.contentResolver
        val inputStream: InputStream = openReliableInputStream(resolver, uri)
            ?: throw IllegalStateException("Could not open the selected photo stream from provider.")

        return inputStream.use { input ->
            FileOutputStream(destination).use { output ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_SOURCE_COPY_BYTES) {
                        throw IllegalArgumentException("Selected image exceeds the 100 MB safety limit.")
                    }
                    output.write(buffer, 0, read)
                }
                output.flush()
                total
            }
        }
    }

    private fun openReliableInputStream(
        resolver: android.content.ContentResolver,
        uri: Uri
    ): InputStream? {
        // Attempt 1: Standard ContentResolver stream (handles Gallery, Google Photos, SAF, FileProvider)
        runCatching { resolver.openInputStream(uri) }.getOrNull()?.let { return it }

        // Attempt 2: Direct ParcelFileDescriptor read (handles certain OEM Gallery & Files providers)
        runCatching {
            val pfd = resolver.openFileDescriptor(uri, "r") ?: return@runCatching null
            return object : FileInputStream(pfd.fileDescriptor) {
                override fun close() {
                    try {
                        super.close()
                    } finally {
                        runCatching { pfd.close() }
                    }
                }
            }
        }.getOrNull()?.let { return it }

        // Attempt 3: Direct FileInputStream ONLY if caller provided a plain file:// URI
        if (uri.scheme == "file") {
            val path = uri.path ?: return null
            val f = File(path)
            if (f.exists() && f.canRead()) {
                return FileInputStream(f)
            }
        }
        return null
    }

    private fun decodeWithImageDecoder(
        file: File,
        maxEdge: Int
    ): Triple<Bitmap, Int, Int>? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        return runCatching {
            var orientedW = 0
            var orientedH = 0
            val source = ImageDecoder.createSource(file)
            val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.isMutableRequired = false
                // ImageDecoder automatically accounts for EXIF orientation in info.size!
                orientedW = info.size.width
                orientedH = info.size.height
                val longEdge = maxOf(orientedW, orientedH)
                if (longEdge > maxEdge) {
                    val ratio = maxEdge.toFloat() / longEdge.toFloat()
                    val targetW = (orientedW * ratio).roundToInt().coerceAtLeast(1)
                    val targetH = (orientedH * ratio).roundToInt().coerceAtLeast(1)
                    decoder.setTargetSize(targetW, targetH)
                }
            }
            val argb = if (bitmap.config != Bitmap.Config.ARGB_8888) {
                bitmap.copy(Bitmap.Config.ARGB_8888, false).also { bitmap.recycle() }
            } else {
                bitmap
            }
            Triple(argb, orientedW.coerceAtLeast(argb.width), orientedH.coerceAtLeast(argb.height))
        }.getOrNull()
    }

    private fun decodeWithBitmapFactory(
        file: File,
        rawWidth: Int,
        rawHeight: Int,
        maxEdge: Int
    ): Triple<Bitmap, Int, Int>? {
        val orientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val sampleSize = calculateInSampleSize(rawWidth, rawHeight, maxEdge)
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return null
        val rotated = applyExifOrientation(decoded, orientation)
        if (rotated !== decoded) decoded.recycle()

        // Ensure decoded preview never exceeds maxEdge on either side
        val bounded = scaleForMaxEdge(rotated, maxEdge)
        if (bounded !== rotated) rotated.recycle()

        val isQuarterTurn = orientation == ExifInterface.ORIENTATION_ROTATE_90 ||
            orientation == ExifInterface.ORIENTATION_ROTATE_270 ||
            orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
            orientation == ExifInterface.ORIENTATION_TRANSVERSE
        val orientedW = if (isQuarterTurn) rawHeight else rawWidth
        val orientedH = if (isQuarterTurn) rawWidth else rawHeight
        return Triple(bounded, orientedW, orientedH)
    }

    internal fun detectFormatFromMagicBytes(header: ByteArray, length: Int): String? {
        if (length >= 3 &&
            (header[0].toInt() and 0xFF) == 0xFF &&
            (header[1].toInt() and 0xFF) == 0xD8 &&
            (header[2].toInt() and 0xFF) == 0xFF
        ) {
            return "JPG"
        }
        if (length >= 8 &&
            (header[0].toInt() and 0xFF) == 0x89 &&
            header[1] == 0x50.toByte() &&
            header[2] == 0x4E.toByte() &&
            header[3] == 0x47.toByte() &&
            header[4] == 0x0D.toByte() &&
            header[5] == 0x0A.toByte() &&
            header[6] == 0x1A.toByte() &&
            header[7] == 0x0A.toByte()
        ) {
            return "PNG"
        }
        if (length >= 12 &&
            header[0] == 'R'.code.toByte() &&
            header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() &&
            header[3] == 'F'.code.toByte() &&
            header[8] == 'W'.code.toByte() &&
            header[9] == 'E'.code.toByte() &&
            header[10] == 'B'.code.toByte() &&
            header[11] == 'P'.code.toByte()
        ) {
            return "WEBP"
        }
        return null
    }

    private fun detectFormatFromMagicBytes(file: File): String? {
        return runCatching {
            val header = ByteArray(16)
            val read = FileInputStream(file).use { it.read(header) }
            if (read <= 0) null else detectFormatFromMagicBytes(header, read)
        }.getOrNull()
    }

    private fun detectOtherKnownFormat(file: File): String? {
        return runCatching {
            val header = ByteArray(16)
            val read = FileInputStream(file).use { it.read(header) }
            if (read < 6) return@runCatching null
            val ascii = String(header, 0, read, Charsets.US_ASCII)
            when {
                ascii.startsWith("GIF87a") || ascii.startsWith("GIF89a") -> "GIF"
                ascii.startsWith("BM") -> "BMP"
                ascii.startsWith("%PDF") -> "PDF"
                read >= 12 && ascii.substring(4, 8) == "ftyp" -> {
                    val brand = ascii.substring(8, 12).lowercase(Locale.US)
                    if (brand.startsWith("hei") || brand.startsWith("mif") || brand.startsWith("msf")) "HEIC" else "VIDEO/MEDIA"
                }
                else -> null
            }
        }.getOrNull()
    }

    /**
     * Immediately removes any temporary processing or camera capture file.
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
     * Purges any leftover ephemeral camera captures, decode temp files, and legacy history caches.
     */
    suspend fun wipeEphemeralStorage(context: Context) = withContext(Dispatchers.IO) {
        listOf(
            File(context.cacheDir, "camera_captures"),
            File(context.cacheDir, "decode_tmp"),
            File(context.filesDir, "history")
        ).forEach { dir ->
            runCatching { if (dir.exists()) dir.deleteRecursively() }
        }
        runCatching {
            val legacyDb = context.getDatabasePath("clarity_hd_history.db")
            if (legacyDb.exists()) context.deleteDatabase("clarity_hd_history.db")
        }
    }

    /**
     * Saves the enhanced photo privately to the phone gallery (Pictures/ClarityHD)
     * with exact aspect ratio preservation using Catmull-Rom bicubic scaling.
     * Never overwrites the user's original photo.
     */
    suspend fun saveToGallery(
        context: Context,
        enhancedBitmap: Bitmap,
        originalWidth: Int,
        originalHeight: Int,
        tier: QualityTier,
        format: OutputFormat
    ): Result<SavedExportResult> = withContext(Dispatchers.IO) {
        runCatching {
            val (targetW, targetH) = tier.targetDimensions(originalWidth, originalHeight)
            val scaled = if (enhancedBitmap.width == targetW && enhancedBitmap.height == targetH) {
                enhancedBitmap
            } else {
                LocalHdEnhancer.scaleBicubicCatmullRom(enhancedBitmap, targetW, targetH)
            }

            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val realTag = QualityTier.resolutionBadgeFor(scaled.width, scaled.height)
                ?.replace(" ", "")
                ?: "${scaled.width}x${scaled.height}"
            val displayName = "ClarityHD_${stamp}_${realTag}.${format.extension}"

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
            if (scaled !== enhancedBitmap) scaled.recycle()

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
