package top.monkeyfans.music.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import top.monkeyfans.music.data.model.DecodedMetadata
import top.monkeyfans.music.data.model.DirectoryEntry
import top.monkeyfans.music.data.model.MusicTrack
import top.monkeyfans.music.data.model.RenameRecord
import java.io.File

interface DataRepository {

    suspend fun persistPermission(treeUri: Uri)
    suspend fun listChildren(treeUri: Uri): List<DirectoryEntry>
    suspend fun listChildren(treeUris: List<Uri>): List<DirectoryEntry> =
        treeUris.flatMap { listChildren(it) }

    suspend fun deleteDocument(documentUri: Uri)
    suspend fun getSourceDirs(): List<Uri> = emptyList()
    suspend fun addSourceDir(treeUri: Uri) = Unit
    suspend fun removeSourceDir(treeUri: Uri) = Unit
    suspend fun getOutputDir(): Uri? = null
    suspend fun setOutputDir(treeUri: Uri) = Unit
    suspend fun decodedMetadata(): Map<String, DecodedMetadata> = emptyMap()
    suspend fun removeDecodedMetadata(ids: Set<String>) = Unit
    suspend fun saveDecodedMetadata(metadata: List<DecodedMetadata>) = Unit
    suspend fun cachedSnapshot(): LibrarySnapshot? = null
    suspend fun saveSnapshot(files: List<DirectoryEntry>, tracks: List<MusicTrack>) = Unit
    suspend fun renameRecords(): List<RenameRecord> = emptyList()
    suspend fun saveRenameRecords(records: List<RenameRecord>) = Unit
    suspend fun getEnabledFormats(): Set<String>? = null
    suspend fun setEnabledFormats(formats: Set<String>) = Unit
    suspend fun getPlayMode(): String? = null
    suspend fun setPlayMode(mode: String) = Unit
    suspend fun indexedFiles(treeUri: Uri): List<DirectoryEntry> = emptyList()
    suspend fun saveIndex() = Unit
    suspend fun getIgnoredDirs(): Set<String> = emptySet()
    suspend fun setIgnoredDirs(names: Set<String>) = Unit
}

/**
 * Writes the whole file atomically (temp file + rename) so a crash cannot leave
 * a half-written JSON document behind.
 */
internal fun File.writeAtomically(text: String) {
    val atomicFile = AtomicFile(this)
    val stream = atomicFile.startWrite()
    try {
        stream.write(text.toByteArray(Charsets.UTF_8))
        atomicFile.finishWrite(stream)
    } catch (e: Exception) {
        atomicFile.failWrite(stream)
        throw e
    }
}

private fun JSONObject.optLongOrNull(key: String): Long? =
    if (has(key) && !isNull(key)) optLong(key) else null

/** Persists the decode history so the records page survives restarts. */
internal class RenameRecordStore(private val context: Context) {
    private val file = File(context.applicationContext.filesDir, "rename_records.json")

