package top.monkeyfans.music.data.decoder

import android.content.Context
import android.net.Uri
import top.monkeyfans.music.data.model.DirectoryEntry
import top.monkeyfans.music.data.model.MusicTrack

interface MusicDecoder {
    val name: String
    fun supports(entry: DirectoryEntry): Boolean
    suspend fun decode(context: Context, treeUri: Uri, entry: DirectoryEntry): DecodeResult
}

data class DecodeResult(
    val track: MusicTrack? = null,
    val outputUri: Uri? = null,
    val error: Throwable? = null,
) {
    val isSuccess: Boolean get() = outputUri != null && error == null
}

object DecoderRegistry {
    private val decoders: List<MusicDecoder> = listOf(NcmDecoder())

    fun find(entry: DirectoryEntry): MusicDecoder? = decoders.firstOrNull { it.supports(entry) }

    fun all(): List<MusicDecoder> = decoders
}
