package com.example.feature.camera

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.HairlineChip
import com.example.core.designsystem.HardwareDivider
import com.example.core.designsystem.HardwareIconButton
import com.example.core.model.AdjustmentGroup
import com.example.core.model.CaptureMode
import com.example.core.model.ClassicAudioMode
import com.example.core.model.EffectParameters
import com.example.core.model.FilmPreset
import com.example.core.model.FrameStyle
import com.example.core.model.GridMode
import com.example.core.model.PresetCollection
import com.example.core.model.SimulatedCameraQuality
import com.example.core.model.TimestampFormat
import com.example.core.model.TimestampStyle
import com.example.core.util.DateFormatter
import com.example.ui.theme.AftertapeAccent
import com.example.ui.theme.AftertapeBorder
import com.example.ui.theme.AftertapeDateCream
import com.example.ui.theme.AftertapeDateOrange
import com.example.ui.theme.AftertapePrimaryText
import com.example.ui.theme.AftertapeRecordingRed
import com.example.ui.theme.AftertapeSecondaryText
import com.example.ui.theme.AftertapeSurface
import com.example.ui.theme.AftertapeSurfaceRaised
import java.util.Locale

@Composable
fun FilmPresetStrip(
    presets: List<FilmPreset>,
    activePresetId: String,
    onSelectPreset: (FilmPreset) -> Unit,
    modifier: Modifier = Modifier,
) {
    val filmTapePresets = remember(presets) {
        presets.filter { it.isBuiltIn && it.collection == PresetCollection.FILM_TAPE }
    }
    val classicMobilePresets = remember(presets) {
        presets.filter { it.collection == PresetCollection.CLASSIC_MOBILE }
    }
    val customPresets = remember(presets) {
        presets.filter { !it.isBuiltIn }
    }

    LazyRow(
        modifier = modifier
            .fillMaxWidth()
            .testTag("preset_strip"),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(filmTapePresets, key = { it.id }) { preset ->
            PresetSwatchItem(
                preset = preset,
                selected = preset.id == activePresetId,
                onSelectPreset = onSelectPreset,
            )
        }
        if (classicMobilePresets.isNotEmpty()) {
            item(key = "divider_classic_mobile") {
                CollectionDivider(label = "MOBILE")
            }
            items(classicMobilePresets, key = { it.id }) { preset ->
                PresetSwatchItem(
                    preset = preset,
                    selected = preset.id == activePresetId,
                    onSelectPreset = onSelectPreset,
                )
            }
        }
        if (customPresets.isNotEmpty()) {
            item(key = "divider_custom_presets") {
                CollectionDivider(label = "SAVED")
            }
            items(customPresets, key = { it.id }) { preset ->
                PresetSwatchItem(
                    preset = preset,
                    selected = preset.id == activePresetId,
                    onSelectPreset = onSelectPreset,
                )
            }
        }
    }
}

@Composable
private fun CollectionDivider(label: String) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .padding(horizontal = 4.dp)
            .height(58.dp),
    ) {
        Box(
            modifier = Modifier
                .width(1.dp)
                .height(34.dp)
                .background(AftertapeBorder),
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = AftertapeAccent.copy(alpha = 0.85f),
            maxLines = 1,
        )
    }
}

