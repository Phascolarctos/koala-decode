package top.monkeyfans.music.data.model

import android.net.Uri

data class MusicTrack(
    val id: String,
    val name: String,
    val artist: String,
    val album: String,
    val format: String,
    val coverUri: Uri?,
    val sourceUri: Uri,
    val replayGainDb: Double? = null,
)

data class RenameRecord(
    val id: String,
    val oldName: String,
    val newName: String,
    val time: Long,
    val oldFormat: String = "",
    val newFormat: String = "",
    val oldSize: Long? = null,
    val newSize: Long? = null,
    /** Readable document id of the decoded output, e.g. primary:Music/song.flac. */
    val outputPath: String = "",
    val success: Boolean = true,
    val errorMessage: String = "",
)

/** Display info for a decoded file, keyed by its document id so it survives restarts. */
data class DecodedMetadata(
    val id: String,
    val name: String,
    val artist: String,
    val album: String,
    val format: String,
    val coverPath: String?,
    val replayGainDb: Double? = null,
)
