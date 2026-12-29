package com.example.feature.gallery

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.AppContainer
import com.example.core.model.ArchiveFilter
import com.example.core.model.MediaItemRecord
import com.example.core.util.DateFormatter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ArchiveUiState(
    val filter: ArchiveFilter = ArchiveFilter.ALL,
    val items: List<MediaItemRecord> = emptyList(),
    val groupedByDate: Map<String, List<MediaItemRecord>> = emptyMap(),
    val selectedItem: MediaItemRecord? = null,
    val statusMessage: String? = null,
)

class ArchiveViewModel(
    application: Application,
    private val container: AppContainer,
) : AndroidViewModel(application) {

    private val filterFlow = MutableStateFlow(ArchiveFilter.ALL)
    private val selectedIdFlow = MutableStateFlow<Long?>(null)
    private val statusFlow = MutableStateFlow<String?>(null)

    val uiState: StateFlow<ArchiveUiState> = combine(
        container.mediaRepository.mediaItems,
        filterFlow,
        selectedIdFlow,
        statusFlow,
    ) { allItems, filter, selectedId, status ->
        val weekAgoMs = System.currentTimeMillis() - 7L * 24L * 3600L * 1000L
        val filtered = when (filter) {
            ArchiveFilter.ALL -> allItems
            ArchiveFilter.PHOTOS -> allItems.filter { !it.isVideo }
            ArchiveFilter.VIDEOS -> allItems.filter { it.isVideo }
            ArchiveFilter.RECENT -> allItems.filter { it.dateTakenMs >= weekAgoMs }.ifEmpty { allItems.take(20) }
            ArchiveFilter.FAVORITES -> allItems.filter { it.isFavorite }
        }
        val grouped = filtered.groupBy { DateFormatter.formatArchiveDateHeader(it.dateTakenMs) }
        val selected = selectedId?.let { id -> allItems.firstOrNull { it.id == id } }
        ArchiveUiState(
            filter = filter,
            items = filtered,
            groupedByDate = grouped,
            selectedItem = selected,
            statusMessage = status,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = ArchiveUiState(),
    )

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            container.mediaRepository.refreshMediaStore()
        }
    }

    fun selectFilter(filter: ArchiveFilter) {
        filterFlow.value = filter
    }

    fun openDetail(item: MediaItemRecord) {
        selectedIdFlow.value = item.id
    }

    fun closeDetail() {
        selectedIdFlow.value = null
    }

    fun toggleFavorite(item: MediaItemRecord) {
        viewModelScope.launch {
            container.mediaRepository.toggleFavorite(item)
        }
    }

    fun deleteMedia(item: MediaItemRecord) {
        viewModelScope.launch {
            val ok = container.mediaRepository.deleteMedia(item)
            if (ok) {
                selectedIdFlow.value = null
                statusFlow.value = "Deleted from device"
            } else {
                statusFlow.value = "Unable to delete this item"
            }
        }
    }

    fun createShareIntent(item: MediaItemRecord): Intent {
        return Intent(Intent.ACTION_SEND).apply {
            type = if (item.isVideo) "video/mp4" else "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, item.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun clearStatus() {
        statusFlow.value = null
    }

    fun isPickedVideo(uri: Uri): Boolean {
        val mime = getApplication<Application>().contentResolver.getType(uri).orEmpty()
        return mime.startsWith("video/")
    }
}