@Composable
private fun PresetSwatchItem(
    preset: FilmPreset,
    selected: Boolean,
    onSelectPreset: (FilmPreset) -> Unit,
) {
    val borderColor = if (selected) AftertapeAccent else AftertapeBorder
    val shortName = remember(preset.name) {
        if (preset.collection == PresetCollection.CLASSIC_MOBILE) {
            preset.code
        } else {
            preset.name.split(" ").first()
        }
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(66.dp)
            .testTag("preset_${preset.id}")
            .clip(RoundedCornerShape(4.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = AftertapeAccent),
                role = Role.RadioButton,
                onClick = { onSelectPreset(preset) },
            )
            .padding(vertical = 4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(width = 58.dp, height = 40.dp)
                .clip(RoundedCornerShape(3.dp))
                .border(
                    width = if (selected) 1.5.dp else 1.dp,
                    color = borderColor,
                    shape = RoundedCornerShape(3.dp),
                )
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            Color(preset.swatchHighlightHex),
                            Color(preset.swatchPrimaryHex),
                            Color(preset.swatchShadowHex),
                        ),
                    ),
                ),
        ) {
            Text(
                text = preset.code,
                style = MaterialTheme.typography.labelSmall,
                color = AftertapePrimaryText.copy(alpha = 0.92f),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .background(Color.Black.copy(alpha = 0.45f))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            )
            if (!preset.isBuiltIn) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(3.dp)
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(AftertapeAccent),
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = shortName,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) AftertapeAccent else AftertapeSecondaryText,
            maxLines = 1,
        )
    }
}

@Composable
fun ShutterButton(
    captureMode: CaptureMode,
    isRecording: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cornerRadius by animateDpAsState(
        targetValue = if (isRecording) 8.dp else 32.dp,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
        label = "shutterCorner",
    )
    val innerSize by animateDpAsState(
        targetValue = if (isRecording) 26.dp else 56.dp,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
        label = "shutterInner",
    )
    val innerColor = when {
        !enabled -> AftertapeSecondaryText.copy(alpha = 0.5f)
        captureMode == CaptureMode.VIDEO || isRecording -> AftertapeRecordingRed
        else -> AftertapePrimaryText
    }
    val desc = when {
        isRecording -> "Stop recording"
        captureMode == CaptureMode.VIDEO -> "Start recording"
        else -> "Capture photo"
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(74.dp)
            .testTag("shutter_button")
            .semantics { contentDescription = desc }
            .clip(CircleShape)
            .border(
                width = 2.dp,
                color = if (isRecording) AftertapeRecordingRed else AftertapePrimaryText.copy(alpha = 0.85f),
                shape = CircleShape,
            )
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = true, color = AftertapeAccent),
                role = Role.Button,
                onClick = onClick,
            ),
    ) {
        Box(
            modifier = Modifier
                .size(innerSize)
                .clip(RoundedCornerShape(cornerRadius))
                .background(innerColor),
        )
    }
}

