package com.cutcraft.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cutcraft.R
import com.cutcraft.export.CutoutStyleOptions
import com.cutcraft.export.ExportFormat
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportSheet(
    selectedFormat: ExportFormat,
    styleOptions: CutoutStyleOptions,
    isPro: Boolean,
    isExporting: Boolean,
    onSelectFormat: (ExportFormat) -> Unit,
    onAutoTrimChange: (Boolean) -> Unit,
    onSvgColorsChange: (Int) -> Unit,
    onSaveClick: () -> Unit,
    onSaveAndShareClick: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.export_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = stringResource(R.string.export_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(2.dp))

            FormatOptionCard(
                title = stringResource(R.string.fmt_png_std_title),
                subtitle = stringResource(R.string.fmt_png_std_desc),
                isSelected = selectedFormat == ExportFormat.PNG_STANDARD,
                isProLocked = false,
                badgeText = stringResource(R.string.badge_free),
                onClick = { onSelectFormat(ExportFormat.PNG_STANDARD) }
            )
            FormatOptionCard(
                title = stringResource(R.string.fmt_png_hd_title),
                subtitle = stringResource(R.string.fmt_png_hd_desc),
                isSelected = selectedFormat == ExportFormat.PNG_ULTRA_HD,
                isProLocked = !isPro,
                badgeText = stringResource(R.string.badge_pro),
                onClick = { onSelectFormat(ExportFormat.PNG_ULTRA_HD) }
            )
            FormatOptionCard(
                title = stringResource(R.string.fmt_webp_title),
                subtitle = stringResource(R.string.fmt_webp_desc),
                isSelected = selectedFormat == ExportFormat.WEBP_LOSSLESS,
                isProLocked = !isPro,
                badgeText = stringResource(R.string.badge_pro),
                onClick = { onSelectFormat(ExportFormat.WEBP_LOSSLESS) }
            )
            FormatOptionCard(
                title = stringResource(R.string.fmt_svg_mask_title),
                subtitle = stringResource(R.string.fmt_svg_mask_desc),
                isSelected = selectedFormat == ExportFormat.SVG_EDITABLE_MASK,
                isProLocked = !isPro,
                badgeText = stringResource(R.string.badge_pro),
                onClick = { onSelectFormat(ExportFormat.SVG_EDITABLE_MASK) }
            )
            FormatOptionCard(
                title = stringResource(R.string.fmt_svg_layers_title),
                subtitle = stringResource(R.string.fmt_svg_layers_desc),
                isSelected = selectedFormat == ExportFormat.SVG_VECTOR_LAYERS,
                isProLocked = !isPro,
                badgeText = stringResource(R.string.badge_pro),
                onClick = { onSelectFormat(ExportFormat.SVG_VECTOR_LAYERS) }
            )
            if (selectedFormat == ExportFormat.SVG_VECTOR_LAYERS) {
                Column(modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text(
                        text = stringResource(R.string.label_svg_colors, styleOptions.svgColorLayers),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Slider(
                        value = styleOptions.svgColorLayers.toFloat(),
                        onValueChange = { onSvgColorsChange(it.roundToInt().coerceIn(2, 8)) },
                        valueRange = 2f..8f,
                        steps = 5
                    )
                }
            }
            FormatOptionCard(
                title = stringResource(R.string.fmt_svg_silhouette_title),
                subtitle = stringResource(R.string.fmt_svg_silhouette_desc),
                isSelected = selectedFormat == ExportFormat.SVG_SILHOUETTE,
                isProLocked = !isPro,
                badgeText = stringResource(R.string.badge_pro),
                onClick = { onSelectFormat(ExportFormat.SVG_SILHOUETTE) }
            )

            // Auto-Trim toggle
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.label_auto_trim),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = stringResource(R.string.label_auto_trim_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = styleOptions.autoTrim,
                        onCheckedChange = onAutoTrimChange
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onSaveClick,
                    enabled = !isExporting,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                ) {
                    if (isExporting) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    } else {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.action_save_device),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Button(
                    onClick = onSaveAndShareClick,
                    enabled = !isExporting,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                ) {
                    if (isExporting) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                    } else {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.action_save_share),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FormatOptionCard(
    title: String,
    subtitle: String,
    isSelected: Boolean,
    isProLocked: Boolean,
    badgeText: String,
    onClick: () -> Unit
) {
    val borderColor = if (isSelected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
    }
    val containerColor = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(if (isSelected) 1.8.dp else 1.dp, borderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(10.dp))
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (isProLocked) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (isProLocked) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (isProLocked) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        }
                    )
                }
            }
        }
    }
}
