package top.monkeyfans.music.ui.main

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import top.monkeyfans.music.AppMessages
import top.monkeyfans.music.MainActivity
import top.monkeyfans.music.data.DataRepository
import top.monkeyfans.music.data.decoder.DecodeResult
import top.monkeyfans.music.data.decoder.DecoderRegistry
import top.monkeyfans.music.data.model.DecodedMetadata
import top.monkeyfans.music.data.model.DirectoryEntry
import top.monkeyfans.music.data.model.MusicTrack
import top.monkeyfans.music.data.model.RenameRecord
import top.monkeyfans.music.playback.PlaybackBridge
import top.monkeyfans.music.playback.PlaybackNotificationState
import top.monkeyfans.music.playback.PlaybackService
import java.io.File
import kotlin.random.Random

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

/**
 * Index of the track to play next. Shuffle picks a different row; RepeatOne only repeats
 * on automatic advance, while a manual next always moves on.
 */
private fun HomeUiState.pickNextIndex(manual: Boolean): Int {
    val size = tracks.size
    if (size == 0) return 0
    val current = playerTrackIndex.coerceIn(0, size - 1)
    if (size <= 1) return 0
    return when {
        playMode == PlayMode.Shuffle -> {
            var next = current
            while (next == current) next = Random.nextInt(size)
            next
        }

        !manual && playMode == PlayMode.RepeatOne -> current
        else -> (current + 1) % size
    }
}

/** Uppercase extension of an encoded file, matching the ids stored in `enabledFormats`. */
private fun DirectoryEntry.formatKey(): String =
    name.substringAfterLast('.', "").uppercase()

private fun DirectoryEntry.formatEnabled(enabledFormats: Set<String>): Boolean =
    formatKey() in enabledFormats

/** Previous row, mirroring [pickNextIndex]; shuffle picks a different random track. */
private fun HomeUiState.pickPreviousIndex(): Int {
    val size = tracks.size
    if (size <= 1) return 0
    val current = playerTrackIndex.coerceIn(0, size - 1)
    return if (playMode == PlayMode.Shuffle) {
        var previous = current
        while (previous == current) previous = Random.nextInt(size)
        previous
    } else {
        (current - 1 + size) % size
    }
}

