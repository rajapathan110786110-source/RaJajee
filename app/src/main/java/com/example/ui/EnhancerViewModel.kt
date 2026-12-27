package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.media.LocalHdEnhancer
import com.example.media.PhotoProcessor
import com.example.model.ComparisonMode
import com.example.model.EnhancementStage
import com.example.model.EnhancerScreenState
import com.example.model.OutputFormat
import com.example.model.QualityTier
import com.example.model.SavedExportResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

private const val TAG = "EnhancerViewModel"

class EnhancerViewModel(application: Application) : AndroidViewModel(application) {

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

    init {
        viewModelScope.launch {
            PhotoProcessor.wipeEphemeralStorage(getApplication())
        }
    }

    /**
     * Reads and decodes the selected photo URI (content:// or file://) safely in a single pass
     * into volatile memory, immediately showing its preview on success.
     * Any temporary camera capture copy is deleted immediately in finally {}.
     */
    fun onPhotoSelected(uri: Uri, tempFileToDelete: File? = null) {
        val context = getApplication<Application>()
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
                    Log.e(TAG, "Failed to open/decode selected photo: $uri", error)
                    _snackbarMessage.value = error.localizedMessage
                        ?.takeIf { it.isNotBlank() }
                        ?: "Could not open selected image. Please try another JPG, JPEG, PNG, or WEBP photo."
                }
            } finally {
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

        // Release any prior enhanced copy before running a new local restoration pass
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

        enhancementJob = viewModelScope.launch {
            try {
                val enhancedFinal = LocalHdEnhancer.enhance(
                    source = original,
                    originalWidth = metrics.width,
                    originalHeight = metrics.height,
                    tier = tier,
                    onStageChanged = { stage -> updateEnhancingStage(stage) }
                )

                val (targetW, targetH) = tier.targetDimensions(metrics.width, metrics.height)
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
            } catch (e: CancellationException) {
                throw e
            } catch (e: OutOfMemoryError) {
                System.gc()
                Log.e(TAG, "Out of memory during local HD enhancement", e)
                _screenState.value = EnhancerScreenState.Error(
                    message = "Not enough device memory to process at this resolution. Please try HD or Full HD.",
                    originalBitmap = original,
                    metrics = metrics,
                    tier = tier
                )
            } catch (e: Exception) {
                Log.e(TAG, "Local enhancement failed", e)
                _screenState.value = EnhancerScreenState.Error(
                    message = e.localizedMessage
                        ?: "Could not enhance this photo on device. Please try again.",
                    originalBitmap = original,
                    metrics = metrics,
                    tier = tier
                )
            }
        }
    }

    fun cancelEnhancement() {
        enhancementJob?.cancel()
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
        releaseCurrentBitmaps(keep = null)
        val app = getApplication<Application>()
        listOf(
            File(app.cacheDir, "camera_captures"),
            File(app.cacheDir, "decode_tmp")
        ).forEach { dir ->
            runCatching { if (dir.exists()) dir.deleteRecursively() }
        }
    }
}
