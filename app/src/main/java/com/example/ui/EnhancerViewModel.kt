package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.PhotoEnhancerRepository
import com.example.media.PhotoProcessor
import com.example.model.ComparisonMode
import com.example.model.EnhancementStage
import com.example.model.EnhancerScreenState
import com.example.model.OutputFormat
import com.example.model.QualityTier
import com.example.model.SavedExportResult
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

private const val TAG = "EnhancerViewModel"

class EnhancerViewModel(application: Application) : AndroidViewModel(application) {

    private val enhancerRepo = PhotoEnhancerRepository()

    private val _screenState = MutableStateFlow<EnhancerScreenState>(EnhancerScreenState.Home)
    val screenState: StateFlow<EnhancerScreenState> = _screenState.asStateFlow()

    private val _comparisonMode = MutableStateFlow(ComparisonMode.SLIDER)
    val comparisonMode: StateFlow<ComparisonMode> = _comparisonMode.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _isExporting = MutableStateFlow(false)
    val isExporting: StateFlow<Boolean> = _isExporting.asStateFlow()

    private val _showExportSheet = MutableStateFlow(false)
    val showExportSheet: StateFlow<Boolean> = _showExportSheet.asStateFlow()

    private val _isLoadingPhoto = MutableStateFlow(false)
    val isLoadingPhoto: StateFlow<Boolean> = _isLoadingPhoto.asStateFlow()

    private var enhancementJob: Job? = null
    private var stageTickerJob: Job? = null

    init {
        // Ensure zero stale temporary captures or legacy history copies remain on device
        viewModelScope.launch {
            PhotoProcessor.wipeEphemeralStorage(getApplication())
        }
    }

    /**
     * Decodes a user-selected photo strictly into volatile memory.
     * If it originated from a temporary camera capture file, the temp file is deleted immediately after decoding.
     */
    fun onPhotoSelected(uri: Uri, tempFileToDelete: File? = null) {
        val context = getApplication<Application>()
        if (!PhotoProcessor.isSupportedFormat(context, uri)) {
            PhotoProcessor.deleteTempFileSafely(tempFileToDelete)
            _snackbarMessage.value = "Please select a JPG, JPEG, PNG, or WEBP image."
            return
        }
        viewModelScope.launch {
            _isLoadingPhoto.value = true
            try {
                val result = PhotoProcessor.decodePhoto(context, uri)
                result.onSuccess { decoded ->
                    releaseCurrentBitmaps(keep = decoded.bitmap)
                    _screenState.value = EnhancerScreenState.PhotoReady(
                        originalBitmap = decoded.bitmap,
                        metrics = decoded.metrics,
                        selectedTier = QualityTier.FULL_HD
                    )
                }.onFailure { error ->
                    Log.e(TAG, "Failed to decode photo", error)
                    _snackbarMessage.value = error.localizedMessage ?: "Unable to read this image."
                }
            } finally {
                // Always erase temporary camera copy immediately after decoding into memory
                PhotoProcessor.deleteTempFileSafely(tempFileToDelete)
                _isLoadingPhoto.value = false
            }
        }
    }

    fun selectQualityTier(tier: QualityTier) {
        val current = _screenState.value
        if (current is EnhancerScreenState.PhotoReady) {
            _screenState.value = current.copy(selectedTier = tier)
        }
    }

