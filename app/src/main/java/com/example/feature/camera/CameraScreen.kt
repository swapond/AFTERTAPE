package com.example.feature.camera

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.Compare
import androidx.compose.material.icons.outlined.Exposure
import androidx.compose.material.icons.outlined.FlashAuto
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.FlashlightOn
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.core.designsystem.HardwareIconButton
import com.example.core.designsystem.TechnicalBadge
import com.example.core.model.CaptureMode
import com.example.core.model.CaptureState
import com.example.core.model.FlashMode
import com.example.core.model.GridMode
import com.example.core.model.TimerMode
import com.example.core.util.DateFormatter
import com.example.ui.theme.AftertapeAccent
import com.example.ui.theme.AftertapeBackground
import com.example.ui.theme.AftertapeBlack
import com.example.ui.theme.AftertapeBorder
import com.example.ui.theme.AftertapePrimaryText
import com.example.ui.theme.AftertapeRecordingRed
import com.example.ui.theme.AftertapeSecondaryText
import com.example.ui.theme.AftertapeSurface
import com.example.ui.theme.AftertapeSurfaceRaised
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun CameraScreen(
    viewModel: CameraViewModel,
    onOpenArchive: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var cameraPermissionDeniedOnce by remember { mutableStateOf(false) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
        if (!granted) cameraPermissionDeniedOnce = true
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasAudioPermission = granted
        viewModel.onVideoShutterPressed(audioPermissionGranted = granted)
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    hasCameraPermission = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.CAMERA,
                    ) == PackageManager.PERMISSION_GRANTED
                    hasAudioPermission = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECORD_AUDIO,
                    ) == PackageManager.PERMISSION_GRANTED
                }
                Lifecycle.Event.ON_PAUSE -> viewModel.onAppPaused()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    val effectiveVideoQuality = if (state.captureMode == CaptureMode.VIDEO) state.videoQuality else null
    LaunchedEffect(
        hasCameraPermission,
        state.settingsLoaded,
        state.captureMode,
        state.isFrontCamera,
        state.aspectRatio,
        effectiveVideoQuality,
    ) {
        if (hasCameraPermission && state.settingsLoaded) {
            viewModel.bindCamera(lifecycleOwner, previewView)
        }
    }

    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    var showShutterFlash by remember { mutableStateOf(false) }
    var showExposureSlider by remember { mutableStateOf(false) }

    LaunchedEffect(focusPoint) {
        if (focusPoint != null) {
            delay(1400L)
            focusPoint = null
        }
    }

    LaunchedEffect(state.shutterPulseToken) {
        if (state.shutterPulseToken > 0) {
            showShutterFlash = true
            delay(90L)
            showShutterFlash = false
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AftertapeBackground)
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars),
    ) {
        // 1. TOP CONTROL BAR (mode-relevant controls only)
        TopCameraBar(
            state = state,
            onCycleFlash = viewModel::cycleFlashMode,
            onCycleAspectRatio = viewModel::cycleAspectRatio,
            onCycleOutputQuality = viewModel::cycleOutputQuality,
            onCycleQuality = viewModel::cycleVideoQuality,
            onCycleGrid = viewModel::cycleGridMode,
            onCycleTimer = viewModel::cycleTimerMode,
            onOpenSettings = onOpenSettings,
        )

        // 2. LIVE VIEWFINDER HERO
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(AftertapeBlack),
        ) {
            if (!hasCameraPermission) {
                PermissionRecoveryPanel(
                    permanentlyDenied = cameraPermissionDeniedOnce,
                    onRequest = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                    onOpenAppSettings = {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                data = Uri.fromParts("package", context.packageName, null)
                            },
                        )
                    },
                )
            } else {
                val frameRatio = state.aspectRatio.portraitWidthOverHeight()
                Box(
                    modifier = Modifier
                        .aspectRatio(frameRatio, matchHeightConstraintsFirst = true)
                        .clip(RoundedCornerShape(2.dp))
                        .border(1.dp, AftertapeBorder.copy(alpha = 0.65f), RoundedCornerShape(2.dp))
                        .pointerInput(Unit) {
                            detectTransformGestures { _, _, zoom, _ ->
                                if (zoom != 1f) {
                                    viewModel.setZoomRatio(state.zoomRatio * zoom)
                                }
                            }
                        }
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onTap = { offset ->
                                    focusPoint = offset
                                    viewModel.focusAt(previewView, offset.x, offset.y)
                                },
                            )
                        },
                ) {
                    AndroidView(
                        factory = { previewView },
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("camera_preview_surface"),
                    )

                    ViewfinderGuideOverlay(
                        gridMode = state.gridMode,
                        params = state.parameters,
                        focusPoint = focusPoint,
                        isRecording = state.isRecordingActive,
                        showShutterFlash = showShutterFlash,
                        reducedAnimations = state.qualityTier.reducedAnimations,
                    )

                    // Countdown overlay
                    val cs = state.captureState
                    if (cs is CaptureState.CountingDown) {
                        Text(
                            text = cs.secondsRemaining.toString(),
                            style = MaterialTheme.typography.displaySmall.copy(
                                fontSize = MaterialTheme.typography.displaySmall.fontSize * 2.4f,
                            ),
                            color = AftertapePrimaryText,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }

                    // Active recording timer badge (isolated composable to narrow recomposition scope)
                    RecordingTimerBadge(
                        captureState = cs,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 12.dp),
                    )

                    // Critical thermal warning banner (only shown on real critical thermal emergency)
                    state.thermalCriticalWarning?.let { warning ->
                        Surface(
                            color = AftertapeSurfaceRaised.copy(alpha = 0.95f),
                            border = BorderStroke(1.dp, AftertapeRecordingRed),
                            shape = RoundedCornerShape(4.dp),
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 52.dp, start = 16.dp, end = 16.dp)
                                .clickable { viewModel.dismissThermalWarning() }
                                .testTag("thermal_warning_banner"),
                        ) {
                            Text(
                                text = warning,
                                style = MaterialTheme.typography.bodySmall,
                                color = AftertapePrimaryText,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }

                    // Status toast pill inside viewfinder
                    StatusBannerOverlay(
                        message = state.statusBanner,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = if (state.thermalCriticalWarning != null) 108.dp else 48.dp),
                    )

                    // Bottom viewfinder bar: Lens zoom chips + Compare Original + EV toggle
                    val compareOriginalCd = stringResource(R.string.cd_compare_original)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    ) {
                        // Press-and-hold Compare Original control
                        Surface(
                            color = if (state.isComparingOriginal) AftertapeAccent else Color.Black.copy(alpha = 0.55f),
                            border = BorderStroke(1.dp, if (state.isComparingOriginal) AftertapeAccent else AftertapeBorder),
                            shape = RoundedCornerShape(4.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .semantics { contentDescription = compareOriginalCd }
                                .testTag("compare_original_button")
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
                                    contentDescription = null,
                                    tint = if (state.isComparingOriginal) AftertapeBackground else AftertapePrimaryText,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (state.isComparingOriginal) "ORIG" else "CMP",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (state.isComparingOriginal) AftertapeBackground else AftertapePrimaryText,
                                )
                            }
                        }

                        // Hardware zoom ratio pill
                        if (state.capabilities.maxZoom > 1.2f) {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                listOf(1f, 2f).filter { it <= state.capabilities.maxZoom }.forEach { z ->
                                    val selected = kotlin.math.abs(state.zoomRatio - z) < 0.2f
                                    TechnicalBadge(
                                        text = String.format(Locale.US, "%.0f×", z),
                                        accent = selected,
                                        onClick = { viewModel.setZoomRatio(z) },
                                        testTag = "zoom_${z.toInt()}x",
                                    )
                                }
                            }
                        }

                        if (state.capabilities.maxExposureIndex > state.capabilities.minExposureIndex) {
                            HardwareIconButton(
                                icon = Icons.Outlined.Exposure,
                                contentDescription = "Exposure compensation",
                                onClick = { showExposureSlider = !showExposureSlider },
                                active = showExposureSlider || state.exposureIndex != 0,
                                testTag = "exposure_button",
                            )
                        }
                    }

                    // Exposure compensation compact overlay
                    androidx.compose.animation.AnimatedVisibility(
                        visible = showExposureSlider,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 56.dp, start = 20.dp, end = 20.dp),
                    ) {
                        Surface(
                            color = AftertapeSurface.copy(alpha = 0.92f),
                            border = BorderStroke(1.dp, AftertapeBorder),
                            shape = RoundedCornerShape(4.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                            ) {
                                val ev = state.exposureIndex * state.capabilities.exposureStepEv
                                Text(
                                    text = String.format(Locale.US, "EV %+.1f", ev),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AftertapeAccent,
                                    modifier = Modifier.width(58.dp),
                                )
                                Slider(
                                    value = state.exposureIndex.toFloat(),
                                    onValueChange = { viewModel.setExposureIndex(it.toInt()) },
                                    valueRange = state.capabilities.minExposureIndex.toFloat()..state.capabilities.maxExposureIndex.toFloat(),
                                    colors = SliderDefaults.colors(
                                        thumbColor = AftertapeAccent,
                                        activeTrackColor = AftertapeAccent,
                                        inactiveTrackColor = AftertapeBorder,
                                    ),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. EXPANDABLE ANALOG ADJUSTMENT PANEL
        AnalogAdjustmentSheet(
            visible = state.isAdjustmentsOpen,
            activePreset = state.activePreset,
            parameters = state.parameters,
            selectedGroup = state.selectedAdjustmentGroup,
            isModified = state.isPresetModified,
            onSelectGroup = viewModel::selectAdjustmentGroup,
            onUpdateParams = viewModel::updateParameters,
            onResetPreset = viewModel::resetActivePreset,
            onSaveCustomPreset = viewModel::saveCustomPreset,
            onRenameCustomPreset = viewModel::renameCustomPreset,
            onDeleteCustomPreset = viewModel::deleteCustomPreset,
            classicAudioMode = state.classicAudioMode,
            onSelectAudioMode = viewModel::setClassicAudioMode,
        )

        // 4. ACTIVE PRESET IDENTIFIER + TUNE TOGGLE + FILM STRIP
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(AftertapeBackground)
                .padding(top = 6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = state.activePreset.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = AftertapePrimaryText,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = state.activePreset.code,
                        style = MaterialTheme.typography.labelSmall,
                        color = AftertapeAccent,
                    )
                    if (state.isPresetModified) {
                        Text(
                            text = " · EDITED",
                            style = MaterialTheme.typography.labelSmall,
                            color = AftertapeSecondaryText,
                        )
                    }
                }
                HardwareIconButton(
                    icon = Icons.Outlined.Tune,
                    contentDescription = stringResource(R.string.cd_toggle_adjustments),
                    onClick = viewModel::toggleAdjustmentsPanel,
                    active = state.isAdjustmentsOpen,
                    testTag = "toggle_adjustments_button",
                )
            }

            FilmPresetStrip(
                presets = state.presets,
                activePresetId = state.activePreset.id,
                onSelectPreset = viewModel::selectPreset,
            )
        }

        // 5. MODE SELECTOR + BOTTOM SHUTTER CONTROL AREA
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .background(AftertapeBackground)
                .padding(top = 4.dp, bottom = 14.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CaptureMode.entries.forEach { mode ->
                    val selected = state.captureMode == mode
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("mode_${mode.name.lowercase()}")
                            .clickable(
                                enabled = !state.isRecordingActive,
                                interactionSource = remember { MutableInteractionSource() },
                                indication = ripple(color = AftertapeAccent),
                                role = Role.Tab,
                                onClick = { viewModel.setCaptureMode(mode) },
                            )
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = when {
                                    selected && mode == CaptureMode.VIDEO -> AftertapeRecordingRed
                                    selected -> AftertapeAccent
                                    else -> AftertapeSecondaryText
                                },
                            )
                            if (selected) {
                                Spacer(modifier = Modifier.height(3.dp))
                                Box(
                                    modifier = Modifier
                                        .size(width = 18.dp, height = 1.5.dp)
                                        .background(if (mode == CaptureMode.VIDEO) AftertapeRecordingRed else AftertapeAccent),
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .padding(horizontal = 24.dp),
            ) {
                // Gallery / Archive thumbnail
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(52.dp)
                        .testTag("open_archive_button")
                        .clip(RoundedCornerShape(4.dp))
                        .border(1.dp, AftertapeBorder, RoundedCornerShape(4.dp))
                        .background(AftertapeSurface)
                        .clickable(
                            enabled = !state.isRecordingActive,
                            role = Role.Button,
                            onClick = onOpenArchive,
                        ),
                ) {
                    if (state.latestMediaUri != null) {
                        AsyncImage(
                            model = state.latestMediaUri,
                            contentDescription = stringResource(R.string.cd_open_archive),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (state.latestMediaIsVideo) {
                            Icon(
                                imageVector = Icons.Outlined.Videocam,
                                contentDescription = null,
                                tint = AftertapePrimaryText,
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(3.dp)
                                    .size(14.dp),
                            )
                        }
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.PhotoLibrary,
                            contentDescription = stringResource(R.string.cd_open_archive),
                            tint = AftertapeSecondaryText,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }

                // Main tactile shutter / record control
                ShutterButton(
                    captureMode = state.captureMode,
                    isRecording = state.isRecordingActive,
                    enabled = hasCameraPermission && state.captureState !is CaptureState.Finalizing,
                    onClick = {
                        if (state.captureMode == CaptureMode.PHOTO) {
                            viewModel.onPhotoShutterPressed()
                        } else if (!state.isRecordingActive && state.audioEnabled && !hasAudioPermission) {
                            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        } else {
                            viewModel.onVideoShutterPressed(audioPermissionGranted = hasAudioPermission)
                        }
                    },
                )

                // Right control: Pause/Resume during active recording, else Camera Switch
                if (state.isRecordingActive) {
                    val isPaused = state.captureState is CaptureState.RecordingPaused
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(52.dp)
                            .testTag("pause_resume_button")
                            .clip(CircleShape)
                            .border(1.dp, AftertapeAccent, CircleShape)
                            .background(AftertapeSurfaceRaised)
                            .clickable(role = Role.Button, onClick = viewModel::togglePauseResumeRecording),
                    ) {
                        Icon(
                            imageVector = if (isPaused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                            contentDescription = stringResource(if (isPaused) R.string.cd_record_resume else R.string.cd_record_pause),
                            tint = AftertapePrimaryText,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                } else {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(52.dp)
                            .testTag("switch_camera_button")
                            .clip(CircleShape)
                            .border(1.dp, AftertapeBorder, CircleShape)
                            .background(AftertapeSurface)
                            .clickable(
                                enabled = state.capabilities.hasFrontCamera && state.capabilities.hasBackCamera,
                                role = Role.Button,
                                onClick = viewModel::switchCamera,
                            ),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Cameraswitch,
                            contentDescription = stringResource(R.string.cd_switch_camera),
                            tint = AftertapePrimaryText,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RecordingTimerBadge(
    captureState: CaptureState,
    modifier: Modifier = Modifier,
) {
    if (captureState !is CaptureState.Recording && captureState !is CaptureState.RecordingPaused) return
    val elapsed = if (captureState is CaptureState.Recording) captureState.elapsedMs else (captureState as CaptureState.RecordingPaused).elapsedMs
    val paused = captureState is CaptureState.RecordingPaused
    val formatted = remember(elapsed / 1000L, paused) {
        "${if (paused) "PAUSED " else ""}${DateFormatter.formatDuration(elapsed)}"
    }
    Surface(
        color = Color.Black.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, if (paused) AftertapeAccent else AftertapeRecordingRed),
        shape = RoundedCornerShape(4.dp),
        modifier = modifier.testTag("recording_timer"),
    ) {
        Text(
            text = formatted,
            style = MaterialTheme.typography.labelLarge,
            color = if (paused) AftertapeAccent else AftertapePrimaryText,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun StatusBannerOverlay(
    message: String?,
    modifier: Modifier = Modifier,
) {
    androidx.compose.animation.AnimatedVisibility(
        visible = message != null,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier,
    ) {
        Surface(
            color = AftertapeSurface.copy(alpha = 0.92f),
            border = BorderStroke(1.dp, AftertapeBorder),
            shape = RoundedCornerShape(4.dp),
        ) {
            Text(
                text = message.orEmpty(),
                style = MaterialTheme.typography.labelMedium,
                color = AftertapePrimaryText,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun TopCameraBar(
    state: CameraUiState,
    onCycleFlash: () -> Unit,
    onCycleAspectRatio: () -> Unit,
    onCycleOutputQuality: () -> Unit,
    onCycleQuality: () -> Unit,
    onCycleGrid: () -> Unit,
    onCycleTimer: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val flashIcon = when (state.flashMode) {
                FlashMode.OFF -> Icons.Outlined.FlashOff
                FlashMode.AUTO -> Icons.Outlined.FlashAuto
                FlashMode.ON -> Icons.Outlined.FlashOn
                FlashMode.TORCH -> Icons.Outlined.FlashlightOn
            }
            HardwareIconButton(
                icon = flashIcon,
                contentDescription = stringResource(R.string.cd_flash_mode),
                onClick = onCycleFlash,
                active = state.flashMode != FlashMode.OFF,
                enabled = state.capabilities.hasFlash,
                testTag = "flash_button",
            )
            HardwareIconButton(
                icon = Icons.Outlined.GridOn,
                contentDescription = "Grid overlay ${state.gridMode.label}",
                onClick = onCycleGrid,
                active = state.gridMode != GridMode.OFF,
                testTag = "grid_button",
            )
            if (state.captureMode == CaptureMode.PHOTO) {
                HardwareIconButton(
                    icon = Icons.Outlined.Timer,
                    contentDescription = "Self timer ${state.timerMode.label}",
                    onClick = onCycleTimer,
                    active = state.timerMode != TimerMode.OFF,
                    testTag = "timer_button",
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!state.isRecordingActive) {
                TechnicalBadge(
                    text = state.aspectRatio.label,
                    accent = false,
                    onClick = onCycleAspectRatio,
                    testTag = "aspect_ratio_button",
                    contentDesc = stringResource(R.string.cd_aspect_ratio),
                )
                Spacer(modifier = Modifier.width(2.dp))
                TechnicalBadge(
                    text = state.outputQuality.shortLabel,
                    accent = state.outputQuality == com.example.core.model.OutputQualityOption.SD ||
                        state.outputQuality == com.example.core.model.OutputQualityOption.RETRO_NATIVE,
                    onClick = onCycleOutputQuality,
                    testTag = "output_quality_button",
                    contentDesc = "Output resolution ${state.outputQuality.label}",
                )
                if (state.captureMode == CaptureMode.VIDEO && state.videoQuality == com.example.core.model.VideoQualityTier.UHD_4K) {
                    Spacer(modifier = Modifier.width(2.dp))
                    TechnicalBadge(
                        text = "${state.videoQuality.label} 30",
                        accent = true,
                        onClick = onCycleQuality,
                        testTag = "video_quality_button",
                    )
                }
            }
            HardwareIconButton(
                icon = Icons.Outlined.Settings,
                contentDescription = stringResource(R.string.cd_open_settings),
                onClick = onOpenSettings,
                enabled = !state.isRecordingActive,
                testTag = "open_settings_button",
            )
        }
    }
}

@Composable
private fun PermissionRecoveryPanel(
    permanentlyDenied: Boolean,
    onRequest: () -> Unit,
    onOpenAppSettings: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 360.dp)
            .padding(32.dp),
    ) {
        Text(
            text = stringResource(R.string.camera_permission_title),
            style = MaterialTheme.typography.titleLarge,
            color = AftertapePrimaryText,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.camera_permission_message),
            style = MaterialTheme.typography.bodyMedium,
            color = AftertapeSecondaryText,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(24.dp))
        Button(
            onClick = onRequest,
            colors = ButtonDefaults.buttonColors(
                containerColor = AftertapeAccent,
                contentColor = AftertapeBackground,
            ),
            shape = RoundedCornerShape(4.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("grant_camera_permission_button"),
        ) {
            Text(stringResource(R.string.camera_permission_action), style = MaterialTheme.typography.labelLarge)
        }
        if (permanentlyDenied) {
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
                onClick = onOpenAppSettings,
                border = BorderStroke(1.dp, AftertapeBorder),
                shape = RoundedCornerShape(4.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Text(stringResource(R.string.camera_open_settings), color = AftertapePrimaryText)
            }
        }
    }
}
