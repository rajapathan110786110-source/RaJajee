package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.R
import kotlin.math.roundToInt

/**
 * Pixel-perfect single-Canvas Before & After slider viewport shared by ComparisonScreen
 * and ManualAdjustScreen (Beauty Studio).
 *
 * Both ORIGINAL (left) and EDITED/ENHANCED (right) are drawn inside the exact same Canvas
 * using identical destination bounds, true aspect ratio (zero cropping/distortion), and
 * identical zoom/pan transform matrix. Clipping occurs strictly in viewport space at
 * dividerX so the seam and draggable handle stay locked sub-pixel accurately at 1x–5x zoom.
 */
@Composable
fun BeforeAfterSliderViewport(
    originalBmp: ImageBitmap,
    enhancedBmp: ImageBitmap,
    aspectRatio: Float,
    sliderFraction: Float,
    onSliderChange: (Float) -> Unit,
    zoomScale: Float,
    panOffset: Offset,
    onTransform: (Float, Offset) -> Unit,
    modifier: Modifier = Modifier,
    rightBadgeText: String = stringResource(R.string.enhanced_badge),
    sliderHandleTestTag: String = "comparison_slider_handle"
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
        modifier = modifier.fillMaxSize(),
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
            Canvas(modifier = Modifier.fillMaxSize()) {
                val dstSize = IntSize(
                    width = size.width.roundToInt().coerceAtLeast(1),
                    height = size.height.roundToInt().coerceAtLeast(1)
                )
                val pivot = Offset(size.width / 2f, size.height / 2f)
                val dividerX = (size.width * sliderFraction).coerceIn(0f, size.width)

                // Layer 1: EDITED / ENHANCED image across full viewport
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

            OverlayTagPill(
                text = stringResource(R.string.original_badge),
                accentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
            )
            OverlayTagPill(
                text = rightBadgeText,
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
                    .testTag(sliderHandleTestTag)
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
 * and shared live zoom & pan across both panes.
 */
@Composable
fun SideBySideViewport(
    originalBmp: ImageBitmap,
    enhancedBmp: ImageBitmap,
    aspectRatio: Float,
    zoomScale: Float,
    panOffset: Offset,
    onTransform: (Float, Offset) -> Unit,
    modifier: Modifier = Modifier,
    rightBadgeText: String = stringResource(R.string.enhanced_badge)
) {
    val density = LocalDensity.current
    val currentZoom by rememberUpdatedState(zoomScale)
    val currentPan by rememberUpdatedState(panOffset)

    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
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
                label = rightBadgeText,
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
fun fitWithinBounds(maxW: Dp, maxH: Dp, aspectRatio: Float): Pair<Dp, Dp> {
    val safeRatio = aspectRatio.coerceAtLeast(0.05f)
    val safeW = maxW.coerceAtLeast(1.dp)
    val safeH = maxH.coerceAtLeast(1.dp)
    return if (safeW / safeH > safeRatio) {
        (safeH * safeRatio) to safeH
    } else {
        safeW to (safeW / safeRatio)
    }
}
