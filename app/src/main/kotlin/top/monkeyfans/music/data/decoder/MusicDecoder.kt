package top.monkeyfans.music.data.decoder

import android.content.Context
import android.net.Uri
import top.monkeyfans.music.data.model.DecodedMetadata
import top.monkeyfans.music.data.model.DirectoryEntry
import top.monkeyfans.music.data.model.MusicTrack

interface MusicDecoder {
    fun supports(entry: DirectoryEntry): Boolean
    suspend fun decode(
        context: Context,
        sourceTreeUri: Uri,
        outputTreeUri: Uri?,
        entry: DirectoryEntry,
    ): DecodeResult
}

data class DecodeResult(
    val track: MusicTrack? = null,
    val outputUri: Uri? = null,
    /** Number of bytes actually written to the output file, including container tags. */
    val outputSize: Long? = null,
    val error: Throwable? = null,
    /** Saved by the caller in one batch instead of once per file. */
    val metadata: DecodedMetadata? = null,
    /** Non-fatal integrity problem, e.g. the source size does not match the decrypted length. */
    val warning: String? = null,
)

object DecoderRegistry {
    private val decoders: List<MusicDecoder> = listOf(NcmDecoder())

    fun find(entry: DirectoryEntry): MusicDecoder? = decoders.firstOrNull { it.supports(entry) }

    fun all(): List<MusicDecoder> = decoders
}
