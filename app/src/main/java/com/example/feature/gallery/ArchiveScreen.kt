package com.example.feature.gallery

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.core.designsystem.HairlineChip
import com.example.core.designsystem.HardwareDivider
import com.example.core.designsystem.HardwareIconButton
import com.example.core.model.ArchiveFilter
import com.example.core.model.MediaItemRecord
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

@Composable
fun ArchiveScreen(
    viewModel: ArchiveViewModel,
    onBack: () -> Unit,
    onEditMedia: (uri: Uri, isVideo: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var pendingDelete by remember { mutableStateOf<MediaItemRecord?>(null) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            onEditMedia(uri, viewModel.isPickedVideo(uri))
        }
    }

    LaunchedEffect(Unit) { viewModel.refresh() }

    BackHandler {
        if (state.selectedItem != null) {
            viewModel.closeDetail()
        } else {
            onBack()
        }
    }

    val selected = state.selectedItem
    if (selected != null) {
        ArchiveDetailView(
            item = selected,
            onBack = viewModel::closeDetail,
            onFavorite = { viewModel.toggleFavorite(selected) },
            onEdit = { onEditMedia(selected.uri, selected.isVideo) },
            onShare = {
                runCatching {
                    context.startActivity(android.content.Intent.createChooser(viewModel.createShareIntent(selected), "Share"))
                }
            },
            onDelete = { pendingDelete = selected },
        )
    } else {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(AftertapeBackground)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HardwareIconButton(
                        icon = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        onClick = onBack,
                        testTag = "archive_back_button",
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.archive_title),
                        style = MaterialTheme.typography.displaySmall,
                        color = AftertapePrimaryText,
                    )
                }
                HardwareIconButton(
                    icon = Icons.Outlined.AddPhotoAlternate,
                    contentDescription = stringResource(R.string.cd_import_media),
                    onClick = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
                        )
                    },
                    testTag = "archive_import_button",
                )
            }

            // Filter bar
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                items(ArchiveFilter.entries) { filter ->
                    HairlineChip(
                        label = filter.label,
                        selected = state.filter == filter,
                        onClick = { viewModel.selectFilter(filter) },
                        testTag = "archive_filter_${filter.name.lowercase()}",
                    )
                }
            }

            HardwareDivider(modifier = Modifier.padding(top = 4.dp))

            if (state.items.isEmpty()) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PhotoLibrary,
                        contentDescription = null,
                        tint = AftertapeSecondaryText.copy(alpha = 0.6f),
                        modifier = Modifier.size(44.dp),
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = stringResource(R.string.archive_empty_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = AftertapePrimaryText,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.archive_empty_message),
                        style = MaterialTheme.typography.bodyMedium,
                        color = AftertapeSecondaryText,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                    Button(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
                            )
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AftertapeSurfaceRaised,
                            contentColor = AftertapePrimaryText,
                        ),
                        border = BorderStroke(1.dp, AftertapeBorder),
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("empty_import_button"),
                    ) {
                        Text("IMPORT MEDIA", style = MaterialTheme.typography.labelLarge)
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 112.dp),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    state.groupedByDate.forEach { (header, groupItems) ->
                        item(span = { GridItemSpan(maxLineSpan) }, key = "header_$header") {
                            Text(
                                text = header,
                                style = MaterialTheme.typography.labelSmall,
                                color = AftertapeSecondaryText,
                                modifier = Modifier.padding(top = 12.dp, bottom = 6.dp, start = 2.dp),
                            )
                        }
                        items(groupItems, key = { it.id }) { media ->
                            ArchiveThumbnailCell(
                                item = media,
                                onClick = { viewModel.openDetail(media) },
                            )
                        }
                    }
                }
            }
        }
    }

    if (pendingDelete != null) {
        val target = pendingDelete!!
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = AftertapeSurfaceRaised,
            title = { Text("Delete Media?", style = MaterialTheme.typography.titleLarge, color = AftertapePrimaryText) },
            text = {
                Text(
                    "Permanently delete ${target.displayName} from your device?",
                    color = AftertapeSecondaryText,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteMedia(target)
                    pendingDelete = null
                }) {
                    Text("DELETE", color = AftertapeRecordingRed)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("CANCEL", color = AftertapeSecondaryText)
                }
            },
        )
    }
}

@Composable
private fun ArchiveThumbnailCell(
    item: MediaItemRecord,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .background(AftertapeSurface)
            .border(1.dp, AftertapeBorder.copy(alpha = 0.5f))
            .clickable(onClick = onClick)
            .testTag("archive_item_${item.id}"),
    ) {
        val context = LocalContext.current
        val thumbnailRequest = remember(item.uri) {
            ImageRequest.Builder(context)
                .data(item.uri)
                .size(256)
                .crossfade(false)
                .build()
        }
        AsyncImage(
            model = thumbnailRequest,
            contentDescription = item.displayName,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        if (item.isVideo) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(2.dp))
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.PlayArrow,
                    contentDescription = null,
                    tint = AftertapePrimaryText,
                    modifier = Modifier.size(11.dp),
                )
                if (item.durationMs > 0L) {
                    Spacer(modifier = Modifier.width(2.dp))
                    Text(
                        text = DateFormatter.formatDuration(item.durationMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = AftertapePrimaryText,
                    )
                }
            }
        }
        if (item.isFavorite) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(AftertapeAccent),
            )
        }
    }
}

@Composable
private fun ArchiveDetailView(
    item: MediaItemRecord,
    onBack: () -> Unit,
    onFavorite: () -> Unit,
    onEdit: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AftertapeBlack)
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            HardwareIconButton(
                icon = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = stringResource(R.string.cd_back),
                onClick = onBack,
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = DateFormatter.formatArchiveDateHeader(item.dateTakenMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = AftertapePrimaryText,
                )
                if (item.presetId != null) {
                    Text(
                        text = item.presetId.uppercase().replace("_", " "),
                        style = MaterialTheme.typography.labelSmall,
                        color = AftertapeAccent,
                    )
                }
            }
            HardwareIconButton(
                icon = if (item.isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                contentDescription = stringResource(R.string.cd_favorite_media),
                onClick = onFavorite,
                tint = if (item.isFavorite) AftertapeAccent else AftertapePrimaryText,
            )
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            if (item.isVideo) {
                val player = remember(item.uri) {
                    ExoPlayer.Builder(context).build().apply {
                        setMediaItem(MediaItem.fromUri(item.uri))
                        prepare()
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
                AsyncImage(
                    model = item.uri,
                    contentDescription = item.displayName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        Surface(
            color = AftertapeBackground,
            border = BorderStroke(1.dp, AftertapeBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
            ) {
                HardwareIconButton(
                    icon = Icons.Outlined.Edit,
                    contentDescription = stringResource(R.string.cd_edit_media),
                    onClick = onEdit,
                    testTag = "detail_edit_button",
                )
                HardwareIconButton(
                    icon = Icons.Outlined.Share,
                    contentDescription = stringResource(R.string.cd_share_media),
                    onClick = onShare,
                    testTag = "detail_share_button",
                )
                HardwareIconButton(
                    icon = Icons.Outlined.DeleteOutline,
                    contentDescription = stringResource(R.string.cd_delete_media),
                    onClick = onDelete,
                    tint = AftertapeRecordingRed,
                    testTag = "detail_delete_button",
                )
            }
        }
    }
}
