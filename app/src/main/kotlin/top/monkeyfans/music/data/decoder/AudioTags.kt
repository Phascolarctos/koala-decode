package top.monkeyfans.music.data.decoder

import android.content.Context
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.max

/** Display metadata copied into the decoded file, without touching the audio frames. */
internal data class AudioTagFields(
    val title: String,
    val artist: String,
    val album: String,
    val cover: ByteArray?,
)

internal data class FlacHeader(
    /** "fLaC" + STREAMINFO + inserted metadata blocks, followed by the rest of the first chunk. */
    val prefix: ByteArray,
    /** Size of the VORBIS_COMMENT payload so ReplayGain can be patched in place later. */
    val commentPayloadSize: Int,
    /** Offset in the first chunk where the audio frames start. */
    val audioStart: Int,
    /** Absolute offset of the VORBIS_COMMENT payload, after any preserved SEEKTABLE. */
    val commentPayloadOffset: Int,
)

/**
 * Builds container-level tags for the two decoded formats. Only metadata blocks are inserted;
 * audio frames are copied verbatim, so the result stays bit-perfect.
 */
internal object AudioTags {

    const val FLAC_COMMENT_PAYLOAD_OFFSET = 4 + 4 + 34 + 4
    const val ID3_TAG_SIZE = 4096
    const val FLAC_STREAM_PREFIX = 4 + 4 + 34

    private const val FLAC_MAGIC = "fLaC"
    private const val FLAC_BLOCK_STREAMINFO = 0
    private const val FLAC_BLOCK_SEEKTABLE = 3
    private const val FLAC_BLOCK_VORBIS_COMMENT = 4
    private const val FLAC_BLOCK_PICTURE = 6
    private const val PADDING_KEY = "PADDING="
    private const val PADDING_OVERHEAD = 4 + 8
    private const val COMMENT_RESERVE = 160

    private val VENDOR = "koala-decode".toByteArray(Charsets.UTF_8)

    fun flacInfo(firstChunk: ByteArray): FlacInfo? {
        if (firstChunk.size < FLAC_STREAM_PREFIX) return null
        if (String(firstChunk, 0, 4, Charsets.US_ASCII) != FLAC_MAGIC) return null
        // STREAMINFO must be the first metadata block.
        if ((firstChunk[4].toInt() and 0x7F) != FLAC_BLOCK_STREAMINFO) return null
        val sampleRate = ((firstChunk[18].toInt() and 0xff) shl 12) or
                ((firstChunk[19].toInt() and 0xff) shl 4) or
                ((firstChunk[20].toInt() and 0xff) ushr 4)
        val channels = ((firstChunk[20].toInt() ushr 1) and 0x07) + 1
        val bits = (((firstChunk[20].toInt() and 0x01) shl 4) or
                ((firstChunk[21].toInt() and 0xff) ushr 4)) + 1
        val totalSamples = ((firstChunk[21].toLong() and 0x0fL) shl 32) or
                ((firstChunk[22].toLong() and 0xffL) shl 24) or
                ((firstChunk[23].toLong() and 0xffL) shl 16) or
                ((firstChunk[24].toLong() and 0xffL) shl 8) or
                (firstChunk[25].toLong() and 0xffL)
        if (sampleRate <= 0 || channels !in 1..8 || bits !in 4..32) return null
        return FlacInfo(sampleRate, channels, bits, totalSamples)
    }

    fun flacHeaderPrefix(firstChunk: ByteArray, fields: AudioTagFields): FlacHeader? {
        if (flacInfo(firstChunk) == null) return null
        val streamInfoHeader = firstChunk.copyOfRange(4, 8)
        // A following metadata block means STREAMINFO is no longer the last one.
        streamInfoHeader[0] = (streamInfoHeader[0].toInt() and 0x7f).toByte()

        // Keep metadata blocks we do not replace. SEEKTABLE must stay right after STREAMINFO.
        val seekTables = mutableListOf<ByteArray>()
        val others = mutableListOf<ByteArray>()
        var offset = 4
        while (true) {
            if (offset + 4 > firstChunk.size) return null
            val headerByte = firstChunk[offset].toInt() and 0xff
            val type = headerByte and 0x7f
            val length = ((firstChunk[offset + 1].toInt() and 0xff) shl 16) or
                    ((firstChunk[offset + 2].toInt() and 0xff) shl 8) or
                    (firstChunk[offset + 3].toInt() and 0xff)
            val next = offset + 4 + length
            if (next > firstChunk.size) return null
            if (type != FLAC_BLOCK_STREAMINFO &&
                type != FLAC_BLOCK_VORBIS_COMMENT &&
                type != FLAC_BLOCK_PICTURE
            ) {
                val block = firstChunk.copyOfRange(offset, next).also {
                    it[0] = (it[0].toInt() and 0x7f).toByte()
                }
                if (type == FLAC_BLOCK_SEEKTABLE) seekTables += block else others += block
            }
            offset = next
            if (headerByte and 0x80 != 0) break
        }

        val commentPayloadSize = reserveFlacCommentSize(fields)
        val comment = buildFlacCommentPayload(fields, null, commentPayloadSize) ?: return null
        val picture = fields.cover?.takeIf { it.isNotEmpty() }?.let { buildFlacPicture(it) }
        val commentPayloadOffset = 4 + 4 + 34 + seekTables.sumOf { it.size } + 4

        val blocks = mutableListOf<ByteArray>()
        blocks += seekTables
        blocks += flacBlock(FLAC_BLOCK_VORBIS_COMMENT, comment)
        if (picture != null) blocks += flacBlock(FLAC_BLOCK_PICTURE, picture)
        blocks += others
        if (blocks.isNotEmpty()) {
            val last = blocks.last()
            last[0] = (last[0].toInt() or 0x80).toByte()
        }

        val out = ByteArrayOutputStream()
        out.write(firstChunk, 0, 4)
        out.write(streamInfoHeader)
        out.write(firstChunk, 8, 34)
        blocks.forEach { out.write(it) }
        return FlacHeader(out.toByteArray(), commentPayloadSize, offset, commentPayloadOffset)
    }

