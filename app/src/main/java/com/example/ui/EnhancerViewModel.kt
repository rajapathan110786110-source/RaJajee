package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.media.AdjustmentSession
import com.example.media.LocalHdEnhancer
import com.example.media.PhotoProcessor
import com.example.model.ComparisonMode
import com.example.model.EnhancementStage
import com.example.model.EnhancerScreenState
import com.example.model.ManualAdjustments
import com.example.model.OutputFormat
import com.example.model.QualityTier
import com.example.model.SavedExportResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val TAG = "EnhancerViewModel"
private const val LIVE_ADJUST_MAX_EDGE = 768
private const val MAX_UNDO_HISTORY = 40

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
    private var liveRenderJob: Job? = null
    private var adjustmentSession: AdjustmentSession? = null

    private val undoStack = ArrayDeque<ManualAdjustments>()
    private val redoStack = ArrayDeque<ManualAdjustments>()
    private var gestureStartSnapshot: ManualAdjustments? = null

    init {
        viewModelScope.launch {
            PhotoProcessor.wipeEphemeralStorage(getApplication())
        }
    }

    fun onPhotoSelected(uri: Uri, tempFileToDelete: File? = null) {
        val context = getApplication<Application>()
        viewModelScope.launch {
            _isLoadingPhoto.value = true
            try {
                val result = PhotoProcessor.decodePhoto(context, uri)
                result.onSuccess { decoded ->
                    clearAdjustmentState()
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
            is EnhancerScreenState.Adjusting -> Triple(current.originalBitmap, current.originalMetrics, current.tier)
            is EnhancerScreenState.Error -> {
                val orig = current.originalBitmap ?: return
                val met = current.metrics ?: return
                Triple(orig, met, current.tier)
            }
            else -> return
        }

        enhancementJob?.cancel()
        clearAdjustmentState()
        releaseCurrentBitmaps(keep = original)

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
                    enhancedBaseBitmap = enhancedFinal,
                    enhancedBitmap = enhancedFinal,
                    adjustments = ManualAdjustments.DEFAULT,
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

    // -----------------------------------------------------------------------------------------
    // Manual Adjustment Controls (100% live, non-destructive, undo/redo/reset/apply)
    // -----------------------------------------------------------------------------------------

    fun openManualAdjust() {
        val current = _screenState.value
        if (current !is EnhancerScreenState.Comparing) return

        undoStack.clear()
        redoStack.clear()
        gestureStartSnapshot = null

        viewModelScope.launch {
            val session = withContext(Dispatchers.Default) {
                AdjustmentSession(current.enhancedBaseBitmap, maxWorkingEdge = LIVE_ADJUST_MAX_EDGE)
            }
            adjustmentSession = session
            val initialPreview = withContext(Dispatchers.Default) {
                session.render(current.adjustments)
            }
            _screenState.value = EnhancerScreenState.Adjusting(
                originalBitmap = current.originalBitmap,
                enhancedBaseBitmap = current.enhancedBaseBitmap,
                previousCommittedBitmap = current.enhancedBitmap,
                previousCommittedAdjustments = current.adjustments,
                previewBitmap = initialPreview,
                adjustments = current.adjustments,
                canUndo = false,
                canRedo = false,
                originalMetrics = current.originalMetrics,
                enhancedWidth = current.enhancedWidth,
                enhancedHeight = current.enhancedHeight,
                tier = current.tier,
                lastSaved = current.lastSaved
            )
        }
    }

    fun beginAdjustmentGesture() {
        val current = _screenState.value as? EnhancerScreenState.Adjusting ?: return
        if (gestureStartSnapshot == null) {
            gestureStartSnapshot = current.adjustments
        }
    }

    fun updateAdjustment(transform: (ManualAdjustments) -> ManualAdjustments) {
        val current = _screenState.value as? EnhancerScreenState.Adjusting ?: return
        if (gestureStartSnapshot == null) {
            gestureStartSnapshot = current.adjustments
        }
        val next = transform(current.adjustments)
        if (next == current.adjustments) return
        _screenState.value = current.copy(adjustments = next)
        scheduleLivePreviewRender(next)
    }

    fun finishAdjustmentGesture() {
        val current = _screenState.value as? EnhancerScreenState.Adjusting ?: return
        val startSnap = gestureStartSnapshot
        gestureStartSnapshot = null
        if (startSnap != null && startSnap != current.adjustments) {
            pushUndo(startSnap)
            redoStack.clear()
            _screenState.value = current.copy(
                canUndo = undoStack.isNotEmpty(),
                canRedo = false
            )
        }
    }

    fun resetSingleAdjustment(transform: (ManualAdjustments) -> ManualAdjustments) {
        val current = _screenState.value as? EnhancerScreenState.Adjusting ?: return
        val next = transform(current.adjustments)
        if (next == current.adjustments) return
        pushUndo(current.adjustments)
        redoStack.clear()
        _screenState.value = current.copy(
            adjustments = next,
            canUndo = undoStack.isNotEmpty(),
            canRedo = false
        )
        scheduleLivePreviewRender(next)
    }

    fun undoAdjustment() {
        val current = _screenState.value as? EnhancerScreenState.Adjusting ?: return
        if (undoStack.isEmpty()) return
        val previous = undoStack.removeLast()
        redoStack.addLast(current.adjustments)
        _screenState.value = current.copy(
            adjustments = previous,
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty()
        )
        scheduleLivePreviewRender(previous)
    }

    fun redoAdjustment() {
        val current = _screenState.value as? EnhancerScreenState.Adjusting ?: return
        if (redoStack.isEmpty()) return
        val next = redoStack.removeLast()
        pushUndo(current.adjustments)
        _screenState.value = current.copy(
            adjustments = next,
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty()
        )
        scheduleLivePreviewRender(next)
    }

    fun resetAllAdjustments() {
        val current = _screenState.value as? EnhancerScreenState.Adjusting ?: return
        if (current.adjustments.isIdentity) return
        pushUndo(current.adjustments)
        redoStack.clear()
        val reset = ManualAdjustments.DEFAULT
        _screenState.value = current.copy(
            adjustments = reset,
            canUndo = undoStack.isNotEmpty(),
            canRedo = false
        )
        scheduleLivePreviewRender(reset)
    }

    fun applyPreset(preset: ManualAdjustments) {
        val current = _screenState.value as? EnhancerScreenState.Adjusting ?: return
        if (current.adjustments == preset) return
        pushUndo(current.adjustments)
        redoStack.clear()
        _screenState.value = current.copy(
            adjustments = preset,
            canUndo = undoStack.isNotEmpty(),
            canRedo = false
        )
        scheduleLivePreviewRender(preset)
    }

    fun applyAdjustments() {
        val current = _screenState.value as? EnhancerScreenState.Adjusting ?: return
        liveRenderJob?.cancel()
        viewModelScope.launch {
            _isLoadingPhoto.value = true
            try {
                val committed = withContext(Dispatchers.Default) {
                    if (current.adjustments.isIdentity) {
                        current.enhancedBaseBitmap
                    } else {
                        AdjustmentSession.applyOnce(current.enhancedBaseBitmap, current.adjustments)
                    }
                }
                // Recycle old preview & superseded committed bitmap safely
                if (current.previewBitmap !== current.enhancedBaseBitmap &&
                    current.previewBitmap !== current.previousCommittedBitmap &&
                    !current.previewBitmap.isRecycled
                ) {
                    runCatching { current.previewBitmap.recycle() }
                }
                if (current.previousCommittedBitmap !== current.enhancedBaseBitmap &&
                    current.previousCommittedBitmap !== committed &&
                    !current.previousCommittedBitmap.isRecycled
                ) {
                    runCatching { current.previousCommittedBitmap.recycle() }
                }

                clearAdjustmentState()
                _screenState.value = EnhancerScreenState.Comparing(
                    originalBitmap = current.originalBitmap,
                    enhancedBaseBitmap = current.enhancedBaseBitmap,
                    enhancedBitmap = committed,
                    adjustments = current.adjustments,
                    originalMetrics = current.originalMetrics,
                    enhancedWidth = current.enhancedWidth,
                    enhancedHeight = current.enhancedHeight,
                    tier = current.tier,
                    lastSaved = current.lastSaved
                )
            } finally {
                _isLoadingPhoto.value = false
            }
        }
    }

    fun cancelAdjustments() {
        val current = _screenState.value as? EnhancerScreenState.Adjusting ?: return
        liveRenderJob?.cancel()
        if (current.previewBitmap !== current.enhancedBaseBitmap &&
            current.previewBitmap !== current.previousCommittedBitmap &&
            !current.previewBitmap.isRecycled
        ) {
            runCatching { current.previewBitmap.recycle() }
        }
        clearAdjustmentState()
        _screenState.value = EnhancerScreenState.Comparing(
            originalBitmap = current.originalBitmap,
            enhancedBaseBitmap = current.enhancedBaseBitmap,
            enhancedBitmap = current.previousCommittedBitmap,
            adjustments = current.previousCommittedAdjustments,
            originalMetrics = current.originalMetrics,
            enhancedWidth = current.enhancedWidth,
            enhancedHeight = current.enhancedHeight,
            tier = current.tier,
            lastSaved = current.lastSaved
        )
    }

    private fun scheduleLivePreviewRender(adjustments: ManualAdjustments) {
        val session = adjustmentSession ?: return
        liveRenderJob?.cancel()
        liveRenderJob = viewModelScope.launch {
            val rendered = withContext(Dispatchers.Default) {
                session.render(adjustments)
            }
            val current = _screenState.value
            if (current is EnhancerScreenState.Adjusting) {
                val oldPreview = current.previewBitmap
                _screenState.value = current.copy(previewBitmap = rendered)
                if (oldPreview !== rendered &&
                    oldPreview !== current.enhancedBaseBitmap &&
                    oldPreview !== current.previousCommittedBitmap &&
                    !oldPreview.isRecycled
                ) {
                    runCatching { oldPreview.recycle() }
                }
            } else if (!rendered.isRecycled) {
                rendered.recycle()
            }
        }
    }

    private fun pushUndo(snapshot: ManualAdjustments) {
        undoStack.addLast(snapshot)
        while (undoStack.size > MAX_UNDO_HISTORY) {
            undoStack.removeFirst()
        }
    }

    private fun clearAdjustmentState() {
        liveRenderJob?.cancel()
        adjustmentSession = null
        gestureStartSnapshot = null
        undoStack.clear()
        redoStack.clear()
    }

    // -----------------------------------------------------------------------------------------
    // Comparison & Export
    // -----------------------------------------------------------------------------------------

    fun setComparisonMode(mode: ComparisonMode) {
        _comparisonMode.value = mode
    }

    fun setShowExportSheet(show: Boolean) {
        _showExportSheet.value = show
    }

    fun saveEnhancedPhoto(tier: QualityTier, format: OutputFormat) {
        val current = _screenState.value
        val (baseBitmap, activeAdjustments, metrics) = when (current) {
            is EnhancerScreenState.Comparing ->
                Triple(current.enhancedBaseBitmap, current.adjustments, current.originalMetrics)
            is EnhancerScreenState.Adjusting ->
                Triple(current.enhancedBaseBitmap, current.adjustments, current.originalMetrics)
            else -> return
        }
        if (_isExporting.value) return

        viewModelScope.launch {
            _isExporting.value = true
            try {
                // Apply exact active adjustments at full base resolution before HD/FHD/4K bicubic save
                val finalForExport = withContext(Dispatchers.Default) {
                    if (activeAdjustments.isIdentity) {
                        baseBitmap
                    } else {
                        AdjustmentSession.applyOnce(baseBitmap, activeAdjustments)
                    }
                }
                val result = PhotoProcessor.saveToGallery(
                    context = getApplication(),
                    enhancedBitmap = finalForExport,
                    originalWidth = metrics.width,
                    originalHeight = metrics.height,
                    tier = tier,
                    format = format
                )
                if (finalForExport !== baseBitmap && !finalForExport.isRecycled) {
                    finalForExport.recycle()
                }
                _showExportSheet.value = false

                result.onSuccess { saved: SavedExportResult ->
                    when (val latest = _screenState.value) {
                        is EnhancerScreenState.Comparing ->
                            _screenState.value = latest.copy(lastSaved = saved)
                        is EnhancerScreenState.Adjusting ->
                            _screenState.value = latest.copy(lastSaved = saved)
                        else -> Unit
                    }
                    _snackbarMessage.value = "Saved ${saved.tier.label} (${saved.width}×${saved.height}) to Gallery"
                }.onFailure { error ->
                    Log.e(TAG, "Failed saving photo to gallery", error)
                    _snackbarMessage.value = error.localizedMessage ?: "Could not save photo to Gallery."
                }
            } finally {
                _isExporting.value = false
            }
        }
    }

    fun returnToReadyOrHome() {
        val current = _screenState.value
        when (current) {
            is EnhancerScreenState.Comparing -> {
                val orig = current.originalBitmap
                releaseCurrentBitmaps(keep = orig)
                _screenState.value = EnhancerScreenState.PhotoReady(
                    originalBitmap = orig,
                    metrics = current.originalMetrics,
                    selectedTier = current.tier
                )
            }
            is EnhancerScreenState.Adjusting -> cancelAdjustments()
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
        clearAdjustmentState()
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
                toRecycle += current.enhancedBaseBitmap
                toRecycle += current.enhancedBitmap
            }
            is EnhancerScreenState.Adjusting -> {
                toRecycle += current.originalBitmap
                toRecycle += current.enhancedBaseBitmap
                toRecycle += current.previousCommittedBitmap
                toRecycle += current.previewBitmap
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
        clearAdjustmentState()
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
