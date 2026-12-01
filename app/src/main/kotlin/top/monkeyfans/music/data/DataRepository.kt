package top.monkeyfans.music.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.monkeyfans.music.data.model.DirectoryEntry

interface DataRepository {

    suspend fun persistPermission(treeUri: Uri)
    suspend fun listChildren(treeUri: Uri): List<DirectoryEntry>
    suspend fun deleteDocument(treeUri: Uri, documentId: String)
}

internal class DefaultDataRepository(
    private val context: Context
) : DataRepository {

    override suspend fun persistPermission(treeUri: Uri) = withContext(Dispatchers.IO) {
        context.contentResolver.takePersistableUriPermission(
            treeUri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        )
    }

    override suspend fun deleteDocument(treeUri: Uri, documentId: String) = withContext(Dispatchers.IO) {
        val documentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
        DocumentsContract.deleteDocument(context.contentResolver, documentUri)
        Unit
    }

    override suspend fun listChildren(treeUri: Uri): List<DirectoryEntry> =
        withContext(Dispatchers.IO) {
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                treeUri,
                DocumentsContract.getDocumentId(treeUri)
            )
            context.contentResolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED
                ),
                null, null, null
            )?.use { cursor ->
                val idIndex = cursor.getColumnIndexOrThrow(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID
                )
                val nameIndex = cursor.getColumnIndexOrThrow(
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME
                )
                val mimeIndex = cursor.getColumnIndexOrThrow(
                    DocumentsContract.Document.COLUMN_MIME_TYPE
                )
                val sizeIndex = cursor.getColumnIndexOrThrow(
                    DocumentsContract.Document.COLUMN_SIZE
                )
                val lastModifiedIndex = cursor.getColumnIndexOrThrow(
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED
                )
                buildList(cursor.count) {
                    while (cursor.moveToNext()) {
                        add(
                            DirectoryEntry(
                                id = cursor.getString(idIndex),
                                name = cursor.getString(nameIndex),
                                mimeType = cursor.getString(mimeIndex),
                                size = if (cursor.isNull(sizeIndex)) null else cursor.getLong(
                                    sizeIndex
                                ),
                                lastModifiedTime = if (cursor.isNull(lastModifiedIndex)) null
                                else cursor.getLong(lastModifiedIndex)
                            )
                        )
                    }
                }.sortedWith(
                    compareByDescending<DirectoryEntry> { it.isDir }
                        .thenBy { it.name.lowercase() }
                )
            } ?: emptyList()
        }

}
