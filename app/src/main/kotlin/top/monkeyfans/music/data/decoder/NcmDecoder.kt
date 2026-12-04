package top.monkeyfans.music.data.decoder

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import top.monkeyfans.music.AppMessages
import top.monkeyfans.music.data.model.DecodedMetadata
import top.monkeyfans.music.data.model.DirectoryEntry
import top.monkeyfans.music.data.model.MusicTrack
import java.io.File
import java.io.InputStream
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlin.math.min

class NcmDecoder : MusicDecoder {
    override fun supports(entry: DirectoryEntry): Boolean =
        entry.name.endsWith(".ncm", ignoreCase = true)

    override suspend fun decode(
        context: Context,
        sourceTreeUri: Uri,
        outputTreeUri: Uri?,
        entry: DirectoryEntry,
    ): DecodeResult = withContext(Dispatchers.IO) {
        var createdOutputUri: Uri? = null
        try {
            val sourceUri = DocumentsContract.buildDocumentUriUsingTree(sourceTreeUri, entry.id)
            val input = context.contentResolver.openInputStream(sourceUri)
                ?: return@withContext DecodeResult(
                    error = IllegalArgumentException(AppMessages.cannotReadSource),
                )

            // The audio is streamed in small chunks. Holding the whole file (or a copy of it)
            // in memory exceeds the heap for large NCM files and crashes the app.
            input.use { source ->
                val header = ByteArray(14)
                if (!source.readFully(header)) {
                    return@withContext DecodeResult(
                        error = IllegalArgumentException(AppMessages.cannotReadSource),
                    )
                }
                if (!header.isNcm()) {
                    return@withContext DecodeResult(
                        error = IllegalArgumentException(AppMessages.invalidNcm),
                    )
                }

                val keyLength = header.leInt(10)
                if (keyLength <= 0 || keyLength > MAX_SECTION_SIZE) {
                    return@withContext DecodeResult(
                        error = IllegalArgumentException(AppMessages.invalidKeyLength),
                    )
                }
                val keyData = ByteArray(keyLength)
                if (!source.readFully(keyData)) {
                    return@withContext DecodeResult(
                        error = IllegalArgumentException(AppMessages.incompleteKey),
                    )
                }
                // XOR 0x64 -> AES-128-ECB (no padding) with CORE_KEY -> manual unpad
                val keyPlain = aes128ToSlice(keyData.xor(0x64), CORE_KEY)
                if (keyPlain.size <= 17 || !String(
                        keyPlain.copyOfRange(0, 17),
                        Charsets.US_ASCII
                    ).equals("neteasecloudmusic", true)
                ) {
                    return@withContext DecodeResult(
                        error = IllegalArgumentException(AppMessages.keyVerificationFailed),
                    )
                }
                val rc4Key = keyPlain.copyOfRange(17, keyPlain.size)
                val decryptTable = buildDecryptTable(rc4Key)

                val lengthBytes = ByteArray(4)
                if (!source.readFully(lengthBytes)) {
                    return@withContext DecodeResult(
                        error = IllegalArgumentException(AppMessages.missingMetadataLength),
                    )
                }
                val metaLength = lengthBytes.leInt(0)
                if (metaLength < 0 || metaLength > MAX_SECTION_SIZE) {
                    return@withContext DecodeResult(
                        error = IllegalArgumentException(AppMessages.invalidMetadataLength),
                    )
                }
                val metaBytes = ByteArray(metaLength)
                if (!source.readFully(metaBytes)) {
                    return@withContext DecodeResult(
                        error = IllegalArgumentException(AppMessages.incompleteMetadata),
                    )
                }
                val metaJson = parseMeta(metaBytes)

                // After meta: 4 bytes CRC32 + 5 bytes reserved, then the 4-byte cover length.
                if (!source.skipFully(9)) {
                    return@withContext DecodeResult(
                        error = IllegalArgumentException(AppMessages.incompleteCover),
                    )
                }
                if (!source.readFully(lengthBytes)) {
                    return@withContext DecodeResult(
                        error = IllegalArgumentException(AppMessages.missingCoverLength),
                    )
                }
                val coverLength = lengthBytes.leInt(0)
                if (coverLength < 0 || coverLength > MAX_SECTION_SIZE) {
                    return@withContext DecodeResult(
                        error = IllegalArgumentException(AppMessages.invalidCoverLength),
                    )
                }
                val coverBytes = ByteArray(coverLength)
                if (!source.readFully(coverBytes)) {
                    return@withContext DecodeResult(
                        error = IllegalArgumentException(AppMessages.incompleteCover),
                    )
                }

                // Everything before the audio payload. The NCM payload is a 1:1 XOR copy,
                // so this lets us verify that the decoded bytes were not truncated.
                val headerBytes = 14 + keyLength + 4 + metaLength + 9 + 4 + coverLength
                val name = metaJson.optString("musicName")
                    .ifBlank { entry.name.substringBeforeLast('.') }
                val artist = parseArtist(metaJson)
                val album = metaJson.optString("album")
                val tagFields = AudioTagFields(
                    title = name,
                    artist = artist,
                    album = album,
                    cover = coverBytes.takeIf { it.isNotEmpty() },
                )

                val buffer = ByteArray(BUFFER_SIZE)
                // FLAC metadata (seek table, embedded cover) can exceed 64 KB, so the first
                // read is larger; streaming afterwards uses the small buffer again.
                val firstBuffer = ByteArray(FIRST_CHUNK_SIZE)
                var streamOffset = 0
                val firstRead = source.read(firstBuffer)
                if (firstRead <= 0) {
                    return@withContext DecodeResult(
                        error = IllegalArgumentException(AppMessages.emptyAudio),
                    )
                }
                val firstChunk = firstBuffer.copyOf(firstRead)
                xorInPlace(firstChunk, streamOffset, decryptTable)
                val format = detectFormat(firstChunk, metaJson.optString("format"))
                val mimeType = when (format) {
                    "flac" -> "audio/flac"
                    "mp3" -> "audio/mpeg"
                    "m4a" -> "audio/mp4"
                    else -> "audio/*"
                }
                if (format == "flac" && AudioTags.flacInfo(firstChunk) == null) {
                    return@withContext DecodeResult(
                        error = IllegalArgumentException(AppMessages.invalidAudio),
                    )
                }
                // With an output dir configured, write to its root. Otherwise keep the
                // decoded file next to its source.
                val targetTree = outputTreeUri ?: sourceTreeUri
                val parentId = if (outputTreeUri != null) {
                    DocumentsContract.getTreeDocumentId(outputTreeUri)
                } else {
                    val separator = entry.id.lastIndexOf('/')
                    if (separator >= 0) {
                        entry.id.substring(0, separator)
                    } else {
                        DocumentsContract.getTreeDocumentId(sourceTreeUri)
                    }
                }
                val parentUri = DocumentsContract.buildChildDocumentsUriUsingTree(targetTree, parentId)
                val outputName = entry.name.substringBeforeLast('.', entry.name) + "." + format
                val outputUri = DocumentsContract.createDocument(
                    context.contentResolver,
                    parentUri,
                    mimeType,
                    outputName,
                ) ?: return@withContext DecodeResult(
                    error = IllegalStateException(AppMessages.cannotCreateOutput),
                )
                createdOutputUri = outputUri
                val output = context.contentResolver.openOutputStream(outputUri)
                    ?: return@withContext DecodeResult(
                        error = IllegalStateException(AppMessages.cannotWriteOutput),
                    )

                var writtenBytes = 0L
                var consumedAudioBytes = 0L
                var warning: String? = null
                output.use { out ->
                    when (format) {
                        "flac" -> {
                            val header = runCatching {
                                AudioTags.flacHeaderPrefix(firstChunk, tagFields)
                            }.getOrNull()
                            if (header != null) {
                                out.write(header.prefix)
                                out.write(
                                    firstChunk,
                                    header.audioStart,
                                    firstChunk.size - header.audioStart,
                                )
                                writtenBytes += header.prefix.size +
                                        (firstChunk.size - header.audioStart)
                            } else {
                                Log.w(TAG, "FLAC tags skipped: metadata does not fit the first chunk")
                                out.write(firstChunk)
                                writtenBytes += firstChunk.size
                            }
                        }

                        "mp3" -> {
                            val skip = AudioTags.id3v2Size(firstChunk)
                            val tag = if (skip >= 0) {
                                runCatching {
                                    AudioTags.id3Tag(tagFields, null, AudioTags.ID3_TAG_SIZE)
                                }.getOrNull()
                            } else {
                                null
                            }
                            if (tag != null) {
                                out.write(tag)
                                out.write(firstChunk, skip, firstChunk.size - skip)
                                writtenBytes += tag.size + (firstChunk.size - skip)
                            } else if (skip >= 0) {
                                out.write(firstChunk, skip, firstChunk.size - skip)
                                writtenBytes += firstChunk.size - skip
                            } else {
                                // The source ID3 tag is larger than the first chunk; leave it untouched.
                                out.write(firstChunk)
                                writtenBytes += firstChunk.size
                            }
                        }

                        else -> {
                            out.write(firstChunk)
                            writtenBytes += firstChunk.size
                        }
                    }
                    consumedAudioBytes += firstChunk.size
                    streamOffset += firstChunk.size
                    while (true) {
                        ensureActive()
                        val read = source.read(buffer)
                        if (read <= 0) break
                        xorInPlace(buffer, streamOffset, decryptTable, read)
                        out.write(buffer, 0, read)
                        writtenBytes += read
                        consumedAudioBytes += read
                        streamOffset += read
                    }
                }

                val expectedAudioBytes = entry.size?.let { it - headerBytes }
                if (expectedAudioBytes != null && expectedAudioBytes >= 0 &&
                    expectedAudioBytes != consumedAudioBytes
                ) {
                    Log.w(
                        TAG,
                        "NCM audio length mismatch: expected $expectedAudioBytes, got $consumedAudioBytes",
                    )
                    warning = AppMessages.incompleteAudio
                }

                // Loudness is measured after the decode batch (see MainScreenViewModel), so the
                // decode path never re-decodes the file and never rewrites it in place.
                val gainDb: Double? = null

                val coverUri = saveCover(context, entry.key, coverBytes)
                val outputId = runCatching { DocumentsContract.getDocumentId(outputUri) }
                    .getOrDefault(entry.id)
                val metadata = DecodedMetadata(
                    id = outputId,
                    name = name,
                    artist = artist,
                    album = album,
                    format = format,
                    coverPath = coverUri?.path,
                    replayGainDb = gainDb,
                )
                val track = MusicTrack(
                    id = outputId,
                    name = name,
                    artist = artist,
                    album = album,
                    format = format,
                    coverUri = coverUri,
                    sourceUri = outputUri,
                    replayGainDb = gainDb,
                )
                DecodeResult(
                    track = track,
                    outputUri = outputUri,
                    outputSize = writtenBytes,
                    metadata = metadata,
                    warning = warning,
                )
            }
        } catch (e: CancellationException) {
            // Do not leave a half-written output file behind when the user stops.
            createdOutputUri?.let {
                runCatching { DocumentsContract.deleteDocument(context.contentResolver, it) }
            }
            throw e
        } catch (e: Exception) {
            createdOutputUri?.let {
                runCatching { DocumentsContract.deleteDocument(context.contentResolver, it) }
            }
            DecodeResult(error = e)
        }
    }

