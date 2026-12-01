package top.monkeyfans.music.ui.main

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import top.monkeyfans.music.data.DataRepository
import top.monkeyfans.music.data.decoder.DecoderRegistry
import top.monkeyfans.music.data.model.DirectoryEntry
import top.monkeyfans.music.data.model.MusicTrack
import top.monkeyfans.music.data.model.RenameRecord

data class HomeUiState(
    val selectedTreeUri: Uri? = null,
    val files: List<DirectoryEntry> = emptyList(),
    val selectedKeys: Set<String> = emptySet(),
    val searchQuery: String = "",
    val isLoading: Boolean = false,
    val isDecoding: Boolean = false,
    val error: Throwable? = null,
    val pendingDelete: List<DirectoryEntry> = emptyList(),
    val tracks: List<MusicTrack> = emptyList(),
    val records: List<RenameRecord> = emptyList(),
)

class MainScreenViewModel(private val dataRepository: DataRepository) : ViewModel() {
    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    fun onDirectorySelected(treeUri: Uri) {
        if (_uiState.value.selectedTreeUri == treeUri) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                selectedTreeUri = treeUri,
                selectedKeys = emptySet(),
                searchQuery = "",
                isLoading = true,
                error = null,
            )
            try {
                dataRepository.persistPermission(treeUri)
                val files = dataRepository.listChildren(treeUri)
                _uiState.value = _uiState.value.copy(
                    files = files,
                    tracks = files.toTracks(treeUri),
                    records = emptyList(),
                    isLoading = false,
                )
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(isLoading = false, error = e)
            }
        }
    }

    fun onRefresh() {
        val treeUri = _uiState.value.selectedTreeUri ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            try {
                val files = dataRepository.listChildren(treeUri)
                val known = _uiState.value.tracks
                val fresh = files.toTracks(treeUri)
                _uiState.value = _uiState.value.copy(
                    files = files,
                    tracks = (known + fresh).distinctBy { it.id },
                    isLoading = false,
                )
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(isLoading = false, error = e)
            }
        }
    }

    fun onSearchQueryChange(query: String) {
        _uiState.value = _uiState.value.copy(searchQuery = query)
    }

    fun onToggleSelection(id: String) {
        val state = _uiState.value
        val selected = if (id in state.selectedKeys) state.selectedKeys - id else state.selectedKeys + id
        _uiState.value = state.copy(selectedKeys = selected)
    }

    fun requestDelete(entry: DirectoryEntry? = null) {
        val state = _uiState.value
        val pending = if (entry != null) {
            listOf(entry)
        } else {
            state.files.filter { it.id in state.selectedKeys }
        }
        if (pending.isNotEmpty()) _uiState.value = state.copy(pendingDelete = pending)
    }

    fun cancelDelete() {
        _uiState.value = _uiState.value.copy(pendingDelete = emptyList())
    }

    fun confirmDelete() {
        val treeUri = _uiState.value.selectedTreeUri ?: return
        val pending = _uiState.value.pendingDelete
        if (pending.isEmpty()) return
        viewModelScope.launch {
            try {
                pending.forEach { dataRepository.deleteDocument(treeUri, it.id) }
                _uiState.value = _uiState.value.copy(
                    pendingDelete = emptyList(),
                    selectedKeys = emptySet(),
                )
                onRefresh()
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(pendingDelete = emptyList(), error = e)
            }
        }
    }

    fun onDecode(context: Context, entry: DirectoryEntry) {
        val treeUri = _uiState.value.selectedTreeUri ?: return
        val decoder = DecoderRegistry.find(entry)
        if (decoder == null) {
            _uiState.value = _uiState.value.copy(error = IllegalArgumentException("暂不支持 ${entry.name} 的格式"))
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isDecoding = true, error = null)
            val result = decoder.decode(context, treeUri, entry)
            val state = _uiState.value
            val error = result.error
            val track = result.track
            if (error != null) {
                _uiState.value = state.copy(isDecoding = false, error = error)
            } else if (track != null) {
                val now = System.currentTimeMillis()
                val newName = result.outputUri?.toString()?.substringAfterLast('/') ?: entry.name
                _uiState.value = state.copy(
                    isDecoding = false,
                    tracks = state.tracks.map { if (it.id == entry.id) track else it },
                    records = state.records + RenameRecord(
                        id = "${entry.id}_$now",
                        oldName = entry.name,
                        newName = newName,
                        time = now,
                    ),
                )
            } else {
                _uiState.value = state.copy(isDecoding = false)
            }
        }
    }

    fun dismissError() {
        _uiState.value = _uiState.value.copy(error = null)
    }

    private fun List<DirectoryEntry>.toTracks(treeUri: Uri): List<MusicTrack> =
        filterNot { it.isDir }.map { entry ->
            val extension = entry.name.substringAfterLast('.', "").uppercase()
            MusicTrack(
                id = entry.id,
                name = entry.name.substringBeforeLast('.', entry.name),
                artist = "未知歌手",
                album = "",
                format = extension,
                coverUri = null,
                sourceUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, entry.id),
            )
        }
}
