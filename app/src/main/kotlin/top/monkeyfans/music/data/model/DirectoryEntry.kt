package top.monkeyfans.music.data.model

import android.provider.DocumentsContract

data class DirectoryEntry(
    val id: String,
    val name: String,
    val mimeType: String,
    val size: Long?,
    val lastModifiedTime: Long?
) {
    val isDir: Boolean
        get() = mimeType == DocumentsContract.Document.MIME_TYPE_DIR
}