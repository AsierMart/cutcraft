package com.cutcraft.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.cutcraft.R

/**
 * First-launch visual usage guide showing a live Before -> After illustration,
 * 3 quick steps, and a one-tap "Try Sample Photo" button so new users experience
 * offline MobileSAM background removal immediately.
 */
@Composable
fun OnboardingDialog(
    onTryDemoSample: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Card(
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.onboarding_title),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.onboarding_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Visual Before -> After illustration
                BeforeAfterMiniDemo(
                    beforeLabel = stringResource(R.string.onboarding_before),
                    afterLabel = stringResource(R.string.onboarding_after)
                )

                OnboardingStepRow(
                    icon = Icons.Rounded.PhotoLibrary,
                    title = stringResource(R.string.onboarding_step1_title),
                    description = stringResource(R.string.onboarding_step1_desc)
                )

                OnboardingStepRow(
                    icon = Icons.Rounded.AutoAwesome,
                    title = stringResource(R.string.onboarding_step2_title),
                    description = stringResource(R.string.onboarding_step2_desc)
                )

                OnboardingStepRow(
                    icon = Icons.Rounded.Download,
                    title = stringResource(R.string.onboarding_step3_title),
                    description = stringResource(R.string.onboarding_step3_desc)
                )

                Spacer(modifier = Modifier.height(2.dp))

                Button(
                    onClick = onTryDemoSample,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.onboarding_cta_demo),
                        fontWeight = FontWeight.Bold
                    )
                }

                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                ) {
                    Text(
                        text = stringResource(R.string.onboarding_cta_start),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun BeforeAfterMiniDemo(
    beforeLabel: String,
    afterLabel: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(98.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // BEFORE card (camera on cluttered room background)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxSize()
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFFCBD5E1))
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                // Warm desk floor
                drawRect(
                    color = Color(0xFFD9B186),
                    topLeft = Offset(0f, size.height * 0.68f),
                    size = Size(size.width, size.height * 0.32f)
                )
                // Background distraction circle
                drawCircle(
                    color = Color(0xFF94B3A5),
                    radius = size.minDimension * 0.24f,
                    center = Offset(size.width * 0.16f, size.height * 0.22f)
                )
                drawMiniCamera(center = Offset(size.width * 0.5f, size.height * 0.52f), scale = size.minDimension * 0.52f)
                // Positive AI tap marker (+)
                drawCircle(color = Color.White, radius = 8f, center = Offset(size.width * 0.5f, size.height * 0.52f))
                drawCircle(color = Color(0xFF10B981), radius = 6f, center = Offset(size.width * 0.5f, size.height * 0.52f))
            }
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = Color(0xBB0F172A),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(5.dp)
            ) {
                Text(
                    text = beforeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }

        Icon(
            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )

        // AFTER card (clean transparent checkerboard + editable vector dashed outline)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxSize()
                .clip(RoundedCornerShape(14.dp))
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val tile = 14f
                val cols = (size.width / tile).toInt() + 1
                val rows = (size.height / tile).toInt() + 1
                for (r in 0 until rows) {
                    for (c in 0 until cols) {
                        drawRect(
                            color = if ((r + c) % 2 == 0) Color(0xFF334155) else Color(0xFF1E293B),
                            topLeft = Offset(c * tile, r * tile),
                            size = Size(tile, tile)
                        )
                    }
                }
                val center = Offset(size.width * 0.5f, size.height * 0.52f)
                val sc = size.minDimension * 0.52f
                drawMiniCamera(center = center, scale = sc)
                // Crisp vector dashed outline indicating PNG/SVG editability
                drawRoundRect(
                    color = Color(0xFF14B8A6),
                    topLeft = Offset(center.x - sc * 0.72f, center.y - sc * 0.56f),
                    size = Size(sc * 1.44f, sc * 1.06f),
                    cornerRadius = CornerRadius(10f, 10f),
                    style = Stroke(
                        width = 2.2f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                    )
                )
            }
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(5.dp)
            ) {
                Text(
                    text = afterLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawMiniCamera(
    center: Offset,
    scale: Float
) {
    val bodyW = scale * 1.24f
    val bodyH = scale * 0.82f
    val left = center.x - bodyW * 0.5f
    val top = center.y - bodyH * 0.44f

    // Top prism
    drawRoundRect(
        color = Color(0xFF1E293B),
        topLeft = Offset(center.x - bodyW * 0.22f, top - bodyH * 0.22f),
        size = Size(bodyW * 0.44f, bodyH * 0.28f),
        cornerRadius = CornerRadius(6f, 6f)
    )
    // Body
    drawRoundRect(
        color = Color(0xFF0F172A),
        topLeft = Offset(left, top),
        size = Size(bodyW, bodyH),
        cornerRadius = CornerRadius(10f, 10f)
    )
    // Teal band
    drawRect(
        color = Color(0xFF0D9488),
        topLeft = Offset(left, top + bodyH * 0.25f),
        size = Size(bodyW, bodyH * 0.48f)
    )
    // Lens
    val lensCenter = Offset(center.x, top + bodyH * 0.52f)
    drawCircle(color = Color.White, radius = bodyH * 0.34f, center = lensCenter)
    drawCircle(color = Color(0xFF1E293B), radius = bodyH * 0.28f, center = lensCenter)
    drawCircle(color = Color(0xFFF59E0B), radius = bodyH * 0.20f, center = lensCenter)
    drawCircle(color = Color(0xFF38BDF8), radius = bodyH * 0.14f, center = lensCenter)
}

@Composable
private fun OnboardingStepRow(
    icon: ImageVector,
    title: String,
    description: String
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(38.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(8.dp)
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