    fun patchFlacComment(
        context: Context,
        uri: Uri,
        fields: AudioTagFields,
        gainDb: Double,
        payloadSize: Int,
        payloadOffset: Int,
    ): Boolean {
        val payload = buildFlacCommentPayload(fields, gainDb, payloadSize) ?: return false
        return writeAt(context, uri, payloadOffset.toLong(), payload)
    }

    /** 0 when there is no ID3 tag, [BYTES_TO_SKIP_TAG] when it does not fit the first chunk. */
    fun id3v2Size(firstChunk: ByteArray): Int {
        if (firstChunk.size < 10) return 0
        if (firstChunk[0] != 'I'.code.toByte() ||
            firstChunk[1] != 'D'.code.toByte() ||
            firstChunk[2] != '3'.code.toByte()
        ) {
            return 0
        }
        val size = syncSafe(firstChunk, 6)
        val total = 10 + size
        return if (total <= firstChunk.size) total else BYTES_TO_SKIP_TAG
    }

    fun id3Tag(fields: AudioTagFields, gainDb: Double?, minimumTotalSize: Int): ByteArray? {
        val body = ByteArrayOutputStream()
        textFrame(body, "TIT2", fields.title)
        textFrame(body, "TPE1", fields.artist)
        textFrame(body, "TALB", fields.album)
        fields.cover?.takeIf { it.isNotEmpty() }?.let { cover ->
            val data = ByteArrayOutputStream()
            data.write(0) // ISO-8859-1
            data.write(sniffImageMime(cover).toByteArray(Charsets.US_ASCII))
            data.write(0)
            data.write(3) // front cover
            data.write(0) // empty description
            data.write(cover)
            writeFrame(body, "APIC", data.toByteArray())
        }
        if (gainDb != null) {
            val data = ByteArrayOutputStream()
            data.write(0)
            data.write("REPLAYGAIN_TRACK_GAIN".toByteArray(Charsets.US_ASCII))
            data.write(0)
            data.write(formatGain(gainDb).toByteArray(Charsets.US_ASCII))
            data.write(0)
            writeFrame(body, "TXXX", data.toByteArray())
        }
        val frames = body.toByteArray()
        val total = max(minimumTotalSize, frames.size + 10)
        if (total - 10 < frames.size) return null
        val out = ByteArrayOutputStream(total)
        out.write('I'.code)
        out.write('D'.code)
        out.write('3'.code)
        out.write(3) // ID3v2.3
        out.write(0) // flags
        out.write(0)
        writeSyncSafe(out, total - 10)
        out.write(frames)
        repeat(total - 10 - frames.size) { out.write(0) }
        return out.toByteArray()
    }

    fun patchId3Tag(
        context: Context,
        uri: Uri,
        fields: AudioTagFields,
        gainDb: Double,
        totalSize: Int,
    ): Boolean {
        val tag = id3Tag(fields, gainDb, totalSize) ?: return false
        if (tag.size != totalSize) return false
        return writeAt(context, uri, 0L, tag)
    }

    fun sniffImageMime(bytes: ByteArray): String = when {
        bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() &&
                bytes[2] == 0xFF.toByte() -> "image/jpeg"

        bytes.size >= 8 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte() &&
                bytes[2] == 'N'.code.toByte() && bytes[3] == 'G'.code.toByte() -> "image/png"

        bytes.size >= 6 && String(bytes, 0, 4, Charsets.US_ASCII) == "GIF8" -> "image/gif"
        bytes.size >= 12 && String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" &&
                String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP" -> "image/webp"

        bytes.size >= 2 && bytes[0] == 'B'.code.toByte() &&
                bytes[1] == 'M'.code.toByte() -> "image/bmp"

        else -> "image/jpeg"
    }

    private fun reserveFlacCommentSize(fields: AudioTagFields): Int =
        max(2048, baseCommentSize(fields, null) + PADDING_OVERHEAD + COMMENT_RESERVE)

    private fun baseCommentSize(fields: AudioTagFields, gainDb: Double?): Int =
        4 + VENDOR.size + 4 + flacComments(fields, gainDb).sumOf { 4 + it.size }

