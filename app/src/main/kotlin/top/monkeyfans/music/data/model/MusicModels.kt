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
)

data class RenameRecord(
    val id: String,
    val oldName: String,
    val newName: String,
    val time: Long,
)
