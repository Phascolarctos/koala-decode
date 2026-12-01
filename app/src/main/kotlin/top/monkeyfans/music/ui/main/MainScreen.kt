package top.monkeyfans.music.ui.main

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import top.monkeyfans.music.R
import top.monkeyfans.music.data.DefaultDataRepository
import top.monkeyfans.music.data.decoder.DecoderRegistry
import top.monkeyfans.music.data.model.DirectoryEntry
import top.monkeyfans.music.data.model.MusicTrack
import top.monkeyfans.music.data.model.RenameRecord
import top.monkeyfans.music.ui.theme.NcmDecodeTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    val directoryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) viewModel.onDirectorySelected(uri)
    }

    MainScreenContent(
        uiState = uiState,
        onSelectDirectory = { directoryPicker.launch(null) },
        onRefresh = viewModel::onRefresh,
        onSearchQueryChange = viewModel::onSearchQueryChange,
        onToggleSelection = viewModel::onToggleSelection,
        onRequestDelete = { viewModel.requestDelete() },
        onRequestDeleteOne = { viewModel.requestDelete(it) },
        onCancelDelete = viewModel::cancelDelete,
        onConfirmDelete = viewModel::confirmDelete,
        onDecode = { viewModel.onDecode(context, it) },
        onDismissError = viewModel::dismissError,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MainScreenContent(
    uiState: HomeUiState,
    onSelectDirectory: () -> Unit,
    onRefresh: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onToggleSelection: (String) -> Unit,
    onRequestDelete: () -> Unit,
    onRequestDeleteOne: (DirectoryEntry) -> Unit,
    onCancelDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    onDecode: (DirectoryEntry) -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var selectedTab by remember { mutableStateOf(0) }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Text(
                    text = "配置",
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(16.dp),
                )
                Text(
                    text = "已支持的解码器：",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                DecoderRegistry.all().forEach { decoder ->
                    Text(
                        text = "· ${decoder.name}",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
            }
        },
    ) {
        Scaffold(
            modifier = modifier,
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            stringResource(R.string.app_name),
                            style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.Bold,
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                )
            },
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = { scope.launch { drawerState.open() } },
                        modifier = Modifier.semantics { contentDescription = "配置菜单" },
                    ) {
                        Text(
                            "☰",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(
                        value = uiState.searchQuery,
                        onValueChange = onSearchQueryChange,
                        placeholder = { Text("搜索文件名") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("search"),
                    )
                    Spacer(Modifier.width(8.dp))
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier.semantics { contentDescription = "刷新" },
                    ) {
                        Text(
                            "↻",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = onSelectDirectory,
                        modifier = Modifier.semantics { contentDescription = "选择目录" },
                    ) {
                        Icon(folderIcon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                }

                uiState.error?.let { error ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = error.message ?: "发生错误",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onDismissError) { Text("关闭") }
                    }
                }

                if (uiState.isLoading || uiState.isDecoding) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                }

                if (uiState.selectedKeys.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "已选择 ${uiState.selectedKeys.size} 项",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Button(onClick = onRequestDelete) { Text("删除选中") }
                    }
                }

                val query = uiState.searchQuery
                val files = remember(uiState.files, query) {
                    if (query.isBlank()) uiState.files
                    else uiState.files.filter { it.name.contains(query, ignoreCase = true) }
                }

                LazyColumn(
                    modifier = Modifier
                        .weight(0.6f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (files.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(80.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("暂无文件，点击右侧选择目录", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    items(files, key = { it.id }) { entry ->
                        FileRow(
                            entry = entry,
                            treeUri = uiState.selectedTreeUri,
                            selected = entry.id in uiState.selectedKeys,
                            onToggleSelection = { onToggleSelection(entry.id) },
                            onDelete = { onRequestDeleteOne(entry) },
                            onDecode = { onDecode(entry) },
                        )
                    }
                }

                PrimaryTabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("命名歌曲") },
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text("命名记录") },
                    )
                }
                when (selectedTab) {
                    0 -> MusicTrackList(uiState.tracks, Modifier.weight(0.4f))
                    1 -> RenameRecordList(uiState.records, Modifier.weight(0.4f))
                }
            }
        }

        if (uiState.pendingDelete.isNotEmpty()) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = onCancelDelete,
                sheetState = sheetState,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("确认删除 ${uiState.pendingDelete.size} 个文件？", style = MaterialTheme.typography.titleMedium)
                    Text(
                        uiState.pendingDelete.joinToString("、") { it.name },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(onClick = onCancelDelete) { Text("取消") }
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = onConfirmDelete) { Text("删除") }
                    }
                }
            }
        }
    }
}

