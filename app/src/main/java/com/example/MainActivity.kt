package com.example

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.media.PhotoProcessor
import com.example.model.EnhancerScreenState
import com.example.ui.EnhancerViewModel
import com.example.ui.components.ExportBottomSheet
import com.example.ui.screens.ComparisonScreen
import com.example.ui.screens.EnhancingScreen
import com.example.ui.screens.ErrorScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.ManualAdjustScreen
import com.example.ui.screens.PhotoReadyScreen
import com.example.ui.theme.ClarityHDTheme
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        setContent {
            ClarityHDTheme {
                ClarityHDApp()
            }
        }
    }
}

@Composable
private fun ClarityHDApp(
    viewModel: EnhancerViewModel = viewModel()
) {
    val context = LocalContext.current
    val screenState by viewModel.screenState.collectAsStateWithLifecycle()
    val comparisonMode by viewModel.comparisonMode.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()
    val showExportSheet by viewModel.showExportSheet.collectAsStateWithLifecycle()
    val isExporting by viewModel.isExporting.collectAsStateWithLifecycle()
    val isLoadingPhoto by viewModel.isLoadingPhoto.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var pendingCameraCapture by remember { mutableStateOf<Pair<File, Uri>?>(null) }

    fun handlePickedUri(uri: Uri?) {
        if (uri == null) return // User cancelled selection gracefully
        // Best-effort read-grant stability if provider supports persistable permissions
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        viewModel.onPhotoSelected(uri)
    }

    // Primary picker: zero-permission Android Photo Picker (single photo only)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        handlePickedUri(uri)
    }

    // Fallback picker: Storage Access Framework (Gallery, Google Photos, Files, Downloads)
    val safDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        handlePickedUri(uri)
    }

    // Camera capture launcher via ephemeral FileProvider cache file (deleted immediately after decoding)
    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val capture = pendingCameraCapture
        pendingCameraCapture = null
        if (capture != null) {
            val (tempFile, uri) = capture
            if (success) {
                viewModel.onPhotoSelected(uri = uri, tempFileToDelete = tempFile)
            } else {
                PhotoProcessor.deleteTempFileSafely(tempFile)
            }
        }
    }

    fun launchCameraCapture() {
        runCatching {
            val capture = PhotoProcessor.createCameraCaptureFile(context)
            pendingCameraCapture = capture
            cameraLauncher.launch(capture.second)
        }.onFailure {
            PhotoProcessor.deleteTempFileSafely(pendingCameraCapture?.first)
            pendingCameraCapture = null
            viewModel.showMessage(context.getString(R.string.error_camera_unavailable))
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchCameraCapture()
        } else {
            viewModel.showMessage(context.getString(R.string.error_camera_denied))
        }
    }

    fun onCameraClick() {
        val hasPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPermission) {
            launchCameraCapture()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    fun onGalleryClick() {
        try {
            photoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        } catch (_: ActivityNotFoundException) {
            runCatching {
                safDocumentLauncher.launch(arrayOf("image/jpeg", "image/png", "image/webp", "image/*"))
            }.onFailure {
                viewModel.showMessage(context.getString(R.string.error_picker_unavailable))
            }
        } catch (_: Exception) {
            runCatching {
                safDocumentLauncher.launch(arrayOf("image/jpeg", "image/png", "image/webp", "image/*"))
            }.onFailure {
                viewModel.showMessage(context.getString(R.string.error_picker_unavailable))
            }
        }
    }

    LaunchedEffect(snackbarMessage) {
        val msg = snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.consumeMessage()
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.navigationBarsPadding()
            )
        }
    ) { _ ->
        Box(modifier = Modifier.fillMaxSize()) {
            AnimatedContent(
                targetState = screenState,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                contentKey = { it::class.java.simpleName },
                label = "screen_transition"
            ) { state ->
                when (state) {
                    is EnhancerScreenState.Home -> {
                        HomeScreen(
                            onUploadClick = ::onGalleryClick,
                            onCameraClick = ::onCameraClick
                        )
                    }

                    is EnhancerScreenState.PhotoReady -> {
                        PhotoReadyScreen(
                            state = state,
                            onSelectTier = viewModel::selectQualityTier,
                            onEnhanceClick = viewModel::startEnhancement,
                            onReplaceClick = ::onGalleryClick,
                            onBack = viewModel::goHome
                        )
                    }

                    is EnhancerScreenState.Enhancing -> {
                        EnhancingScreen(
                            state = state,
                            onCancel = viewModel::cancelEnhancement
                        )
                    }

                    is EnhancerScreenState.Comparing -> {
                        ComparisonScreen(
                            state = state,
                            comparisonMode = comparisonMode,
                            onModeChange = viewModel::setComparisonMode,
                            onAdjustClick = viewModel::openManualAdjust,
                            onSaveClick = { viewModel.setShowExportSheet(true) },
                            onEnhanceAgain = viewModel::startEnhancement,
                            onNewPhoto = viewModel::goHome,
                            onBack = viewModel::returnToReadyOrHome
                        )
                    }

                    is EnhancerScreenState.Adjusting -> {
                        ManualAdjustScreen(
                            state = state,
                            onBeginGesture = viewModel::beginAdjustmentGesture,
                            onUpdateAdjustment = viewModel::updateAdjustment,
                            onFinishGesture = viewModel::finishAdjustmentGesture,
                            onResetSingle = viewModel::resetSingleAdjustment,
                            onApplyPreset = viewModel::applyPreset,
                            onUndo = viewModel::undoAdjustment,
                            onRedo = viewModel::redoAdjustment,
                            onResetAll = viewModel::resetAllAdjustments,
                            onApply = viewModel::applyAdjustments,
                            onSaveClick = { viewModel.setShowExportSheet(true) },
                            onBack = viewModel::cancelAdjustments
                        )
                    }

                    is EnhancerScreenState.Error -> {
                        ErrorScreen(
                            state = state,
                            onRetry = viewModel::startEnhancement,
                            onBackHome = viewModel::goHome
                        )
                    }
                }
            }

            if (isLoadingPhoto) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }

    val exportParams = when (val s = screenState) {
        is EnhancerScreenState.Comparing -> s.originalMetrics to s.tier
        is EnhancerScreenState.Adjusting -> s.originalMetrics to s.tier
        else -> null
    }
    if (showExportSheet && exportParams != null) {
        val (metrics, currentTier) = exportParams
        ExportBottomSheet(
            originalWidth = metrics.width,
            originalHeight = metrics.height,
            aspectRatioLabel = metrics.aspectRatioLabel,
            initialTier = currentTier,
            isExporting = isExporting,
            onDismiss = { viewModel.setShowExportSheet(false) },
            onConfirmSave = { tier, format ->
                viewModel.saveEnhancedPhoto(tier, format)
            }
        )
    }
}