    fun startEnhancement() {
        val current = _screenState.value
        val (original, metrics, tier) = when (current) {
            is EnhancerScreenState.PhotoReady -> Triple(current.originalBitmap, current.metrics, current.selectedTier)
            is EnhancerScreenState.Comparing -> Triple(current.originalBitmap, current.originalMetrics, current.tier)
            is EnhancerScreenState.Error -> {
                val orig = current.originalBitmap ?: return
                val met = current.metrics ?: return
                Triple(orig, met, current.tier)
            }
            else -> return
        }

        enhancementJob?.cancel()
        stageTickerJob?.cancel()

        // Release any prior enhanced copy from memory before starting a new pass
        if (current is EnhancerScreenState.Comparing && current.enhancedBitmap !== original) {
            runCatching {
                if (!current.enhancedBitmap.isRecycled) current.enhancedBitmap.recycle()
            }
        }

        _screenState.value = EnhancerScreenState.Enhancing(
            originalBitmap = original,
            metrics = metrics,
            tier = tier,
            stage = EnhancementStage.ANALYZING
        )

        // Advance visual restoration stages while the real encrypted AI request runs
        stageTickerJob = viewModelScope.launch {
            delay(2_200L)
            updateEnhancingStage(EnhancementStage.DENOISING)
            delay(6_000L)
            updateEnhancingStage(EnhancementStage.RESTORING)
            delay(10_000L)
            updateEnhancingStage(EnhancementStage.UPSCALING)
        }

        enhancementJob = viewModelScope.launch {
            try {
                val aiInput = PhotoProcessor.prepareInputForAi(original)
                val rawEnhanced = try {
                    enhancerRepo.enhancePhoto(
                        inputBitmap = aiInput,
                        originalWidth = metrics.width,
                        originalHeight = metrics.height,
                        tier = tier
                    )
                } finally {
                    if (aiInput !== original && !aiInput.isRecycled) {
                        aiInput.recycle()
                    }
                }

                stageTickerJob?.cancel()

                // Strictly preserve exact original aspect ratio without stretching
                val aligned = PhotoProcessor.alignToExactAspectRatio(
                    enhanced = rawEnhanced,
                    originalWidth = metrics.width,
                    originalHeight = metrics.height
                )
                if (aligned !== rawEnhanced) rawEnhanced.recycle()

                val (targetW, targetH) = tier.targetDimensions(metrics.width, metrics.height)
                val enhancedFinal = if (maxOf(aligned.width, aligned.height) < minOf(targetW, 1920)) {
                    val upscaled = PhotoProcessor.scaleToTargetTier(
                        bitmap = aligned,
                        originalWidth = metrics.width,
                        originalHeight = metrics.height,
                        tier = if (tier == QualityTier.UHD_4K) QualityTier.FULL_HD else tier
                    )
                    if (upscaled !== aligned) aligned.recycle()
                    upscaled
                } else {
                    aligned
                }

                _comparisonMode.value = ComparisonMode.SLIDER
                _screenState.value = EnhancerScreenState.Comparing(
                    originalBitmap = original,
                    enhancedBitmap = enhancedFinal,
                    originalMetrics = metrics,
                    enhancedWidth = targetW,
                    enhancedHeight = targetH,
                    tier = tier,
                    lastSaved = null
                )
            } catch (e: TimeoutCancellationException) {
                stageTickerJob?.cancel()
                Log.e(TAG, "Enhancement timed out", e)
                _screenState.value = EnhancerScreenState.Error(
                    message = "AI enhancement timed out. Please check your connection and try again.",
                    originalBitmap = original,
                    metrics = metrics,
                    tier = tier
                )
            } catch (e: CancellationException) {
                stageTickerJob?.cancel()
                throw e
            } catch (e: QuotaExceededException) {
                stageTickerJob?.cancel()
                Log.e(TAG, "Quota exceeded", e)
                _screenState.value = EnhancerScreenState.Error(
                    message = "AI quota reached or billing upgrade needed on the Firebase project. Please try again later.",
                    originalBitmap = original,
                    metrics = metrics,
                    tier = tier
                )
            } catch (e: RequestTimeoutException) {
                stageTickerJob?.cancel()
                Log.e(TAG, "Request timeout", e)
                _screenState.value = EnhancerScreenState.Error(
                    message = "The enhancement request timed out on the server. Please retry.",
                    originalBitmap = original,
                    metrics = metrics,
                    tier = tier
                )
            } catch (e: ServerException) {
                stageTickerJob?.cancel()
                Log.e(TAG, "Server exception during enhancement", e)
                _screenState.value = EnhancerScreenState.Error(
                    message = e.localizedMessage
                        ?: "AI enhancement service returned an error. Please try again.",
                    originalBitmap = original,
                    metrics = metrics,
                    tier = tier
                )
            } catch (e: Exception) {
                stageTickerJob?.cancel()
                Log.e(TAG, "Enhancement failed", e)
                _screenState.value = EnhancerScreenState.Error(
                    message = e.localizedMessage
                        ?: "Failed to enhance photo. Please try again.",
                    originalBitmap = original,
                    metrics = metrics,
                    tier = tier
                )
            }
        }
    }

