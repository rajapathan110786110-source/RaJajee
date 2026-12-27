package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.EnhancementStage
import com.example.model.EnhancerScreenState
import com.example.ui.components.IdentityLockBadge

@Composable
fun EnhancingScreen(
    state: EnhancerScreenState.Enhancing,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onCancel)

    val imageBitmap = remember(state.originalBitmap) { state.originalBitmap.asImageBitmap() }
    val aspectRatio = (state.originalBitmap.width.toFloat() / state.originalBitmap.height.coerceAtLeast(1))
        .coerceIn(0.6f, 1.9f)

    val infiniteTransition = rememberInfiniteTransition(label = "optical_scan")
    val scanProgress by infiniteTransition.animateFloat(
        initialValue = 0.0f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "scan_line"
    )
    val glowPulse by infiniteTransition.animateFloat(
        initialValue = 0.4f,
        targetValue = 0.9f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glow_pulse"
    )

    val scanColor = MaterialTheme.colorScheme.primary
    val emeraldColor = MaterialTheme.colorScheme.secondary

    val stageMessage = when (state.stage) {
        EnhancementStage.ANALYZING -> stringResource(R.string.enhancing_stage_analyze)
        EnhancementStage.DENOISING -> stringResource(R.string.enhancing_stage_denoise)
        EnhancementStage.RESTORING -> stringResource(R.string.enhancing_stage_restore)
        EnhancementStage.UPSCALING -> stringResource(R.string.enhancing_stage_upscale)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Header badge
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IdentityLockBadge(label = stringResource(R.string.identity_lock_chip))
            Text(
                text = stringResource(R.string.enhancing_title),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center
            )
            Text(
                text = "Target: ${state.tier.label} · Exact Ratio ${state.metrics.aspectRatioLabel}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }

        // Animated Optical Scan Viewport
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp)
                .heightIn(max = 380.dp)
                .aspectRatio(aspectRatio)
                .clip(MaterialTheme.shapes.large)
                .background(MaterialTheme.colorScheme.surface)
        ) {
            Image(
                bitmap = imageBitmap,
                contentDescription = stringResource(R.string.cd_original_photo),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            // Subtle dark overlay for optical contrast
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.25f))
            )

            // Custom Canvas optical laser scan line + corner viewfinder brackets
            Canvas(modifier = Modifier.fillMaxSize()) {
                val y = size.height * scanProgress
                val beamHeight = size.height * 0.22f

                // Trailing luminous optical wash
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            scanColor.copy(alpha = 0.28f * glowPulse),
                            scanColor.copy(alpha = 0.65f * glowPulse)
                        ),
                        startY = (y - beamHeight).coerceAtLeast(0f),
                        endY = y
                    )
                )

                // Sharp cyan laser line
                drawLine(
                    color = scanColor,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 3.dp.toPx()
                )
                drawLine(
                    color = Color.White.copy(alpha = 0.85f),
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1.dp.toPx()
                )

                // Precision viewfinder corner brackets
                val bracketLen = 22.dp.toPx()
                val pad = 12.dp.toPx()
                val strokeW = 2.5.dp.toPx()
                val bracketColor = emeraldColor.copy(alpha = 0.8f)

                // Top-left
                drawLine(bracketColor, Offset(pad, pad), Offset(pad + bracketLen, pad), strokeW, StrokeCap.Round)
                drawLine(bracketColor, Offset(pad, pad), Offset(pad, pad + bracketLen), strokeW, StrokeCap.Round)
                // Top-right
                drawLine(bracketColor, Offset(size.width - pad, pad), Offset(size.width - pad - bracketLen, pad), strokeW, StrokeCap.Round)
                drawLine(bracketColor, Offset(size.width - pad, pad), Offset(size.width - pad, pad + bracketLen), strokeW, StrokeCap.Round)
                // Bottom-left
                drawLine(bracketColor, Offset(pad, size.height - pad), Offset(pad + bracketLen, size.height - pad), strokeW, StrokeCap.Round)
                drawLine(bracketColor, Offset(pad, size.height - pad), Offset(pad, size.height - pad - bracketLen), strokeW, StrokeCap.Round)
                // Bottom-right
                drawLine(bracketColor, Offset(size.width - pad, size.height - pad), Offset(size.width - pad - bracketLen, size.height - pad), strokeW, StrokeCap.Round)
                drawLine(bracketColor, Offset(size.width - pad, size.height - pad), Offset(size.width - pad, size.height - pad - bracketLen), strokeW, StrokeCap.Round)
            }
        }

        // Stage Progress Card + Cancel
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            color = MaterialTheme.colorScheme.primary,
                            strokeWidth = 2.5.dp
                        )
                        Text(
                            text = stageMessage,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    // 4 Stage Step Pills
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val stages = listOf(
                            EnhancementStage.ANALYZING to "Analyze",
                            EnhancementStage.DENOISING to "Denoise",
                            EnhancementStage.RESTORING to "Restore",
                            EnhancementStage.UPSCALING to "HD Scale"
                        )
                        stages.forEach { (stage, label) ->
                            val isDone = state.stage.ordinal > stage.ordinal
                            val isActive = state.stage == stage
                            Surface(
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(8.dp),
                                color = when {
                                    isDone -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)
                                    isActive -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                                    else -> MaterialTheme.colorScheme.surfaceContainer
                                }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    if (isDone) {
                                        Icon(
                                            imageVector = Icons.Filled.CheckCircle,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(12.dp)
                                        )
                                        Spacer(modifier = Modifier.padding(horizontal = 2.dp))
                                    }
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = if (isActive || isDone) FontWeight.Bold else FontWeight.Medium
                                        ),
                                        color = when {
                                            isDone -> MaterialTheme.colorScheme.secondary
                                            isActive -> MaterialTheme.colorScheme.primary
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = stringResource(R.string.enhancing_eta),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("cancel_enhance_button"),
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Text(
                    text = stringResource(R.string.cancel_enhancement),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
