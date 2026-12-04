package top.monkeyfans.music.ui.main

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import top.monkeyfans.music.AppMessages
import top.monkeyfans.music.data.DataRepository
import top.monkeyfans.music.data.decoder.DecodeResult
import top.monkeyfans.music.data.decoder.DecoderRegistry
import top.monkeyfans.music.data.decoder.LoudnessAnalyzer
import top.monkeyfans.music.data.model.DecodedMetadata
import top.monkeyfans.music.data.model.DirectoryEntry
import top.monkeyfans.music.data.model.MusicTrack
import top.monkeyfans.music.data.model.RenameRecord
import top.monkeyfans.music.playback.PlayerHolder
import top.monkeyfans.music.playback.PlaybackService
import java.io.File
import kotlin.math.pow

/** Formats the app can actually decode. QQKG has no decoder yet, so it stays hidden. */
internal val supportedFormats: List<String> = listOf("NCM")

/** Playback order used by the mini player. */
enum class PlayMode {
    Sequential,
    Shuffle,
    RepeatOne,
}

data class HomeUiState(
    val sourceDirs: List<Uri> = emptyList(),
    val outputDir: Uri? = null,
    val enabledFormats: Set<String> = supportedFormats.toSet(),
    val ignoredDirs: Set<String> = emptySet(),
    val files: List<DirectoryEntry> = emptyList(),
    val selectedKeys: Set<String> = emptySet(),
    val selectedTrackIds: Set<String> = emptySet(),
    val selectedRecordIds: Set<String> = emptySet(),
    val searchQuery: String = "",
    val isLoading: Boolean = false,
    val isDecoding: Boolean = false,
    val decodeDone: Int = 0,
    val decodeTotal: Int = 0,
    val playerTrackIndex: Int = 0,
    val isPlaying: Boolean = false,
    val playMode: PlayMode = PlayMode.Sequential,
    // True once a track has actually been prepared, so the list does not highlight a
    // track before the user has played anything.
    val hasActiveTrack: Boolean = false,
    val error: Throwable? = null,
    val pendingDelete: List<DirectoryEntry> = emptyList(),
    val pendingDeleteTracks: List<MusicTrack> = emptyList(),
    val pendingDeleteRecords: List<RenameRecord> = emptyList(),
    val tracks: List<MusicTrack> = emptyList(),
    val records: List<RenameRecord> = emptyList(),
)

/** Uppercase extension of an encoded file, matching the ids stored in `enabledFormats`. */
private fun DirectoryEntry.formatKey(): String =
    name.substringAfterLast('.', "").uppercase()

private fun DirectoryEntry.formatEnabled(enabledFormats: Set<String>): Boolean =
    formatKey() in enabledFormats

@androidx.annotation.OptIn(UnstableApi::class)
class MainScreenViewModel(private val dataRepository: DataRepository) : ViewModel() {
    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()
    private var decodeJob: Job? = null
    private var loudnessJob: Job? = null
    private var lastListingsSignature: Int? = null
    private var lastForegroundCheck = System.currentTimeMillis()
    private var player: Player? = null
    private var sharedPlayer: Player? = null
    private var playerListener: Player.Listener? = null
    private val playerMutex = Mutex()