    fun cancelEnhancement() {
        enhancementJob?.cancel()
        stageTickerJob?.cancel()
        val current = _screenState.value
        if (current is EnhancerScreenState.Enhancing) {
            _screenState.value = EnhancerScreenState.PhotoReady(
                originalBitmap = current.originalBitmap,
                metrics = current.metrics,
                selectedTier = current.tier
            )
        }
    }

    fun setComparisonMode(mode: ComparisonMode) {
        _comparisonMode.value = mode
    }

    fun setShowExportSheet(show: Boolean) {
        _showExportSheet.value = show
    }

    fun saveEnhancedPhoto(tier: QualityTier, format: OutputFormat) {
        val current = _screenState.value
        if (current !is EnhancerScreenState.Comparing) return
        if (_isExporting.value) return

        viewModelScope.launch {
            _isExporting.value = true
            val result = PhotoProcessor.saveToGallery(
                context = getApplication(),
                enhancedBitmap = current.enhancedBitmap,
                originalWidth = current.originalMetrics.width,
                originalHeight = current.originalMetrics.height,
                tier = tier,
                format = format
            )
            _isExporting.value = false
            _showExportSheet.value = false

            result.onSuccess { saved: SavedExportResult ->
                _screenState.value = current.copy(lastSaved = saved)
                _snackbarMessage.value = "Saved ${saved.tier.label} (${saved.width}×${saved.height}) to Gallery"
            }.onFailure { error ->
                Log.e(TAG, "Failed saving photo to gallery", error)
                _snackbarMessage.value = error.localizedMessage ?: "Could not save photo to Gallery."
            }
        }
    }

    fun returnToReadyOrHome() {
        val current = _screenState.value
        when (current) {
            is EnhancerScreenState.Comparing -> {
                if (current.enhancedBitmap !== current.originalBitmap && !current.enhancedBitmap.isRecycled) {
                    current.enhancedBitmap.recycle()
                }
                _screenState.value = EnhancerScreenState.PhotoReady(
                    originalBitmap = current.originalBitmap,
                    metrics = current.originalMetrics,
                    selectedTier = current.tier
                )
            }
            is EnhancerScreenState.Error -> {
                if (current.originalBitmap != null && current.metrics != null) {
                    _screenState.value = EnhancerScreenState.PhotoReady(
                        originalBitmap = current.originalBitmap,
                        metrics = current.metrics,
                        selectedTier = current.tier
                    )
                } else {
                    goHome()
                }
            }
            else -> goHome()
        }
    }

    fun goHome() {
        enhancementJob?.cancel()
        stageTickerJob?.cancel()
        _showExportSheet.value = false
        releaseCurrentBitmaps(keep = null)
        _screenState.value = EnhancerScreenState.Home
    }

    fun showMessage(message: String) {
        _snackbarMessage.value = message
    }

    fun consumeMessage() {
        _snackbarMessage.value = null
    }

    private fun updateEnhancingStage(stage: EnhancementStage) {
        val current = _screenState.value
        if (current is EnhancerScreenState.Enhancing) {
            _screenState.value = current.copy(stage = stage)
        }
    }

    private fun releaseCurrentBitmaps(keep: Bitmap?) {
        val toRecycle = mutableListOf<Bitmap>()
        when (val current = _screenState.value) {
            is EnhancerScreenState.PhotoReady -> toRecycle += current.originalBitmap
            is EnhancerScreenState.Enhancing -> toRecycle += current.originalBitmap
            is EnhancerScreenState.Comparing -> {
                toRecycle += current.originalBitmap
                toRecycle += current.enhancedBitmap
            }
            is EnhancerScreenState.Error -> current.originalBitmap?.let { toRecycle += it }
            is EnhancerScreenState.Home -> Unit
        }
        toRecycle.distinct().forEach { bmp ->
            if (bmp !== keep && !bmp.isRecycled) {
                runCatching { bmp.recycle() }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        enhancementJob?.cancel()
        stageTickerJob?.cancel()
        releaseCurrentBitmaps(keep = null)
        val cacheDir = File(getApplication<Application>().cacheDir, "camera_captures")
        runCatching {
            if (cacheDir.exists()) cacheDir.deleteRecursively()
        }
    }
}