@Composable
private fun FileRow(
    entry: DirectoryEntry,
    treeUri: Uri?,
    selected: Boolean,
    onToggleSelection: () -> Unit,
    onDelete: () -> Unit,
    onDecode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = selected, onCheckedChange = { onToggleSelection() })
        Spacer(Modifier.width(4.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val uriText = if (treeUri != null) {
                android.provider.DocumentsContract.buildDocumentUriUsingTree(treeUri, entry.id).toString()
            } else {
                entry.id
            }
            Text(
                text = uriText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${formatTime(entry.lastModifiedTime)} · ${entry.size?.let(::formatSize) ?: "-"} · ${entryType(entry)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (DecoderRegistry.find(entry) != null) {
            TextButton(onClick = onDecode) { Text("解码") }
        }
        IconButton(onClick = onDelete, modifier = Modifier.semantics { contentDescription = "删除 ${entry.name}" }) {
            Icon(removeIcon, contentDescription = null, tint = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun MusicTrackList(tracks: List<MusicTrack>, modifier: Modifier = Modifier) {
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (tracks.isEmpty()) {
            item { Text("暂无音乐文件", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        items(tracks, key = { it.id }) { track ->
            MusicTrackCard(track)
        }
    }
}

@Composable
private fun MusicTrackCard(track: MusicTrack, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverImage(track.coverUri, Modifier.size(48.dp))
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${track.artist}${if (track.album.isNotBlank()) " · ${track.album}" else ""}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = track.format,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun CoverImage(uri: Uri?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val bitmap = remember(uri) {
        try {
            uri?.let { context.contentResolver.openInputStream(it)?.use { input -> BitmapFactory.decodeStream(input)?.asImageBitmap() } }
        } catch (e: Exception) {
            null
        }
    }
    if (bitmap != null) {
        Image(bitmap, contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop)
    } else {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Icon(fileIcon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun RenameRecordList(records: List<RenameRecord>, modifier: Modifier = Modifier) {
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (records.isEmpty()) {
            item { Text("暂无命名记录", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        items(records, key = { it.id }) { record ->
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "${record.oldName} → ${record.newName}",
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = formatTime(record.time),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun entryType(entry: DirectoryEntry): String =
    if (entry.isDir) "目录" else entry.name.substringAfterLast('.', "").uppercase().ifBlank { "文件" }

private fun formatTime(time: Long?): String =
    if (time == null) "-" else SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(time))

private fun formatSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024L * 1024 -> "%.1f KB".format(bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> "%.1f MB".format(bytes / (1024.0 * 1024))
    else -> "%.1f GB".format(bytes / (1024.0 * 1024 * 1024))
}

private val folderIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "folder",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(2f, 5f)
            lineTo(9f, 5f)
            lineTo(11f, 7f)
            lineTo(22f, 7f)
            lineTo(22f, 19f)
            lineTo(2f, 19f)
            close()
        }
    }.build()
}

private val fileIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "file",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(5f, 2f)
            lineTo(14f, 2f)
            lineTo(19f, 7f)
            lineTo(19f, 22f)
            lineTo(5f, 22f)
            close()
        }
    }.build()
}

private val removeIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "remove",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(6f, 6.8f)
            lineTo(6.8f, 6f)
            lineTo(12f, 11.2f)
            lineTo(17.2f, 6f)
            lineTo(18f, 6.8f)
            lineTo(12.8f, 12f)
            lineTo(18f, 17.2f)
            lineTo(17.2f, 18f)
            lineTo(12f, 12.8f)
            lineTo(6.8f, 18f)
            lineTo(6f, 17.2f)
            lineTo(11.2f, 12f)
            close()
        }
    }.build()
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun MainScreenPreview() {
    NcmDecodeTheme {
        MainScreenContent(
            uiState = HomeUiState(),
            onSelectDirectory = {},
            onRefresh = {},
            onSearchQueryChange = {},
            onToggleSelection = {},
            onRequestDelete = {},
            onRequestDeleteOne = {},
            onCancelDelete = {},
            onConfirmDelete = {},
            onDecode = {},
            onDismissError = {},
        )
    }
}