    init {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                sourceDirs = dataRepository.getSourceDirs(),
                outputDir = dataRepository.getOutputDir(),
                enabledFormats = (dataRepository.getEnabledFormats() ?: supportedFormats.toSet())
                    .intersect(supportedFormats.toSet()),
                playMode = dataRepository.getPlayMode()
                    ?.let { name -> PlayMode.entries.firstOrNull { it.name == name } }
                    ?: PlayMode.Sequential,
                ignoredDirs = dataRepository.getIgnoredDirs(),
            )
            // A flat snapshot paints much faster than rebuilding everything from the tree index.
            val snapshot = dataRepository.cachedSnapshot()
            if (snapshot != null) {
                _uiState.value = _uiState.value.copy(
                    files = snapshot.files,
                    tracks = snapshot.tracks,
                )
            }
            val snapshotFresh = snapshot != null &&
                    snapshot.savedAt > 0 &&
                    System.currentTimeMillis() - snapshot.savedAt < SNAPSHOT_TRUST_MS &&
                    (snapshot.files.isNotEmpty() || snapshot.tracks.isNotEmpty())
            if (!snapshotFresh) {
                if (snapshot == null) paintFromIndex()
                refresh()
            }
        }
    }

    /** Shows the last scan immediately while [refresh] revalidates it in the background. */
    private suspend fun paintFromIndex() {
        val state = _uiState.value
        val cachedSources = state.sourceDirs
            .flatMap { dataRepository.indexedFiles(it) }
            .sortedBy { it.name.lowercase() }
        val cachedOutput = state.outputDir?.let { dataRepository.indexedFiles(it) }.orEmpty()
        if (cachedSources.isEmpty() && cachedOutput.isEmpty()) return
        val decodedEntries = if (state.outputDir != null) {
            cachedOutput
        } else {
            cachedSources.filterNot { it.isDir || DecoderRegistry.find(it) != null }
        }
        lastListingsSignature = listingsSignature(cachedSources, cachedOutput)
        _uiState.value = state.withListings(cachedSources, decodedEntries, dataRepository.decodedMetadata())
    }

    fun onAddSourceDir(treeUri: Uri) {
        viewModelScope.launch {
            try {
                dataRepository.addSourceDir(treeUri)
                _uiState.value = _uiState.value.copy(
                    sourceDirs = dataRepository.getSourceDirs(),
                    selectedKeys = emptySet(),
                    searchQuery = "",
                )
                refresh()
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(error = e)
            }
        }
    }

    fun onRemoveSourceDir(treeUri: Uri) {
        viewModelScope.launch {
            try {
                dataRepository.removeSourceDir(treeUri)
                _uiState.value = _uiState.value.copy(
                    sourceDirs = dataRepository.getSourceDirs(),
                    selectedKeys = emptySet(),
                )
                refresh()
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(error = e)
            }
        }
    }

    fun onSetOutputDir(treeUri: Uri) {
        viewModelScope.launch {
            try {
                dataRepository.setOutputDir(treeUri)
                _uiState.value = _uiState.value.copy(outputDir = treeUri)
                refresh()
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(error = e)
            }
        }
    }

    fun onRefresh() {
        viewModelScope.launch { refresh() }
    }

    /** Called when the UI returns to the foreground; throttled so it stays cheap. */
    fun onForegroundRefresh() {
        val now = System.currentTimeMillis()
        if (now - lastForegroundCheck < FOREGROUND_REFRESH_MS) return
        lastForegroundCheck = now
        onRefresh()
    }

    /** Reloads all three pages: encoded files, decoded files and decode records. */
    private suspend fun refresh() {
        val state = _uiState.value
        // Records load first so the records page is correct even if a directory fails.
        val records = dataRepository.renameRecords()
        _uiState.value = state.copy(isLoading = true, error = null, records = records)
        try {
            val sourceFiles = dataRepository.listChildren(state.sourceDirs)
            val outputDir = state.outputDir
            val outputFiles = if (outputDir != null) {
                dataRepository.listChildren(listOf(outputDir))
            } else {
                emptyList()
            }
            val signature = listingsSignature(sourceFiles, outputFiles)
            _uiState.value = if (signature == lastListingsSignature && _uiState.value.files.isNotEmpty()) {
                // Same files as the index painted: skip rebuilding the lists a second time.
                _uiState.value.copy(isLoading = false)
            } else {
                val decodedEntries = if (outputDir != null) {
                    outputFiles
                } else {
                    sourceFiles.filterNot { it.isDir || DecoderRegistry.find(it) != null }
                }
                lastListingsSignature = signature
                _uiState.value
                    .withListings(sourceFiles, decodedEntries, dataRepository.decodedMetadata())
                    .copy(isLoading = false)
            }
            // Keep the flat snapshot in sync with what the UI is showing.
            val current = _uiState.value
            dataRepository.saveSnapshot(current.files, current.tracks)
        } catch (e: Exception) {
            _uiState.value = _uiState.value.copy(isLoading = false, error = e)
        } finally {
            runCatching { dataRepository.saveIndex() }
        }
    }

    private fun HomeUiState.withListings(
        sourceFiles: List<DirectoryEntry>,
        decodedEntries: List<DirectoryEntry>,
        metadata: Map<String, DecodedMetadata>,
    ): HomeUiState = copy(
        files = sourceFiles.encodedFiles(),
        tracks = decodedEntries.toTracks(metadata),
    )

    /** Cheap fingerprint of a listing so an unchanged rescan does not rebuild the lists. */
    private fun listingsSignature(
        sourceFiles: List<DirectoryEntry>,
        outputFiles: List<DirectoryEntry>,
    ): Int {
        // Sum instead of folding so the result does not depend on list order.
        var hash = 0
        for (list in listOf(sourceFiles, outputFiles)) {
            for (entry in list) {
                var item = entry.key.hashCode()
                item = 31 * item + (entry.size ?: -1L).hashCode()
                item = 31 * item + (entry.lastModifiedTime ?: -1L).hashCode()
                hash += item
            }
        }
        return hash
    }

    fun onSearchQueryChange(query: String) {
        _uiState.value = _uiState.value.copy(searchQuery = query)
    }

    fun onToggleSelection(id: String) {
        val state = _uiState.value
        val selected = if (id in state.selectedKeys) state.selectedKeys - id else state.selectedKeys + id
        // Only one page can be in selection mode at a time.
        _uiState.value = state.copy(
            selectedKeys = selected,
            selectedTrackIds = emptySet(),
            selectedRecordIds = emptySet(),
        )
    }

    fun clearSelection() {
        _uiState.value = _uiState.value.copy(selectedKeys = emptySet())
    }

    fun onToggleFormat(format: String) {
        val state = _uiState.value
        val enabled = if (format in state.enabledFormats) {
            state.enabledFormats - format
        } else {
            state.enabledFormats + format
        }
        // Files of a disabled format disappear from the list, so a stale selection must go too.
        _uiState.value = state.copy(enabledFormats = enabled, selectedKeys = emptySet())
        viewModelScope.launch { dataRepository.setEnabledFormats(enabled) }
    }

    fun onAddIgnoredDir(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val updated = _uiState.value.ignoredDirs + trimmed
            dataRepository.setIgnoredDirs(updated)
            _uiState.value = _uiState.value.copy(ignoredDirs = updated)
            refresh()
        }
    }

    fun onRemoveIgnoredDir(name: String) {
        viewModelScope.launch {
            val updated = _uiState.value.ignoredDirs - name
            dataRepository.setIgnoredDirs(updated)
            _uiState.value = _uiState.value.copy(ignoredDirs = updated)
            refresh()
        }
    }

    fun selectFiles(keys: Set<String>) {
        _uiState.value = _uiState.value.copy(
            selectedKeys = keys,
            selectedTrackIds = emptySet(),
            selectedRecordIds = emptySet(),
        )
    }

    fun onToggleTrackSelection(id: String) {
        val state = _uiState.value
        val selected = if (id in state.selectedTrackIds) state.selectedTrackIds - id else state.selectedTrackIds + id
        _uiState.value = state.copy(
            selectedTrackIds = selected,
            selectedKeys = emptySet(),
            selectedRecordIds = emptySet(),
        )
    }

    fun clearTrackSelection() {
        _uiState.value = _uiState.value.copy(selectedTrackIds = emptySet())
    }

    fun selectTracks(ids: Set<String>) {
        _uiState.value = _uiState.value.copy(
            selectedTrackIds = ids,
            selectedKeys = emptySet(),
            selectedRecordIds = emptySet(),
        )
    }

    fun selectAllTracks() = selectTracks(_uiState.value.tracks.map { it.id }.toSet())

    fun onToggleRecordSelection(id: String) {
        val state = _uiState.value
        val selected = if (id in state.selectedRecordIds) state.selectedRecordIds - id else state.selectedRecordIds + id
        _uiState.value = state.copy(
            selectedRecordIds = selected,
            selectedKeys = emptySet(),
            selectedTrackIds = emptySet(),
        )
    }

    fun clearRecordSelection() {
        _uiState.value = _uiState.value.copy(selectedRecordIds = emptySet())
    }

    fun selectRecords(ids: Set<String>) {
        _uiState.value = _uiState.value.copy(
            selectedRecordIds = ids,
            selectedKeys = emptySet(),
            selectedTrackIds = emptySet(),
        )
    }

    fun selectAllRecords() = selectRecords(_uiState.value.records.map { it.id }.toSet())

    fun requestDelete(entry: DirectoryEntry? = null) {
        val state = _uiState.value
        val pending = if (entry != null) {
            listOf(entry)
        } else {
            state.files.filter { it.key in state.selectedKeys }
        }
        if (pending.isNotEmpty()) _uiState.value = state.copy(pendingDelete = pending)
    }

    fun requestDeleteTracks() {
        val state = _uiState.value
        val pending = state.tracks.filter { it.id in state.selectedTrackIds }
        if (pending.isNotEmpty()) _uiState.value = state.copy(pendingDeleteTracks = pending)
    }

    fun requestDeleteRecords() {
        val state = _uiState.value
        val pending = state.records.filter { it.id in state.selectedRecordIds }
        if (pending.isNotEmpty()) _uiState.value = state.copy(pendingDeleteRecords = pending)
    }

    fun cancelDelete() {
        _uiState.value = _uiState.value.copy(
            pendingDelete = emptyList(),
            pendingDeleteTracks = emptyList(),
            pendingDeleteRecords = emptyList(),
        )
    }

    fun confirmDelete() {
        val state = _uiState.value
        val pendingFiles = state.pendingDelete
        val pendingTracks = state.pendingDeleteTracks
        val pendingRecords = state.pendingDeleteRecords
        if (pendingFiles.isEmpty() && pendingTracks.isEmpty() && pendingRecords.isEmpty()) return
        // File and track deletion needs a configured tree; records are local history only.
        if (pendingRecords.isEmpty() && state.sourceDirs.isEmpty() && state.outputDir == null) return
        viewModelScope.launch {
            try {
                pendingFiles.mapNotNull { entry ->
                    entry.treeUri?.let { DocumentsContract.buildDocumentUriUsingTree(it, entry.id) }
                }.forEach { dataRepository.deleteDocument(it) }
                pendingTracks.forEach { dataRepository.deleteDocument(it.sourceUri) }
                val deletedTrackIds = pendingTracks.map { it.id }.toSet()
                if (deletedTrackIds.isNotEmpty()) {
                    dataRepository.removeDecodedMetadata(deletedTrackIds)
                }
                val deletedRecordIds = pendingRecords.map { it.id }.toSet()
                val current = _uiState.value
                val remainingRecords = current.records.filterNot { it.id in deletedRecordIds }
                if (deletedRecordIds.isNotEmpty()) {
                    dataRepository.saveRenameRecords(remainingRecords)
                }
                _uiState.value = current.copy(
                    pendingDelete = emptyList(),
                    pendingDeleteTracks = emptyList(),
                    pendingDeleteRecords = emptyList(),
                    selectedKeys = emptySet(),
                    selectedTrackIds = emptySet(),
                    selectedRecordIds = emptySet(),
                    tracks = current.tracks.filterNot { it.id in deletedTrackIds },
                    records = remainingRecords,
                )
                onRefresh()
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    pendingDelete = emptyList(),
                    pendingDeleteTracks = emptyList(),
                    pendingDeleteRecords = emptyList(),
                    error = e,
                )
            }
        }
    }

    fun onDecode(context: Context, entry: DirectoryEntry) {
        if (DecoderRegistry.find(entry) == null) {
            _uiState.value = _uiState.value.copy(
                error = IllegalArgumentException(AppMessages.unsupportedFormat(entry.name)),
            )
            return
        }
        if (!entry.formatEnabled(_uiState.value.enabledFormats)) {
            _uiState.value = _uiState.value.copy(
                error = IllegalArgumentException(AppMessages.formatDisabled(entry.formatKey())),
            )
            return
        }
        startDecode(listOf(entry), _uiState.value.outputDir, context.applicationContext)
    }

    fun onDecodeSelected(context: Context) {
        val state = _uiState.value
        val entries = state.files.filter {
            it.key in state.selectedKeys && it.formatEnabled(state.enabledFormats)
        }
        if (entries.isEmpty()) return
        startDecode(entries, state.outputDir, context.applicationContext)
    }

    fun onCancelDecode() {
        decodeJob?.cancel()
        loudnessJob?.cancel()
        decodeJob = null
        _uiState.value = _uiState.value.copy(isDecoding = false, decodeDone = 0, decodeTotal = 0)
    }

    /** Decodes up to [DECODE_CONCURRENCY] files at once, collecting results on the main thread. */
    private fun startDecode(entries: List<DirectoryEntry>, outputDir: Uri?, appContext: Context) {
        decodeJob?.cancel()
        loudnessJob?.cancel()
        decodeJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isDecoding = true,
                decodeDone = 0,
                decodeTotal = entries.size,
                error = null,
            )
            val semaphore = Semaphore(DECODE_CONCURRENCY)
            val results = Channel<Pair<DirectoryEntry, DecodeResult>>(Channel.UNLIMITED)
            val workers = entries.map { entry ->
                launch(Dispatchers.IO) {
                    semaphore.acquire()
                    try {
                        val result = try {
                            ensureActive()
                            val decoder = DecoderRegistry.find(entry)
                            val sourceTreeUri = entry.treeUri
                            if (decoder == null || sourceTreeUri == null) {
                                DecodeResult(
                                    error = IllegalArgumentException(
                                        AppMessages.unsupportedFormat(entry.name),
                                    ),
                                )
                            } else {
                                decoder.decode(appContext, sourceTreeUri, outputDir, entry)
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            DecodeResult(error = e)
                        }
                        results.trySend(entry to result)
                    } finally {
                        semaphore.release()
                    }
                }
            }
            launch {
                workers.joinAll()
                results.close()
            }

            var done = 0
            var failures = 0
            val pending = mutableListOf<Pair<DirectoryEntry, DecodeResult>>()
            val completedMetadata = mutableListOf<DecodedMetadata>()
            val analyzed = mutableListOf<Triple<Uri, DecodedMetadata, MusicTrack>>()
            var lastFlush = System.currentTimeMillis()
            try {
                for ((entry, result) in results) {
                    done++
                    if (result.error != null) failures++
                    result.metadata?.let { completedMetadata += it }
                    pending += entry to result
                    val metadata = result.metadata
                    val track = result.track
                    val outputUri = result.outputUri
                    if (metadata != null && track != null && outputUri != null) {
                        analyzed += Triple(outputUri, metadata, track)
                    }
                    val now = System.currentTimeMillis()
                    if (pending.size >= DECODE_FLUSH_SIZE || now - lastFlush >= DECODE_FLUSH_MS) {
                        _uiState.value = _uiState.value.withDecodedBatch(pending, done)
                        pending.clear()
                        lastFlush = now
                    }
                }
                if (pending.isNotEmpty()) {
                    _uiState.value = _uiState.value.withDecodedBatch(pending, done)
                    pending.clear()
                }
            } finally {
                // Persist the whole batch once, even if the job is cancelled.
                withContext(NonCancellable) {
                    dataRepository.saveRenameRecords(_uiState.value.records)
                    dataRepository.saveDecodedMetadata(completedMetadata)
                    val current = _uiState.value
                    dataRepository.saveSnapshot(current.files, current.tracks)
                }
            }
            _uiState.value = _uiState.value.copy(
                isDecoding = false,
                decodeDone = 0,
                decodeTotal = 0,
                selectedKeys = emptySet(),
                error = if (failures > 0) {
                    IllegalArgumentException(AppMessages.decodeFailures(failures))
                } else {
                    null
                },
            )
            decodeJob = null

            // Loudness is measured after the batch so decoding itself stays fast. A single
            // background loop also keeps MediaCodec usage predictable.
            loudnessJob = viewModelScope.launch(Dispatchers.IO) {
                for ((uri, metadata, track) in analyzed) {
                    ensureActive()
                    val gain = LoudnessAnalyzer.analyze(appContext, uri)?.gainDb ?: continue
                    dataRepository.saveDecodedMetadata(listOf(metadata.copy(replayGainDb = gain)))
                    withContext(Dispatchers.Main) {
                        _uiState.update { state ->
                            state.copy(
                                tracks = state.tracks.map {
                                    if (it.id == track.id) it.copy(replayGainDb = gain) else it
                                },
                            )
                        }
                        val current = _uiState.value.tracks
                            .getOrNull(_uiState.value.playerTrackIndex)
                        if (current?.id == track.id) {
                            sharedPlayer?.volume = replayGainVolume(gain)
                        }
                    }
                }
                dataRepository.saveSnapshot(
                    _uiState.value.files,
                    _uiState.value.tracks,
                )
            }
        }
    }

    /** Applies a batch of results in one pass: no per-file list copy or recomposition. */
    private fun HomeUiState.withDecodedBatch(
        results: List<Pair<DirectoryEntry, DecodeResult>>,
        done: Int,
    ): HomeUiState {
        if (results.isEmpty()) return this
        val newTracks = tracks.toMutableList()
        val newRecords = records.toMutableList()
        var firstError = error
        var firstWarning: String? = null
        for ((entry, result) in results) {
            val resultError = result.error
            if (firstWarning == null) firstWarning = result.warning
            val track = result.track
            val now = System.currentTimeMillis()
            val oldFormat = entry.name.substringAfterLast('.', "").uppercase()
            // getDocumentId yields a readable path instead of the percent-encoded URI segment.
            val outputPath = result.outputUri
                ?.let { runCatching { DocumentsContract.getDocumentId(it) }.getOrNull() }
                .orEmpty()
            val newName = outputPath.substringAfterLast('/').ifBlank { entry.name }
            val common = RenameRecord(
                id = "${entry.key}_$now",
                oldName = entry.name,
                newName = newName,
                time = now,
                oldFormat = oldFormat,
                oldSize = entry.size,
                outputPath = outputPath,
            )
            when {
                resultError != null -> {
                    if (firstError == null) firstError = resultError
                    newRecords += common.copy(
                        success = false,
                        errorMessage = resultError.message ?: AppMessages.decodeFailed,
                    )
                }

                track != null -> {
                    val outputId = outputPath.ifBlank { entry.id }
                    newTracks.removeAll { it.id == entry.id || it.id == outputId }
                    newTracks += track.copy(id = outputId)
                    newRecords += common.copy(
                        newFormat = track.format.uppercase(),
                        newSize = result.outputSize,
                        success = true,
                    )
                }

                else -> newRecords += common.copy(
                    success = false,
                    errorMessage = AppMessages.noOutputFile,
                )
            }
        }
        return copy(
            tracks = newTracks.distinctBy { it.id },
            records = newRecords,
            decodeDone = done,
            error = firstError ?: firstWarning?.let { IllegalStateException(it) },
        )
    }

    /** Tap a music row: make it the current track and start playing it. */
    fun onPlayTrack(context: Context, index: Int) {
        val state = _uiState.value
        val track = state.tracks.getOrNull(index) ?: return
        _uiState.value = state.copy(playerTrackIndex = index)
        startPlayback(context.applicationContext, track)
    }

    fun onTogglePlay(context: Context) {
        val state = _uiState.value
        val track = state.tracks.getOrNull(state.playerTrackIndex) ?: return
        if (state.isPlaying) {
            pausePlayback()
            return
        }
        val current = player
        if (current != null && current.playbackState != Player.STATE_IDLE &&
            current.currentMediaItem?.mediaId == track.id
        ) {
            current.play()
            _uiState.value = state.copy(isPlaying = true)
            return
        }
        startPlayback(context.applicationContext, track)
    }

    fun onNextTrack(context: Context) {
        val current = player
        if (current != null && current.mediaItemCount > 1) {
            current.seekToNextMediaItem()
            current.play()
            return
        }
        val state = _uiState.value
        if (state.tracks.isEmpty()) return
        val next = (state.playerTrackIndex + 1) % state.tracks.size
        _uiState.value = state.copy(playerTrackIndex = next)
        startPlayback(context.applicationContext, state.tracks[next])
    }

    fun onPreviousTrack(context: Context) {
        val current = player
        if (current != null && current.mediaItemCount > 1) {
            current.seekToPreviousMediaItem()
            current.play()
            return
        }
        val state = _uiState.value
        if (state.tracks.isEmpty()) return
        val previous = (state.playerTrackIndex - 1 + state.tracks.size) % state.tracks.size
        _uiState.value = state.copy(playerTrackIndex = previous)
        startPlayback(context.applicationContext, state.tracks[previous])
    }

    fun onCyclePlayMode() {
        val state = _uiState.value
        val modes = PlayMode.entries
        val next = modes[(state.playMode.ordinal + 1) % modes.size]
        _uiState.value = state.copy(playMode = next)
        sharedPlayer?.let { applyPlayMode(it, next) }
        viewModelScope.launch { dataRepository.setPlayMode(next.name) }
    }

    /**
     * Starts [track]. The whole library list becomes the player queue, so repeat, shuffle and the
     * media session's next/previous controls follow the same order as the mini player.
     */
    private fun startPlayback(appContext: Context, track: MusicTrack) {
        viewModelScope.launch {
            try {
                val exo = ensurePlayer(appContext)
                val shared = sharedPlayer ?: exo
                val state = _uiState.value
                val tracks = state.tracks
                if (tracks.isEmpty()) return@launch
                val index = tracks.indexOfFirst { it.id == track.id }
                    .takeIf { it >= 0 }
                    ?: state.playerTrackIndex.coerceIn(0, (tracks.size - 1).coerceAtLeast(0))
                applyPlayMode(shared, state.playMode)
                shared.volume = replayGainVolume(track.replayGainDb)
                exo.setMediaItems(tracks.map { it.toMediaItem() }, index, 0L)
                exo.prepare()
                exo.play()
                _uiState.value = _uiState.value.copy(
                    playerTrackIndex = index,
                    isPlaying = true,
                    hasActiveTrack = true,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("MainScreenViewModel", "start playback failed", e)
                _uiState.value = _uiState.value.copy(isPlaying = false, error = e)
            }
        }
    }

    /**
     * The player is a process-wide instance shared with [PlaybackService], so the media session
     * publishes exactly what this view model plays. Volume, repeat and shuffle stay on the shared
     * player because they are audio properties, not session transport commands.
     */
    private suspend fun ensurePlayer(context: Context): Player = playerMutex.withLock {
        player?.let { return it }
        val appContext = context.applicationContext
        val shared = PlayerHolder.player(appContext)
        sharedPlayer = shared
        // The session service only publishes the system media card once a controller is connected.
        val controller = PlayerHolder.connect(appContext)
        val created = if (controller != null &&
            controller.isCommandAvailable(Player.COMMAND_SET_MEDIA_ITEM)
        ) {
            controller
        } else {
            if (controller != null) {
                Log.w("MainScreenViewModel", "controller cannot set media items, using player")
            }
            shared
        }
        val listener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val state = _uiState.value
                val index = state.tracks.indexOfFirst { it.id == mediaItem?.mediaId }
                shared.volume = replayGainVolume(state.tracks.getOrNull(index)?.replayGainDb)
                if (index >= 0 && index != state.playerTrackIndex) {
                    _uiState.value = state.copy(playerTrackIndex = index)
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                val state = _uiState.value
                if (state.isPlaying == isPlaying) return
                _uiState.value = state.copy(isPlaying = isPlaying)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    _uiState.value = _uiState.value.copy(isPlaying = false)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.e(
                    "MainScreenViewModel",
                    "playback failed: ${error.errorCodeName} ${error.message}",
                    error,
                )
                _uiState.value = _uiState.value.copy(
                    isPlaying = false,
                    error = IllegalStateException(AppMessages.playbackFailed),
                )
            }
        }
        created.addListener(listener)
        playerListener = listener
        player = created
        // Starting the service creates the MediaSession behind the system media card.
        runCatching { appContext.startService(Intent(appContext, PlaybackService::class.java)) }
            .onFailure { Log.w("MainScreenViewModel", "media session service start failed", it) }
        return created
    }

    /** ExoPlayer owns the queue, so the play mode maps directly onto repeat and shuffle. */
    private fun applyPlayMode(active: Player, mode: PlayMode) {
        when (mode) {
            PlayMode.Sequential -> {
                active.shuffleModeEnabled = false
                active.repeatMode = Player.REPEAT_MODE_ALL
            }

            PlayMode.Shuffle -> {
                active.shuffleModeEnabled = true
                active.repeatMode = Player.REPEAT_MODE_ALL
            }

            PlayMode.RepeatOne -> {
                active.shuffleModeEnabled = false
                active.repeatMode = Player.REPEAT_MODE_ONE
            }
        }
    }

    private fun pausePlayback() {
        runCatching { player?.pause() }
        _uiState.value = _uiState.value.copy(isPlaying = false)
    }

    override fun onCleared() {
        // The player and its session outlive this view model, so only the listener is dropped.
        playerListener?.let { listener -> player?.removeListener(listener) }
        playerListener = null
        player = null
        sharedPlayer = null
        super.onCleared()
    }

    fun dismissError() {
        _uiState.value = _uiState.value.copy(error = null)
    }

    /** Page 1: encoded source files that a decoder can convert. */
    private fun List<DirectoryEntry>.encodedFiles(): List<DirectoryEntry> =
        filterNot { it.isDir }.filter { DecoderRegistry.find(it) != null }

    /** Page 2: decoded audio files, restoring saved metadata when available. */
    private fun List<DirectoryEntry>.toTracks(
        metadata: Map<String, DecodedMetadata>,
    ): List<MusicTrack> =
        filterNot { it.isDir || DecoderRegistry.find(it) != null }.map { entry ->
            val extension = entry.name.substringAfterLast('.', "").uppercase()
            val known = metadata[entry.id]
            MusicTrack(
                id = entry.id,
                name = known?.name?.takeIf { it.isNotBlank() }
                    ?: entry.name.substringBeforeLast('.', entry.name),
                artist = known?.artist?.takeIf { it.isNotBlank() } ?: AppMessages.unknownArtist,
                album = known?.album.orEmpty(),
                format = known?.format?.takeIf { it.isNotBlank() } ?: extension,
                coverUri = known?.coverPath?.let { Uri.fromFile(File(it)) },
                sourceUri = DocumentsContract.buildDocumentUriUsingTree(
                    entry.treeUri ?: Uri.EMPTY,
                    entry.id,
                ),
                replayGainDb = known?.replayGainDb,
            )
        }
}