    @Synchronized
    fun load(): List<RenameRecord> {
        if (!file.exists()) return emptyList()
        return try {
            val array = JSONArray(file.readText())
            (0 until array.length()).map { index ->
                val item = array.getJSONObject(index)
                RenameRecord(
                    id = item.optString("id"),
                    oldName = item.optString("oldName"),
                    newName = item.optString("newName"),
                    time = item.optLong("time"),
                    oldFormat = item.optString("oldFormat"),
                    newFormat = item.optString("newFormat"),
                    oldSize = item.optLongOrNull("oldSize"),
                    newSize = item.optLongOrNull("newSize"),
                    outputPath = item.optString("outputPath"),
                    success = item.optBoolean("success", true),
                    errorMessage = item.optString("errorMessage"),
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun save(records: List<RenameRecord>) {
        val array = JSONArray()
        records.forEach { record ->
            array.put(
                JSONObject().apply {
                    put("id", record.id)
                    put("oldName", record.oldName)
                    put("newName", record.newName)
                    put("time", record.time)
                    put("oldFormat", record.oldFormat)
                    put("newFormat", record.newFormat)
                    put("oldSize", record.oldSize ?: JSONObject.NULL)
                    put("newSize", record.newSize ?: JSONObject.NULL)
                    put("outputPath", record.outputPath)
                    put("success", record.success)
                    put("errorMessage", record.errorMessage)
                },
            )
        }
        file.writeAtomically(array.toString())
    }
}

/** Keeps decoded track info (title/artist/album/cover) across app restarts. */
internal class DecodedMetadataStore(private val context: Context) {
    private val file = File(context.applicationContext.filesDir, "decoded_tracks.json")

    // Several decoders may run at once; every instance must share one lock for this file.
    private companion object {
        val LOCK = Any()
    }

    fun load(): Map<String, DecodedMetadata> = synchronized(LOCK) {
        if (!file.exists()) return@synchronized emptyMap()
        return@synchronized try {
            val json = JSONObject(file.readText())
            json.keys().asSequence().associate { id ->
                val item = json.getJSONObject(id)
                id to DecodedMetadata(
                    id = id,
                    name = item.optString("name"),
                    artist = item.optString("artist"),
                    album = item.optString("album"),
                    format = item.optString("format"),
                    coverPath = item.optString("coverPath").takeIf { it.isNotBlank() },
                    replayGainDb = if (item.has("replayGainDb") && !item.isNull("replayGainDb")) {
                        item.optDouble("replayGainDb")
                    } else {
                        null
                    },
                )
            }
        } catch (e: Exception) {
            emptyMap()
        }
    }

    fun save(metadata: List<DecodedMetadata>) = synchronized(LOCK) {
        if (metadata.isEmpty()) return@synchronized
        val json = try {
            if (file.exists()) JSONObject(file.readText()) else JSONObject()
        } catch (e: Exception) {
            JSONObject()
        }
        metadata.forEach { item ->
            json.put(
                item.id,
                JSONObject().apply {
                    put("name", item.name)
                    put("artist", item.artist)
                    put("album", item.album)
                    put("format", item.format)
                    put("coverPath", item.coverPath ?: "")
                    put("replayGainDb", item.replayGainDb ?: JSONObject.NULL)
                },
            )
        }
        file.writeAtomically(json.toString())
    }

    fun remove(ids: Set<String>) = synchronized(LOCK) {
        if (!file.exists() || ids.isEmpty()) return@synchronized
        val json = try {
            JSONObject(file.readText())
        } catch (e: Exception) {
            return@synchronized
        }
        ids.forEach { id ->
            // Drop the cached cover together with its metadata entry.
            json.optJSONObject(id)?.optString("coverPath")
                ?.takeIf { it.isNotBlank() }
                ?.let { path -> runCatching { File(path).delete() } }
            json.remove(id)
        }
        file.writeAtomically(json.toString())
    }
}

internal class DefaultDataRepository(
    private val context: Context
) : DataRepository {

    private val preferences = context.applicationContext.getSharedPreferences(
        "koala_prefs",
        Context.MODE_PRIVATE,
    )
    private val metadataStore = DecodedMetadataStore(context)
    private val recordStore = RenameRecordStore(context)
    private val indexStore = LibraryIndexStore(context)
    private val snapshotStore = LibrarySnapshotStore(context)
    private var libraryIndex: Map<String, TreeIndex> = emptyMap()
    private var indexLoaded = false
    private val permissionFlags =
        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

    override suspend fun getSourceDirs(): List<Uri> = withContext(Dispatchers.IO) {
        val raw = preferences.getString(KEY_SOURCE_DIRS, null)
        if (raw != null) {
            try {
                val array = JSONArray(raw)
                (0 until array.length()).map { Uri.parse(array.getString(it)) }
            } catch (e: Exception) {
                emptyList()
            }
        } else {
            // Migrate the single source dir saved by earlier versions.
            preferences.getString(KEY_TREE_URI, null)?.let { listOf(Uri.parse(it)) } ?: emptyList()
        }
    }

    override suspend fun addSourceDir(treeUri: Uri) = withContext(Dispatchers.IO) {
        val dirs = getSourceDirs().toMutableList()
        if (dirs.none { it == treeUri }) {
            dirs.add(treeUri)
            persistPermission(treeUri)
            saveSourceDirs(dirs)
        }
        Unit
    }

    override suspend fun removeSourceDir(treeUri: Uri) = withContext(Dispatchers.IO) {
        saveSourceDirs(getSourceDirs().filterNot { it == treeUri })
        try {
            context.contentResolver.releasePersistableUriPermission(treeUri, permissionFlags)
        } catch (e: Exception) {
            // The permission may already have been revoked by the system.
        }
        Unit
    }

    override suspend fun getOutputDir(): Uri? = withContext(Dispatchers.IO) {
        preferences.getString(KEY_OUTPUT_DIR, null)?.let(Uri::parse)
    }

    override suspend fun setOutputDir(treeUri: Uri) = withContext(Dispatchers.IO) {
        persistPermission(treeUri)
        preferences.edit().putString(KEY_OUTPUT_DIR, treeUri.toString()).apply()
        Unit
    }

    private fun saveSourceDirs(dirs: List<Uri>) {
        val array = JSONArray()
        dirs.forEach { array.put(it.toString()) }
        preferences.edit().putString(KEY_SOURCE_DIRS, array.toString()).apply()
    }

    override suspend fun decodedMetadata(): Map<String, DecodedMetadata> = withContext(Dispatchers.IO) {
        metadataStore.load()
    }

    override suspend fun removeDecodedMetadata(ids: Set<String>) = withContext(Dispatchers.IO) {
        metadataStore.remove(ids)
        Unit
    }

    override suspend fun saveDecodedMetadata(metadata: List<DecodedMetadata>) =
        withContext(Dispatchers.IO) {
            metadataStore.save(metadata)
        }

    override suspend fun renameRecords(): List<RenameRecord> = withContext(Dispatchers.IO) {
        recordStore.load()
    }

    override suspend fun saveRenameRecords(records: List<RenameRecord>) = withContext(Dispatchers.IO) {
        recordStore.save(records)
        Unit
    }

    override suspend fun getEnabledFormats(): Set<String>? = withContext(Dispatchers.IO) {
        val raw = preferences.getString(KEY_ENABLED_FORMATS, null) ?: return@withContext null
        try {
            val array = JSONArray(raw)
            (0 until array.length()).map { array.getString(it) }.toSet()
        } catch (e: Exception) {
            null
        }
    }

    override suspend fun setEnabledFormats(formats: Set<String>) {
        // Called from the UI thread on each toggle; apply() updates the in-memory value
        // immediately and serializes the disk write, so toggles cannot commit out of order.
        val array = JSONArray()
        formats.forEach { array.put(it) }
        preferences.edit().putString(KEY_ENABLED_FORMATS, array.toString()).apply()
    }

    override suspend fun getPlayMode(): String? = withContext(Dispatchers.IO) {
        preferences.getString(KEY_PLAY_MODE, null)
    }

    override suspend fun setPlayMode(mode: String) {
        preferences.edit().putString(KEY_PLAY_MODE, mode).apply()
    }

    override suspend fun persistPermission(treeUri: Uri) = withContext(Dispatchers.IO) {
        context.contentResolver.takePersistableUriPermission(treeUri, permissionFlags)
        Unit
    }

    override suspend fun deleteDocument(documentUri: Uri) = withContext(Dispatchers.IO) {
        DocumentsContract.deleteDocument(context.contentResolver, documentUri)
        Unit
    }

    /** One failing directory must not hide the files from the others. */
    override suspend fun listChildren(treeUris: List<Uri>): List<DirectoryEntry> =
        withContext(Dispatchers.IO) {
            coroutineScope {
                treeUris
                    .map { uri ->
                        async { runCatching { listChildren(uri) }.getOrDefault(emptyList()) }
                    }
                    .awaitAll()
                    .flatten()
                    .sortedBy { it.name.lowercase() }
            }
        }

    override suspend fun listChildren(treeUri: Uri): List<DirectoryEntry> =
        withContext(Dispatchers.IO) {
            val key = treeUri.toString()
            val previous = synchronized(this@DefaultDataRepository) {
                ensureIndexLoaded()
                libraryIndex[key]
            }
            val scanned = TreeScanner(context.contentResolver, ignoredDirNames())
                .scan(treeUri, previous)
            synchronized(this@DefaultDataRepository) {
                libraryIndex = libraryIndex + (key to scanned)
            }
            scanned.files
        }

    override suspend fun indexedFiles(treeUri: Uri): List<DirectoryEntry> =
        withContext(Dispatchers.IO) {
            synchronized(this@DefaultDataRepository) {
                ensureIndexLoaded()
                libraryIndex[treeUri.toString()]?.files.orEmpty()
            }
        }

    override suspend fun getIgnoredDirs(): Set<String> =
        withContext(Dispatchers.IO) { ignoredDirNames() }

    override suspend fun setIgnoredDirs(names: Set<String>) {
        val array = JSONArray()
        names.forEach { array.put(it) }
        preferences.edit().putString(KEY_IGNORED_DIRS, array.toString()).apply()
    }

    override suspend fun saveIndex() = withContext(Dispatchers.IO) {
        val activeTrees = buildSet {
            getSourceDirs().forEach { add(it.toString()) }
            getOutputDir()?.let { add(it.toString()) }
        }
        val snapshot = synchronized(this@DefaultDataRepository) {
            ensureIndexLoaded()
            libraryIndex = libraryIndex.filterKeys { it in activeTrees }
            libraryIndex
        }
        indexStore.save(snapshot)
    }

    override suspend fun cachedSnapshot(): LibrarySnapshot? = withContext(Dispatchers.IO) {
        snapshotStore.load()
    }

    override suspend fun saveSnapshot(files: List<DirectoryEntry>, tracks: List<MusicTrack>) =
        withContext(Dispatchers.IO) {
            snapshotStore.save(files, tracks)
        }

    private fun ensureIndexLoaded() {
        if (!indexLoaded) {
            libraryIndex = indexStore.load()
            indexLoaded = true
        }
    }

    private fun ignoredDirNames(): Set<String> {
        val raw = preferences.getString(KEY_IGNORED_DIRS, null) ?: return DEFAULT_IGNORED_DIRS
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).map { array.getString(it) }.toSet()
        } catch (e: Exception) {
            DEFAULT_IGNORED_DIRS
        }
    }

    private companion object {
        val DEFAULT_IGNORED_DIRS = setOf("Android", "LOST.DIR")
        const val KEY_IGNORED_DIRS = "ignored_dirs"
        const val KEY_TREE_URI = "tree_uri"
        const val KEY_SOURCE_DIRS = "source_dirs"
        const val KEY_OUTPUT_DIR = "output_dir"
        const val KEY_ENABLED_FORMATS = "enabled_formats"
        const val KEY_PLAY_MODE = "play_mode"
    }
}
