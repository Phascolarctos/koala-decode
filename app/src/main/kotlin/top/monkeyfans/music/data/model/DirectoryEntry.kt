package top.monkeyfans.music.data.model

import android.net.Uri
import android.provider.DocumentsContract

data class DirectoryEntry(
    val id: String,
    val name: String,
    val mimeType: String,
    val size: Long?,
    val lastModifiedTime: Long?,
    /** Tree URI this entry was listed from; needed once multiple source dirs are allowed. */
    val treeUri: Uri? = null,
) {
    val isDir: Boolean
        get() = mimeType == DocumentsContract.Document.MIME_TYPE_DIR

    /** Unique across trees (document ids may repeat in different roots). */
    val key: String
        get() = if (treeUri == null) id else "$treeUri|$id"
}
