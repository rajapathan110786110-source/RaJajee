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
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FaceRetouchingNatural
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.RestartAlt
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.example.ui.components.IdentityLockBadge
import com.example.ui.components.OverlayTagPill
import kotlin.math.roundToInt

@Composable
fun ManualAdjustScreen(
    state: EnhancerScreenState.Adjusting,
    onBeginGesture: () -> Unit,
    onUpdateAdjustment: ((ManualAdjustments) -> ManualAdjustments) -> Unit,
    onFinishGesture: () -> Unit,
    onResetSingle: ((ManualAdjustments) -> ManualAdjustments) -> Unit,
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
    var showOriginal by remember { mutableStateOf(false) }

    val activeBmp = remember(state.previewBitmap, state.originalBitmap, showOriginal) {
        (if (showOriginal) state.originalBitmap else state.previewBitmap).asImageBitmap()
    }
    val aspectRatio = (state.originalBitmap.width.toFloat() / state.originalBitmap.height.coerceAtLeast(1))
        .coerceIn(0.65f, 1.85f)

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
                .padding(horizontal = 4.dp, vertical = 4.dp),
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

        // Live Preview Photo Viewport
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 760.dp)
                .padding(horizontal = 16.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .aspectRatio(aspectRatio)
                    .clip(MaterialTheme.shapes.large)
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            ) {
                Image(
                    bitmap = activeBmp,
                    contentDescription = if (showOriginal) {
                        stringResource(R.string.cd_original_photo)
                    } else {
                        stringResource(R.string.cd_enhanced_photo)
                    },
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )

                // Top-left live badge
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

                // Top-right identity lock
                IdentityLockBadge(
                    label = stringResource(R.string.identity_lock_chip),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                )

                // Bottom-right toggle Before & After button (48dp touch target)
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
                    .padding(top = 12.dp)
            ) {
                // Category Tabs: Face / Core / Color / Detail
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
                            .weight(1f)
                            .testTag("adjust_tab_face")
                    )
                    CategoryTabPill(
                        label = stringResource(R.string.adjust_tab_core),
                        selected = selectedCategory == AdjustmentCategory.CORE,
                        onClick = { selectedCategory = AdjustmentCategory.CORE },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("adjust_tab_core")
                    )
                    CategoryTabPill(
                        label = stringResource(R.string.adjust_tab_color),
                        selected = selectedCategory == AdjustmentCategory.COLOR,
                        onClick = { selectedCategory = AdjustmentCategory.COLOR },
                        modifier = Modifier
                            .weight(1f)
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
                        .height(276.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val adj = state.adjustments
                    when (selectedCategory) {
                        AdjustmentCategory.FACE -> {
                            // 1. Dedicated Skin Tone Control Card (independent, starts at 0%)
                            FeatureControlCard(
                                title = stringResource(R.string.adjust_skin_tone),
                                icon = Icons.Filled.Palette,
                                badge = adj.skinToneLevelLabel,
                                isActive = adj.hasSkinToneEdits,
                                subtitle = stringResource(R.string.adjust_skin_tone_hint),
                                resetTestTag = "reset_skin_tone_button",
                                onReset = {
                                    onResetSingle {
                                        it.copy(skinTone = 0, skinWarmth = 0, skinBrightness = 0)
                                    }
                                }
                            ) {
                                AdjustmentSliderRow(
                                    label = stringResource(R.string.adjust_skin_tone),
                                    value = adj.skinTone,
                                    valueRange = 0f..100f,
                                    formattedValue = "${adj.skinTone}%",
                                    testTag = "slider_skin_tone",
                                    showInlineReset = false,
                                    onBegin = onBeginGesture,
                                    onValueChange = { v -> onUpdateAdjustment { it.copy(skinTone = v) } },
                                    onFinish = onFinishGesture,
                                    onReset = { onResetSingle { it.copy(skinTone = 0) } }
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
                            }

                            // 2. Separate Face Beauty Bar Card (independent, starts at 0%)
                            FeatureControlCard(
                                title = stringResource(R.string.adjust_beauty),
                                icon = Icons.Filled.FaceRetouchingNatural,
                                badge = adj.beautyLevelLabel,
                                isActive = adj.beauty != 0,
                                subtitle = stringResource(R.string.adjust_beauty_hint),
                                resetTestTag = "reset_face_beauty_button",
                                onReset = { onResetSingle { it.copy(beauty = 0) } }
                            ) {
                                AdjustmentSliderRow(
                                    label = stringResource(R.string.adjust_beauty),
                                    value = adj.beauty,
                                    valueRange = 0f..100f,
                                    formattedValue = "${adj.beauty}%",
                                    testTag = "slider_beauty",
                                    showInlineReset = false,
                                    onBegin = onBeginGesture,
                                    onValueChange = { v -> onUpdateAdjustment { it.copy(beauty = v) } },
                                    onFinish = onFinishGesture,
                                    onReset = { onResetSingle { it.copy(beauty = 0) } }
                                )
                                // Visual milestone scale: 0% · 20% · 40% · 60% · 80% · 100%
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    val ticks = listOf(0, 20, 40, 60, 80, 100)
                                    ticks.forEach { tick ->
                                        val isNearest = kotlin.math.abs(adj.beauty - tick) <= 10 &&
                                            !(tick == 0 && adj.beauty > 10)
                                        Text(
                                            text = "$tick%",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = if (isNearest) FontWeight.Bold else FontWeight.Normal
                                            ),
                                            color = if (isNearest) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                            }
                                        )
                                    }
                                }
                            }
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
                                label = stringResource(R.string.adjust_skin_smoothness),
                                value = adj.skinSmoothness,
                                valueRange = 0f..100f,
                                formattedValue = "${adj.skinSmoothness}%",
                                testTag = "slider_skin_smoothness",
                                showInlineReset = true,
                                onBegin = onBeginGesture,
                                onValueChange = { v -> onUpdateAdjustment { it.copy(skinSmoothness = v) } },
                                onFinish = onFinishGesture,
                                onReset = { onResetSingle { it.copy(skinSmoothness = 0) } }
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

                // Fixed Bottom Actions: Apply & Save Photo
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(
                        onClick = onApply,
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("adjust_apply_button"),
                        shape = MaterialTheme.shapes.medium,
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
                            style = MaterialTheme.typography.labelLarge
                        )
                    }

                    Button(
                        onClick = onSaveClick,
                        modifier = Modifier
                            .weight(1.25f)
                            .height(52.dp)
                            .testTag("adjust_save_button"),
                        shape = MaterialTheme.shapes.medium,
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
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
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
private fun FeatureControlCard(
    title: String,
    icon: ImageVector,
    badge: String,
    isActive: Boolean,
    subtitle: String,
    resetTestTag: String,
    onReset: () -> Unit,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = 1.dp,
            color = if (isActive) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (isActive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (isActive) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        }
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isActive) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            maxLines = 1
                        )
                    }
                }

                TextButton(
                    onClick = onReset,
                    enabled = isActive,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.testTag(resetTestTag)
                ) {
                    Text(
                        text = stringResource(R.string.adjust_reset),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isActive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                        }
                    )
                }
            }

            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 2.dp)
            )

            content()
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
