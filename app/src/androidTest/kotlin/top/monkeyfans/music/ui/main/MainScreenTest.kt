package top.monkeyfans.music.ui.main

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.swipeLeft
import org.junit.Rule
import org.junit.Test
import top.monkeyfans.music.data.model.DirectoryEntry
import top.monkeyfans.music.data.model.MusicTrack
import top.monkeyfans.music.data.model.RenameRecord

/** UI tests for [top.monkeyfans.music.ui.main.MainScreen]. */
class MainScreenTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun idleState_showsToolbarControls() {
        composeTestRule.setContent { TestContent(HomeUiState()) }
        composeTestRule.onNodeWithContentDescription("配置").assertExists()
        composeTestRule.onNodeWithContentDescription("搜索").assertExists()
        composeTestRule.onNodeWithContentDescription("刷新").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("选择目录").assertDoesNotExist()
    }

    @Test
    fun fileList_showsFileNameAndInfo() {
        composeTestRule.setContent { TestContent(HomeUiState(files = listOf(songEntry(), flacEntry()))) }
        composeTestRule.onNodeWithText("文件").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("全部").assertExists()
        composeTestRule.onNodeWithText("song").assertExists()
        composeTestRule.onNodeWithText("album").assertExists()
        composeTestRule.onNode(hasText("NCM") and hasAnyAncestor(hasTestTag("fileList"))).assertExists()
    }

    @Test
    fun disabledFormat_hidesFiles() {
        composeTestRule.setContent {
            TestContent(HomeUiState(files = listOf(songEntry()), enabledFormats = emptySet()))
        }
        composeTestRule.onNodeWithText("文件").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("全部").assertExists()
        composeTestRule.onNodeWithText("song").assertDoesNotExist()
        composeTestRule.onNodeWithText("所有解码器都已在配置中禁用").assertExists()
    }

    @Test
    fun searchFiltersFilesByName() {
        composeTestRule.setContent { StatefulTestContent(HomeUiState(files = listOf(songEntry(), flacEntry()))) }
        composeTestRule.onNodeWithText("文件").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("搜索").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("search").performTextInput("song")
        composeTestRule.waitForIdle()
        composeTestRule.onNode(hasText("song") and hasAnyAncestor(hasTestTag("searchResults")))
            .assertExists()
        composeTestRule.onNode(hasText("album") and hasAnyAncestor(hasTestTag("searchResults")))
            .assertDoesNotExist()
    }

    @Test
    fun selection_showsBatchDecodeButton() {
        composeTestRule.setContent {
            TestContent(HomeUiState(files = listOf(songEntry()), selectedKeys = setOf("file-1")))
        }
        composeTestRule.onNodeWithText("已选择 1 项").assertExists()
        composeTestRule.onNodeWithText("解码选中").assertExists()
        composeTestRule.onNodeWithText("取消").assertExists()
    }

    @Test
    fun trackSelection_showsBatchDeleteButton() {
        val track = MusicTrack(
            id = "track-1",
            name = "song",
            artist = "artist",
            album = "",
            format = "flac",
            coverUri = null,
            sourceUri = Uri.EMPTY,
        )
        composeTestRule.setContent {
            TestContent(HomeUiState(tracks = listOf(track), selectedTrackIds = setOf("track-1")))
        }
        composeTestRule.onNodeWithText("已选择 1 项").assertExists()
        composeTestRule.onNodeWithText("删除选中").assertExists()
    }

    @Test
    fun recordSelection_showsBatchDeleteButton() {
        val record = RenameRecord(
            id = "record-1",
            oldName = "song.ncm",
            newName = "song.flac",
            time = 0,
            outputPath = "primary:Music/song.flac",
            success = true,
        )
        composeTestRule.setContent {
            TestContent(HomeUiState(records = listOf(record), selectedRecordIds = setOf("record-1")))
        }
        composeTestRule.onNodeWithText("已选择 1 项").assertExists()
        composeTestRule.onNodeWithText("删除选中").assertExists()
    }

    @Test
    fun pendingDelete_showsConfirmationSheet() {
        composeTestRule.setContent { TestContent(HomeUiState(pendingDelete = listOf(songEntry()))) }
        composeTestRule.onNodeWithText("确认删除 1 个文件？").assertExists()
        composeTestRule.onNodeWithText("取消").assertExists()
        composeTestRule.onNodeWithText("删除").assertExists()
    }

    @Test
    fun configDrawer_opensFromTopBarButton() {
        composeTestRule.setContent { TestContent(HomeUiState()) }
        composeTestRule.onNodeWithContentDescription("配置").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("配置").assertIsDisplayed()
        composeTestRule.onNodeWithText("解码器").assertIsDisplayed()
        composeTestRule.onNodeWithText("源文件目录").assertIsDisplayed()
        composeTestRule.onNodeWithText("解码输出目录").assertIsDisplayed()
    }

    @Test
    fun decoderSheet_showsFormatSwitches() {
        composeTestRule.setContent { TestContent(HomeUiState()) }
        composeTestRule.onNodeWithContentDescription("配置").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("解码器").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNode(hasText("NCM") and hasAnyAncestor(hasTestTag("configSheet")))
            .assertIsDisplayed()
        composeTestRule.onNode(hasText("QQKG") and hasAnyAncestor(hasTestTag("configSheet")))
            .assertDoesNotExist()
    }

    @Test
    fun scanningSheet_showsIgnoredDirs() {
        composeTestRule.setContent {
            TestContent(HomeUiState(ignoredDirs = setOf("Android")))
        }
        composeTestRule.onNodeWithContentDescription("配置").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("扫描设置").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Android").assertIsDisplayed()
        composeTestRule.onNodeWithText("添加忽略目录").assertExists()
    }

    @Test
    fun pager_swipesBetweenFilesAndRecords() {
        composeTestRule.setContent {
            TestContent(
                HomeUiState(
                    files = listOf(songEntry()),
                    records = listOf(
                        RenameRecord(
                            id = "record-1",
                            oldName = "song.ncm",
                            newName = "song.flac",
                            time = 0,
                            oldFormat = "NCM",
                            newFormat = "FLAC",
                            oldSize = 2048,
                            newSize = 1024,
                            outputPath = "primary:Music/song.flac",
                            success = true,
                        ),
                    ),
                ),
            )
        }
        composeTestRule.onNodeWithText("文件").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("song").assertExists()
        repeat(2) {
            composeTestRule.onNodeWithTag("pager").performTouchInput { swipeLeft() }
            composeTestRule.waitForIdle()
        }
        composeTestRule.onNodeWithText("song.ncm").assertExists()
        composeTestRule.onNodeWithText("NCM 2.0 KB → FLAC 1.0 KB").assertExists()
        composeTestRule.onNodeWithText("输出: primary:Music/song.flac").assertExists()
        composeTestRule.onNodeWithText("成功").assertExists()
        composeTestRule.onNodeWithText("song").assertDoesNotExist()
    }

    @Test
    fun error_isShownToUser() {
        composeTestRule.setContent {
            TestContent(HomeUiState(error = IllegalStateException("测试错误")))
        }
        composeTestRule.onNodeWithText("测试错误").assertExists()
        composeTestRule.onNodeWithText("关闭").assertExists()
    }
}

@Composable
private fun TestContent(uiState: HomeUiState) {
    MainScreenContent(
        uiState = uiState,
        onSearchQueryChange = {},
        onToggleSelection = {},
        onCancelDelete = {},
        onConfirmDelete = {},
        onDecode = {},
        onDismissError = {},
    )
}

@Composable
private fun StatefulTestContent(initial: HomeUiState) {
    var uiState by remember { mutableStateOf(initial) }
    MainScreenContent(
        uiState = uiState,
        onSearchQueryChange = { uiState = uiState.copy(searchQuery = it) },
        onToggleSelection = {},
        onCancelDelete = {},
        onConfirmDelete = {},
        onDecode = {},
        onDismissError = {},
    )
}

private fun songEntry() = DirectoryEntry(
    id = "file-1",
    name = "song.ncm",
    mimeType = "audio/*",
    size = 2048,
    lastModifiedTime = null,
)

private fun flacEntry() = DirectoryEntry(
    id = "file-2",
    name = "album.flac",
    mimeType = "audio/flac",
    size = 4096,
    lastModifiedTime = null,
)
