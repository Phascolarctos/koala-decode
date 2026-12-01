package top.monkeyfans.music.ui.main

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import org.junit.Rule
import org.junit.Test
import top.monkeyfans.music.data.model.DirectoryEntry
import top.monkeyfans.music.data.model.MusicTrack
import top.monkeyfans.music.data.model.RenameRecord

/** UI tests for [top.monkeyfans.music.ui.main.MainScreen]. */
class MainScreenTest {

  @get:Rule val composeTestRule = createAndroidComposeRule<ComponentActivity>()

  @Test
  fun idleState_showsToolbarControls() {
    composeTestRule.setContent { TestContent(HomeUiState()) }
    composeTestRule.onNodeWithContentDescription("配置菜单").assertExists()
    composeTestRule.onNodeWithContentDescription("刷新").assertExists()
    composeTestRule.onNodeWithContentDescription("选择目录").assertExists()
    composeTestRule.onNodeWithText("命名歌曲").assertExists()
    composeTestRule.onNodeWithText("命名记录").assertExists()
  }

  @Test
  fun fileList_showsFileNameAndInfo() {
    composeTestRule.setContent { TestContent(HomeUiState(files = listOf(songEntry(), flacEntry()))) }
    composeTestRule.onNodeWithText("song.ncm").assertExists()
    composeTestRule.onNodeWithText("album.flac").assertExists()
    composeTestRule.onNodeWithText("NCM").assertExists()
  }

  @Test
  fun searchFiltersFilesByName() {
    composeTestRule.setContent { StatefulTestContent(HomeUiState(files = listOf(songEntry(), flacEntry()))) }
    composeTestRule.onNodeWithTag("search").performTextInput("song")
    composeTestRule.onNodeWithText("song.ncm").assertExists()
    composeTestRule.onNodeWithText("album.flac").assertDoesNotExist()
  }

  @Test
  fun selection_showsBatchDeleteButton() {
    composeTestRule.setContent {
      TestContent(HomeUiState(files = listOf(songEntry()), selectedKeys = setOf("file-1")))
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
  fun configMenu_opensDrawer() {
    composeTestRule.setContent { TestContent(HomeUiState()) }
    composeTestRule.onNodeWithContentDescription("配置菜单").performClick()
    composeTestRule.onNodeWithText("配置").assertExists()
    composeTestRule.onNodeWithText("已支持的解码器：").assertExists()
  }

  @Test
  fun tabs_switchBetweenTracksAndRecords() {
    composeTestRule.setContent {
      TestContent(
        HomeUiState(
          tracks = listOf(
            MusicTrack(
              id = "track-1",
              name = "测试歌曲",
              artist = "测试歌手",
              album = "测试专辑",
              format = "FLAC",
              coverUri = null,
              sourceUri = Uri.EMPTY,
            ),
          ),
          records = listOf(
            RenameRecord(id = "record-1", oldName = "song.ncm", newName = "song.flac", time = 0),
          ),
        ),
      )
    }
    composeTestRule.onNodeWithText("测试歌曲").assertExists()
    composeTestRule.onNodeWithText("测试歌手 · 测试专辑").assertExists()
    composeTestRule.onNodeWithText("FLAC").assertExists()
    composeTestRule.onNodeWithText("命名记录").performClick()
    composeTestRule.onNodeWithText("song.ncm → song.flac").assertExists()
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

@Composable
private fun StatefulTestContent(initial: HomeUiState) {
  var uiState by remember { mutableStateOf(initial) }
  MainScreenContent(
    uiState = uiState,
    onSelectDirectory = {},
    onRefresh = {},
    onSearchQueryChange = { uiState = uiState.copy(searchQuery = it) },
    onToggleSelection = {},
    onRequestDelete = {},
    onRequestDeleteOne = {},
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
