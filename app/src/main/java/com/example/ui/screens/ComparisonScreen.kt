package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.filled.ViewColumn
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.ComparisonMode
import com.example.model.EnhancerScreenState
import com.example.ui.components.IdentityLockBadge
import com.example.ui.components.OverlayTagPill
import kotlin.math.roundToInt

@Composable
fun ComparisonScreen(
    state: EnhancerScreenState.Comparing,
    comparisonMode: ComparisonMode,
    onModeChange: (ComparisonMode) -> Unit,
    onSaveClick: () -> Unit,
    onEnhanceAgain: () -> Unit,
    onNewPhoto: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val originalBmp = remember(state.originalBitmap) { state.originalBitmap.asImageBitmap() }
    val enhancedBmp = remember(state.enhancedBitmap) { state.enhancedBitmap.asImageBitmap() }
    val aspectRatio = (state.originalBitmap.width.toFloat() / state.originalBitmap.height.coerceAtLeast(1))
        .coerceIn(0.6f, 1.85f)

    // Synchronized zoom & pan shared across both photos in both Slider & Side-by-Side modes
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    var sliderFraction by remember { mutableFloatStateOf(0.5f) }

    fun resetZoom() {
        zoomScale = 1f
        panOffset = Offset.Zero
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
                        aspectRatio = aspectRatio,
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
                        aspectRatio = aspectRatio,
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

        // Zoom hint + Saved Banner + Resolution Strip
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 620.dp)
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = stringResource(R.string.zoom_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Saved confirmation banner
            val saved = state.lastSaved
            if (saved != null) {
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
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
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
                                    text = "${saved.tier.label} · ${saved.width}×${saved.height} · ${saved.format.label} (${saved.fileSizeLabel})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // Before / After Resolution Strip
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
                            text = "${state.originalMetrics.resolutionLabel} · ${state.originalMetrics.formatLabel}",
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
                            text = "${stringResource(R.string.enhanced_badge)} · ${state.tier.shortLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "${state.enhancedWidth} × ${state.enhancedHeight} · ${state.originalMetrics.aspectRatioLabel}",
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
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalIconButton(
                    onClick = onNewPhoto,
                    modifier = Modifier
                        .size(52.dp)
                        .testTag("new_photo_button"),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    )
                ) {
                    Icon(
                        imageVector = Icons.Filled.AddPhotoAlternate,
                        contentDescription = stringResource(R.string.enhance_another),
                        modifier = Modifier.size(22.dp)
                    )
                }

                FilledTonalIconButton(
                    onClick = onEnhanceAgain,
                    modifier = Modifier
                        .size(52.dp)
                        .testTag("re_enhance_button"),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    )
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = stringResource(R.string.re_enhance),
                        modifier = Modifier.size(22.dp)
                    )
                }

                Button(
                    onClick = onSaveClick,
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("open_export_button"),
                    shape = MaterialTheme.shapes.medium,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Icon(
                        imageVector = Icons.Filled.Download,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.download_photo),
                        style = MaterialTheme.typography.labelLarge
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

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(aspectRatio)
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .pointerInput(zoomScale) {
                detectTapGestures(
                    onDoubleTap = {
                        if (zoomScale > 1.2f) {
                            onTransform(1f, Offset.Zero)
                        } else {
                            onTransform(2.5f, Offset.Zero)
                        }
                    }
                )
            }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val nextScale = (zoomScale * zoom).coerceIn(1f, 5f)
                    if (nextScale > 1.02f) {
                        val maxX = (size.width * (nextScale - 1f)) / 2f
                        val maxY = (size.height * (nextScale - 1f)) / 2f
                        val nextOffset = Offset(
                            x = (panOffset.x + pan.x).coerceIn(-maxX, maxX),
                            y = (panOffset.y + pan.y).coerceIn(-maxY, maxY)
                        )
                        onTransform(nextScale, nextOffset)
                    } else {
                        onTransform(1f, Offset.Zero)
                    }
                }
            }
    ) {
        val widthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val dividerX = widthPx * sliderFraction

        val transformMod = Modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = zoomScale
                scaleY = zoomScale
                translationX = panOffset.x
                translationY = panOffset.y
            }

        // Enhanced layer (full background / right side)
        Image(
            bitmap = enhancedBmp,
            contentDescription = stringResource(R.string.cd_enhanced_photo),
            contentScale = ContentScale.Crop,
            modifier = transformMod
        )

        // Original layer clipped strictly to the left of the divider (zero relayout during drag)
        Image(
            bitmap = originalBmp,
            contentDescription = stringResource(R.string.cd_original_photo),
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .drawWithContent {
                    clipRect(right = size.width * sliderFraction) {
                        this@drawWithContent.drawContent()
                    }
                }
                .graphicsLayer {
                    scaleX = zoomScale
                    scaleY = zoomScale
                    translationX = panOffset.x
                    translationY = panOffset.y
                }
        )

        // Micro Badges
        OverlayTagPill(
            text = stringResource(R.string.original_badge),
            accentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(12.dp)
        )
        OverlayTagPill(
            text = stringResource(R.string.enhanced_badge),
            accentColor = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(12.dp)
        )

        // Vertical Divider Line
        Box(
            modifier = Modifier
                .offset { IntOffset((dividerX - with(density) { 1.dp.toPx() }).roundToInt(), 0) }
                .fillMaxHeight()
                .width(2.dp)
                .background(MaterialTheme.colorScheme.primary)
        )

        // Full-height invisible drag rail (48dp wide) + centered visible circular handle
        val handleTargetPx = with(density) { 56.dp.toPx() }
        Box(
            modifier = Modifier
                .offset { IntOffset((dividerX - handleTargetPx / 2f).roundToInt(), 0) }
                .fillMaxHeight()
                .width(56.dp)
                .semantics { contentDescription = dividerDesc }
                .testTag("comparison_slider_handle")
                .pointerInput(widthPx) {
                    detectHorizontalDragGestures { change, dragAmount ->
                        change.consume()
                        val next = (sliderFraction + (dragAmount / widthPx)).coerceIn(0.04f, 0.96f)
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

@Composable
private fun SideBySideViewport(
    originalBmp: ImageBitmap,
    enhancedBmp: ImageBitmap,
    aspectRatio: Float,
    zoomScale: Float,
    panOffset: Offset,
    onTransform: (Float, Offset) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(zoomScale) {
                detectTapGestures(
                    onDoubleTap = {
                        if (zoomScale > 1.2f) {
                            onTransform(1f, Offset.Zero)
                        } else {
                            onTransform(2.5f, Offset.Zero)
                        }
                    }
                )
            }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val nextScale = (zoomScale * zoom).coerceIn(1f, 5f)
                    if (nextScale > 1.02f) {
                        val maxX = (size.width * 0.5f * (nextScale - 1f)) / 2f
                        val maxY = (size.height * (nextScale - 1f)) / 2f
                        val nextOffset = Offset(
                            x = (panOffset.x + pan.x).coerceIn(-maxX, maxX),
                            y = (panOffset.y + pan.y).coerceIn(-maxY, maxY)
                        )
                        onTransform(nextScale, nextOffset)
                    } else {
                        onTransform(1f, Offset.Zero)
                    }
                }
            },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SidePhotoPane(
            bitmap = originalBmp,
            label = stringResource(R.string.original_badge),
            accentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            contentDescription = stringResource(R.string.cd_original_photo),
            aspectRatio = aspectRatio,
            zoomScale = zoomScale,
            panOffset = panOffset,
            modifier = Modifier.weight(1f)
        )
        SidePhotoPane(
            bitmap = enhancedBmp,
            label = stringResource(R.string.enhanced_badge),
            accentColor = MaterialTheme.colorScheme.primary,
            contentDescription = stringResource(R.string.cd_enhanced_photo),
            aspectRatio = aspectRatio,
            zoomScale = zoomScale,
            panOffset = panOffset,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun SidePhotoPane(
    bitmap: ImageBitmap,
    label: String,
    accentColor: Color,
    contentDescription: String,
    aspectRatio: Float,
    zoomScale: Float,
    panOffset: Offset,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .aspectRatio(aspectRatio.coerceIn(0.55f, 1.35f))
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
    ) {
        Image(
            bitmap = bitmap,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = zoomScale
                    scaleY = zoomScale
                    translationX = panOffset.x
                    translationY = panOffset.y
                }
        )
        OverlayTagPill(
            text = label,
            accentColor = accentColor,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(8.dp)
        )
    }
}