/** ReplayGain is attenuation only, so the linear volume never exceeds one. */
private fun replayGainVolume(db: Double?): Float =
    if (db == null || db >= 0.0) 1f else 10.0.pow(db / 20.0).toFloat().coerceIn(0f, 1f)

/** SAF document URIs have no reliable extension, so the extractor needs the MIME type. */
private fun audioMimeType(format: String): String? = when (format.lowercase()) {
    "flac" -> MimeTypes.AUDIO_FLAC
    "mp3" -> MimeTypes.AUDIO_MPEG
    "m4a" -> MimeTypes.AUDIO_MP4
    else -> null
}

/**
 * The media session reads title, artist and artwork from the item metadata, so the system media
 * card needs no extra notification bookkeeping.
 */
private fun MusicTrack.toMediaItem(): MediaItem {
    val mimeType = audioMimeType(format)
    return MediaItem.Builder()
        .setUri(sourceUri)
        .setMediaId(id)
        .apply { if (mimeType != null) setMimeType(mimeType) }
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(name)
                .setArtist(artist)
                .setAlbumTitle(album.ifBlank { null })
                .setArtworkUri(coverUri)
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .build(),
        )
        .build()
}

private const val DECODE_CONCURRENCY = 3
private const val DECODE_FLUSH_SIZE = 16
private const val DECODE_FLUSH_MS = 120L
private const val SNAPSHOT_TRUST_MS = 10 * 60_000L
private const val FOREGROUND_REFRESH_MS = 5 * 60_000L
