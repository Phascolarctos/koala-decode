package top.monkeyfans.music.data.decoder

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import top.monkeyfans.music.data.model.DirectoryEntry

@RunWith(AndroidJUnit4::class)
class NcmDecoderTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun supports_onlyNcmFiles() {
        val decoder = NcmDecoder()
        assertTrue(decoder.supports(entry("song.ncm")))
        assertTrue(decoder.supports(entry("song.NCM")))
        assertFalse(decoder.supports(entry("song.mp3")))
        assertFalse(decoder.supports(entry("song.flac")))
    }

    @Test
    fun decode_withUnreadableSource_returnsError() = runBlocking {
        val result = NcmDecoder().decode(context, Uri.EMPTY, null, entry("song.ncm"))
        assertNotNull(result.error)
        assertTrue(result.outputUri == null)
    }

    @Test
    fun registry_findsNcmDecoderOnDevice() {
        assertTrue(DecoderRegistry.find(entry("song.ncm")) is NcmDecoder)
    }
}

private fun entry(name: String) = DirectoryEntry(
    id = "primary:Music/$name",
    name = name,
    mimeType = "audio/*",
    size = null,
    lastModifiedTime = null,
)
