package top.monkeyfans.music.data

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import top.monkeyfans.music.data.model.DirectoryEntry
import top.monkeyfans.music.data.model.MusicTrack
import java.io.File

/** A directory recorded by a scan; [lastModified] decides whether its subtree can be reused. */
internal data class IndexedDir(
    val name: String,
    val lastModified: Long?,
    val childDirs: List<String>,
)

/** Result of one tree scan: directories plus the files found directly in each of them. */
internal data class TreeIndex(
    val dirs: Map<String, IndexedDir> = emptyMap(),
    val filesByParent: Map<String, List<DirectoryEntry>> = emptyMap(),
) {
    val files: List<DirectoryEntry>
        get() = filesByParent.values.flatten().sortedBy { it.name.lowercase() }
}

/** Persists the last scan so the next launch has something to show before rescanning. */
internal class LibraryIndexStore(context: Context) {
    private val file = File(context.applicationContext.filesDir, "library_index.json")

    @Synchronized
    fun load(): Map<String, TreeIndex> {
        if (!file.exists()) return emptyMap()
        return try {
            val trees = JSONObject(file.readText()).optJSONObject("trees") ?: return emptyMap()
            trees.keys().asSequence().associateWith { key ->
                val tree = trees.getJSONObject(key)
                TreeIndex(
                    dirs = tree.optJSONObject("dirs").toDirs(),
                    filesByParent = tree.optJSONObject("files").toFilesByParent(),
                )
            }
        } catch (e: Exception) {
            emptyMap()
        }
    }

    @Synchronized
    fun save(index: Map<String, TreeIndex>) {
        val trees = JSONObject()
        index.forEach { (treeKey, tree) ->
            val dirs = JSONObject()
            tree.dirs.forEach { (id, dir) ->
                dirs.put(
                    id,
                    JSONObject().apply {
                        put("name", dir.name)
                        put("lastModified", dir.lastModified ?: JSONObject.NULL)
                        put("childDirs", JSONArray().apply { dir.childDirs.forEach { put(it) } })
                    },
                )
            }
            val files = JSONObject()
            tree.filesByParent.forEach { (parentId, entries) ->
                files.put(parentId, JSONArray().apply { entries.forEach { put(it.toJson()) } })
            }
            trees.put(
                treeKey,
                JSONObject().apply {
                    put("dirs", dirs)
                    put("files", files)
                },
            )
        }
        file.writeAtomically(JSONObject().put("trees", trees).toString())
    }
}

/** Last fully built lists, so a launch can show them without parsing the tree index. */
data class LibrarySnapshot(
    val files: List<DirectoryEntry>,
    val tracks: List<MusicTrack>,
    val savedAt: Long,
)

internal class LibrarySnapshotStore(context: Context) {
    private val file = File(context.applicationContext.filesDir, "library_snapshot.json")

    @Synchronized
    fun load(): LibrarySnapshot? {
        if (!file.exists()) return null
        return try {
            val json = JSONObject(file.readText())
            LibrarySnapshot(
                files = json.optJSONArray("files").toEntries(),
                tracks = json.optJSONArray("tracks").toTracks(),
                savedAt = json.optLong("savedAt", 0L),
            )
        } catch (e: Exception) {
            null
        }
    }

    @Synchronized
    fun save(files: List<DirectoryEntry>, tracks: List<MusicTrack>) {
        val json = JSONObject().apply {
            put("savedAt", System.currentTimeMillis())
            put("files", JSONArray().apply { files.forEach { put(it.toJson()) } })
            put("tracks", JSONArray().apply { tracks.forEach { put(it.toJson()) } })
        }
        file.writeAtomically(json.toString())
    }
}

private fun JSONArray?.toEntries(): List<DirectoryEntry> =
    if (this == null) {
        emptyList()
    } else {
        (0 until length()).mapNotNull { index ->
            runCatching { getJSONObject(index).toEntry() }.getOrNull()
        }
    }

private fun JSONArray?.toTracks(): List<MusicTrack> =
    if (this == null) {
        emptyList()
    } else {
        (0 until length()).mapNotNull { index ->
            runCatching { getJSONObject(index).toTrack() }.getOrNull()
        }
    }

private fun MusicTrack.toJson(): JSONObject = JSONObject().apply {
    put("id", id)
    put("name", name)
    put("artist", artist)
    put("album", album)
    put("format", format)
    put("coverUri", coverUri?.toString() ?: JSONObject.NULL)
    put("sourceUri", sourceUri.toString())
    put("replayGainDb", replayGainDb ?: JSONObject.NULL)
}

private fun JSONObject.toTrack(): MusicTrack {
    val source = optString("sourceUri")
    require(source.isNotBlank()) { "missing sourceUri" }
    return MusicTrack(
        id = optString("id"),
        name = optString("name"),
        artist = optString("artist"),
        album = optString("album"),
        format = optString("format"),
        coverUri = optString("coverUri").takeIf { it.isNotBlank() }?.let(Uri::parse),
        sourceUri = Uri.parse(source),
        replayGainDb = if (has("replayGainDb") && !isNull("replayGainDb")) {
            optDouble("replayGainDb")
        } else {
            null
        },
    )
}

/**
 * Scans one SAF tree, reusing subtrees whose recorded mtime still matches instead of querying
 * them again. Directories that report no mtime are always rescanned, so providers without
 * timestamps stay correct.
 */
