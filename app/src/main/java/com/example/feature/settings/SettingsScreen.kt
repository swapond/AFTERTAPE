package com.example.feature.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.core.designsystem.HairlineChip
import com.example.core.designsystem.HardwareDivider
import com.example.core.designsystem.HardwareIconButton
import com.example.core.model.CameraAspectRatio
import com.example.core.model.ClassicAudioMode
import com.example.core.model.ExportQualityOption
import com.example.core.model.FrameStyle
import com.example.core.model.GridMode
import com.example.core.model.OutputQualityOption
import com.example.core.model.PerformanceProfile
import com.example.core.model.SimulatedCameraQuality
import com.example.core.model.TimerMode
import com.example.core.model.TimestampFormat
import com.example.core.model.TimestampStyle
import com.example.core.model.VideoQualityTier
import com.example.ui.theme.AftertapeAccent
import com.example.ui.theme.AftertapeBackground
import com.example.ui.theme.AftertapeBorder
import com.example.ui.theme.AftertapePrimaryText
import com.example.ui.theme.AftertapeSecondaryText
import com.example.ui.theme.AftertapeSurface
import com.example.ui.theme.AftertapeSurfaceRaised

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val s = state.settings
    var showLicensesDialog by remember { mutableStateOf(false) }

    BackHandler(onBack = onBack)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AftertapeBackground)
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            HardwareIconButton(
                icon = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = stringResource(R.string.cd_back),
                onClick = onBack,
                testTag = "settings_back_button",
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.displaySmall,
                color = AftertapePrimaryText,
            )
        }
        HardwareDivider()

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 640.dp)
                .align(Alignment.CenterHorizontally)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // Status notice
            state.statusMessage?.let { msg ->
                Surface(
                    color = AftertapeSurfaceRaised,
                    border = BorderStroke(1.dp, AftertapeAccent),
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.clearStatusMessage() },
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelMedium,
                        color = AftertapeAccent,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            // CAPTURE GROUP
            SettingsGroup(title = "CAPTURE") {
                ChipSettingRow(
                    label = "DEFAULT PHOTO RATIO",
                    items = CameraAspectRatio.entries,
                    selected = s.defaultPhotoRatio,
                    labelOf = { it.label },
                    onSelect = viewModel::setDefaultRatio,
                )
                ChipSettingRow(
                    label = "VIDEO QUALITY",
                    items = VideoQualityTier.entries,
                    selected = s.preferredVideoQuality,
                    labelOf = { it.label },
                    onSelect = viewModel::setPreferredVideoQuality,
                )
                ToggleSettingRow(
                    label = "Audio Recording",
                    subtitle = "Record microphone audio when permission is granted.",
                    checked = s.audioRecordingEnabled,
                    onCheckedChange = viewModel::setAudioRecording,
                    testTag = "setting_audio_toggle",
                )
                ChipSettingRow(
                    label = "CLASSIC AUDIO MODE",
                    items = ClassicAudioMode.entries,
                    selected = s.classicAudioMode,
                    labelOf = { it.label },
                    onSelect = viewModel::setClassicAudioMode,
                )
                ChipSettingRow(
                    label = "GRID OVERLAY",
                    items = GridMode.entries,
                    selected = s.gridMode,
                    labelOf = { it.label },
                    onSelect = viewModel::setGridMode,
                )
                ChipSettingRow(
                    label = "SELF-TIMER",
                    items = TimerMode.entries,
                    selected = s.timerMode,
                    labelOf = { it.label },
                    onSelect = viewModel::setTimerMode,
                )
            }

            // PERFORMANCE GROUP
            SettingsGroup(title = "PERFORMANCE") {
                ChipSettingRow(
                    label = "ADAPTIVE PROFILE",
                    items = PerformanceProfile.entries,
                    selected = s.performanceProfile,
                    labelOf = { it.label },
                    onSelect = viewModel::setPerformanceProfile,
                )
                Text(
                    text = s.performanceProfile.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = AftertapeSecondaryText,
                )
                Surface(
                    color = AftertapeSurfaceRaised,
                    border = BorderStroke(1.dp, AftertapeBorder),
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "RUNTIME: ${state.performanceStatus}",
                        style = MaterialTheme.typography.labelSmall,
                        color = AftertapeAccent,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }

            // APPEARANCE GROUP
            SettingsGroup(title = "APPEARANCE") {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    Text("DEFAULT FILM", style = MaterialTheme.typography.labelSmall, color = AftertapeSecondaryText)
                    Spacer(modifier = Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(state.presets, key = { it.id }) { preset ->
                            HairlineChip(
                                label = preset.name,
                                selected = s.defaultPresetId == preset.id,
                                onClick = { viewModel.setDefaultPreset(preset.id) },
                            )
                        }
                    }
                }
                ChipSettingRow(
                    label = "DATE STAMP (DEFAULT OFF)",
                    items = TimestampFormat.entries,
                    selected = s.defaultTimestampFormat,
                    labelOf = { it.label },
                    onSelect = viewModel::setTimestampFormat,
                )
                ChipSettingRow(
                    label = "TIMESTAMP STYLE",
                    items = TimestampStyle.entries,
                    selected = s.defaultTimestampStyle,
                    labelOf = { it.label },
                    onSelect = viewModel::setTimestampStyle,
                )
                ChipSettingRow(
                    label = "FRAME BORDER",
                    items = FrameStyle.entries,
                    selected = s.defaultFrameStyle,
                    labelOf = { it.label },
                    onSelect = viewModel::setFrameStyle,
                )
                ToggleSettingRow(
                    label = "Haptic Feedback",
                    subtitle = "Subtle tactile ticks on shutter, zoom, and preset changes.",
                    checked = s.hapticFeedbackEnabled,
                    onCheckedChange = viewModel::setHaptics,
                    testTag = "setting_haptics_toggle",
                )
                ToggleSettingRow(
                    label = "Capture Sound",
                    subtitle = "Hardware shutter and recording cue sounds.",
                    checked = s.captureSoundEnabled,
                    onCheckedChange = viewModel::setCaptureSound,
                    testTag = "setting_sound_toggle",
                )
            }

            // STORAGE GROUP
            SettingsGroup(title = "STORAGE") {
                ToggleSettingRow(
                    label = "Keep Original Media",
                    subtitle = "Save an unfiltered copy in private storage for clean re-editing. Uses extra space.",
                    checked = s.keepOriginalMedia,
                    onCheckedChange = viewModel::setKeepOriginal,
                    testTag = "setting_keep_original_toggle",
                )
                ChipSettingRow(
                    label = "DEFAULT SIMULATED CAMERA",
                    items = SimulatedCameraQuality.entries,
                    selected = s.defaultSimulatedQuality,
                    labelOf = { it.shortLabel },
                    onSelect = viewModel::setDefaultSimulatedQuality,
                )
                ChipSettingRow(
                    label = "OUTPUT RESOLUTION (DECOUPLED)",
                    items = OutputQualityOption.entries,
                    selected = s.outputQuality,
                    labelOf = { it.label },
                    onSelect = viewModel::setOutputQuality,
                )
                ChipSettingRow(
                    label = "JPEG COMPRESSION QUALITY",
                    items = ExportQualityOption.entries,
                    selected = s.exportQuality,
                    labelOf = { it.label },
                    onSelect = viewModel::setExportQuality,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.clearTemporaryFiles() }
                        .padding(vertical = 10.dp)
                        .testTag("clear_cache_button"),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Clear Temporary Files", style = MaterialTheme.typography.titleMedium, color = AftertapePrimaryText)
                        Text(
                            "Remove temporary video export buffers and caches.",
                            style = MaterialTheme.typography.bodySmall,
                            color = AftertapeSecondaryText,
                        )
                    }
                    Text("CLEAR", style = MaterialTheme.typography.labelLarge, color = AftertapeAccent)
                }
            }

            // ABOUT GROUP
            SettingsGroup(title = "ABOUT") {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                ) {
                    Text("AFTERTAPE", style = MaterialTheme.typography.titleMedium, color = AftertapePrimaryText)
                    Text(
                        "v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.labelMedium,
                        color = AftertapeSecondaryText,
                    )
                }
                Text(
                    text = stringResource(R.string.app_tagline),
                    style = MaterialTheme.typography.bodySmall,
                    color = AftertapeAccent,
                )
                Text(
                    text = stringResource(R.string.settings_privacy_summary),
                    style = MaterialTheme.typography.bodySmall,
                    color = AftertapeSecondaryText,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showLicensesDialog = true }
                        .padding(vertical = 8.dp),
                ) {
                    Text("Open-Source Licenses", style = MaterialTheme.typography.bodyMedium, color = AftertapePrimaryText)
                    Text("VIEW", style = MaterialTheme.typography.labelMedium, color = AftertapeAccent)
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showLicensesDialog) {
        AlertDialog(
            onDismissRequest = { showLicensesDialog = false },
            containerColor = AftertapeSurfaceRaised,
            title = { Text("Open-Source Licenses", style = MaterialTheme.typography.titleLarge, color = AftertapePrimaryText) },
            text = {
                Text(
                    "AFTERTAPE uses AndroidX Jetpack Compose, CameraX, Media3 (ExoPlayer & Transformer), Room, DataStore, Navigation Compose, and Coil under the Apache 2.0 License.\n\nBundled fonts: Inter, Oswald, and JetBrains Mono (SIL Open Font License 1.1).",
                    style = MaterialTheme.typography.bodySmall,
                    color = AftertapeSecondaryText,
                )
            },
            confirmButton = {
                TextButton(onClick = { showLicensesDialog = false }) {
                    Text("CLOSE", color = AftertapeAccent)
                }
            },
        )
    }
}

@Composable
private fun SettingsGroup(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = AftertapeAccent,
            modifier = Modifier.padding(start = 2.dp),
        )
        Surface(
            color = AftertapeSurface,
            border = BorderStroke(1.dp, AftertapeBorder),
            shape = RoundedCornerShape(4.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                content()
            }
        }
    }
}

@Composable
private fun ToggleSettingRow(
    label: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label, style = MaterialTheme.typography.titleMedium, color = AftertapePrimaryText)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = AftertapeSecondaryText)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = AftertapeBackground,
                checkedTrackColor = AftertapeAccent,
                uncheckedThumbColor = AftertapeSecondaryText,
                uncheckedTrackColor = AftertapeSurfaceRaised,
                uncheckedBorderColor = AftertapeBorder,
            ),
            modifier = Modifier.testTag(testTag),
        )
    }
}

@Composable
private fun <T> ChipSettingRow(
    label: String,
    items: List<T>,
    selected: T,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit,
) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = AftertapeSecondaryText)
        Spacer(modifier = Modifier.height(6.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(items) { item ->
                HairlineChip(
                    label = labelOf(item),
                    selected = item == selected,
                    onClick = { onSelect(item) },
                )
            }
        }
    }
}
