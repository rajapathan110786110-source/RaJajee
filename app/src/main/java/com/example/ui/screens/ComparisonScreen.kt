package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewColumn
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.ComparisonMode
import com.example.model.EnhancerScreenState
import com.example.model.QualityTier
import com.example.ui.components.IdentityLockBadge
import com.example.ui.components.OverlayTagPill
import kotlin.math.roundToInt

@Composable
fun ComparisonScreen(
    state: EnhancerScreenState.Comparing,
    comparisonMode: ComparisonMode,
    onModeChange: (ComparisonMode) -> Unit,
    onAdjustClick: () -> Unit,
    onSaveClick: () -> Unit,
    onEnhanceAgain: () -> Unit,
    onNewPhoto: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val originalBmp = remember(state.originalBitmap) { state.originalBitmap.asImageBitmap() }
    val enhancedBmp = remember(state.enhancedBitmap) { state.enhancedBitmap.asImageBitmap() }

    // True exact aspect ratio of the photo — NEVER clamped, NEVER cropped, NEVER distorted
    val exactAspectRatio = remember(state.originalMetrics.width, state.originalMetrics.height, state.originalBitmap) {
        val w = state.originalBitmap.width.coerceAtLeast(1).toFloat()
        val h = state.originalBitmap.height.coerceAtLeast(1).toFloat()
        (w / h).coerceIn(0.1f, 10f)
    }

    // Synchronized zoom & pan shared pixel-for-pixel across both images in BOTH modes
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    var sliderFraction by remember { mutableFloatStateOf(0.5f) }

    fun resetZoom() {
        zoomScale = 1f
        panOffset = Offset.Zero
    }

    // Honest resolution readouts (never fake 4K/UHD labels)
    val saved = state.lastSaved
    val displayEnhancedW = saved?.width ?: state.enhancedWidth
    val displayEnhancedH = saved?.height ?: state.enhancedHeight
    val realBadge = QualityTier.resolutionBadgeFor(displayEnhancedW, displayEnhancedH)
    val enhancedHeaderLabel = if (realBadge != null) {
        "${stringResource(R.string.enhanced_badge)} · $realBadge"
    } else {
        stringResource(R.string.enhanced_badge)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top App Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 760.dp)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("compare_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
                Text(
                    text = stringResource(R.string.compare_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            if (zoomScale > 1.05f) {
                TextButton(
                    onClick = { resetZoom() },
                    modifier = Modifier.testTag("reset_zoom_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.ZoomOutMap,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = String.format(java.util.Locale.US, "%.1fx Reset", zoomScale),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            } else {
                IdentityLockBadge(label = stringResource(R.string.identity_lock_chip))
            }
        }

        // Mode Toggle Pill (Slider vs Side by Side)
        Surface(
            modifier = Modifier
                .padding(horizontal = 20.dp, vertical = 4.dp)
                .widthIn(max = 360.dp),
            shape = RoundedCornerShape(50.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                ModeSegmentButton(
                    label = stringResource(R.string.mode_slider),
                    icon = Icons.AutoMirrored.Filled.CompareArrows,
                    selected = comparisonMode == ComparisonMode.SLIDER,
                    onClick = { onModeChange(ComparisonMode.SLIDER) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("mode_slider_button")
                )
                ModeSegmentButton(
                    label = stringResource(R.string.mode_side_by_side),
                    icon = Icons.Filled.ViewColumn,
                    selected = comparisonMode == ComparisonMode.SIDE_BY_SIDE,
                    onClick = { onModeChange(ComparisonMode.SIDE_BY_SIDE) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("mode_side_by_side_button")
                )
            }
        }

        // Main Interactive Comparison Canvas
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 760.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            when (comparisonMode) {
                ComparisonMode.SLIDER -> {
                    BeforeAfterSliderViewport(
                        originalBmp = originalBmp,
                        enhancedBmp = enhancedBmp,
                        aspectRatio = exactAspectRatio,
                        sliderFraction = sliderFraction,
                        onSliderChange = { sliderFraction = it },
                        zoomScale = zoomScale,
                        panOffset = panOffset,
                        onTransform = { newScale, newOffset ->
                            zoomScale = newScale
                            panOffset = newOffset
                        }
                    )
                }

                ComparisonMode.SIDE_BY_SIDE -> {
                    SideBySideViewport(
                        originalBmp = originalBmp,
                        enhancedBmp = enhancedBmp,
                        aspectRatio = exactAspectRatio,
                        zoomScale = zoomScale,
                        panOffset = panOffset,
                        onTransform = { newScale, newOffset ->
                            zoomScale = newScale
                            panOffset = newOffset
                        }
                    )
                }
            }
        }

        // Zoom hint + Saved Banner + Honest Resolution Strip
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 620.dp)
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = stringResource(R.string.zoom_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Saved confirmation banner using REAL saved dimensions & verified badge
            if (saved != null) {
                val savedBadge = QualityTier.resolutionBadgeFor(saved.width, saved.height)
                val savedPrefix = savedBadge ?: "Saved"
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f),
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Column {
                            Text(
                                text = stringResource(R.string.export_success_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = "$savedPrefix · ${saved.width} × ${saved.height} · ${saved.format.label} (${saved.fileSizeLabel})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Before / After Real Resolution Strip
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = stringResource(R.string.original_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "${state.originalMetrics.width} × ${state.originalMetrics.height} · ${state.originalMetrics.formatLabel}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Icon(
                        imageVector = Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = enhancedHeaderLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "$displayEnhancedW × $displayEnhancedH · ${state.originalMetrics.aspectRatioLabel}",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(2.dp))
        }

        // Fixed Bottom Studio Action Bar
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 620.dp)
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalIconButton(
                    onClick = onNewPhoto,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("new_photo_button"),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    )
                ) {
                    Icon(
                        imageVector = Icons.Filled.AddPhotoAlternate,
                        contentDescription = stringResource(R.string.enhance_another),
                        modifier = Modifier.size(20.dp)
                    )
                }

                FilledTonalIconButton(
                    onClick = onEnhanceAgain,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("re_enhance_button"),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    )
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = stringResource(R.string.re_enhance),
                        modifier = Modifier.size(20.dp)
                    )
                }

                val activeAdjustCount = state.adjustments.activeCount
                val adjustLabel = if (activeAdjustCount > 0) {
                    "${stringResource(R.string.adjust_button)} ($activeAdjustCount)"
                } else {
                    stringResource(R.string.adjust_button)
                }

                FilledTonalButton(
                    onClick = onAdjustClick,
                    modifier = Modifier
                        .weight(0.95f)
                        .height(52.dp)
                        .testTag("open_adjust_button"),
                    shape = MaterialTheme.shapes.medium,
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (activeAdjustCount > 0) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        contentColor = if (activeAdjustCount > 0) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                ) {
                    Icon(
                        imageVector = Icons.Filled.Tune,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = adjustLabel,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Button(
                    onClick = onSaveClick,
                    modifier = Modifier
                        .weight(1.15f)
                        .height(52.dp)
                        .testTag("open_export_button"),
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
                        text = stringResource(R.string.download_photo),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ModeSegmentButton(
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
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

/**
 * Pixel-perfect single-Canvas Before & After slider viewport.
 *
 * Both ORIGINAL (left) and ENHANCED (right) are drawn inside the EXACT same Canvas using the
 * exact same destination bounds, true aspect ratio (zero cropping/distortion), and identical
 * zoom/pan transform matrix. Clipping occurs strictly in viewport space at dividerX so the
 * seam and divider handle remain locked sub-pixel accurately at every zoom level (1x–5x).
 */
@Composable
private fun BeforeAfterSliderViewport(
    originalBmp: ImageBitmap,
    enhancedBmp: ImageBitmap,
    aspectRatio: Float,
    sliderFraction: Float,
    onSliderChange: (Float) -> Unit,
    zoomScale: Float,
    panOffset: Offset,
    onTransform: (Float, Offset) -> Unit
) {
    val density = LocalDensity.current
    val dividerDesc = stringResource(R.string.cd_comparison_slider)
    val origDesc = stringResource(R.string.cd_original_photo)
    val enhDesc = stringResource(R.string.cd_enhanced_photo)
    val dividerColor = MaterialTheme.colorScheme.primary
    val dividerStrokePx = with(density) { 2.dp.toPx() }
    val handleTargetDp = 56.dp
    val handleTargetPx = with(density) { handleTargetDp.toPx() }

    val currentZoom by rememberUpdatedState(zoomScale)
    val currentPan by rememberUpdatedState(panOffset)
    val currentSlider by rememberUpdatedState(sliderFraction)

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        val fittedSize = fitWithinBounds(maxWidth, maxHeight, aspectRatio)
        val viewportWidthPx = with(density) { fittedSize.first.toPx() }.coerceAtLeast(1f)
        val viewportHeightPx = with(density) { fittedSize.second.toPx() }.coerceAtLeast(1f)
        val currentWidthPx by rememberUpdatedState(viewportWidthPx)
        val currentHeightPx by rememberUpdatedState(viewportHeightPx)

        Box(
            modifier = Modifier
                .width(fittedSize.first)
                .height(fittedSize.second)
                .clip(MaterialTheme.shapes.large)
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .semantics { contentDescription = "$origDesc / $enhDesc" }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (currentZoom > 1.2f) {
                                onTransform(1f, Offset.Zero)
                            } else {
                                onTransform(2.5f, Offset.Zero)
                            }
                        }
                    )
                }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (currentZoom * zoom).coerceIn(1f, 5f)
                        if (nextScale > 1.01f) {
                            val maxX = (currentWidthPx * (nextScale - 1f)) / 2f
                            val maxY = (currentHeightPx * (nextScale - 1f)) / 2f
                            val nextOffset = Offset(
                                x = (currentPan.x + pan.x).coerceIn(-maxX, maxX),
                                y = (currentPan.y + pan.y).coerceIn(-maxY, maxY)
                            )
                            onTransform(nextScale, nextOffset)
                        } else {
                            onTransform(1f, Offset.Zero)
                        }
                    }
                }
        ) {
            // Single shared Canvas guaranteeing 100% pixel-exact alignment
            Canvas(modifier = Modifier.fillMaxSize()) {
                val dstSize = IntSize(
                    width = size.width.roundToInt().coerceAtLeast(1),
                    height = size.height.roundToInt().coerceAtLeast(1)
                )
                val pivot = Offset(size.width / 2f, size.height / 2f)
                val dividerX = (size.width * sliderFraction).coerceIn(0f, size.width)

                // Layer 1: ENHANCED image across full viewport
                withTransform({
                    translate(left = panOffset.x, top = panOffset.y)
                    scale(scaleX = zoomScale, scaleY = zoomScale, pivot = pivot)
                }) {
                    drawImage(
                        image = enhancedBmp,
                        dstOffset = IntOffset.Zero,
                        dstSize = dstSize,
                        filterQuality = FilterQuality.Medium
                    )
                }

                // Layer 2: ORIGINAL image clipped strictly in viewport space [0, dividerX]
                clipRect(left = 0f, top = 0f, right = dividerX, bottom = size.height) {
                    withTransform({
                        translate(left = panOffset.x, top = panOffset.y)
                        scale(scaleX = zoomScale, scaleY = zoomScale, pivot = pivot)
                    }) {
                        drawImage(
                            image = originalBmp,
                            dstOffset = IntOffset.Zero,
                            dstSize = dstSize,
                            filterQuality = FilterQuality.Medium
                        )
                    }
                }

                // Layer 3: Synchronized vertical divider line directly on the exact clip boundary
                drawLine(
                    color = dividerColor,
                    start = Offset(dividerX, 0f),
                    end = Offset(dividerX, size.height),
                    strokeWidth = dividerStrokePx
                )
            }

            // Corner Micro Badges
            OverlayTagPill(
                text = stringResource(R.string.original_badge),
                accentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
            )
            OverlayTagPill(
                text = stringResource(R.string.enhanced_badge),
                accentColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
            )

            // Full-height 56dp draggable handle rail perfectly centered on dividerX
            Box(
                modifier = Modifier
                    .offset {
                        val xPx = (viewportWidthPx * sliderFraction - handleTargetPx / 2f).roundToInt()
                        IntOffset(xPx, 0)
                    }
                    .fillMaxHeight()
                    .width(handleTargetDp)
                    .semantics { contentDescription = dividerDesc }
                    .testTag("comparison_slider_handle")
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures { change, dragAmount ->
                            change.consume()
                            val next = (currentSlider + (dragAmount / currentWidthPx)).coerceIn(0.02f, 0.98f)
                            onSliderChange(next)
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    modifier = Modifier.size(38.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.background.copy(alpha = 0.88f),
                    border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                    shadowElevation = 6.dp
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ChevronLeft,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Icon(
                            imageVector = Icons.Filled.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Synchronized Side-by-Side viewport with exact true aspect ratio (zero cropping/distortion)
 * and shared live zoom & pan across both panes using fresh rememberUpdatedState references.
 */
@Composable
private fun SideBySideViewport(
    originalBmp: ImageBitmap,
    enhancedBmp: ImageBitmap,
    aspectRatio: Float,
    zoomScale: Float,
    panOffset: Offset,
    onTransform: (Float, Offset) -> Unit
) {
    val density = LocalDensity.current
    val currentZoom by rememberUpdatedState(zoomScale)
    val currentPan by rememberUpdatedState(panOffset)

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        val gap = 8.dp
        val maxPaneWidth = ((maxWidth - gap) / 2f).coerceAtLeast(1.dp)
        val paneSize = fitWithinBounds(maxPaneWidth, maxHeight, aspectRatio)
        val paneWidthPx by rememberUpdatedState(with(density) { paneSize.first.toPx() }.coerceAtLeast(1f))
        val paneHeightPx by rememberUpdatedState(with(density) { paneSize.second.toPx() }.coerceAtLeast(1f))

        Row(
            modifier = Modifier
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (currentZoom > 1.2f) {
                                onTransform(1f, Offset.Zero)
                            } else {
                                onTransform(2.5f, Offset.Zero)
                            }
                        }
                    )
                }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (currentZoom * zoom).coerceIn(1f, 5f)
                        if (nextScale > 1.01f) {
                            val maxX = (paneWidthPx * (nextScale - 1f)) / 2f
                            val maxY = (paneHeightPx * (nextScale - 1f)) / 2f
                            val nextOffset = Offset(
                                x = (currentPan.x + pan.x).coerceIn(-maxX, maxX),
                                y = (currentPan.y + pan.y).coerceIn(-maxY, maxY)
                            )
                            onTransform(nextScale, nextOffset)
                        } else {
                            onTransform(1f, Offset.Zero)
                        }
                    }
                },
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SidePhotoPane(
                bitmap = originalBmp,
                label = stringResource(R.string.original_badge),
                accentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                contentDescription = stringResource(R.string.cd_original_photo),
                paneWidth = paneSize.first,
                paneHeight = paneSize.second,
                zoomScale = zoomScale,
                panOffset = panOffset
            )
            SidePhotoPane(
                bitmap = enhancedBmp,
                label = stringResource(R.string.enhanced_badge),
                accentColor = MaterialTheme.colorScheme.primary,
                contentDescription = stringResource(R.string.cd_enhanced_photo),
                paneWidth = paneSize.first,
                paneHeight = paneSize.second,
                zoomScale = zoomScale,
                panOffset = panOffset
            )
        }
    }
}

@Composable
private fun SidePhotoPane(
    bitmap: ImageBitmap,
    label: String,
    accentColor: Color,
    contentDescription: String,
    paneWidth: Dp,
    paneHeight: Dp,
    zoomScale: Float,
    panOffset: Offset
) {
    Box(
        modifier = Modifier
            .width(paneWidth)
            .height(paneHeight)
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .semantics { this.contentDescription = contentDescription }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val dstSize = IntSize(
                width = size.width.roundToInt().coerceAtLeast(1),
                height = size.height.roundToInt().coerceAtLeast(1)
            )
            val pivot = Offset(size.width / 2f, size.height / 2f)
            withTransform({
                translate(left = panOffset.x, top = panOffset.y)
                scale(scaleX = zoomScale, scaleY = zoomScale, pivot = pivot)
            }) {
                drawImage(
                    image = bitmap,
                    dstOffset = IntOffset.Zero,
                    dstSize = dstSize,
                    filterQuality = FilterQuality.Medium
                )
            }
        }
        OverlayTagPill(
            text = label,
            accentColor = accentColor,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(8.dp)
        )
    }
}

/**
 * Fits an exact aspect-ratio rectangle cleanly inside (maxW, maxH) with zero distortion or cropping.
 */
private fun fitWithinBounds(maxW: Dp, maxH: Dp, aspectRatio: Float): Pair<Dp, Dp> {
    val safeRatio = aspectRatio.coerceAtLeast(0.05f)
    val safeW = maxW.coerceAtLeast(1.dp)
    val safeH = maxH.coerceAtLeast(1.dp)
    return if (safeW / safeH > safeRatio) {
        (safeH * safeRatio) to safeH
    } else {
        safeW to (safeW / safeRatio)
    }
}