    private fun InputStream.readFully(target: ByteArray): Boolean {
        var read = 0
        while (read < target.size) {
            val count = read(target, read, target.size - read)
            if (count <= 0) return false
            read += count
        }
        return true
    }

    private fun InputStream.skipFully(count: Int): Boolean {
        var remaining = count
        val buffer = ByteArray(1024)
        while (remaining > 0) {
            val read = read(buffer, 0, min(remaining, buffer.size))
            if (read <= 0) return false
            remaining -= read
        }
        return true
    }

    /** Decrypt in place; the table index is the 1-based absolute audio-stream offset. */
    private fun xorInPlace(data: ByteArray, streamOffset: Int, table: IntArray, length: Int = data.size) {
        for (index in 0 until length) {
            data[index] = (data[index].toInt() xor table[(streamOffset + index + 1) and 0xff]).toByte()
        }
    }

    private fun ByteArray.isNcm(): Boolean {
        val magic = "ctenfdam".toByteArray(Charsets.US_ASCII)
        if (size < magic.size) return false
        return copyOfRange(0, magic.size).contentEquals(magic) ||
                copyOfRange(0, magic.size).contentEquals("CTENFDAM".toByteArray(Charsets.US_ASCII))
    }

    private fun ByteArray.leInt(offset: Int): Int =
        (this[offset].toInt() and 0xff) or
                ((this[offset + 1].toInt() and 0xff) shl 8) or
                ((this[offset + 2].toInt() and 0xff) shl 16) or
                ((this[offset + 3].toInt() and 0xff) shl 24)