internal class TreeScanner(
    private val resolver: ContentResolver,
    private val ignoredDirs: Set<String>,
) {
    suspend fun scan(treeUri: Uri, previous: TreeIndex?): TreeIndex =
        withContext(Dispatchers.IO) {
            val dirs = LinkedHashMap<String, IndexedDir>()
            val filesByParent = LinkedHashMap<String, List<DirectoryEntry>>()
            val visited = HashSet<String>()
            val semaphore = Semaphore(SCAN_CONCURRENCY)
            val rootId = DocumentsContract.getTreeDocumentId(treeUri)
            visited.add(rootId)
            var level = listOf(PendingDir(rootId, "", null))
            while (level.isNotEmpty()) {
                val scanned = coroutineScope {
                    level
                        .map { dir ->
                            async { semaphore.withPermit { queryChildren(treeUri, dir.id) } }
                        }
                        .awaitAll()
                }
                val next = ArrayList<PendingDir>()
                scanned.forEachIndexed { index, children ->
                    val dir = level[index]
                    val files = mutableListOf<DirectoryEntry>()
                    val childDirs = mutableListOf<String>()
                    for (entry in children) {
                        if (entry.name.startsWith(".")) continue
                        if (entry.isDir) {
                            if (entry.name in ignoredDirs) continue
                            childDirs += entry.id
                            val prev = previous?.dirs?.get(entry.id)
                            val canReuse = previous != null &&
                                    prev != null &&
                                    prev.name == entry.name &&
                                    entry.lastModifiedTime != null && entry.lastModifiedTime > 0 &&
                                    prev.lastModified == entry.lastModifiedTime
                            if (canReuse) {
                                copySubtree(previous!!, entry.id, dirs, filesByParent, visited)
                            } else if (visited.add(entry.id)) {
                                next += PendingDir(entry.id, entry.name, entry.lastModifiedTime)
                            }
                        } else {
                            files += entry
                        }
                    }
                    dirs[dir.id] = IndexedDir(dir.name, dir.lastModified, childDirs)
                    filesByParent[dir.id] = files
                }
                level = next
            }
            TreeIndex(dirs, filesByParent)
        }

    private fun copySubtree(
        index: TreeIndex,
        dirId: String,
        dirs: MutableMap<String, IndexedDir>,
        filesByParent: MutableMap<String, List<DirectoryEntry>>,
        visited: MutableSet<String>,
    ) {
        // Mark the reused root as visited as well; its descendants are collected below.
        val node = index.dirs[dirId] ?: return
        visited.add(dirId)
        dirs[dirId] = node
        filesByParent[dirId] = index.filesByParent[dirId].orEmpty()
        val stack = ArrayDeque(node.childDirs)
        while (stack.isNotEmpty()) {
            val id = stack.removeLast()
            if (!visited.add(id)) continue
            val child = index.dirs[id] ?: continue
            dirs[id] = child
            filesByParent[id] = index.filesByParent[id].orEmpty()
            for (next in child.childDirs) stack.add(next)
        }
    }

    private fun queryChildren(treeUri: Uri, parentId: String): List<DirectoryEntry> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        val result = mutableListOf<DirectoryEntry>()
        resolver.query(childrenUri, PROJECTION, null, null, null)?.use { cursor ->
            val idIndex = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIndex = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIndex = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeIndex = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)
            val modifiedIndex =
                cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            while (cursor.moveToNext()) {
                result += DirectoryEntry(
                    id = cursor.getString(idIndex),
                    name = cursor.getString(nameIndex),
                    mimeType = cursor.getString(mimeIndex),
                    size = if (cursor.isNull(sizeIndex)) null else cursor.getLong(sizeIndex),
                    lastModifiedTime = if (cursor.isNull(modifiedIndex)) null
                    else cursor.getLong(modifiedIndex),
                    treeUri = treeUri,
                )
            }
        }
        return result
    }

    private data class PendingDir(
        val id: String,
        val name: String,
        val lastModified: Long?,
    )

    private companion object {
        const val SCAN_CONCURRENCY = 8
        val PROJECTION = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
    }
}

private fun JSONObject?.toDirs(): Map<String, IndexedDir> {
    if (this == null) return emptyMap()
    val result = LinkedHashMap<String, IndexedDir>()
    for (key in keys()) {
        val dir = optJSONObject(key) ?: continue
        result[key] = IndexedDir(
            name = dir.optString("name"),
            lastModified = if (dir.has("lastModified") && !dir.isNull("lastModified")) {
                dir.optLong("lastModified")
            } else {
                null
            },
            childDirs = dir.optJSONArray("childDirs")?.let { array ->
                (0 until array.length()).mapNotNull { index ->
                    runCatching { array.getString(index) }.getOrNull()
                }
            }.orEmpty(),
        )
    }
    return result
}

private fun JSONObject?.toFilesByParent(): Map<String, List<DirectoryEntry>> {
    if (this == null) return emptyMap()
    val result = LinkedHashMap<String, List<DirectoryEntry>>()
    for (key in keys()) {
        val array = optJSONArray(key) ?: continue
        result[key] = (0 until array.length()).mapNotNull { index ->
            runCatching { array.getJSONObject(index).toEntry() }.getOrNull()
        }
    }
    return result
}

private fun JSONObject.toEntry(): DirectoryEntry = DirectoryEntry(
    id = optString("id"),
    name = optString("name"),
    mimeType = optString("mimeType"),
    size = if (has("size") && !isNull("size")) optLong("size") else null,
    lastModifiedTime = if (has("lastModifiedTime") && !isNull("lastModifiedTime")) {
        optLong("lastModifiedTime")
    } else {
        null
    },
    treeUri = optString("treeUri").takeIf { it.isNotBlank() }?.let(Uri::parse),
)

private fun DirectoryEntry.toJson(): JSONObject = JSONObject().apply {
    put("id", id)
    put("name", name)
    put("mimeType", mimeType)
    put("size", size ?: JSONObject.NULL)
    put("lastModifiedTime", lastModifiedTime ?: JSONObject.NULL)
    put("treeUri", treeUri?.toString() ?: JSONObject.NULL)
}