@Composable
fun ViewfinderGuideOverlay(
    gridMode: GridMode,
    params: EffectParameters,
    focusPoint: Offset?,
    isRecording: Boolean,
    showShutterFlash: Boolean,
    reducedAnimations: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val flashAlpha = if (reducedAnimations) {
        if (showShutterFlash) 0.45f else 0f
    } else {
        animateFloatAsState(
            targetValue = if (showShutterFlash) 0.55f else 0f,
            label = "shutterFlash",
        ).value
    }
    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Grid overlay
            val gridColor = AftertapePrimaryText.copy(alpha = 0.28f)
            when (gridMode) {
                GridMode.OFF -> Unit
                GridMode.RULE_OF_THIRDS -> {
                    val tx = size.width / 3f
                    val ty = size.height / 3f
                    drawLine(gridColor, Offset(tx, 0f), Offset(tx, size.height), 1f)
                    drawLine(gridColor, Offset(tx * 2, 0f), Offset(tx * 2, size.height), 1f)
                    drawLine(gridColor, Offset(0f, ty), Offset(size.width, ty), 1f)
                    drawLine(gridColor, Offset(0f, ty * 2), Offset(size.width, ty * 2), 1f)
                }
                GridMode.CROSSHAIR -> {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val arm = 18.dp.toPx()
                    drawLine(gridColor, Offset(cx - arm, cy), Offset(cx + arm, cy), 1.5f)
                    drawLine(gridColor, Offset(cx, cy - arm), Offset(cx, cy + arm), 1.5f)
                }
            }

            // Frame style preview guides matching OverlayRenderer geometry
            when (params.frameStyle) {
                FrameStyle.NONE -> Unit
                FrameStyle.LETTERBOX -> {
                    val barH = size.height * 0.105f
                    drawRect(Color(0xFF080808), Offset.Zero, Size(size.width, barH))
                    drawRect(Color(0xFF080808), Offset(0f, size.height - barH), Size(size.width, barH))
                }
                FrameStyle.ROUNDED_FILM -> {
                    drawRect(Color(0xFF0A0A0A), style = Stroke(width = size.minDimension * 0.045f))
                }
                FrameStyle.DISPOSABLE -> {
                    val b = size.minDimension * 0.022f
                    drawRect(Color(0xFF141311), style = Stroke(width = b * 2f))
                    drawRect(
                        Color(0x66EDE8DD),
                        topLeft = Offset(b, b),
                        size = Size(size.width - b * 2f, size.height - b * 2f),
                        style = Stroke(width = 1.5f),
                    )
                }
                FrameStyle.CAMCORDER -> {
                    val inset = size.minDimension * 0.055f
                    val arm = size.minDimension * 0.055f
                    val c = Color(0xD8EDE8DD)
                    val sw = 2.dp.toPx()
                    drawLine(c, Offset(inset, inset), Offset(inset + arm, inset), sw)
                    drawLine(c, Offset(inset, inset), Offset(inset, inset + arm), sw)
                    drawLine(c, Offset(size.width - inset, inset), Offset(size.width - inset - arm, inset), sw)
                    drawLine(c, Offset(size.width - inset, inset), Offset(size.width - inset, inset + arm), sw)
                    drawLine(c, Offset(inset, size.height - inset), Offset(inset + arm, size.height - inset), sw)
                    drawLine(c, Offset(inset, size.height - inset), Offset(inset, size.height - inset - arm), sw)
                    drawLine(c, Offset(size.width - inset, size.height - inset), Offset(size.width - inset - arm, size.height - inset), sw)
                    drawLine(c, Offset(size.width - inset, size.height - inset), Offset(size.width - inset, size.height - inset - arm), sw)
                }
            }

            // Focus reticle
            if (focusPoint != null) {
                val half = 24.dp.toPx()
                drawRect(
                    color = AftertapeAccent,
                    topLeft = Offset(focusPoint.x - half, focusPoint.y - half),
                    size = Size(half * 2f, half * 2f),
                    style = Stroke(width = 1.5.dp.toPx()),
                )
            }
        }

        // Optional vintage timestamp preview (memoized per minute)
        if (params.timestampFormat != TimestampFormat.NONE) {
            val currentMinute = System.currentTimeMillis() / 60_000L
            val display = remember(params.timestampFormat, params.customTimestampText, params.timestampStyle, currentMinute) {
                val dateText = DateFormatter.formatTimestamp(params.timestampFormat, params.customTimestampText)
                if (params.timestampStyle == TimestampStyle.VHS_TECHNICAL) "SP  $dateText" else dateText
            }
            val color = when (params.timestampStyle) {
                TimestampStyle.CLASSIC_ORANGE -> AftertapeDateOrange
                TimestampStyle.CAMCORDER_WHITE -> AftertapePrimaryText
                TimestampStyle.ANALOG_METADATA -> AftertapeAccent
                TimestampStyle.VHS_TECHNICAL -> AftertapeDateCream
            }
            val align = when (params.timestampStyle) {
                TimestampStyle.CAMCORDER_WHITE, TimestampStyle.VHS_TECHNICAL -> Alignment.BottomStart
                else -> Alignment.BottomEnd
            }
            Text(
                text = display,
                style = MaterialTheme.typography.labelLarge,
                color = color,
                modifier = Modifier
                    .align(align)
                    .padding(horizontal = 18.dp, vertical = 18.dp),
            )
        }

        if (isRecording) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp)
                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(3.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(AftertapeRecordingRed),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "REC",
                    style = MaterialTheme.typography.labelSmall,
                    color = AftertapePrimaryText,
                )
            }
        }

        if (flashAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = flashAlpha)),
            )
        }
    }
}

