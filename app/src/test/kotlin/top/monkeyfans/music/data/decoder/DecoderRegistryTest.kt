package top.monkeyfans.music.data.decoder

import junit.framework.TestCase.assertEquals
import junit.framework.TestCase.assertNull
import junit.framework.TestCase.assertTrue
import org.junit.Test
import top.monkeyfans.music.data.model.DirectoryEntry

class DecoderRegistryTest {

  @Test
  fun ncmDecoder_supportsNcmCaseInsensitive() {
    val decoder = NcmDecoder()
    assertTrue(decoder.supports(entry("song.ncm")))
    assertTrue(decoder.supports(entry("SONG.NCM")))
    assertTrue(decoder.supports(entry("mix.Ncm")))
  }

  @Test
  fun ncmDecoder_rejectsOtherFormats() {
    val decoder = NcmDecoder()
    assertEquals(false, decoder.supports(entry("song.flac")))
    assertEquals(false, decoder.supports(entry("song.mp3")))
    assertEquals(false, decoder.supports(entry("song.m4a")))
  }

  @Test
  fun registry_findsNcmDecoder() {
    assertTrue(DecoderRegistry.find(entry("song.ncm")) is NcmDecoder)
  }

  @Test
  fun registry_returnsNullForUnsupportedFormat() {
    assertNull(DecoderRegistry.find(entry("song.mp3")))
  }

  @Test
  fun registry_listsRegisteredDecoders() {
    assertTrue(DecoderRegistry.all().any { it is NcmDecoder })
  }
}

private fun entry(name: String) = DirectoryEntry(
  id = name,
  name = name,
  mimeType = "audio/*",
  size = null,
  lastModifiedTime = null,
)
