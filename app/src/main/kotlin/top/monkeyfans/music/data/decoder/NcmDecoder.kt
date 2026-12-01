package top.monkeyfans.music.data.decoder

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import top.monkeyfans.music.data.model.DirectoryEntry
import top.monkeyfans.music.data.model.MusicTrack
import java.io.File
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlin.math.min

class NcmDecoder : MusicDecoder {
    override val name: String = "NCM → 原始音频"

    override fun supports(entry: DirectoryEntry): Boolean =
        entry.name.endsWith(".ncm", ignoreCase = true)

    override suspend fun decode(
        context: Context,
        treeUri: Uri,
        entry: DirectoryEntry,
    ): DecodeResult = withContext(Dispatchers.IO) {
        try {
            val sourceUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, entry.id)
            val raw = context.contentResolver.openInputStream(sourceUri)?.use { it.readBytes() }
                ?: return@withContext DecodeResult(error = IllegalArgumentException("无法读取源文件"))
            if (raw.size < 14 || !raw.isNcm()) {
                return@withContext DecodeResult(error = IllegalArgumentException("不是有效的 NCM 文件"))
            }

            val keyLength = raw.leInt(10)
            ensureRange(raw.size, 14, keyLength)
            val keyPlain = aesDecrypt(raw.copyOfRange(14, 14 + keyLength).xor(0x64))
            if (keyPlain.size <= 17 || !String(keyPlain.copyOfRange(0, 17), Charsets.US_ASCII).equals("neteasecloudmusic", true)) {
                return@withContext DecodeResult(error = IllegalArgumentException("密钥区校验失败"))
            }
            val rc4Key = keyPlain.copyOfRange(17, keyPlain.size)

            var offset = 14 + keyLength
            val metaLength = readLength(raw, offset)
            offset += 4
            ensureRange(raw.size, offset, metaLength)
            val metaPlain = aesDecrypt(raw.copyOfRange(offset, offset + metaLength).xor(0x63))
            val metaJson = parseMeta(metaPlain)
            offset += metaLength

            offset += 4
            offset += 5
            val coverLength = readLength(raw, offset)
            offset += 4
            ensureRange(raw.size, offset, coverLength)
            val coverBytes = raw.copyOfRange(offset, offset + coverLength)
            offset += coverLength

            val audioBytes = rc4(raw.copyOfRange(offset, raw.size), rc4Key)
            val format = detectFormat(audioBytes, metaJson.optString("format"))
            val mimeType = when (format) {
                "flac" -> "audio/flac"
                "mp3" -> "audio/mpeg"
                "m4a" -> "audio/mp4"
                else -> "audio/*"
            }
            val separator = entry.id.lastIndexOf('/')
            val parentId = if (separator >= 0) {
                entry.id.substring(0, separator)
            } else {
                DocumentsContract.getDocumentId(treeUri)
            }
            val parentUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
            val outputName = entry.name.substringBeforeLast('.', entry.name) + "." + format
            val outputUri = DocumentsContract.createDocument(
                context.contentResolver,
                parentUri,
                mimeType,
                outputName,
            )
            if (outputUri == null) {
                return@withContext DecodeResult(error = IllegalStateException("无法创建输出文件"))
            }
            context.contentResolver.openOutputStream(outputUri)?.use { it.write(audioBytes) }
                ?: return@withContext DecodeResult(error = IllegalStateException("无法写入输出文件"))

            val coverUri = saveCover(context, entry.id, coverBytes)
            val track = MusicTrack(
                id = entry.id,
                name = metaJson.optString("musicName").ifBlank { entry.name.substringBeforeLast('.') },
                artist = parseArtist(metaJson),
                album = metaJson.optString("album"),
                format = format,
                coverUri = coverUri,
                sourceUri = outputUri,
            )
            DecodeResult(track = track, outputUri = outputUri)
        } catch (e: Exception) {
            DecodeResult(error = e)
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

    private fun readLength(data: ByteArray, offset: Int): Int {
        if (offset + 4 > data.size) return 0
        return data.leInt(offset).also {
            if (it < 0 || it > data.size) throw IllegalArgumentException("无效的数据区长度")
        }
    }

    private fun ensureRange(total: Int, offset: Int, length: Int) {
        if (offset < 0 || length < 0 || offset + length > total) {
            throw IllegalArgumentException("数据区超出文件范围")
        }
    }

    private fun ByteArray.xor(mask: Int): ByteArray = ByteArray(size) { (this[it].toInt() xor mask).toByte() }

    private fun aesDecrypt(data: ByteArray): ByteArray {
        if (data.isEmpty()) return data
        val key = SecretKeySpec(AES_KEY.toByteArray(Charsets.US_ASCII), "AES")
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, key)
        return cipher.doFinal(data)
    }

    private fun parseMeta(plain: ByteArray): JSONObject {
        var text = String(plain, Charsets.UTF_8).trim('\u0000')
        if (text.length > 6 && text.startsWith("music:", true)) {
            text = text.substring(6)
        }
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) return JSONObject()
        return JSONObject(text.substring(start, end + 1))
    }

    private fun parseArtist(meta: JSONObject): String {
        val array = meta.optJSONArray("artist") ?: return "未知歌手"
        return buildString {
            for (i in 0 until min(array.length(), 4)) {
                val item = array.optJSONArray(i) ?: continue
                if (isNotEmpty()) append(" / ")
                append(item.optString(0))
            }
        }.ifBlank { "未知歌手" }
    }

    private fun detectFormat(audio: ByteArray, declared: String): String {
        if (audio.size >= 4 && String(audio.copyOfRange(0, 4), Charsets.US_ASCII) == "fLaC") return "flac"
        if (audio.size >= 3 && String(audio.copyOfRange(0, 3), Charsets.US_ASCII) == "ID3") return "mp3"
        if (audio.size >= 2 && (audio[0].toInt() and 0xff) == 0xff && (audio[1].toInt() and 0xff) and 0xe0 == 0xe0) return "mp3"
        return declared.lowercase().ifBlank { "flac" }
    }

    private fun saveCover(context: Context, id: String, bytes: ByteArray): Uri? {
        if (bytes.isEmpty()) return null
        val file = File(context.cacheDir, "ncm_cover_${id.hashCode()}.img")
        file.writeBytes(bytes)
        return Uri.fromFile(file)
    }

    private fun rc4(data: ByteArray, key: ByteArray): ByteArray {
        if (key.isEmpty()) return data
        val s = IntArray(256) { it }
        var j = 0
        for (i in 0 until 256) {
            j = (j + s[i] + (key[i % key.size].toInt() and 0xff)) and 0xff
            val tmp = s[i]
            s[i] = s[j]
            s[j] = tmp
        }
        val out = ByteArray(data.size)
        var i = 0
        j = 0
        for (index in data.indices) {
            i = (i + 1) and 0xff
            j = (j + s[i]) and 0xff
            val tmp = s[i]
            s[i] = s[j]
            s[j] = tmp
            out[index] = (data[index].toInt() xor s[(s[i] + s[j]) and 0xff]).toByte()
        }
        return out
    }

    private companion object {
        const val AES_KEY = "hzHRAmso5kInbaxW"
    }
}
