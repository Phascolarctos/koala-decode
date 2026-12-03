package top.monkeyfans.music.ui.main

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.monkeyfans.music.R
import top.monkeyfans.music.data.DefaultDataRepository
import top.monkeyfans.music.data.decoder.DecoderRegistry
import top.monkeyfans.music.data.model.DirectoryEntry
import top.monkeyfans.music.data.model.MusicTrack
import top.monkeyfans.music.data.model.RenameRecord
import top.monkeyfans.music.ui.theme.NcmDecodeTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Top-level pages shown in the header tab switcher. */
private enum class MainTab(val labelRes: Int) {
    Files(R.string.tab_files),
    Music(R.string.tab_music),
    Records(R.string.tab_records),
}

private const val ConfigSheetDecoders = "decoders"
private const val ConfigSheetSourceDirs = "source_dirs"
private const val ConfigSheetOutputDir = "output_dir"
private const val ConfigSheetScanning = "scanning"

/** Bottom space reserved in the music list for the floating player bar. */
private val PlayerBarSpace = 100.dp

@Composable
fun MainScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    MainScreen(
        modifier = modifier,
        viewModel = viewModel {
            MainScreenViewModel(DefaultDataRepository(context.applicationContext))
        },
    )
}

@Composable
private fun MainScreen(modifier: Modifier, viewModel: MainScreenViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // Refresh in the background when the app returns; the view model throttles it.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) viewModel.onForegroundRefresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val sourceDirPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) viewModel.onAddSourceDir(uri)
    }
    val outputDirPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) viewModel.onSetOutputDir(uri)
    }

    MainScreenContent(
        uiState = uiState,
        onAddSourceDir = { sourceDirPicker.launch(null) },
        onRemoveSourceDir = viewModel::onRemoveSourceDir,
        onSelectOutputDir = { outputDirPicker.launch(null) },
        onToggleFormat = viewModel::onToggleFormat,
        onRefresh = viewModel::onRefresh,
        onAddIgnoredDir = viewModel::onAddIgnoredDir,
        onRemoveIgnoredDir = viewModel::onRemoveIgnoredDir,
        onSearchQueryChange = viewModel::onSearchQueryChange,
        onToggleSelection = viewModel::onToggleSelection,
        onClearSelection = viewModel::clearSelection,
        onCancelDelete = viewModel::cancelDelete,
        onConfirmDelete = viewModel::confirmDelete,
        onDecode = { viewModel.onDecode(context, it) },
        onDecodeSelected = { viewModel.onDecodeSelected(context) },
        onCancelDecode = viewModel::onCancelDecode,
        onToggleTrackSelection = viewModel::onToggleTrackSelection,
        onClearTrackSelection = viewModel::clearTrackSelection,
        onSelectAllTracks = viewModel::selectAllTracks,
        onRequestDeleteTracks = { viewModel.requestDeleteTracks() },
        onToggleRecordSelection = viewModel::onToggleRecordSelection,
        onClearRecordSelection = viewModel::clearRecordSelection,
        onSelectAllRecords = viewModel::selectAllRecords,
        onRequestDeleteRecords = viewModel::requestDeleteRecords,
        onSelectFiles = viewModel::selectFiles,
        onSelectTracks = viewModel::selectTracks,
        onSelectRecords = viewModel::selectRecords,
        onTogglePlay = { viewModel.onTogglePlay(context) },
        onNextTrack = { viewModel.onNextTrack(context) },
        onPlayTrack = { index -> viewModel.onPlayTrack(context, index) },
        onCyclePlayMode = viewModel::onCyclePlayMode,
        onDismissError = viewModel::dismissError,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MainScreenContent(
    uiState: HomeUiState,
    onAddSourceDir: () -> Unit = {},
    onRemoveSourceDir: (Uri) -> Unit = {},
    onSelectOutputDir: () -> Unit = {},
    onToggleFormat: (String) -> Unit = {},
    onRefresh: () -> Unit = {},
    onAddIgnoredDir: (String) -> Unit = {},
    onRemoveIgnoredDir: (String) -> Unit = {},
    onSearchQueryChange: (String) -> Unit,
    onToggleSelection: (String) -> Unit,
    onClearSelection: () -> Unit = {},
    onCancelDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    onDecode: (DirectoryEntry) -> Unit,
    onDecodeSelected: () -> Unit = {},
    onCancelDecode: () -> Unit = {},
    onToggleTrackSelection: (String) -> Unit = {},
    onClearTrackSelection: () -> Unit = {},
    onSelectAllTracks: () -> Unit = {},
    onRequestDeleteTracks: () -> Unit = {},
    onToggleRecordSelection: (String) -> Unit = {},
    onClearRecordSelection: () -> Unit = {},
    onSelectAllRecords: () -> Unit = {},
    onRequestDeleteRecords: () -> Unit = {},
    onSelectFiles: (Set<String>) -> Unit = {},
    onSelectTracks: (Set<String>) -> Unit = {},
    onSelectRecords: (Set<String>) -> Unit = {},
    onTogglePlay: () -> Unit = {},
    onNextTrack: () -> Unit = {},
    onCyclePlayMode: () -> Unit = {},
    onPlayTrack: (Int) -> Unit = {},
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedTab by rememberSaveable { mutableStateOf(MainTab.Music) }
    var showSearch by rememberSaveable { mutableStateOf(false) }
    // Empty means "all formats"; otherwise a format such as NCM.
    var fileFormatFilter by rememberSaveable { mutableStateOf("") }
    var configSheet by rememberSaveable { mutableStateOf("") }
    val pagerState = rememberPagerState(
        initialPage = MainTab.Music.ordinal,
        pageCount = { MainTab.entries.size },
    )
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val fileSelection = uiState.selectedKeys.isNotEmpty()
    val trackSelection = uiState.selectedTrackIds.isNotEmpty()
    val recordSelection = uiState.selectedRecordIds.isNotEmpty()
    val selectionMode = fileSelection || trackSelection || recordSelection
    // Files whose format was disabled in config disappear from the page as well.
    val visibleFiles = remember(uiState.files, fileFormatFilter, uiState.enabledFormats) {
        uiState.files.filter { entry ->
            uiState.enabledFormats.any { entry.name.endsWith(".$it", ignoreCase = true) } &&
                (fileFormatFilter.isEmpty() ||
                    entry.name.endsWith(".$fileFormatFilter", ignoreCase = true))
        }
    }

    // A background refresh must not cover content that is already shown from the snapshot.
    val showLoading = uiState.isDecoding ||
        (uiState.isLoading && uiState.files.isEmpty() && uiState.tracks.isEmpty())

    val closeSearch = {
        showSearch = false
        onSearchQueryChange("")
    }
    BackHandler(enabled = showSearch) { closeSearch() }

    // Keep the pager and the header switcher in sync when swiping between pages.
    LaunchedEffect(pagerState.settledPage) {
        selectedTab = MainTab.entries[pagerState.settledPage]
    }

    // A selection belongs to the page it was started on; leave it behind when switching tabs.
    LaunchedEffect(selectedTab) {
        onClearSelection()
        onClearTrackSelection()
        onClearRecordSelection()
    }

    // Filtering changes which files are visible, so drop a stale selection.
    LaunchedEffect(fileFormatFilter) {
        onClearSelection()
    }

    // Drop a filter whose format was disabled in config.
    LaunchedEffect(uiState.enabledFormats) {
        if (fileFormatFilter.isNotEmpty() && fileFormatFilter !in uiState.enabledFormats) {
            fileFormatFilter = ""
        }
    }

    val genericError = stringResource(R.string.error_generic)
    val dismissLabel = stringResource(R.string.action_close)
    LaunchedEffect(uiState.error) {
        val error = uiState.error
        if (error == null) {
            snackbarHostState.currentSnackbarData?.dismiss()
        } else {
            snackbarHostState.showSnackbar(
                message = error.message ?: genericError,
                actionLabel = dismissLabel,
                duration = SnackbarDuration.Short,
            )
            onDismissError()
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val drawerWidth = minOf(360.dp, maxOf(240.dp, maxWidth * 0.7f), maxWidth)
        val drawerWidthPx = with(LocalDensity.current) { drawerWidth.toPx() }
        var drawerProgress by remember { mutableFloatStateOf(0f) }
        val drawerOpen by remember { derivedStateOf { drawerProgress > 0f } }
        val drawerMotion = spring<Float>(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow)
        var drawerAnimationJob by remember { mutableStateOf<Job?>(null) }
        val animateDrawer: (Float) -> Unit = { target ->
            drawerAnimationJob?.cancel()
            drawerAnimationJob = scope.launch {
                animate(drawerProgress, target, animationSpec = drawerMotion) { value, _ ->
                    drawerProgress = value
                }
            }
        }
        val openDrawer: () -> Unit = { animateDrawer(1f) }
        val closeDrawer: () -> Unit = { animateDrawer(0f) }
        val currentDrawerWidthPx by rememberUpdatedState(drawerWidthPx)
        val drawerDrag = rememberDraggableState { delta ->
            drawerAnimationJob?.cancel()
            drawerAnimationJob = null
            drawerProgress = (drawerProgress + delta / currentDrawerWidthPx).coerceIn(0f, 1f)
        }
        BackHandler(enabled = drawerOpen) { closeDrawer() }

        Box(modifier = Modifier.fillMaxSize()) {
            // Main content slides right as the config panel comes out.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { translationX = drawerProgress * drawerWidthPx },
            ) {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    topBar = {
                        if (selectionMode) {
                            when {
                                fileSelection -> SelectionTopAppBar(
                                    count = uiState.selectedKeys.size,
                                    actionLabel = stringResource(R.string.selection_decode),
                                    onClear = onClearSelection,
                                    onSelectAll = { onSelectFiles(visibleFiles.map { it.key }.toSet()) },
                                    onAction = onDecodeSelected,
                                )

                                trackSelection -> SelectionTopAppBar(
                                    count = uiState.selectedTrackIds.size,
                                    actionLabel = stringResource(R.string.selection_delete),
                                    onClear = onClearTrackSelection,
                                    onSelectAll = onSelectAllTracks,
                                    onAction = onRequestDeleteTracks,
                                )

                                else -> SelectionTopAppBar(
                                    count = uiState.selectedRecordIds.size,
                                    actionLabel = stringResource(R.string.selection_delete),
                                    onClear = onClearRecordSelection,
                                    onSelectAll = onSelectAllRecords,
                                    onAction = onRequestDeleteRecords,
                                )
                            }
                        } else {
                            CenterAlignedTopAppBar(
                                title = {
                                    MainTabSwitcher(
                                        pagerState = pagerState,
                                        onSelect = { index ->
                                            scope.launch { pagerState.animateScrollToPage(index) }
                                        },
                                    )
                                },
                                navigationIcon = {
                                    IconButton(onClick = openDrawer) {
                                        Icon(
                                            Icons.Rounded.Menu,
                                            contentDescription = stringResource(R.string.action_config),
                                        )
                                    }
                                },
                                actions = {
                                    // Only the search action is here, on every tab, so the
                                    // app bar keeps a constant width and the centred tab
                                    // switcher never shifts. The format filter lives on the
                                    // files page's own second row.
                                    IconButton(onClick = { showSearch = true }) {
                                        Icon(
                                            Icons.Rounded.Search,
                                            contentDescription = stringResource(R.string.action_search),
                                        )
                                    }
                                },
                            )
                        }
                    },
                    snackbarHost = {
                        // Keeps hints and errors above the floating player bar.
                        SnackbarHost(
                            hostState = snackbarHostState,
                            modifier = Modifier.padding(bottom = PlayerBarSpace),
                        )
                    },
                ) { innerPadding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                    ) {
                        if (showLoading) {
                            val progress = if (uiState.decodeTotal > 0) {
                                uiState.decodeDone.toFloat() / uiState.decodeTotal
                            } else null
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (progress != null) {
                                    LinearProgressIndicator(
                                        progress = { progress },
                                        modifier = Modifier.weight(1f),
                                    )
                                } else {
                                    LinearProgressIndicator(modifier = Modifier.weight(1f))
                                }
                                if (progress != null) {
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "${uiState.decodeDone}/${uiState.decodeTotal}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    TextButton(
                                        onClick = onCancelDecode,
                                        modifier = Modifier.widthIn(min = 0.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp),
                                    ) {
                                        Text(
                                            stringResource(R.string.action_stop),
                                            style = MaterialTheme.typography.labelMedium,
                                        )
                                    }
                                }
                            }
                        }

                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .testTag("pager"),
                            // Keep the neighbouring pages composed so a swipe does not pay
                            // for a full-screen list composition on its first frame.
                            beyondViewportPageCount = 1,
                            key = { page -> MainTab.entries[page].name },
                        ) { page ->
                            when (MainTab.entries[page]) {
                                MainTab.Files -> FileList(
                                    files = visibleFiles,
                                    selectedKeys = uiState.selectedKeys,
                                    onToggleSelection = onToggleSelection,
                                    onSelectAll = { onSelectFiles(visibleFiles.map { it.key }.toSet()) },
                                    onDecode = onDecode,
                                    formatFilter = fileFormatFilter,
                                    enabledFormats = uiState.enabledFormats.sorted(),
                                    onSelectFilter = { fileFormatFilter = it },
                                    emptyText = when {
                                        uiState.isLoading -> stringResource(R.string.empty_scanning)
                                        uiState.enabledFormats.isEmpty() ->
                                            stringResource(R.string.empty_no_decoders)

                                        fileFormatFilter.isEmpty() ->
                                            stringResource(R.string.empty_no_files)

                                        else -> stringResource(
                                            R.string.empty_no_format_files,
                                            fileFormatFilter,
                                        )
                                    },
                                )

                                MainTab.Music -> MusicTrackList(
                                    tracks = uiState.tracks,
                                    selectedIds = uiState.selectedTrackIds,
                                    playingIndex = if (uiState.hasActiveTrack) {
                                        uiState.playerTrackIndex
                                    } else {
                                        -1
                                    },
                                    loading = uiState.isLoading,
                                    onToggleSelection = onToggleTrackSelection,
                                    onSelectAll = onSelectAllTracks,
                                    onPlayTrack = onPlayTrack,
                                )

                                MainTab.Records -> RecordList(
                                    records = uiState.records,
                                    selectedIds = uiState.selectedRecordIds,
                                    onToggleSelection = onToggleRecordSelection,
                                    onSelectAll = onSelectAllRecords,
                                )
                            }
                        }
                    }
                }

                // Floating mini player: drawn over the pager so the list scrolls behind
                // it. The music list reserves bottom padding for it.
                AnimatedVisibility(
                    visible = pagerState.currentPage == MainTab.Music.ordinal,
                    enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                    exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding(),
                ) {
                    AudioPlayerBar(
                        track = uiState.tracks.getOrNull(uiState.playerTrackIndex),
                        isPlaying = uiState.isPlaying,
                        playMode = uiState.playMode,
                        onTogglePlay = onTogglePlay,
                        onNext = onNextTrack,
                        onCyclePlayMode = onCyclePlayMode,
                    )
                }

                // Full-screen search page that slides in from the right.
                AnimatedVisibility(
                    visible = showSearch,
                    enter = slideInHorizontally(initialOffsetX = { it }),
                    exit = slideOutHorizontally(targetOffsetX = { it }),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    SearchPage(
                        tab = selectedTab,
                        uiState = uiState,
                        onQueryChange = onSearchQueryChange,
                        onClose = closeSearch,
                        onToggleFileSelection = onToggleSelection,
                        onClearFileSelection = onClearSelection,
                        onSelectAllFiles = onSelectFiles,
                        onDecode = onDecode,
                        onDecodeSelected = onDecodeSelected,
                        onToggleTrackSelection = onToggleTrackSelection,
                        onClearTrackSelection = onClearTrackSelection,
                        onSelectAllTracks = onSelectTracks,
                        onPlayTrack = { track ->
                            onPlayTrack(uiState.tracks.indexOfFirst { it.id == track.id })
                        },
                        onRequestDeleteTracks = onRequestDeleteTracks,
                        onToggleRecordSelection = onToggleRecordSelection,
                        onClearRecordSelection = onClearRecordSelection,
                        onSelectAllRecords = onSelectRecords,
                        onRequestDeleteRecords = onRequestDeleteRecords,
                    )
                }
            }

            // Tap the visible main area to dismiss the config panel.
            if (drawerOpen) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { closeDrawer() },
                )
            }

            // Floating config panel, sliding in from the left.
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxHeight()
                    .width(drawerWidth)
                    .graphicsLayer { translationX = (drawerProgress - 1f) * drawerWidthPx }
                    .draggable(
                        orientation = Orientation.Horizontal,
                        state = drawerDrag,
                        onDragStopped = { velocity ->
                            val target = if (velocity < -300f || drawerProgress < 0.5f) 0f else 1f
                            animateDrawer(target)
                        },
                    )
                    .systemBarsPadding()
                    .padding(start = 8.dp, top = 8.dp, bottom = 8.dp),
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    tonalElevation = 2.dp,
                ) {
                    ConfigDrawerContent(
                        onOpenSheet = { configSheet = it },
                        onRefresh = onRefresh,
                    )
                }
            }
        }
    }

    val deletingRecords = uiState.pendingDeleteRecords.isNotEmpty() &&
            uiState.pendingDelete.isEmpty() && uiState.pendingDeleteTracks.isEmpty()
    val deleteNames = when {
        uiState.pendingDelete.isNotEmpty() -> uiState.pendingDelete.map { it.name }
        uiState.pendingDeleteTracks.isNotEmpty() ->
            uiState.pendingDeleteTracks.map { "${it.name}.${it.format}" }

        else -> uiState.pendingDeleteRecords.map { it.oldName }
    }
    if (deleteNames.isNotEmpty()) {
        val deleteTarget = stringResource(
            if (deletingRecords) R.string.delete_target_records else R.string.delete_target_files,
        )
        val listSeparator = stringResource(R.string.list_separator)
        AlertDialog(
            onDismissRequest = onCancelDelete,
            title = {
                Text(stringResource(R.string.delete_title, deleteNames.size, deleteTarget))
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (deletingRecords) {
                        Text(
                            text = stringResource(R.string.delete_records_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = deleteNames.joinToString(listSeparator),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            confirmButton = {
                Button(onClick = onConfirmDelete) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = onCancelDelete) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (configSheet.isNotEmpty()) {
        ConfigBottomSheet(
            sheet = configSheet,
            uiState = uiState,
            onDismiss = { configSheet = "" },
            onToggleFormat = onToggleFormat,
            onAddSourceDir = onAddSourceDir,
            onRemoveSourceDir = onRemoveSourceDir,
            onSelectOutputDir = onSelectOutputDir,
            onAddIgnoredDir = onAddIgnoredDir,
            onRemoveIgnoredDir = onRemoveIgnoredDir,
        )
    }
}

/** Pill-style page switcher in the top app bar, 40dp tall per the M3 segmented button. */
@Composable
private fun MainTabSwitcher(
    pagerState: PagerState,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabs = MainTab.entries
    val labelStyle = MaterialTheme.typography.labelLarge
    val segmentWidth = 58.dp
    // Match the previous label height (line height plus 6dp padding on each side) so the
    // pill still scales with the system font size.
    val segmentHeight = with(LocalDensity.current) { labelStyle.lineHeight.toDp() + 12.dp }
    val segmentWidthPx = with(LocalDensity.current) { segmentWidth.toPx() }
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Box(modifier = Modifier.padding(4.dp)) {
            // Read the pager position inside the layer block so the pill tracks the drag
            // without recomposing every frame; only the layer is invalidated.
            Box(
                modifier = Modifier
                    .width(segmentWidth)
                    .height(segmentHeight)
                    .graphicsLayer {
                        translationX =
                            (pagerState.currentPage + pagerState.currentPageOffsetFraction) *
                                segmentWidthPx
                    }
                    .background(MaterialTheme.colorScheme.surface, CircleShape),
            )
            Row {
                tabs.forEachIndexed { index, tab ->
                    val selected = pagerState.currentPage == index
                    Box(
                        modifier = Modifier
                            .width(segmentWidth)
                            .height(segmentHeight)
                            .clip(CircleShape)
                            .selectable(
                                selected = selected,
                                role = Role.Tab,
                                onClick = { onSelect(index) },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(tab.labelRes),
                            style = labelStyle,
                            color = if (selected) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/** Half-width configuration panel shown inside the navigation drawer. */
@Composable
private fun ConfigDrawerContent(
    onOpenSheet: (String) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.config_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )

        ConfigCard {
            ConfigMenuRow(
                icon = Icons.Rounded.SwapHoriz,
                iconTint = MaterialTheme.colorScheme.primary,
                title = stringResource(R.string.config_decoders),
                onClick = { onOpenSheet(ConfigSheetDecoders) },
            )
            ConfigMenuRow(
                icon = Icons.Rounded.Folder,
                iconTint = MaterialTheme.colorScheme.secondary,
                title = stringResource(R.string.config_source_dirs),
                onClick = { onOpenSheet(ConfigSheetSourceDirs) },
            )
            ConfigMenuRow(
                icon = Icons.Rounded.FolderOpen,
                iconTint = MaterialTheme.colorScheme.tertiary,
                title = stringResource(R.string.config_output_dir),
                onClick = { onOpenSheet(ConfigSheetOutputDir) },
            )
            ConfigMenuRow(
                icon = Icons.Rounded.Tune,
                iconTint = MaterialTheme.colorScheme.secondary,
                title = stringResource(R.string.config_scanning),
                onClick = { onOpenSheet(ConfigSheetScanning) },
            )
            ConfigMenuRow(
                icon = Icons.Rounded.Refresh,
                iconTint = MaterialTheme.colorScheme.primary,
                title = stringResource(R.string.config_rescan),
                onClick = onRefresh,
            )
        }
    }
}

@Composable
private fun ConfigMenuRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ConfigCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(content = content)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConfigBottomSheet(
    sheet: String,
    uiState: HomeUiState,
    onDismiss: () -> Unit,
    onToggleFormat: (String) -> Unit,
    onAddSourceDir: () -> Unit,
    onRemoveSourceDir: (Uri) -> Unit,
    onSelectOutputDir: () -> Unit,
    onAddIgnoredDir: (String) -> Unit,
    onRemoveIgnoredDir: (String) -> Unit,
) {
    var addingIgnoredDir by remember(sheet) { mutableStateOf(false) }
    var ignoredDirName by remember(sheet) { mutableStateOf("") }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .testTag("configSheet")
                .padding(bottom = 24.dp),
        ) {
            when (sheet) {
                ConfigSheetDecoders -> {
                    SheetHeader(
                        icon = Icons.Rounded.SwapHoriz,
                        iconTint = MaterialTheme.colorScheme.primary,
                        title = stringResource(R.string.config_decoders),
                    )
                    supportedFormats.forEach { format ->
                        ListItem(
                            leadingContent = {
                                Icon(
                                    Icons.Rounded.MusicNote,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            },
                            headlineContent = {
                                Text(format, style = MaterialTheme.typography.bodyLarge)
                            },
                            trailingContent = {
                                Switch(
                                    checked = format in uiState.enabledFormats,
                                    onCheckedChange = { onToggleFormat(format) },
                                )
                            },
                            modifier = Modifier.clickable { onToggleFormat(format) },
                        )
                    }
                }

                ConfigSheetSourceDirs -> {
                    SheetHeader(
                        icon = Icons.Rounded.Folder,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        title = stringResource(R.string.config_source_dirs),
                    )
                    if (uiState.sourceDirs.isEmpty()) {
                        Text(
                            text = stringResource(R.string.config_no_source_dirs),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                        )
                    } else {
                        uiState.sourceDirs.forEach { uri ->
                            ListItem(
                                leadingContent = {
                                    Icon(
                                        Icons.Rounded.Folder,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                    )
                                },
                                headlineContent = {
                                    Text(
                                        text = DocumentsContract.getTreeDocumentId(uri) ?: uri.toString(),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                },
                                trailingContent = {
                                    IconButton(onClick = { onRemoveSourceDir(uri) }) {
                                        Icon(
                                            Icons.Rounded.Close,
                                            contentDescription = stringResource(R.string.config_remove_dir),
                                        )
                                    }
                                },
                            )
                        }
                    }
                    ListItem(
                        leadingContent = {
                            Icon(
                                Icons.Rounded.CreateNewFolder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        },
                        headlineContent = {
                            Text(
                                stringResource(R.string.config_add_source_dir),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        },
                        modifier = Modifier.clickable(onClick = onAddSourceDir),
                    )
                }

                ConfigSheetOutputDir -> {
                    SheetHeader(
                        icon = Icons.Rounded.FolderOpen,
                        iconTint = MaterialTheme.colorScheme.tertiary,
                        title = stringResource(R.string.config_output_dir),
                    )
                    ListItem(
                        leadingContent = {
                            Icon(
                                Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                            )
                        },
                        headlineContent = {
                            Text(
                                text = uiState.outputDir?.let { DocumentsContract.getTreeDocumentId(it) }
                                    ?: stringResource(R.string.config_no_output_dir),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        },
                    )
                    ListItem(
                        leadingContent = {
                            Icon(
                                Icons.Rounded.CreateNewFolder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        },
                        headlineContent = {
                            Text(
                                stringResource(R.string.config_choose_dir),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        },
                        modifier = Modifier.clickable(onClick = onSelectOutputDir),
                    )
                }

                ConfigSheetScanning -> {
                    SheetHeader(
                        icon = Icons.Rounded.Tune,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        title = stringResource(R.string.config_scanning),
                    )
                    Text(
                        text = stringResource(R.string.config_scanning_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                    )
                    uiState.ignoredDirs.sorted().forEach { name ->
                        ListItem(
                            leadingContent = {
                                Icon(
                                    Icons.Rounded.FolderOff,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                )
                            },
                            headlineContent = {
                                Text(name, style = MaterialTheme.typography.bodyMedium)
                            },
                            trailingContent = {
                                IconButton(onClick = { onRemoveIgnoredDir(name) }) {
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.config_remove_dir),
                                    )
                                }
                            },
                        )
                    }
                    ListItem(
                        leadingContent = {
                            Icon(
                                Icons.Rounded.CreateNewFolder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        },
                        headlineContent = {
                            Text(
                                stringResource(R.string.config_add_ignored_dir),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        },
                        modifier = Modifier.clickable { addingIgnoredDir = true },
                    )
                }
            }

            if (addingIgnoredDir) {
                AlertDialog(
                    onDismissRequest = {
                        addingIgnoredDir = false
                        ignoredDirName = ""
                    },
                    title = { Text(stringResource(R.string.config_add_ignored_dir)) },
                    text = {
                        OutlinedTextField(
                            value = ignoredDirName,
                            onValueChange = { ignoredDirName = it },
                            singleLine = true,
                            label = { Text(stringResource(R.string.config_ignored_dir_name)) },
                            placeholder = {
                                Text(stringResource(R.string.config_ignored_dir_example))
                            },
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                onAddIgnoredDir(ignoredDirName)
                                addingIgnoredDir = false
                                ignoredDirName = ""
                            },
                            enabled = ignoredDirName.isNotBlank(),
                        ) {
                            Text(stringResource(R.string.action_add))
                        }
                    },
                    dismissButton = {
                        TextButton(
                            onClick = {
                                addingIgnoredDir = false
                                ignoredDirName = ""
                            },
                        ) {
                            Text(stringResource(R.string.action_cancel))
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun SheetHeader(icon: ImageVector, iconTint: Color, title: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = iconTint)
        Spacer(Modifier.width(12.dp))
        Text(title, style = MaterialTheme.typography.titleLarge)
    }
}

/** Contextual top app bar shown while one or more items are selected. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionTopAppBar(
    count: Int,
    actionLabel: String,
    onClear: () -> Unit,
    onSelectAll: () -> Unit,
    onAction: () -> Unit,
    windowInsets: WindowInsets = TopAppBarDefaults.windowInsets,
) {
    TopAppBar(
        windowInsets = windowInsets,
        title = {
            Text(
                text = stringResource(R.string.selection_count, count),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        navigationIcon = {
            IconButton(onClick = onClear) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.action_cancel),
                )
            }
        },
        actions = {
            TextButton(
                onClick = onSelectAll,
                modifier = Modifier.widthIn(min = 0.dp),
                contentPadding = PaddingValues(horizontal = 8.dp),
            ) {
                Text(
                    stringResource(R.string.action_select_all),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            FilledTonalButton(
                onClick = onAction,
                modifier = Modifier.widthIn(min = 0.dp),
                contentPadding = PaddingValues(horizontal = 12.dp),
            ) {
                Text(actionLabel, style = MaterialTheme.typography.labelMedium)
            }
            Spacer(Modifier.width(4.dp))
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            navigationIconContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            titleContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            actionIconContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
    )
}

/** Compact search input used on the search page. */
@Composable
private fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
        keyboardController?.show()
    }
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .height(44.dp)
            .focusRequester(focusRequester)
            .testTag("search"),
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(
            color = MaterialTheme.colorScheme.onSurface,
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { keyboardController?.hide() }),
        interactionSource = interactionSource,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        decorationBox = { innerTextField ->
            TextFieldDefaults.DecorationBox(
                value = value,
                innerTextField = innerTextField,
                enabled = true,
                singleLine = true,
                visualTransformation = VisualTransformation.None,
                interactionSource = interactionSource,
                placeholder = { Text(placeholder) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                shape = MaterialTheme.shapes.medium,
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                    errorIndicatorColor = Color.Transparent,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    errorContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            )
        },
    )
}

/** Full-screen search page for the current tab, with multi-select batch actions. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchPage(
    tab: MainTab,
    uiState: HomeUiState,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
    onToggleFileSelection: (String) -> Unit,
    onClearFileSelection: () -> Unit,
    onSelectAllFiles: (Set<String>) -> Unit,
    onDecode: (DirectoryEntry) -> Unit,
    onDecodeSelected: () -> Unit,
    onToggleTrackSelection: (String) -> Unit,
    onClearTrackSelection: () -> Unit,
    onSelectAllTracks: (Set<String>) -> Unit,
    onPlayTrack: (MusicTrack) -> Unit,
    onRequestDeleteTracks: () -> Unit,
    onToggleRecordSelection: (String) -> Unit,
    onClearRecordSelection: () -> Unit,
    onSelectAllRecords: (Set<String>) -> Unit,
    onRequestDeleteRecords: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val query = uiState.searchQuery
    val hasQuery = query.isNotBlank()
    val fileResults = remember(uiState.files, query, uiState.enabledFormats) {
        if (!hasQuery) {
            emptyList()
        } else {
            uiState.files.filter { entry ->
                uiState.enabledFormats.any { entry.name.endsWith(".$it", ignoreCase = true) } &&
                    entry.name.contains(query, ignoreCase = true)
            }
        }
    }
    val trackResults = remember(uiState.tracks, query) {
        if (!hasQuery) {
            emptyList()
        } else {
            uiState.tracks.filter { track ->
                track.name.contains(query, ignoreCase = true) ||
                    track.artist.contains(query, ignoreCase = true) ||
                    track.album.contains(query, ignoreCase = true)
            }
        }
    }
    val recordResults = remember(uiState.records, query) {
        if (!hasQuery) {
            emptyList()
        } else {
            uiState.records.filter { record ->
                record.oldName.contains(query, ignoreCase = true) ||
                    record.newName.contains(query, ignoreCase = true)
            }
        }
    }

    val selectedCount = when (tab) {
        MainTab.Files -> uiState.selectedKeys.size
        MainTab.Music -> uiState.selectedTrackIds.size
        MainTab.Records -> uiState.selectedRecordIds.size
    }
    val selecting = selectedCount > 0
    val prompt = stringResource(
        when (tab) {
            MainTab.Files -> R.string.search_files_prompt
            MainTab.Music -> R.string.search_music_prompt
            MainTab.Records -> R.string.search_records_prompt
        },
    )
    val noResults = stringResource(
        when (tab) {
            MainTab.Files -> R.string.search_no_files
            MainTab.Music -> R.string.search_no_music
            MainTab.Records -> R.string.search_no_records
        },
    )
    val searchHint = stringResource(
        when (tab) {
            MainTab.Files -> R.string.search_files_hint
            MainTab.Music -> R.string.search_music_hint
            MainTab.Records -> R.string.search_records_hint
        },
    )
    val empty = !hasQuery || when (tab) {
        MainTab.Files -> fileResults.isEmpty()
        MainTab.Music -> trackResults.isEmpty()
        MainTab.Records -> recordResults.isEmpty()
    }
    val playingTrackId = if (uiState.hasActiveTrack) {
        uiState.tracks.getOrNull(uiState.playerTrackIndex)?.id
    } else {
        null
    }

    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding(),
        ) {
            if (selecting) {
                SelectionTopAppBar(
                    count = selectedCount,
                    actionLabel = stringResource(
                        if (tab == MainTab.Files) {
                            R.string.selection_decode
                        } else {
                            R.string.selection_delete
                        },
                    ),
                    onClear = when (tab) {
                        MainTab.Files -> onClearFileSelection
                        MainTab.Music -> onClearTrackSelection
                        MainTab.Records -> onClearRecordSelection
                    },
                    onSelectAll = {
                        when (tab) {
                            MainTab.Files -> onSelectAllFiles(fileResults.map { it.key }.toSet())
                            MainTab.Music -> onSelectAllTracks(trackResults.map { it.id }.toSet())
                            MainTab.Records -> onSelectAllRecords(recordResults.map { it.id }.toSet())
                        }
                    },
                    onAction = when (tab) {
                        MainTab.Files -> onDecodeSelected
                        MainTab.Music -> onRequestDeleteTracks
                        MainTab.Records -> onRequestDeleteRecords
                    },
                    // The search page already applies system bar padding to its column.
                    windowInsets = WindowInsets(0, 0, 0, 0),
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onClose) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                    SearchField(
                        value = query,
                        onValueChange = onQueryChange,
                        modifier = Modifier.weight(1f),
                        placeholder = searchHint,
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("searchResults"),
                contentPadding = PaddingValues(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (empty) {
                    item { EmptyState(if (hasQuery) noResults else prompt, Modifier.fillParentMaxSize()) }
                } else {
                    when (tab) {
                        MainTab.Files -> itemsIndexed(
                            fileResults,
                            key = { _, entry -> entry.key },
                        ) { index, entry ->
                            FileRow(
                                entry = entry,
                                selected = entry.key in uiState.selectedKeys,
                                selectionMode = uiState.selectedKeys.isNotEmpty(),
                                onToggleSelection = { onToggleFileSelection(entry.key) },
                                onLongClick = { onSelectAllFiles(fileResults.map { it.key }.toSet()) },
                                onDecode = { onDecode(entry) },
                                modifier = Modifier.animateItem(),
                            )
                            if (index < fileResults.lastIndex) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }

                        MainTab.Music -> itemsIndexed(
                            trackResults,
                            key = { _, track -> track.id },
                        ) { index, track ->
                            MusicTrackRow(
                                track = track,
                                selected = track.id in uiState.selectedTrackIds,
                                playing = track.id == playingTrackId,
                                selectionMode = uiState.selectedTrackIds.isNotEmpty(),
                                onToggleSelection = { onToggleTrackSelection(track.id) },
                                onPlay = { onPlayTrack(track) },
                                onLongClick = { onSelectAllTracks(trackResults.map { it.id }.toSet()) },
                                modifier = Modifier.animateItem(),
                            )
                            if (index < trackResults.lastIndex) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }

                        MainTab.Records -> itemsIndexed(
                            recordResults,
                            key = { _, record -> record.id },
                        ) { index, record ->
                            RecordRow(
                                record = record,
                                selected = record.id in uiState.selectedRecordIds,
                                selectionMode = uiState.selectedRecordIds.isNotEmpty(),
                                onToggleSelection = { onToggleRecordSelection(record.id) },
                                onLongClick = { onSelectAllRecords(recordResults.map { it.id }.toSet()) },
                                modifier = Modifier.animateItem(),
                            )
                            if (index < recordResults.lastIndex) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Soft top edge so rows fade into the page background instead of being cut off. */
@Composable
private fun TopScrollFade(listState: LazyListState, modifier: Modifier = Modifier) {
    val scrolled by remember(listState) {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0
        }
    }
    AnimatedVisibility(
        visible = scrolled,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.background,
                            Color.Transparent,
                        ),
                    ),
                ),
        )
    }
}

@Composable
private fun FileList(
    files: List<DirectoryEntry>,
    selectedKeys: Set<String>,
    onToggleSelection: (String) -> Unit,
    onSelectAll: () -> Unit,
    onDecode: (DirectoryEntry) -> Unit,
    formatFilter: String,
    enabledFormats: List<String>,
    onSelectFilter: (String) -> Unit,
    modifier: Modifier = Modifier,
    emptyText: String,
) {
    val listState = rememberLazyListState()
    Column(modifier = modifier.fillMaxSize()) {
        // The format filter gets its own row so the top bar stays identical on every tab.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FormatFilterChip(
                label = stringResource(R.string.filter_all),
                selected = formatFilter.isEmpty(),
                onClick = { onSelectFilter("") },
            )
            enabledFormats.forEach { format ->
                FormatFilterChip(
                    label = format,
                    selected = formatFilter == format,
                    onClick = { onSelectFilter(format) },
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("fileList"),
                contentPadding = PaddingValues(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (files.isEmpty()) {
                    item { EmptyState(emptyText, Modifier.fillParentMaxSize()) }
                } else {
                    itemsIndexed(files, key = { _, entry -> entry.key }) { index, entry ->
                        FileRow(
                            entry = entry,
                            selected = entry.key in selectedKeys,
                            selectionMode = selectedKeys.isNotEmpty(),
                            onToggleSelection = { onToggleSelection(entry.key) },
                            onLongClick = onSelectAll,
                            onDecode = { onDecode(entry) },
                            modifier = Modifier.animateItem(),
                        )
                        if (index < files.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
            TopScrollFade(listState, Modifier.align(Alignment.TopCenter))
        }
    }
}

@Composable
private fun FormatFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, style = MaterialTheme.typography.labelLarge) },
        leadingIcon = if (selected) {
            { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
        } else null,
    )
}

@Composable
private fun FileRow(
    entry: DirectoryEntry,
    selected: Boolean,
    selectionMode: Boolean,
    onToggleSelection: () -> Unit,
    onLongClick: () -> Unit,
    onDecode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ListItem(
        colors = ListItemDefaults.colors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                Color.Transparent
            },
        ),
        leadingContent = if (selectionMode) {
            // Read-only indicator: the row's clickable handles the tap, so the
            // checkbox must not toggle the same item a second time.
            { Checkbox(checked = selected, onCheckedChange = null) }
        } else null,
        headlineContent = {
            Text(
                text = entry.name.substringBeforeLast('.', entry.name),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        supportingContent = {
            val size = remember(entry.size) { entry.size?.let(::formatSize) ?: "-" }
            val time = remember(entry.lastModifiedTime) { formatTime(entry.lastModifiedTime) }
            Text(
                text = "$time · $size",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = entryType(entry),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (DecoderRegistry.find(entry) != null) {
                    Spacer(Modifier.width(8.dp))
                    FilledTonalButton(onClick = onDecode) {
                        Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            stringResource(R.string.action_decode),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        },
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onToggleSelection,
                onLongClick = onLongClick,
            ),
    )
}

@Composable
private fun MusicTrackList(
    tracks: List<MusicTrack>,
    selectedIds: Set<String>,
    playingIndex: Int,
    loading: Boolean,
    onToggleSelection: (String) -> Unit,
    onSelectAll: () -> Unit,
    onPlayTrack: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    val barSpacePx = with(density) { PlayerBarSpace.roundToPx() }
    // Keep the current track centred in the area the floating player bar leaves free,
    // including when shuffle or an automatic advance moves playback to another row.
    LaunchedEffect(playingIndex, tracks.size) {
        if (playingIndex !in tracks.indices) return@LaunchedEffect
        val info = listState.layoutInfo
        // Rows are uniform, so one visible row gives a good estimate for centring.
        val rowHeight = info.visibleItemsInfo.firstOrNull()?.size ?: 0
        val centerOffset =
            (info.viewportEndOffset - info.viewportStartOffset - barSpacePx) / 2 - rowHeight / 2
        listState.animateScrollToItem(index = playingIndex, scrollOffset = -centerOffset)
    }
    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            // Same gutter and dividers as the files page; ListItem supplies the 16dp inset.
            // The bottom inset keeps the last row clear of the floating player bar.
            contentPadding = PaddingValues(top = 4.dp, bottom = PlayerBarSpace),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (tracks.isEmpty()) {
                item {
                    EmptyState(
                        text = if (loading) {
                            stringResource(R.string.empty_scanning)
                        } else {
                            stringResource(R.string.empty_no_music_files)
                        },
                        modifier = Modifier.fillParentMaxSize(),
                    )
                }
            } else {
                itemsIndexed(tracks, key = { _, track -> track.id }) { index, track ->
                    MusicTrackRow(
                        track = track,
                        selected = track.id in selectedIds,
                        playing = index == playingIndex,
                        selectionMode = selectedIds.isNotEmpty(),
                        onToggleSelection = { onToggleSelection(track.id) },
                        onPlay = { onPlayTrack(index) },
                        onLongClick = onSelectAll,
                        modifier = Modifier.animateItem(),
                    )
                    if (index < tracks.lastIndex) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
        TopScrollFade(listState, Modifier.align(Alignment.TopCenter))
    }
}

@Composable
private fun MusicTrackRow(
    track: MusicTrack,
    selected: Boolean,
    playing: Boolean,
    selectionMode: Boolean,
    onToggleSelection: () -> Unit,
    onPlay: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ListItem(
        colors = ListItemDefaults.colors(
            containerColor = if (selected || playing) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                Color.Transparent
            },
        ),
        leadingContent = if (selectionMode) {
            // Read-only indicator: the row's clickable handles the tap.
            { Checkbox(checked = selected, onCheckedChange = null) }
        } else {
            { CoverImage(track.coverUri, Modifier.size(48.dp)) }
        },
        headlineContent = {
            Text(
                text = track.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        supportingContent = {
            val subtitle =
                if (track.album.isNotBlank()) "${track.artist} · ${track.album}" else track.artist
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = {
            Text(
                text = track.format,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        },
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(
                // A plain tap plays the track; only a long press selects (all).
                // Once already selecting, taps toggle the checkbox as usual.
                onClick = if (selectionMode) onToggleSelection else onPlay,
                onLongClick = onLongClick,
            ),
    )
}

@Composable
private fun RecordList(
    records: List<RenameRecord>,
    selectedIds: Set<String>,
    onToggleSelection: (String) -> Unit,
    onSelectAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            // RecordRow's ListItem supplies the 16dp gutter itself.
            contentPadding = PaddingValues(vertical = 4.dp),
        ) {
            if (records.isEmpty()) {
                item { EmptyState(stringResource(R.string.empty_no_records), Modifier.fillParentMaxSize()) }
            } else {
                itemsIndexed(records, key = { _, record -> record.id }) { index, record ->
                    RecordRow(
                        record = record,
                        selected = record.id in selectedIds,
                        selectionMode = selectedIds.isNotEmpty(),
                        onToggleSelection = { onToggleSelection(record.id) },
                        onLongClick = onSelectAll,
                        modifier = Modifier.animateItem(),
                    )
                    if (index < records.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                    }
                }
            }
        }
        TopScrollFade(listState, Modifier.align(Alignment.TopCenter))
    }
}

@Composable
private fun RecordRow(
    record: RenameRecord,
    selected: Boolean,
    selectionMode: Boolean,
    onToggleSelection: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val statusColor = if (record.success) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.error
    }
    val decodeFailed = stringResource(R.string.record_decode_failed)
    // Records saved before format/size were tracked have no useful change line.
    val change = remember(record, decodeFailed) {
        val oldSize = record.oldSize?.let(::formatSize)
        val newSize = record.newSize?.let(::formatSize)
        val hasChangeInfo = record.oldFormat.isNotBlank() || record.newFormat.isNotBlank() ||
                record.oldSize != null || record.newSize != null
        when {
            !record.success -> record.errorMessage.ifBlank { decodeFailed }
            hasChangeInfo -> buildString {
                append(record.oldFormat.ifBlank { "?" })
                if (oldSize != null) append(" $oldSize")
                append(" → ")
                append(record.newFormat.ifBlank { "?" })
                if (newSize != null) append(" $newSize")
            }

            else -> null
        }
    }
    val formattedTime = remember(record.time) { formatTime(record.time) }

    ListItem(
        colors = ListItemDefaults.colors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                Color.Transparent
            },
        ),
        leadingContent = if (selectionMode) {
            // Read-only indicator: the row's clickable handles the tap.
            { Checkbox(checked = selected, onCheckedChange = null) }
        } else null,
        headlineContent = {
            Text(
                text = record.oldName,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (change != null) {
                    Text(
                        text = change,
                        style = MaterialTheme.typography.labelMedium,
                        color = statusColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (record.outputPath.isNotBlank()) {
                    Text(
                        text = stringResource(R.string.record_output, record.outputPath),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = formattedTime,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        trailingContent = {
            Text(
                text = stringResource(
                    if (record.success) R.string.record_success else R.string.record_failure,
                ),
                style = MaterialTheme.typography.labelMedium,
                color = statusColor,
            )
        },
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onToggleSelection,
                onLongClick = onLongClick,
            ),
    )
}

@Composable
private fun EmptyState(text: String, modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun CoverImage(uri: Uri?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    // Decode off the main thread and reuse the cached, downsampled bitmap.
    val bitmap by produceState<Bitmap?>(initialValue = null, uri) {
        value = if (uri == null) {
            null
        } else {
            withContext(Dispatchers.IO) {
                runCatching { loadCoverBitmap(context, uri) }.getOrNull()
            }
        }
    }
    val image = remember(bitmap) { bitmap?.asImageBitmap() }
    if (image != null) {
        Image(image, contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop)
    } else {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Icon(
                Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** Largest cover edge kept in memory; enough for 48dp thumbnails and the blurred bar. */
private const val COVER_TARGET_PX = 256

private val coverCache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
}

/** Loads a downsampled cover off the caller's thread, using an in-memory LRU cache. */
private fun loadCoverBitmap(context: Context, uri: Uri): Bitmap? {
    val key = uri.toString()
    synchronized(coverCache) { coverCache.get(key) }?.let { return it }

    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, bounds)
    }
    var sampleSize = 1
    val largestSide = maxOf(bounds.outWidth, bounds.outHeight)
    while (largestSide / (sampleSize * 2) >= COVER_TARGET_PX) sampleSize *= 2

    val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    val bitmap = context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, options)
    } ?: return null
    synchronized(coverCache) { coverCache.put(key, bitmap) }
    return bitmap
}

private val PlayMode.icon: ImageVector
    get() = when (this) {
        PlayMode.Sequential -> Icons.Rounded.Repeat
        PlayMode.Shuffle -> Icons.Rounded.Shuffle
        PlayMode.RepeatOne -> Icons.Rounded.RepeatOne
    }

private val PlayMode.labelRes: Int
    get() = when (this) {
        PlayMode.Sequential -> R.string.play_mode_sequential
        PlayMode.Shuffle -> R.string.play_mode_shuffle
        PlayMode.RepeatOne -> R.string.play_mode_repeat_one
    }

/** Floating mini player: translucent pill with play/pause, next and play-mode controls. */
@Composable
private fun AudioPlayerBar(
    track: MusicTrack?,
    isPlaying: Boolean,
    playMode: PlayMode,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onCyclePlayMode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            // Keep a margin from the bottom and both sides so it floats as a control.
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .height(72.dp),
        shape = RoundedCornerShape(26.dp),
        // Semi-transparent, so it reads as a floating control rather than a solid card.
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
        tonalElevation = 2.dp,
        shadowElevation = 3.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CoverImage(
                uri = track?.coverUri,
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track?.name ?: stringResource(R.string.empty_no_music),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (track != null) {
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = onTogglePlay) {
                Icon(
                    if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(
                        if (isPlaying) R.string.action_pause else R.string.action_resume,
                    ),
                )
            }
            IconButton(onClick = onNext) {
                Icon(
                    Icons.Rounded.SkipNext,
                    contentDescription = stringResource(R.string.action_next),
                )
            }
            IconButton(onClick = onCyclePlayMode) {
                Icon(playMode.icon, contentDescription = stringResource(playMode.labelRes))
            }
        }
    }
}

@Composable
private fun entryType(entry: DirectoryEntry): String {
    if (entry.isDir) return stringResource(R.string.entry_type_directory)
    val extension = entry.name.substringAfterLast('.', "").uppercase()
    return if (extension.isBlank()) stringResource(R.string.entry_type_file) else extension
}

private val displayTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.getDefault())
private val displayTimeZone = ZoneId.systemDefault()

private fun formatTime(time: Long?): String =
    if (time == null) "-" else Instant.ofEpochMilli(time).atZone(displayTimeZone).format(displayTimeFormatter)

private fun formatSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024L * 1024 -> "%.1f KB".format(bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> "%.1f MB".format(bytes / (1024.0 * 1024))
    else -> "%.1f GB".format(bytes / (1024.0 * 1024 * 1024))
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun MainScreenPreview() {
    NcmDecodeTheme {
        MainScreenContent(
            uiState = HomeUiState(),
            onSearchQueryChange = {},
            onToggleSelection = {},
            onCancelDelete = {},
            onConfirmDelete = {},
            onDecode = {},
            onDismissError = {},
        )
    }
}