    private fun buildFlacCommentPayload(
        fields: AudioTagFields,
        gainDb: Double?,
        exactSize: Int,
    ): ByteArray? {
        val entries = flacComments(fields, gainDb).toMutableList()
        val base = 4 + VENDOR.size + 4 + entries.sumOf { 4 + it.size }
        val padLength = exactSize - base - PADDING_OVERHEAD
        if (padLength < 0) return null
        entries += (PADDING_KEY + " ".repeat(padLength)).toByteArray(Charsets.UTF_8)
        val out = ByteArrayOutputStream(exactSize)
        writeLeInt(out, VENDOR.size)
        out.write(VENDOR)
        writeLeInt(out, entries.size)
        entries.forEach {
            writeLeInt(out, it.size)
            out.write(it)
        }
        if (out.size() != exactSize) return null
        return out.toByteArray()
    }

    private fun flacComments(fields: AudioTagFields, gainDb: Double?): List<ByteArray> {
        val entries = mutableListOf<ByteArray>()
        fun add(key: String, value: String) {
            if (value.isNotBlank()) entries += "$key=$value".toByteArray(Charsets.UTF_8)
        }
        add("TITLE", fields.title)
        add("ARTIST", fields.artist)
        add("ALBUM", fields.album)
        if (gainDb != null) add("REPLAYGAIN_TRACK_GAIN", formatGain(gainDb))
        return entries
    }

    private fun buildFlacPicture(cover: ByteArray): ByteArray? {
        val payload = ByteArrayOutputStream(cover.size + 64)
        val mime = sniffImageMime(cover).toByteArray(Charsets.US_ASCII)
        writeBeInt(payload, 3) // front cover
        writeBeInt(payload, mime.size)
        payload.write(mime)
        writeBeInt(payload, 0) // description
        writeBeInt(payload, 0) // width
        writeBeInt(payload, 0) // height
        writeBeInt(payload, 0) // depth
        writeBeInt(payload, 0) // colors
        writeBeInt(payload, cover.size)
        payload.write(cover)
        val data = payload.toByteArray()
        if (data.size > 0xffffff) return null
        return data
    }

    private fun flacBlock(type: Int, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(payload.size + 4)
        out.write(flacBlockHeader(type, payload.size, last = false))
        out.write(payload)
        return out.toByteArray()
    }

    private fun flacBlockHeader(type: Int, length: Int, last: Boolean): ByteArray = byteArrayOf(
        ((if (last) 0x80 else 0) or type).toByte(),
        (length ushr 16).toByte(),
        (length ushr 8).toByte(),
        length.toByte(),
    )

    private fun textFrame(out: ByteArrayOutputStream, id: String, value: String) {
        if (value.isBlank()) return
        val data = ByteArrayOutputStream()
        data.write(1) // UTF-16 with BOM
        data.write(0xff)
        data.write(0xfe)
        data.write(value.toByteArray(Charsets.UTF_16LE))
        data.write(0)
        data.write(0)
        writeFrame(out, id, data.toByteArray())
    }

    private fun writeFrame(out: ByteArrayOutputStream, id: String, data: ByteArray) {
        out.write(id.toByteArray(Charsets.US_ASCII))
        writeBeInt(out, data.size)
        out.write(0)
        out.write(0)
        out.write(data)
    }

    private fun writeAt(context: Context, uri: Uri, offset: Long, bytes: ByteArray): Boolean =
        runCatching {
            context.contentResolver.openFileDescriptor(uri, "rw")?.use { descriptor ->
                FileOutputStream(descriptor.fileDescriptor).use { stream ->
                    stream.channel.position(offset)
                    stream.write(bytes)
                    stream.flush()
                }
            } != null
        }.getOrDefault(false)

    private fun formatGain(gainDb: Double): String = String.format(Locale.US, "%.2f dB", gainDb)

    private fun writeLeInt(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xff)
        out.write((value ushr 8) and 0xff)
        out.write((value ushr 16) and 0xff)
        out.write((value ushr 24) and 0xff)
    }

    private fun writeBeInt(out: ByteArrayOutputStream, value: Int) {
        out.write((value ushr 24) and 0xff)
        out.write((value ushr 16) and 0xff)
        out.write((value ushr 8) and 0xff)
        out.write(value and 0xff)
    }

    private fun writeSyncSafe(out: ByteArrayOutputStream, value: Int) {
        out.write((value ushr 21) and 0x7f)
        out.write((value ushr 14) and 0x7f)
        out.write((value ushr 7) and 0x7f)
        out.write(value and 0x7f)
    }

    private fun syncSafe(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0x7f) shl 21) or
                ((bytes[offset + 1].toInt() and 0x7f) shl 14) or
                ((bytes[offset + 2].toInt() and 0x7f) shl 7) or
                (bytes[offset + 3].toInt() and 0x7f)

    const val BYTES_TO_SKIP_TAG = -1
}

internal data class FlacInfo(
    val sampleRate: Int,
    val channels: Int,
    val bitsPerSample: Int,
    val totalSamples: Long,
)