class MainScreenViewModel(private val dataRepository: DataRepository) : ViewModel() {
    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()
    private var decodeJob: Job? = null
    private var lastListingsSignature: Int? = null
    private var lastForegroundCheck = System.currentTimeMillis()
    private var progressJob: Job? = null
    private var notificationSuppressed = false
    private var artworkUri: Uri? = null
    private var artworkBitmap: Bitmap? = null
    private var mediaPlayer: MediaPlayer? = null
    private var preparedTrackId: String? = null
    private var playbackAppContext: Context? = null
    private var audioManager: AudioManager? = null
    private var audioAttributes: AudioAttributes? = null
    private var focusRequest: AudioFocusRequest? = null
    private var mediaSession: MediaSession? = null
    private var audioDeviceCallback: AudioDeviceCallback? = null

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
        decodeJob = null
        _uiState.value = _uiState.value.copy(isDecoding = false, decodeDone = 0, decodeTotal = 0)
    }

    /** Decodes up to [DECODE_CONCURRENCY] files at once, collecting results on the main thread. */
    private fun startDecode(entries: List<DirectoryEntry>, outputDir: Uri?, appContext: Context) {
        decodeJob?.cancel()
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
            var lastFlush = System.currentTimeMillis()
            try {
                for ((entry, result) in results) {
                    done++
                    if (result.error != null) failures++
                    result.metadata?.let { completedMetadata += it }
                    pending += entry to result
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
        for ((entry, result) in results) {
            val resultError = result.error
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
            error = firstError,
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
        val player = mediaPlayer
        if (player != null && preparedTrackId == track.id) {
            try {
                notificationSuppressed = false
                requestAudioFocus()
                player.start()
                _uiState.value = state.copy(isPlaying = true)
                updateSessionPlaybackState(true)
                updatePlaybackNotification(track, true)
                startProgressUpdates()
                return
            } catch (e: Exception) {
                // Fall through and re-prepare.
            }
        }
        startPlayback(context.applicationContext, track)
    }

    fun onNextTrack(context: Context) {
        val state = _uiState.value
        if (state.tracks.isEmpty()) return
        val next = state.pickNextIndex(manual = true)
        _uiState.value = state.copy(playerTrackIndex = next)
        startPlayback(context.applicationContext, state.tracks[next])
    }

    fun onPreviousTrack(context: Context) {
        val state = _uiState.value
        if (state.tracks.isEmpty()) return
        val previous = state.pickPreviousIndex()
        _uiState.value = state.copy(playerTrackIndex = previous)
        startPlayback(context.applicationContext, state.tracks[previous])
    }

    fun onCyclePlayMode() {
        val state = _uiState.value
        val modes = PlayMode.entries
        val next = modes[(state.playMode.ordinal + 1) % modes.size]
        _uiState.value = state.copy(playMode = next)
        viewModelScope.launch { dataRepository.setPlayMode(next.name) }
    }

    private fun startPlayback(appContext: Context, track: MusicTrack) {
        try {
            notificationSuppressed = false
            ensureAudioRouting(appContext)
            val player = mediaPlayer ?: MediaPlayer().also { created ->
                mediaPlayer = created
                created.setOnPreparedListener { prepared ->
                    val currentTrack = _uiState.value.tracks.getOrNull(_uiState.value.playerTrackIndex)
                    if (currentTrack != null) {
                        updateSessionMetadata(currentTrack, prepared.duration.toLong())
                    }
                    updateSessionPlaybackState(_uiState.value.isPlaying)
                    if (_uiState.value.isPlaying) prepared.start()
                }
                created.setOnCompletionListener {
                    val state = _uiState.value
                    val context = playbackAppContext
                    if (context == null || state.tracks.isEmpty()) {
                        _uiState.value = state.copy(isPlaying = false)
                        stopProgressUpdates()
                        updateSessionPlaybackState(false)
                        updatePlaybackNotification(null, false)
                    } else {
                        val next = state.pickNextIndex(manual = false)
                        val nextTrack = state.tracks.getOrNull(next)
                        if (nextTrack == null) {
                            _uiState.value = state.copy(isPlaying = false)
                            stopProgressUpdates()
                            updateSessionPlaybackState(false)
                            updatePlaybackNotification(null, false)
                        } else {
                            _uiState.value = state.copy(playerTrackIndex = next)
                            startPlayback(context, nextTrack)
                        }
                    }
                }
                created.setOnErrorListener { _, _, _ ->
                    _uiState.value = _uiState.value.copy(
                        isPlaying = false,
                        error = IllegalStateException(AppMessages.playbackFailed),
                    )
                    updateSessionPlaybackState(false)
                    stopProgressUpdates()
                    updatePlaybackNotification(null, false)
                    true
                }
            }
            player.reset()
            audioAttributes?.let(player::setAudioAttributes)
            requestAudioFocus()
            preparedTrackId = null
            player.setDataSource(appContext, track.sourceUri)
            player.prepareAsync()
            preparedTrackId = track.id
            applyBluetoothPriority()
            updateSessionMetadata(track)
            updateSessionPlaybackState(true)
            _uiState.value = _uiState.value.copy(isPlaying = true, hasActiveTrack = true)
            updatePlaybackNotification(track, true)
            startProgressUpdates()
        } catch (e: Exception) {
            _uiState.value = _uiState.value.copy(isPlaying = false, error = e)
        }
    }

    private fun pausePlayback() {
        try {
            mediaPlayer?.pause()
        } catch (e: Exception) {
            // Player may already be released.
        }
        _uiState.value = _uiState.value.copy(isPlaying = false)
        stopProgressUpdates()
        updateSessionPlaybackState(false)
        updatePlaybackNotification(null, false)
    }

    private fun resumePlayback() {
        val context = playbackAppContext ?: return
        if (_uiState.value.isPlaying) return
        onTogglePlay(context)
    }

    /** Dismisses the media card (close button) and pauses playback. */
    private fun stopPlaybackForNotification() {
        notificationSuppressed = true
        runCatching { mediaPlayer?.pause() }
        _uiState.value = _uiState.value.copy(isPlaying = false)
        stopProgressUpdates()
        updateSessionPlaybackState(false)
    }

    /** Media routing, audio focus and a session for Bluetooth headset controls. */
    private fun ensureAudioRouting(appContext: Context) {
        if (playbackAppContext != null) return
        playbackAppContext = appContext

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        audioAttributes = attrs

        val manager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audioManager = manager

        focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS ||
                    change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
                ) {
                    pausePlayback()
                }
            }
            .build()

        val session = MediaSession(appContext, "koala-decode").also { mediaSession = it }
        session.setSessionActivity(
            PendingIntent.getActivity(
                appContext,
                0,
                Intent(appContext, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        session.setCallback(object : MediaSession.Callback() {
            override fun onPlay() {
                resumePlayback()
            }

            override fun onPause() {
                pausePlayback()
            }

            override fun onSkipToPrevious() {
                playbackAppContext?.let { onPreviousTrack(it) }
            }

            override fun onSkipToNext() {
                playbackAppContext?.let { onNextTrack(it) }
            }

            override fun onSeekTo(pos: Long) {
                runCatching { mediaPlayer?.seekTo(pos.toInt()) }
                updateSessionPlaybackState(_uiState.value.isPlaying)
            }

            override fun onStop() {
                stopPlaybackForNotification()
            }
        })
        session.isActive = true
        PlaybackBridge.onTogglePlay = { playbackAppContext?.let { onTogglePlay(it) } }
        PlaybackBridge.onPrevious = { playbackAppContext?.let { onPreviousTrack(it) } }
        PlaybackBridge.onNext = { playbackAppContext?.let { onNextTrack(it) } }
        PlaybackBridge.onStop = { stopPlaybackForNotification() }

        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                if (addedDevices.any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }) {
                    applyBluetoothPriority()
                }
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                if (removedDevices.any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }) {
                    // BT headset gone: pause instead of blasting through the speaker.
                    pausePlayback()
                    applyBluetoothPriority()
                }
            }
        }
        audioDeviceCallback = callback
        manager.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
    }

    /** Prefer an A2DP Bluetooth sink, falling back to system routing when it is gone. */
    private fun applyBluetoothPriority() {
        val manager = audioManager ?: return
        val player = mediaPlayer ?: return
        val bluetooth = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
        runCatching { player.setPreferredDevice(bluetooth) }
    }

    private fun requestAudioFocus() {
        val manager = audioManager ?: return
        val request = focusRequest ?: return
        manager.requestAudioFocus(request)
    }

    private fun updateSessionMetadata(track: MusicTrack, durationMs: Long? = null) {
        val builder = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, track.name)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, track.artist)
            .putString(MediaMetadata.METADATA_KEY_ALBUM, track.album)
        if (durationMs != null && durationMs > 0) {
            builder.putLong(MediaMetadata.METADATA_KEY_DURATION, durationMs)
        }
        artworkFor(track.coverUri)?.let { art ->
            builder.putBitmap(MediaMetadata.METADATA_KEY_ART, art)
            builder.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art)
        }
        mediaSession?.setMetadata(builder.build())
    }

    /** Small downsampled cover for the media card, cached per URI. */
    private fun artworkFor(uri: Uri?): Bitmap? {
        val path = uri?.path ?: return null
        if (uri == artworkUri) return artworkBitmap
        val bitmap = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            var sample = 1
            while (bounds.outWidth > 0 && bounds.outWidth / (sample * 2) >= ARTWORK_TARGET_PX) {
                sample *= 2
            }
            BitmapFactory.decodeFile(
                path,
                BitmapFactory.Options().apply { inSampleSize = sample },
            )
        }.getOrNull()
        artworkUri = uri
        artworkBitmap = bitmap
        return bitmap
    }

    private fun updateSessionPlaybackState(playing: Boolean) {
        val session = mediaSession ?: return
        val position = runCatching {
            mediaPlayer?.currentPosition?.toLong() ?: 0L
        }.getOrDefault(0L)
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or
                            PlaybackState.ACTION_PAUSE or
                            PlaybackState.ACTION_PLAY_PAUSE or
                            PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                            PlaybackState.ACTION_SKIP_TO_NEXT or
                            PlaybackState.ACTION_SEEK_TO or
                            PlaybackState.ACTION_STOP
                )
                .setState(
                    if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    position,
                    if (playing) 1f else 0f,
                )
                .build(),
        )
    }

    /** Keeps the media card's progress in sync while playing. */
    private fun startProgressUpdates() {
        progressJob?.cancel()
        progressJob = viewModelScope.launch {
            while (isActive) {
                updateSessionPlaybackState(_uiState.value.isPlaying)
                delay(500L)
            }
        }
    }

    private fun stopProgressUpdates() {
        progressJob?.cancel()
        progressJob = null
    }

    /** Mirrors the current playback state into the media notification. */
    private fun updatePlaybackNotification(track: MusicTrack?, playing: Boolean) {
        if (notificationSuppressed) return
        val context = playbackAppContext ?: return
        val resolved = track ?: _uiState.value.tracks.getOrNull(_uiState.value.playerTrackIndex)
        PlaybackService.update(
            context,
            PlaybackNotificationState(
                title = resolved?.name ?: AppMessages.emptyMusic,
                artist = resolved?.artist.orEmpty(),
                isPlaying = playing,
                hasTrack = resolved != null,
                coverPath = resolved?.coverUri?.path,
                sessionToken = mediaSession?.sessionToken,
            ),
        )
    }

    override fun onCleared() {
        mediaPlayer?.release()
        mediaPlayer = null
        audioManager?.let { manager ->
            focusRequest?.let { manager.abandonAudioFocusRequest(it) }
            audioDeviceCallback?.let { manager.unregisterAudioDeviceCallback(it) }
        }
        mediaSession?.release()
        mediaSession = null
        PlaybackBridge.onTogglePlay = null
        PlaybackBridge.onPrevious = null
        PlaybackBridge.onNext = null
        PlaybackBridge.onStop = null
        playbackAppContext?.let { PlaybackService.stop(it) }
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
            )
        }
}

private const val DECODE_CONCURRENCY = 3
private const val DECODE_FLUSH_SIZE = 16
private const val DECODE_FLUSH_MS = 120L
private const val SNAPSHOT_TRUST_MS = 10 * 60_000L
private const val FOREGROUND_REFRESH_MS = 5 * 60_000L
private const val ARTWORK_TARGET_PX = 256