    private fun ByteArray.xor(mask: Int): ByteArray = ByteArray(size) { (this[it].toInt() xor mask).toByte() }

    /** AES-128 ECB without padding, then manual PKCS#7 unpad (mirrors aes128_to_slice + unpad). */
    private fun aes128ToSlice(data: ByteArray, key: String): ByteArray {
        if (data.isEmpty()) return data
        if (data.size % 16 != 0) throw IllegalArgumentException(AppMessages.invalidCipherLength)
        val secretKey = SecretKeySpec(key.toByteArray(Charsets.US_ASCII), "AES")
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey)
        return unpad(cipher.doFinal(data))
    }

    /** Lenient PKCS#7 removal: invalid padding is returned unchanged. */
    private fun unpad(data: ByteArray): ByteArray {
        val pad = data.lastOrNull()?.toInt()?.and(0xff) ?: return data
        if (pad == 0 || pad > data.size || pad > 16) return data
        return data.copyOfRange(0, data.size - pad)
    }

    /** XOR 0x63 -> strip 22-byte prefix -> Base64 -> AES with META_KEY -> strip "music:"/"dj:". */
    private fun parseMeta(encrypted: ByteArray): JSONObject {
        if (encrypted.isEmpty()) return JSONObject()
        val obfuscated = encrypted.xor(0x63)
        var text = String(obfuscated, Charsets.UTF_8).trim('\u0000').trim()
        val prefix = "163 key(Don't modify):"
        if (text.startsWith(prefix, ignoreCase = true)) {
            text = text.substring(prefix.length)
        }
        val decoded = try {
            Base64.decode(text, Base64.DEFAULT)
        } catch (e: IllegalArgumentException) {
            return JSONObject()
        }
        val plain = String(aes128ToSlice(decoded, META_KEY), Charsets.UTF_8).trim('\u0000').trim()
        var json = plain
        if (json.startsWith("music:", true)) {
            json = json.substring(6)
        } else if (json.startsWith("dj:", true)) {
            json = json.substring(3)
        }
        val start = json.indexOf('{')
        val end = json.lastIndexOf('}')
        if (start < 0 || end <= start) return JSONObject()
        return try {
            JSONObject(json.substring(start, end + 1))
        } catch (e: Exception) {
            JSONObject()
        }
    }

    private fun parseArtist(meta: JSONObject): String {
        val array = meta.optJSONArray("artist")
            ?: return meta.optString("artist").ifBlank { AppMessages.unknownArtist }
        return buildString {
            for (i in 0 until min(array.length(), 4)) {
                // Netease stores artists as [name, id] pairs; some files use plain names.
                val name = array.optJSONArray(i)?.optString(0) ?: array.optString(i)
                if (name.isBlank()) continue
                if (isNotEmpty()) append(" / ")
                append(name)
            }
        }.ifBlank { AppMessages.unknownArtist }
    }

    private fun detectFormat(audio: ByteArray, declared: String): String {
        if (audio.size >= 4 && String(audio.copyOfRange(0, 4), Charsets.US_ASCII) == "fLaC") return "flac"
        if (audio.size >= 3 && String(audio.copyOfRange(0, 3), Charsets.US_ASCII) == "ID3") return "mp3"
        if (audio.size >= 2 && (audio[0].toInt() and 0xff) == 0xff && (audio[1].toInt() and 0xff) and 0xe0 == 0xe0) return "mp3"
        return declared.lowercase().ifBlank { "flac" }
    }

    private fun saveCover(context: Context, id: String, bytes: ByteArray): Uri? {
        if (bytes.isEmpty()) return null
        // filesDir (not cacheDir) so the cover survives cache eviction and restarts.
        val dir = File(context.applicationContext.filesDir, "covers")
        if (!dir.exists() && !dir.mkdirs()) return null
        val file = File(dir, "ncm_cover_${id.hashCode()}.img")
        file.writeBytes(bytes)
        return Uri.fromFile(file)
    }

    /** Mirrors build_decrypt_table: KSA, then a 256-byte lookup indexed by stream offset. */
    private fun buildDecryptTable(keyData: ByteArray): IntArray {
        if (keyData.isEmpty()) return IntArray(256) { it }
        val keyBox = IntArray(256) { it }
        var lastByte = 0
        var keyOffset = 0
        for (i in 0 until 256) {
            val swap = keyBox[i]
            val temp = (swap + lastByte + (keyData[keyOffset].toInt() and 0xff)) and 0xff
            keyOffset++
            if (keyOffset >= keyData.size) keyOffset = 0
            keyBox[i] = keyBox[temp]
            keyBox[temp] = swap
            lastByte = temp
        }
        return IntArray(256) { j ->
            keyBox[(keyBox[j] + keyBox[(keyBox[j] + j) and 0xff]) and 0xff]
        }
    }

    private companion object {
        const val TAG = "NcmDecoder"
        const val CORE_KEY = "hzHRAmso5kInbaxW"
        const val META_KEY = "#14ljk_!\\]&0U<'("
        const val BUFFER_SIZE = 64 * 1024
        const val FIRST_CHUNK_SIZE = 4 * 1024 * 1024
        const val MAX_SECTION_SIZE = 16 * 1024 * 1024
    }
}