@Composable
fun AnalogAdjustmentSheet(
    visible: Boolean,
    activePreset: FilmPreset,
    parameters: EffectParameters,
    selectedGroup: AdjustmentGroup,
    isModified: Boolean,
    onSelectGroup: (AdjustmentGroup) -> Unit,
    onUpdateParams: ((EffectParameters) -> EffectParameters) -> Unit,
    onResetPreset: () -> Unit,
    onSaveCustomPreset: (String) -> Unit,
    onRenameCustomPreset: (String, String) -> Unit,
    onDeleteCustomPreset: (String) -> Unit,
    classicAudioMode: ClassicAudioMode = ClassicAudioMode.ORIGINAL,
    onSelectAudioMode: (ClassicAudioMode) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var showSaveDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var nameDraft by remember { mutableStateOf("") }

    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(spring(stiffness = 380f)) + fadeIn(),
        exit = shrinkVertically(spring(stiffness = 380f)) + fadeOut(),
        modifier = modifier,
    ) {
        Surface(
            color = AftertapeSurface,
            border = BorderStroke(1.dp, AftertapeBorder),
            shape = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("adjustment_panel"),
        ) {
            Column(modifier = Modifier.padding(top = 8.dp, bottom = 8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                ) {
                    Column {
                        Text(
                            text = "${activePreset.name}${if (isModified) " *" else ""}",
                            style = MaterialTheme.typography.titleSmall,
                            color = AftertapePrimaryText,
                        )
                        Text(
                            text = activePreset.mood,
                            style = MaterialTheme.typography.bodySmall,
                            color = AftertapeSecondaryText,
                            maxLines = 1,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!activePreset.isBuiltIn) {
                            HardwareIconButton(
                                icon = Icons.Outlined.Edit,
                                contentDescription = "Rename preset",
                                onClick = {
                                    nameDraft = activePreset.name
                                    showRenameDialog = true
                                },
                                testTag = "rename_preset_button",
                            )
                            HardwareIconButton(
                                icon = Icons.Outlined.DeleteOutline,
                                contentDescription = "Delete preset",
                                onClick = { showDeleteConfirm = true },
                                tint = AftertapeRecordingRed,
                                testTag = "delete_preset_button",
                            )
                        }
                        HardwareIconButton(
                            icon = Icons.Outlined.BookmarkAdd,
                            contentDescription = "Save custom preset",
                            onClick = {
                                nameDraft = ""
                                showSaveDialog = true
                            },
                            testTag = "save_preset_button",
                        )
                        HardwareIconButton(
                            icon = Icons.Outlined.RestartAlt,
                            contentDescription = "Reset preset",
                            onClick = onResetPreset,
                            testTag = "reset_preset_button",
                        )
                    }
                }

                // Group tabs: COLOR / TEXTURE / OPTICS / TAPE / MOBILE
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    items(AdjustmentGroup.entries, key = { it.name }) { group ->
                        HairlineChip(
                            label = group.label,
                            selected = selectedGroup == group,
                            onClick = { onSelectGroup(group) },
                            testTag = "adj_group_${group.name.lowercase()}",
                        )
                    }
                }

                HardwareDivider()

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(172.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    AnalogSliderRow(
                        label = "INTENSITY",
                        value = parameters.intensity,
                        range = 0f..1f,
                        onValueChange = { v -> onUpdateParams { it.copy(intensity = v) } },
                        onReset = { onUpdateParams { it.copy(intensity = activePreset.parameters.intensity) } },
                    )
                    when (selectedGroup) {
                        AdjustmentGroup.COLOR -> {
                            AnalogSliderRow("FADE", parameters.fade, 0f..1f,
                                { v -> onUpdateParams { it.copy(fade = v) } },
                                { onUpdateParams { it.copy(fade = activePreset.parameters.fade) } })
                            AnalogSliderRow("CONTRAST", parameters.contrast, -1f..1f,
                                { v -> onUpdateParams { it.copy(contrast = v) } },
                                { onUpdateParams { it.copy(contrast = activePreset.parameters.contrast) } })
                            AnalogSliderRow("SATURATION", parameters.saturation, -1f..1f,
                                { v -> onUpdateParams { it.copy(saturation = v) } },
                                { onUpdateParams { it.copy(saturation = activePreset.parameters.saturation) } })
                            AnalogSliderRow("TEMPERATURE", parameters.temperature, -1f..1f,
                                { v -> onUpdateParams { it.copy(temperature = v) } },
                                { onUpdateParams { it.copy(temperature = activePreset.parameters.temperature) } })
                            AnalogSliderRow("TINT", parameters.tint, -1f..1f,
                                { v -> onUpdateParams { it.copy(tint = v) } },
                                { onUpdateParams { it.copy(tint = activePreset.parameters.tint) } })
                            AnalogSliderRow("AMBER HI", parameters.highlightWarmth, -1f..1f,
                                { v -> onUpdateParams { it.copy(highlightWarmth = v) } },
                                { onUpdateParams { it.copy(highlightWarmth = activePreset.parameters.highlightWarmth) } })
                        }
                        AdjustmentGroup.TEXTURE -> {
                            AnalogSliderRow("GRAIN", parameters.grainAmount, 0f..1f,
                                { v -> onUpdateParams { it.copy(grainAmount = v) } },
                                { onUpdateParams { it.copy(grainAmount = activePreset.parameters.grainAmount) } })
                            AnalogSliderRow("GRAIN SIZE", parameters.grainSize, 0f..1f,
                                { v -> onUpdateParams { it.copy(grainSize = v) } },
                                { onUpdateParams { it.copy(grainSize = activePreset.parameters.grainSize) } })
                            AnalogSliderRow("ANALOG NOISE", parameters.analogNoise, 0f..1f,
                                { v -> onUpdateParams { it.copy(analogNoise = v) } },
                                { onUpdateParams { it.copy(analogNoise = activePreset.parameters.analogNoise) } })
                        }
                        AdjustmentGroup.OPTICS -> {
                            AnalogSliderRow("BLOOM", parameters.bloom, 0f..1f,
                                { v -> onUpdateParams { it.copy(bloom = v) } },
                                { onUpdateParams { it.copy(bloom = activePreset.parameters.bloom) } })
                            AnalogSliderRow("HALATION", parameters.halation, 0f..1f,
                                { v -> onUpdateParams { it.copy(halation = v) } },
                                { onUpdateParams { it.copy(halation = activePreset.parameters.halation) } })
                            AnalogSliderRow("SOFTNESS", parameters.softness, 0f..1f,
                                { v -> onUpdateParams { it.copy(softness = v) } },
                                { onUpdateParams { it.copy(softness = activePreset.parameters.softness) } })
                            AnalogSliderRow("VIGNETTE", parameters.vignette, 0f..1f,
                                { v -> onUpdateParams { it.copy(vignette = v) } },
                                { onUpdateParams { it.copy(vignette = activePreset.parameters.vignette) } })
                            AnalogSliderRow("CHROM ABERR", parameters.chromaticAberration, 0f..1f,
                                { v -> onUpdateParams { it.copy(chromaticAberration = v) } },
                                { onUpdateParams { it.copy(chromaticAberration = activePreset.parameters.chromaticAberration) } })
                        }
                        AdjustmentGroup.TAPE -> {
                            AnalogSliderRow("TAPE DISTORT", parameters.tapeDistortion, 0f..1f,
                                { v -> onUpdateParams { it.copy(tapeDistortion = v) } },
                                { onUpdateParams { it.copy(tapeDistortion = activePreset.parameters.tapeDistortion) } })
                            AnalogSliderRow("FLICKER", parameters.flicker, 0f..1f,
                                { v -> onUpdateParams { it.copy(flicker = v) } },
                                { onUpdateParams { it.copy(flicker = activePreset.parameters.flicker) } })
                            AnalogSliderRow("LIGHT LEAK", parameters.lightLeak, 0f..1f,
                                { v -> onUpdateParams { it.copy(lightLeak = v) } },
                                { onUpdateParams { it.copy(lightLeak = activePreset.parameters.lightLeak) } })

                            Spacer(modifier = Modifier.height(6.dp))
                            Text("DATE STAMP", style = MaterialTheme.typography.labelSmall, color = AftertapeSecondaryText)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(TimestampFormat.entries) { fmt ->
                                    HairlineChip(
                                        label = fmt.label,
                                        selected = parameters.timestampFormat == fmt,
                                        onClick = { onUpdateParams { it.copy(timestampFormat = fmt) } },
                                    )
                                }
                            }
                            if (parameters.timestampFormat != TimestampFormat.NONE) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(TimestampStyle.entries) { style ->
                                        HairlineChip(
                                            label = style.label,
                                            selected = parameters.timestampStyle == style,
                                            onClick = { onUpdateParams { it.copy(timestampStyle = style) } },
                                        )
                                    }
                                }
                            }
                            Text("FRAME BORDER", style = MaterialTheme.typography.labelSmall, color = AftertapeSecondaryText)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(FrameStyle.entries) { frame ->
                                    HairlineChip(
                                        label = frame.label,
                                        selected = parameters.frameStyle == frame,
                                        onClick = { onUpdateParams { it.copy(frameStyle = frame) } },
                                    )
                                }
                            }
                            HairlineChip(
                                label = if (parameters.showRecIndicator) "REC MARK: ON" else "REC MARK: OFF",
                                selected = parameters.showRecIndicator,
                                onClick = { onUpdateParams { it.copy(showRecIndicator = !it.showRecIndicator) } },
                            )
                        }
                        AdjustmentGroup.MOBILE -> {
                            Text("SIMULATED CAMERA QUALITY", style = MaterialTheme.typography.labelSmall, color = AftertapeSecondaryText)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(SimulatedCameraQuality.entries, key = { it.name }) { q ->
                                    HairlineChip(
                                        label = q.shortLabel,
                                        selected = parameters.simulatedQuality == q,
                                        onClick = { onUpdateParams { it.copy(simulatedQuality = q) } },
                                        testTag = "sim_quality_${q.name.lowercase()}",
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            AnalogSliderRow("JPEG BLOCKS", parameters.jpegArtifacts, 0f..1f,
                                { v -> onUpdateParams { it.copy(jpegArtifacts = v) } },
                                { onUpdateParams { it.copy(jpegArtifacts = activePreset.parameters.jpegArtifacts) } })
                            AnalogSliderRow("BANDING", parameters.colorBanding, 0f..1f,
                                { v -> onUpdateParams { it.copy(colorBanding = v) } },
                                { onUpdateParams { it.copy(colorBanding = activePreset.parameters.colorBanding) } })
                            AnalogSliderRow("OVERSHARPEN", parameters.oversharpen, 0f..1f,
                                { v -> onUpdateParams { it.copy(oversharpen = v) } },
                                { onUpdateParams { it.copy(oversharpen = activePreset.parameters.oversharpen) } })
                            AnalogSliderRow("CHROMA BLEED", parameters.chromaBleed, 0f..1f,
                                { v -> onUpdateParams { it.copy(chromaBleed = v) } },
                                { onUpdateParams { it.copy(chromaBleed = activePreset.parameters.chromaBleed) } })
                            AnalogSliderRow("PURPLE FRINGE", parameters.purpleFringing, 0f..1f,
                                { v -> onUpdateParams { it.copy(purpleFringing = v) } },
                                { onUpdateParams { it.copy(purpleFringing = activePreset.parameters.purpleFringing) } })
                            AnalogSliderRow("LOW-LT NOISE", parameters.lowLightNoise, 0f..1f,
                                { v -> onUpdateParams { it.copy(lowLightNoise = v) } },
                                { onUpdateParams { it.copy(lowLightNoise = activePreset.parameters.lowLightNoise) } })

                            Spacer(modifier = Modifier.height(6.dp))
                            Text("SIMULATED VIDEO FPS", style = MaterialTheme.typography.labelSmall, color = AftertapeSecondaryText)
                            val fpsOptions = remember { listOf(0, 10, 15, 20) }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(fpsOptions, key = { it }) { fps ->
                                    HairlineChip(
                                        label = if (fps == 0) "NATIVE" else "$fps FPS",
                                        selected = parameters.simulatedFps == fps,
                                        onClick = { onUpdateParams { it.copy(simulatedFps = fps) } },
                                        testTag = "sim_fps_$fps",
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text("CLASSIC AUDIO MODE", style = MaterialTheme.typography.labelSmall, color = AftertapeSecondaryText)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(ClassicAudioMode.entries, key = { it.name }) { mode ->
                                    HairlineChip(
                                        label = mode.label,
                                        selected = classicAudioMode == mode,
                                        onClick = { onSelectAudioMode(mode) },
                                        testTag = "audio_mode_${mode.name.lowercase()}",
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            containerColor = AftertapeSurfaceRaised,
            title = { Text("Save Custom Film", style = MaterialTheme.typography.titleLarge, color = AftertapePrimaryText) },
            text = {
                OutlinedTextField(
                    value = nameDraft,
                    onValueChange = { nameDraft = it.take(24) },
                    label = { Text("Preset name") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AftertapeAccent,
                        unfocusedBorderColor = AftertapeBorder,
                        focusedTextColor = AftertapePrimaryText,
                        unfocusedTextColor = AftertapePrimaryText,
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onSaveCustomPreset(nameDraft.ifBlank { "CUSTOM FILM" })
                    showSaveDialog = false
                }) {
                    Text("SAVE", color = AftertapeAccent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) {
                    Text("CANCEL", color = AftertapeSecondaryText)
                }
            },
        )
    }

    if (showRenameDialog) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            containerColor = AftertapeSurfaceRaised,
            title = { Text("Rename Preset", style = MaterialTheme.typography.titleLarge, color = AftertapePrimaryText) },
            text = {
                OutlinedTextField(
                    value = nameDraft,
                    onValueChange = { nameDraft = it.take(24) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AftertapeAccent,
                        unfocusedBorderColor = AftertapeBorder,
                        focusedTextColor = AftertapePrimaryText,
                        unfocusedTextColor = AftertapePrimaryText,
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onRenameCustomPreset(activePreset.id, nameDraft)
                    showRenameDialog = false
                }) {
                    Text("RENAME", color = AftertapeAccent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text("CANCEL", color = AftertapeSecondaryText)
                }
            },
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = AftertapeSurfaceRaised,
            title = { Text("Delete Preset?", style = MaterialTheme.typography.titleLarge, color = AftertapePrimaryText) },
            text = { Text("Remove ${activePreset.name} from your saved film recipes?", color = AftertapeSecondaryText) },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteCustomPreset(activePreset.id)
                    showDeleteConfirm = false
                }) {
                    Text("DELETE", color = AftertapeRecordingRed)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("CANCEL", color = AftertapeSecondaryText)
                }
            },
        )
    }
}

@Composable
fun AnalogSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onReset: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = AftertapeSecondaryText,
            maxLines = 1,
            modifier = Modifier
                .width(92.dp)
                .clickable(onClick = onReset),
        )
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = AftertapeAccent,
                activeTrackColor = AftertapeAccent,
                inactiveTrackColor = AftertapeBorder,
            ),
            modifier = Modifier.weight(1f),
        )
        val displayVal = remember(value, range.start) {
            if (range.start < 0f) {
                String.format(Locale.US, "%+.0f", value * 100f)
            } else {
                String.format(Locale.US, "%.0f", value * 100f)
            }
        }
        Text(
            text = displayVal,
            style = MaterialTheme.typography.labelSmall,
            color = AftertapePrimaryText,
            modifier = Modifier.width(34.dp),
        )
    }
}
