package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FaceRetouchingNatural
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.ViewColumn
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AdjustmentCategory
import com.example.model.EnhancerScreenState
import com.example.model.ManualAdjustments
import com.example.ui.components.BeforeAfterSliderViewport
import com.example.ui.components.IdentityLockBadge
import com.example.ui.components.OverlayTagPill
import com.example.ui.components.SideBySideViewport
import kotlin.math.roundToInt

private enum class StudioPreviewMode {
    SINGLE,
    SLIDER,
    SIDE_BY_SIDE
}

@Composable
fun ManualAdjustScreen(
    state: EnhancerScreenState.Adjusting,
    onBeginGesture: () -> Unit,
    onUpdateAdjustment: ((ManualAdjustments) -> ManualAdjustments) -> Unit,
    onFinishGesture: () -> Unit,
    onResetSingle: ((ManualAdjustments) -> ManualAdjustments) -> Unit,
    onApplyPreset: (ManualAdjustments) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onResetAll: () -> Unit,
    onApply: () -> Unit,
    onSaveClick: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    var selectedCategory by remember { mutableStateOf(AdjustmentCategory.FACE) }
    var previewMode by remember { mutableStateOf(StudioPreviewMode.SLIDER) }
    var showOriginal by remember { mutableStateOf(false) }
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    var sliderFraction by remember { mutableFloatStateOf(0.5f) }

    val originalImgBmp = remember(state.originalBitmap) { state.originalBitmap.asImageBitmap() }
    val editedImgBmp = remember(state.previewBitmap) { state.previewBitmap.asImageBitmap() }
    val exactAspectRatio = remember(state.originalBitmap) {
        val w = state.originalBitmap.width.coerceAtLeast(1).toFloat()
        val h = state.originalBitmap.height.coerceAtLeast(1).toFloat()
        (w / h).coerceIn(0.1f, 10f)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Studio Top Toolbar: Back, Title, Undo, Redo, Reset All
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 760.dp)
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("adjust_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
                Text(
                    text = stringResource(R.string.adjust_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (zoomScale > 1.05f) {
                    IconButton(
                        onClick = {
                            zoomScale = 1f
                            panOffset = Offset.Zero
                        },
                        modifier = Modifier.testTag("adjust_reset_zoom_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ZoomOutMap,
                            contentDescription = "Reset zoom",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                IconButton(
                    onClick = onUndo,
                    enabled = state.canUndo,
                    modifier = Modifier.testTag("adjust_undo_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Undo,
                        contentDescription = stringResource(R.string.adjust_undo),
                        tint = if (state.canUndo) {
                            MaterialTheme.colorScheme.onBackground
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                        }
                    )
                }
                IconButton(
                    onClick = onRedo,
                    enabled = state.canRedo,
                    modifier = Modifier.testTag("adjust_redo_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Redo,
                        contentDescription = stringResource(R.string.adjust_redo),
                        tint = if (state.canRedo) {
                            MaterialTheme.colorScheme.onBackground
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                        }
                    )
                }
                IconButton(
                    onClick = onResetAll,
                    enabled = !state.adjustments.isIdentity,
                    modifier = Modifier.testTag("adjust_reset_all_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.RestartAlt,
                        contentDescription = stringResource(R.string.adjust_reset_all),
                        tint = if (!state.adjustments.isIdentity) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                        }
                    )
                }
            }
        }

        // Compact Live / Slider / Side-by-Side Comparison Switcher
        Row(
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 2.dp)
                .widthIn(max = 360.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PreviewModeChip(
                label = stringResource(R.string.compare_view_edit),
                icon = Icons.Filled.Compare,
                selected = previewMode == StudioPreviewMode.SINGLE,
                onClick = { previewMode = StudioPreviewMode.SINGLE },
                modifier = Modifier
                    .weight(1f)
                    .testTag("studio_mode_single")
            )
            PreviewModeChip(
                label = stringResource(R.string.mode_slider),
                icon = Icons.AutoMirrored.Filled.CompareArrows,
                selected = previewMode == StudioPreviewMode.SLIDER,
                onClick = { previewMode = StudioPreviewMode.SLIDER },
                modifier = Modifier
                    .weight(1f)
                    .testTag("studio_mode_slider")
            )
            PreviewModeChip(
                label = stringResource(R.string.mode_side_by_side),
                icon = Icons.Filled.ViewColumn,
                selected = previewMode == StudioPreviewMode.SIDE_BY_SIDE,
                onClick = { previewMode = StudioPreviewMode.SIDE_BY_SIDE },
                modifier = Modifier
                    .weight(1.25f)
                    .testTag("studio_mode_side")
            )
        }

        // Pixel-Aligned Live Preview Viewport (supports Slider, Side-by-Side, and Live Toggle)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 760.dp)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            when (previewMode) {
                StudioPreviewMode.SLIDER -> {
                    BeforeAfterSliderViewport(
                        originalBmp = originalImgBmp,
                        enhancedBmp = editedImgBmp,
                        aspectRatio = exactAspectRatio,
                        sliderFraction = sliderFraction,
                        onSliderChange = { sliderFraction = it },
                        zoomScale = zoomScale,
                        panOffset = panOffset,
                        onTransform = { s, p ->
                            zoomScale = s
                            panOffset = p
                        },
                        sliderHandleTestTag = "adjust_slider_handle"
                    )
                }

                StudioPreviewMode.SIDE_BY_SIDE -> {
                    SideBySideViewport(
                        originalBmp = originalImgBmp,
                        enhancedBmp = editedImgBmp,
                        aspectRatio = exactAspectRatio,
                        zoomScale = zoomScale,
                        panOffset = panOffset,
                        onTransform = { s, p ->
                            zoomScale = s
                            panOffset = p
                        }
                    )
                }

                StudioPreviewMode.SINGLE -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(MaterialTheme.shapes.large)
                            .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            bitmap = if (showOriginal) originalImgBmp else editedImgBmp,
                            contentDescription = if (showOriginal) {
                                stringResource(R.string.cd_original_photo)
                            } else {
                                stringResource(R.string.cd_enhanced_photo)
                            },
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                        OverlayTagPill(
                            text = if (showOriginal) {
                                stringResource(R.string.original_badge)
                            } else {
                                stringResource(R.string.enhanced_badge)
                            },
                            accentColor = if (showOriginal) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(10.dp)
                        )
                        IdentityLockBadge(
                            label = stringResource(R.string.identity_lock_chip),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(10.dp)
                        )
                        Surface(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(8.dp)
                                .height(48.dp)
                                .clip(RoundedCornerShape(50.dp))
                                .clickable { showOriginal = !showOriginal }
                                .testTag("adjust_compare_toggle"),
                            shape = RoundedCornerShape(50.dp),
                            color = if (showOriginal) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.background.copy(alpha = 0.84f)
                            },
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Compare,
                                    contentDescription = stringResource(R.string.compare_title),
                                    tint = if (showOriginal) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    },
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = if (showOriginal) {
                                        stringResource(R.string.adjust_showing_original)
                                    } else {
                                        stringResource(R.string.adjust_compare)
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (showOriginal) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Studio Editing Panel Tray
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 700.dp),
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
            ) {
                // Category Tabs: Beauty / Core / Color / Detail
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CategoryTabPill(
                        label = stringResource(R.string.adjust_tab_face),
                        selected = selectedCategory == AdjustmentCategory.FACE,
                        onClick = { selectedCategory = AdjustmentCategory.FACE },
                        modifier = Modifier
                            .weight(1.1f)
                            .testTag("adjust_tab_face")
                    )
                    CategoryTabPill(
                        label = stringResource(R.string.adjust_tab_core),
                        selected = selectedCategory == AdjustmentCategory.CORE,
                        onClick = { selectedCategory = AdjustmentCategory.CORE },
                        modifier = Modifier
                            .weight(0.95f)
                            .testTag("adjust_tab_core")
                    )
                    CategoryTabPill(
                        label = stringResource(R.string.adjust_tab_color),
                        selected = selectedCategory == AdjustmentCategory.COLOR,
                        onClick = { selectedCategory = AdjustmentCategory.COLOR },
                        modifier = Modifier
                            .weight(0.95f)
                            .testTag("adjust_tab_color")
                    )
                    CategoryTabPill(
                        label = stringResource(R.string.adjust_tab_detail),
                        selected = selectedCategory == AdjustmentCategory.DETAIL,
                        onClick = { selectedCategory = AdjustmentCategory.DETAIL },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("adjust_tab_detail")
                    )
                }

                // Active category sliders (scrollable for comfortable finger control)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val adj = state.adjustments
                    when (selectedCategory) {
                        AdjustmentCategory.FACE -> {
                            // AI Beauty Studio Header + Optional 1-Tap Presets (starts at Original = 0)
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.FaceRetouchingNatural,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Text(
                                                text = stringResource(R.string.adjust_beauty_studio_title),
                                                style = MaterialTheme.typography.titleSmall.copy(
                                                    fontWeight = FontWeight.Bold
                                                ),
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                        Text(
                                            text = adj.beautyLevelLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (adj.beauty > 0) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            }
                                        )
                                    }

                                    Text(
                                        text = stringResource(R.string.adjust_beauty_studio_hint),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        PresetChip(
                                            label = stringResource(R.string.adjust_preset_original),
                                            selected = adj.isIdentity,
                                            onClick = { onApplyPreset(ManualAdjustments.DEFAULT) },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("preset_original")
                                        )
                                        PresetChip(
                                            label = stringResource(R.string.adjust_preset_natural),
                                            selected = adj == ManualAdjustments.NATURAL_BEAUTY,
                                            onClick = { onApplyPreset(ManualAdjustments.NATURAL_BEAUTY) },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("preset_natural")
                                        )
                                        PresetChip(
                                            label = stringResource(R.string.adjust_preset_hd),
                                            selected = adj == ManualAdjustments.CLEAR_HD_BEAUTY,
                                            onClick = { onApplyPreset(ManualAdjustments.CLEAR_HD_BEAUTY) },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("preset_clear_hd")
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(2.dp))

                            // All 10 requested independent 0–100 controls in Remini-style Beauty Studio
                            AdjustmentSliderRow(
                                label = stringResource(R.string.adjust_beauty),
                                value = adj.beauty,
                                valueRange = 0f..100f,
                                formattedValue = "${adj.beauty}",
                                testTag = "slider_beauty",
                                showInlineReset = true,
                                onBegin = onBeginGesture,
                                onValueChange = { v -> onUpdateAdjustment { it.copy(beauty = v) } },
                                onFinish = onFinishGesture,
                                onReset = { onResetSingle { it.copy(beauty = 0) } }
                            )
                            AdjustmentSliderRow(
                                label = stringResource(R.string.adjust_skin_smoothness),
                                value = adj.skinSmoothness,
                                valueRange = 0f..100f,
                                formattedValue = "${adj.skinSmoothness}",
                                testTag = "slider_beauty_skin_smoothness",
                                showInlineReset = true,
                                onBegin = onBeginGesture,
                                onValueChange = { v -> onUpdateAdjustment { it.copy(skinSmoothness = v) } },
                                onFinish = onFinishGesture,
                                onReset = { onResetSingle { it.copy(skinSmoothness = 0) } }
                            )
                            AdjustmentSliderRow(
                                label = stringResource(R.string.adjust_skin_tone),
                                value = adj.skinTone,
                                valueRange = 0f..100f,
                                formattedValue = "${adj.skinTone}",
                                testTag = "slider_skin_tone",
                                showInlineReset = true,
                                onBegin = onBeginGesture,
                                onValueChange = { v -> onUpdateAdjustment { it.copy(skinTone = v) } },
                                onFinish = onFinishGesture,
                                onReset = { onResetSingle { it.copy(skinTone = 0) } }
                            )
                            AdjustmentSliderRow(
                                label = stringResource(R.string.adjust_face_brightness),
                                value = adj.faceBrightness,
                                valueRange = 0f..100f,
                                formattedValue = "${adj.faceBrightness}",
                                testTag = "slider_face_brightness",
                                showInlineReset = true,
                                onBegin = onBeginGesture,
                                onValueChange = { v -> onUpdateAdjustment { it.copy(faceBrightness = v) } },
                                onFinish = onFinishGesture,
                                onReset = { onResetSingle { it.copy(faceBrightness = 0) } }
                            )
                            AdjustmentSliderRow(
                                label = stringResource(R.string.adjust_face_details),
                                value = adj.faceDetails,
                                valueRange = 0f..100f,
                                formattedValue = "${adj.faceDetails}",
                                testTag = "slider_face_details",
                                showInlineReset = true,
                                onBegin = onBeginGesture,
                                onValueChange = { v -> onUpdateAdjustment { it.copy(faceDetails = v) } },
                                onFinish = onFinishGesture,
                                onReset = { onResetSingle { it.copy(faceDetails = 0) } }
                            )
                            AdjustmentSliderRow(
                                label = stringResource(R.string.adjust_eye_enhancement),
                                value = adj.eyeEnhancement,
                                valueRange = 0f..100f,
                                formattedValue = "${adj.eyeEnhancement}",
                                testTag = "slider_eye_enhancement",
                                showInlineReset = true,
                                onBegin = onBeginGesture,
                                onValueChange = { v -> onUpdateAdjustment { it.copy(eyeEnhancement = v) } },
                                onFinish = onFinishGesture,
                                onReset = { onResetSingle { it.copy(eyeEnhancement = 0) } }
                            )
                            AdjustmentSliderRow(
                                label = stringResource(R.string.adjust_teeth_whitening),
                                value = adj.teethWhitening,
                                valueRange = 0f..100f,
                                formattedValue = "${adj.teethWhitening}",
                                testTag = "slider_teeth_whitening",
                                showInlineReset = true,
                                onBegin = onBeginGesture,
                                onValueChange = { v -> onUpdateAdjustment { it.copy(teethWhitening = v) } },
                                onFinish = onFinishGesture,
                                onReset = { onResetSingle { it.copy(teethWhitening = 0) } }
                            )
                            AdjustmentSliderRow(
                                label = stringResource(R.string.adjust_dark_circle_removal),
                                value = adj.darkCircleRemoval,
                                valueRange = 0f..100f,
                                formattedValue = "${adj.darkCircleRemoval}",
                                testTag = "slider_dark_circle_removal",
                                showInlineReset = true,
                                onBegin = onBeginGesture,
                                onValueChange = { v -> onUpdateAdjustment { it.copy(darkCircleRemoval = v) } },
                                onFinish = onFinishGesture,
                                onReset = { onResetSingle { it.copy(darkCircleRemoval = 0) } }
                            )
                            val sharpenPos = adj.sharpness.coerceIn(0, 100)
                            AdjustmentSliderRow(
                                label = stringResource(R.string.adjust_sharpen_short),
                                value = sharpenPos,
                                valueRange = 0f..100f,
                                formattedValue = "$sharpenPos",
                                testTag = "slider_beauty_sharpen",
                                showInlineReset = true,
                                onBegin = onBeginGesture,
                                onValueChange = { v -> onUpdateAdjustment { it.copy(sharpness = v) } },
                                onFinish = onFinishGesture,
                                onReset = { onResetSingle { it.copy(sharpness = 0) } }
                            )
                            val contrastPos = adj.contrast.coerceIn(0, 100)
                            AdjustmentSliderRow(
                                label = stringResource(R.string.adjust_contrast),
                                value = contrastPos,
                                valueRange = 0f..100f,
                                formattedValue = "$contrastPos",
                                testTag = "slider_beauty_contrast",
                                showInlineReset = true,
                                onBegin = onBeginGesture,
                                onValueChange = { v -> onUpdateAdjustment { it.copy(contrast = v) } },
                                onFinish = onFinishGesture,
                                onReset = { onResetSingle { it.copy(contrast = 0) } }
                            )
                        }

                        AdjustmentCategory.CORE -> {
                            AdjustmentSliderRow(
                                label = stringResource(R.string.adjust_brightness),
                                value = adj.brightness,
                                valueRange = -100f..100f,
                                formattedValue = formatSigned(adj.brightness),
                                testTag = "slider_brightness",
                                showInlineReset = true,
                                onBegin = onBeginGesture,
                                onValueChange = { v -> onUpdateAdjustment { it.copy(brightness = v) } },
                                onFinish = onFinishGesture,
                                onReset = { onResetSingle { it.copy(brightness = 0) } }
                            )
                            AdjustmentSliderRow(
                                label = stringResource(R.string.adjust_contrast),
                                value = adj.contrast,
                                valueRange = -100f..100f,
                                formattedValue = formatSigned(adj.contrast),
                                testTag = "slider_contrast",
                                showInlineReset = true,
                                onBegin = onBeginGesture,
                                onValueChange = { v -> onUpdateAdjustment { it.copy(contrast = v) } },
                                onFinish = onFinishGesture,
                                onReset = { onResetSingle { it.copy(contrast = 0) } }
                            )
                            AdjustmentSliderRow(
                                label = stringResource(R.string.adjust_sharpness),
                                value = adj.sharpness,
                                valueRange = -100f..100f,
                                formattedValue = formatSigned(adj.sharpness),
                                testTag = "slider_sharpness",
                                showInlineReset = true,
                                onBegin = onBeginGesture,
                                onValueChange = { v -> onUpdateAdjustment { it.copy(sharpness = v) } },
                                onFinish = onFinishGesture,
                                onReset = { onResetSingle { it.copy(sharpness = 0) } }
                            )
                        }

                        AdjustmentCategory.COLOR -> {
                            AdjustmentSliderRow(
                                label = stringResource(R.string.adjust_saturation),
                                value = adj.saturation,
                                valueRange = -100f..100f,
                                formattedValue = formatSigned(adj.saturation),
                                testTag = "slider_saturation",
                                showInlineReset = true,
                                onBegin = onBeginGesture,
                                onValueChange = { v -> onUpdateAdjustment { it.copy(saturation = v) } },
                                onFinish = onFinishGesture,
                                onReset = { onResetSingle { it.copy(saturation = 0) } }
                            )
                            AdjustmentSliderRow(
                                label = stringResource(R.string.adjust_warmth),
                                value = adj.warmth,
                                valueRange = -100f..100f,
                                formattedValue = formatSigned(adj.warmth),
                                testTag = "slider_warmth",
                                showInlineReset = true,
                                onBegin = onBeginGesture,
                                onValueChange = { v -> onUpdateAdjustment { it.copy(warmth = v) } },
                                onFinish = onFinishGesture,
                                onReset = { onResetSingle { it.copy(warmth = 0) } }
                            )
                            AdjustmentSliderRow(
                                label = stringResource(R.string.adjust_highlights),
                                value = adj.highlights,
                                valueRange = -100f..100f,
                                formattedValue = formatSigned(adj.highlights),
                                testTag = "slider_highlights",
                                showInlineReset = true,
                                onBegin = onBeginGesture,
                                onValueChange = { v -> onUpdateAdjustment { it.copy(highlights = v) } },
                                onFinish = onFinishGesture,
                                onReset = { onResetSingle { it.copy(highlights = 0) } }
                            )
                            AdjustmentSliderRow(
                                label = stringResource(R.string.adjust_shadows),
                                value = adj.shadows,
                                valueRange = -100f..100f,
                                formattedValue = formatSigned(adj.shadows),
                                testTag = "slider_shadows",
                                showInlineReset = true,
                                onBegin = onBeginGesture,
                                onValueChange = { v -> onUpdateAdjustment { it.copy(shadows = v) } },
                                onFinish = onFinishGesture,
                                onReset = { onResetSingle { it.copy(shadows = 0) } }
                            )
                        }

                        AdjustmentCategory.DETAIL -> {
                            AdjustmentSliderRow(
                                label = stringResource(R.string.adjust_denoise),
                                value = adj.denoise,
                                valueRange = 0f..100f,
                                formattedValue = "${adj.denoise}%",
                                testTag = "slider_denoise",
                                showInlineReset = true,
                                onBegin = onBeginGesture,
                                onValueChange = { v -> onUpdateAdjustment { it.copy(denoise = v) } },
                                onFinish = onFinishGesture,
                                onReset = { onResetSingle { it.copy(denoise = 0) } }
                            )
                            AdjustmentSliderRow(
                                label = stringResource(R.string.adjust_skin_warmth),
                                value = adj.skinWarmth,
                                valueRange = -100f..100f,
                                formattedValue = formatSigned(adj.skinWarmth),
                                testTag = "slider_skin_warmth",
                                showInlineReset = true,
                                onBegin = onBeginGesture,
                                onValueChange = { v -> onUpdateAdjustment { it.copy(skinWarmth = v) } },
                                onFinish = onFinishGesture,
                                onReset = { onResetSingle { it.copy(skinWarmth = 0) } }
                            )
                            AdjustmentSliderRow(
                                label = stringResource(R.string.adjust_skin_brightness),
                                value = adj.skinBrightness,
                                valueRange = -100f..100f,
                                formattedValue = formatSigned(adj.skinBrightness),
                                testTag = "slider_skin_brightness",
                                showInlineReset = true,
                                onBegin = onBeginGesture,
                                onValueChange = { v -> onUpdateAdjustment { it.copy(skinBrightness = v) } },
                                onFinish = onFinishGesture,
                                onReset = { onResetSingle { it.copy(skinBrightness = 0) } }
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.adjust_reset_tip),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Fixed Bottom Actions: Reset All (compact), Apply, Save Photo
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onResetAll,
                        enabled = !state.adjustments.isIdentity,
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier
                            .height(52.dp)
                            .testTag("adjust_footer_reset_all")
                    ) {
                        Text(
                            text = stringResource(R.string.adjust_reset_all),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            color = if (!state.adjustments.isIdentity) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                            }
                        )
                    }

                    FilledTonalButton(
                        onClick = onApply,
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("adjust_apply_button"),
                        shape = MaterialTheme.shapes.medium,
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.adjust_apply),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1
                        )
                    }

                    Button(
                        onClick = onSaveClick,
                        modifier = Modifier
                            .weight(1.2f)
                            .height(52.dp)
                            .testTag("adjust_save_button"),
                        shape = MaterialTheme.shapes.medium,
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.adjust_save),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewModeChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(50.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(50.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PresetChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .height(48.dp)
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.small,
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
        )
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 8.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                ),
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CategoryTabPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(50.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(50.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f)
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                Color.Transparent
            }
        )
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 6.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
    }
}

@Composable
private fun AdjustmentSliderRow(
    label: String,
    value: Int,
    valueRange: ClosedFloatingPointRange<Float>,
    formattedValue: String,
    testTag: String,
    showInlineReset: Boolean,
    onBegin: () -> Unit,
    onValueChange: (Int) -> Unit,
    onFinish: () -> Unit,
    onReset: () -> Unit
) {
    val isActive = value != 0
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = { onReset() })
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium
                ),
                color = if (isActive) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = formattedValue,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium
                    ),
                    color = if (isActive) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                if (showInlineReset) {
                    IconButton(
                        onClick = onReset,
                        enabled = isActive,
                        modifier = Modifier.testTag("reset_$testTag")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.RestartAlt,
                            contentDescription = "${stringResource(R.string.adjust_reset)} $label",
                            tint = if (isActive) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)
                            },
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        Slider(
            value = value.toFloat(),
            onValueChange = { raw ->
                onBegin()
                onValueChange(raw.roundToInt())
            },
            onValueChangeFinished = onFinish,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHigh
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(testTag)
        )
    }
}

private fun formatSigned(value: Int): String = when {
    value > 0 -> "+$value"
    else -> value.toString()
}
