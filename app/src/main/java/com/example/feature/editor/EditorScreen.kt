package com.example.feature.editor

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.outlined.Compare
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.core.designsystem.HardwareDivider
import com.example.core.designsystem.HardwareIconButton
import com.example.core.designsystem.TechnicalBadge
import com.example.core.graphics.Media3AnalogGlEffect
import com.example.core.model.AdaptiveQualityTier
import com.example.core.model.ExportJobState
import com.example.core.util.DateFormatter
import com.example.feature.camera.AnalogAdjustmentSheet
import com.example.feature.camera.FilmPresetStrip
import com.example.ui.theme.AftertapeAccent
import com.example.ui.theme.AftertapeBackground
import com.example.ui.theme.AftertapeBlack
import com.example.ui.theme.AftertapeBorder
import com.example.ui.theme.AftertapePrimaryText
import com.example.ui.theme.AftertapeRecordingRed
import com.example.ui.theme.AftertapeSecondaryText
import com.example.ui.theme.AftertapeSurface
import com.example.ui.theme.AftertapeSurfaceRaised

@OptIn(UnstableApi::class)
@Composable
fun EditorScreen(
    uri: Uri,
    isVideo: Boolean,
    viewModel: EditorViewModel,
    onBack: () -> Unit,
    onExported: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(uri, isVideo) {
        viewModel.loadMedia(uri, isVideo)
    }

    BackHandler {
        if (state.exportState is ExportJobState.Processing || state.exportState is ExportJobState.Preparing) {
            viewModel.cancelExport()
        } else {
            onBack()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AftertapeBackground)
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars),
    ) {
        // Header bar
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HardwareIconButton(
                    icon = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back),
                    onClick = onBack,
                    testTag = "editor_back_button",
                )
                Text(
                    text = stringResource(R.string.editor_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = AftertapePrimaryText,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                HardwareIconButton(
                    icon = Icons.Outlined.RestartAlt,
                    contentDescription = stringResource(R.string.cd_reset_all),
                    onClick = viewModel::resetAll,
                    testTag = "editor_reset_button",
                )
                Button(
                    onClick = viewModel::exportMedia,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AftertapeAccent,
                        contentColor = AftertapeBackground,
                    ),
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier
                        .height(40.dp)
                        .padding(end = 6.dp)
                        .testTag("editor_export_button"),
                ) {
                    Text("EXPORT", style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        // Honest notice when editing an already-processed copy without saved clean original
        if (state.isEditingProcessedCopy) {
            Surface(
                color = AftertapeSurface,
                border = BorderStroke(1.dp, AftertapeBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        tint = AftertapeAccent,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.editor_processed_notice),
                        style = MaterialTheme.typography.bodySmall,
                        color = AftertapeSecondaryText,
                    )
                }
            }
        }

        // Large Media Preview
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(AftertapeBlack),
        ) {
            if (state.isLoading) {
                CircularProgressIndicator(color = AftertapeAccent)
            } else if (state.isVideo && state.effectiveSourceUri != null) {
                val glEffect = remember {
                    Media3AnalogGlEffect(
                        parameters = state.parameters,
                        bypassOriginal = state.isComparingOriginal,
                        qualityTier = AdaptiveQualityTier.BALANCED,
                    )
                }
                LaunchedEffect(state.parameters, state.isComparingOriginal) {
                    glEffect.parameters = state.parameters
                    glEffect.bypassOriginal = state.isComparingOriginal
                }
                val player = remember(state.effectiveSourceUri) {
                    ExoPlayer.Builder(context).build().apply {
                        setMediaItem(MediaItem.fromUri(state.effectiveSourceUri!!))
                        setVideoEffects(listOf(glEffect))
                        prepare()
                        repeatMode = ExoPlayer.REPEAT_MODE_ALL
                        playWhenReady = true
                    }
                }
                DisposableEffect(player) {
                    onDispose { player.release() }
                }
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            this.player = player
                            useController = true
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                val displayBmp = if (state.isComparingOriginal) {
                    state.originalPreviewBitmap
                } else {
                    state.previewBitmap ?: state.originalPreviewBitmap
                }
                if (displayBmp != null) {
                    Image(
                        bitmap = displayBmp.asImageBitmap(),
                        contentDescription = "Edited preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            // Tool overlay strip at bottom of preview
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 8.dp),
            ) {
                Surface(
                    color = if (state.isComparingOriginal) AftertapeAccent else Color.Black.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, if (state.isComparingOriginal) AftertapeAccent else AftertapeBorder),
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("editor_compare_button")
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onPress = {
                                    viewModel.setComparingOriginal(true)
                                    tryAwaitRelease()
                                    viewModel.setComparingOriginal(false)
                                },
                            )
                        },
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Compare,
                            contentDescription = stringResource(R.string.cd_compare_original),
                            tint = if (state.isComparingOriginal) AftertapeBackground else AftertapePrimaryText,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (state.isComparingOriginal) "ORIGINAL" else "COMPARE",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (state.isComparingOriginal) AftertapeBackground else AftertapePrimaryText,
                        )
                    }
                }
                if (!state.isVideo) {
                    TechnicalBadge(
                        text = state.cropRatio?.label ?: "FREE",
                        accent = state.cropRatio != null,
                        onClick = viewModel::cycleCropRatio,
                        testTag = "editor_crop_button",
                    )
                }
                TechnicalBadge(
                    text = state.outputQuality.shortLabel,
                    accent = state.outputQuality == com.example.core.model.OutputQualityOption.RETRO_NATIVE ||
                        state.outputQuality == com.example.core.model.OutputQualityOption.SD,
                    onClick = viewModel::cycleOutputQuality,
                    testTag = "editor_output_quality_button",
                    contentDesc = "Export output resolution ${state.outputQuality.label}",
                )
                HardwareIconButton(
                    icon = Icons.AutoMirrored.Outlined.RotateRight,
                    contentDescription = "Rotate 90 degrees",
                    onClick = viewModel::rotate90,
                    active = state.rotationDegrees != 0,
                    testTag = "editor_rotate_button",
                )
            }
        }

        // Video trim range slider (only for videos)
        if (state.isVideo && state.videoDurationMs > 1000L) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AftertapeSurface)
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "TRIM  ${DateFormatter.formatDuration(state.trimStartMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = AftertapeAccent,
                    )
                    Text(
                        text = DateFormatter.formatDuration(state.trimEndMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = AftertapeSecondaryText,
                    )
                }
                RangeSlider(
                    value = state.trimStartMs.toFloat()..state.trimEndMs.toFloat(),
                    onValueChange = { range ->
                        viewModel.updateTrimRange(range.start.toLong(), range.endInclusive.toLong())
                    },
                    valueRange = 0f..state.videoDurationMs.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = AftertapeAccent,
                        activeTrackColor = AftertapeAccent,
                        inactiveTrackColor = AftertapeBorder,
                    ),
                )
            }
        }

        HardwareDivider()

        // Preset Strip + Compact 4-Group Adjustment Sheet
        FilmPresetStrip(
            presets = state.presets,
            activePresetId = state.activePreset.id,
            onSelectPreset = viewModel::selectPreset,
            modifier = Modifier.padding(top = 6.dp),
        )
        AnalogAdjustmentSheet(
            visible = true,
            activePreset = state.activePreset,
            parameters = state.parameters,
            selectedGroup = state.selectedGroup,
            isModified = false,
            onSelectGroup = viewModel::selectGroup,
            onUpdateParams = viewModel::updateParameters,
            onResetPreset = viewModel::resetAll,
            onSaveCustomPreset = {},
            onRenameCustomPreset = { _, _ -> },
            onDeleteCustomPreset = {},
            classicAudioMode = state.classicAudioMode,
            onSelectAudioMode = viewModel::setClassicAudioMode,
        )
    }

    // Export status dialog with real progress & cancellation
    when (val ex = state.exportState) {
        ExportJobState.Idle -> Unit
        ExportJobState.Preparing,
        ExportJobState.Validating,
        is ExportJobState.Processing -> {
            AlertDialog(
                onDismissRequest = {},
                containerColor = AftertapeSurfaceRaised,
                title = {
                    Text(
                        when (ex) {
                            ExportJobState.Preparing -> "Preparing Export"
                            ExportJobState.Validating -> "Validating Output"
                            else -> "Rendering Analog Output"
                        },
                        style = MaterialTheme.typography.titleLarge,
                        color = AftertapePrimaryText,
                    )
                },
                text = {
                    Column {
                        if (ex is ExportJobState.Processing) {
                            LinearProgressIndicator(
                                progress = { ex.progress.coerceIn(0f, 1f) },
                                color = AftertapeAccent,
                                trackColor = AftertapeBorder,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "${(ex.progress * 100).toInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = AftertapeAccent,
                            )
                        } else {
                            LinearProgressIndicator(
                                color = AftertapeAccent,
                                trackColor = AftertapeBorder,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::cancelExport) {
                        Text("CANCEL", color = AftertapeSecondaryText)
                    }
                },
                confirmButton = {},
            )
        }
        is ExportJobState.Completed -> {
            AlertDialog(
                onDismissRequest = {
                    viewModel.dismissExportResult()
                    onExported()
                },
                containerColor = AftertapeSurfaceRaised,
                title = { Text("Saved to ARCHIVE", style = MaterialTheme.typography.titleLarge, color = AftertapePrimaryText) },
                text = { Text("A new copy was exported without overwriting your original media.", color = AftertapeSecondaryText) },
                confirmButton = {
                    TextButton(onClick = {
                        viewModel.dismissExportResult()
                        onExported()
                    }) {
                        Text("DONE", color = AftertapeAccent)
                    }
                },
            )
        }
        ExportJobState.Cancelled -> {
            AlertDialog(
                onDismissRequest = viewModel::dismissExportResult,
                containerColor = AftertapeSurfaceRaised,
                title = { Text("Export Cancelled", style = MaterialTheme.typography.titleLarge, color = AftertapePrimaryText) },
                confirmButton = {
                    TextButton(onClick = viewModel::dismissExportResult) {
                        Text("OK", color = AftertapeAccent)
                    }
                },
            )
        }
        is ExportJobState.Failed -> {
            AlertDialog(
                onDismissRequest = viewModel::dismissExportResult,
                containerColor = AftertapeSurfaceRaised,
                title = { Text("Export Failed", style = MaterialTheme.typography.titleLarge, color = AftertapeRecordingRed) },
                text = { Text(ex.message, color = AftertapeSecondaryText) },
                confirmButton = {
                    TextButton(onClick = viewModel::dismissExportResult) {
                        Text("CLOSE", color = AftertapeAccent)
                    }
                },
            )
        }
    }
}
