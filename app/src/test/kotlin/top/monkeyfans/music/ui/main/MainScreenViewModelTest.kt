package top.monkeyfans.music.ui.main

import android.net.Uri
import junit.framework.TestCase.assertEquals
import junit.framework.TestCase.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import top.monkeyfans.music.MainDispatcherRule
import top.monkeyfans.music.data.DataRepository
import top.monkeyfans.music.data.model.DirectoryEntry

class MainScreenViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun uiState_isInitiallyEmpty() = runTest {
        val viewModel = MainScreenViewModel(FakeDataRepository())
        val state = viewModel.uiState.first()
        assertTrue(state.sourceDirs.isEmpty())
        assertEquals(null, state.outputDir)
        assertTrue(state.files.isEmpty())
        assertTrue(state.selectedKeys.isEmpty())
        assertTrue(state.tracks.isEmpty())
        assertTrue(state.records.isEmpty())
    }

    @Test
    fun onCyclePlayMode_cyclesThroughAllModes() = runTest {
        val viewModel = MainScreenViewModel(FakeDataRepository())
        assertEquals(PlayMode.Sequential, viewModel.uiState.first().playMode)
        viewModel.onCyclePlayMode()
        assertEquals(PlayMode.Shuffle, viewModel.uiState.first().playMode)
        viewModel.onCyclePlayMode()
        assertEquals(PlayMode.RepeatOne, viewModel.uiState.first().playMode)
        viewModel.onCyclePlayMode()
        assertEquals(PlayMode.Sequential, viewModel.uiState.first().playMode)
    }

    @Test
    fun onToggleSelection_addsAndRemovesKey() = runTest {
        val viewModel = MainScreenViewModel(FakeDataRepository())
        viewModel.onToggleSelection("file-1")
        assertEquals(setOf("file-1"), viewModel.uiState.first().selectedKeys)
        viewModel.onToggleSelection("file-1")
        assertTrue(viewModel.uiState.first().selectedKeys.isEmpty())
    }

    @Test
    fun onToggleSelection_supportsMultipleKeys() = runTest {
        val viewModel = MainScreenViewModel(FakeDataRepository())
        viewModel.onToggleSelection("file-1")
        viewModel.onToggleSelection("file-2")
        assertEquals(setOf("file-1", "file-2"), viewModel.uiState.first().selectedKeys)
    }

    @Test
    fun onToggleFormat_togglesMultiSelection() = runTest {
        val viewModel = MainScreenViewModel(FakeDataRepository())
        assertTrue("NCM" in viewModel.uiState.first().enabledFormats)
        viewModel.onToggleFormat("NCM")
        assertTrue("NCM" !in viewModel.uiState.first().enabledFormats)
        viewModel.onToggleFormat("NCM")
        assertTrue("NCM" in viewModel.uiState.first().enabledFormats)
    }

    @Test
    fun onToggleRecordSelection_supportsMultipleIds() = runTest {
        val viewModel = MainScreenViewModel(FakeDataRepository())
        viewModel.onToggleRecordSelection("record-1")
        viewModel.onToggleRecordSelection("record-2")
        assertEquals(setOf("record-1", "record-2"), viewModel.uiState.first().selectedRecordIds)
        viewModel.onToggleRecordSelection("record-1")
        assertEquals(setOf("record-2"), viewModel.uiState.first().selectedRecordIds)
    }

    @Test
    fun onToggleRecordSelection_clearsOtherPagesSelection() = runTest {
        val viewModel = MainScreenViewModel(FakeDataRepository())
        viewModel.onToggleSelection("file-1")
        viewModel.onToggleTrackSelection("track-1")
        viewModel.onToggleRecordSelection("record-1")
        val state = viewModel.uiState.first()
        assertTrue(state.selectedKeys.isEmpty())
        assertTrue(state.selectedTrackIds.isEmpty())
        assertEquals(setOf("record-1"), state.selectedRecordIds)
    }

    @Test
    fun onSearchQueryChange_updatesQuery() = runTest {
        val viewModel = MainScreenViewModel(FakeDataRepository())
        viewModel.onSearchQueryChange("song")
        assertEquals("song", viewModel.uiState.first().searchQuery)
        viewModel.onSearchQueryChange("")
        assertEquals("", viewModel.uiState.first().searchQuery)
    }

    @Test
    fun requestDelete_singleEntry_preparesPendingDelete() = runTest {
        val viewModel = MainScreenViewModel(FakeDataRepository())
        val entry = entry("file-1", "song.ncm")
        viewModel.requestDelete(entry)
        assertEquals(listOf(entry), viewModel.uiState.first().pendingDelete)
    }

    @Test
    fun requestDelete_withoutSelection_preparesNothing() = runTest {
        val viewModel = MainScreenViewModel(FakeDataRepository())
        viewModel.requestDelete()
        assertTrue(viewModel.uiState.first().pendingDelete.isEmpty())
    }

    @Test
    fun cancelDelete_clearsPendingDelete() = runTest {
        val viewModel = MainScreenViewModel(FakeDataRepository())
        viewModel.requestDelete(entry("file-1", "song.ncm"))
        viewModel.cancelDelete()
        assertTrue(viewModel.uiState.first().pendingDelete.isEmpty())
    }

    @Test
    fun confirmDelete_withoutTreeUri_keepsPendingDelete() = runTest {
        val viewModel = MainScreenViewModel(FakeDataRepository())
        val entry = entry("file-1", "song.ncm")
        viewModel.requestDelete(entry)
        viewModel.confirmDelete()
        assertEquals(listOf(entry), viewModel.uiState.first().pendingDelete)
    }

    @Test
    fun dismissError_clearsError() = runTest {
        val viewModel = MainScreenViewModel(FakeDataRepository())
        viewModel.dismissError()
        assertEquals(null, viewModel.uiState.first().error)
    }
}

private fun entry(id: String, name: String) = DirectoryEntry(
    id = id,
    name = name,
    mimeType = "audio/flac",
    size = 1024,
    lastModifiedTime = null,
)

private class FakeDataRepository : DataRepository {
    override suspend fun persistPermission(treeUri: Uri) = Unit
    override suspend fun listChildren(treeUri: Uri): List<DirectoryEntry> = emptyList()
    override suspend fun deleteDocument(documentUri: Uri) = Unit
}
