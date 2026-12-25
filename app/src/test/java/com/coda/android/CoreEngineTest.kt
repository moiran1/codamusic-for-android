package com.coda.android

import com.coda.android.core.decryption.AudioContainer
import com.coda.android.core.decryption.ContentDecryption
import com.coda.android.core.decryption.QMCDecryptor
import com.coda.android.core.model.LyricsData
import com.coda.android.core.player.LyricClock
import com.coda.android.core.player.LyricClockAnchor
import com.coda.android.core.player.LyricParser
import com.coda.android.core.plugins.LxRuntime
import com.coda.android.core.plugins.PluginManifestValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.tan

class CoreEngineTest {
    @Test
    fun contentDecryption_fragmentRoundTrip() {
        val raw = "https://cdn.example.com/audio/123.mflac"
        val carried = ContentDecryption.carryingKey("qmc", "abc+def=", raw)
        assertEquals("qmc", ContentDecryption.schemeOfUrl(carried))
        assertEquals("abc+def=", ContentDecryption.extractAudioKey(carried))
        assertEquals(raw, ContentDecryption.stripFragmentUrl(carried))
        assertTrue(ContentDecryption.looksEncryptedUrl(carried))
    }

    @Test
    fun qmcSimpleKey_matchesFormula() {
        val key = QMCDecryptor.simpleKey()
        assertEquals(8, key.size)
        for (i in 0 until 8) {
            val expected = ((abs(tan(106.0 + i * 0.1)) * 100.0).toInt() and 0xFF).toByte()
            assertEquals(expected, key[i])
        }
    }

    @Test
    fun audioContainer_sniffsFlacAndOgg() {
        assertEquals("flac", AudioContainer.sniff("fLaC0000".toByteArray(Charsets.US_ASCII)))
        assertEquals("ogg", AudioContainer.sniff("OggS0000".toByteArray(Charsets.US_ASCII)))
        assertEquals("mp3", AudioContainer.sniff(byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x00)))
    }

    @Test
    fun lyricParser_parsesLrcWithTranslation() {
        val data = LyricsData(
            lrc = "[00:01.00]Hello\n[00:05.00]World",
            tlyric = "[00:01.05]你好\n[00:05.00]世界"
        )
        val lines = LyricParser.parseLyricsData(data)
        assertEquals(2, lines.size)
        assertEquals("你好", lines[0].translation)
        assertEquals(1, LyricParser.findActiveLyricIndex(lines, 6000L))
    }

    @Test
    fun lyricClock_stopsExtrapolatingWhileBuffering() {
        val playing = LyricClockAnchor(positionMs = 10_000L, wallClockMs = 1_000L, playing = true, buffering = false, playbackSpeed = 1f, durationMs = 200_000L)
        assertEquals(10_500L, LyricClock.computeInterpolatedPositionMs(playing, 1_500L))

        val buffering = playing.copy(buffering = true)
        assertEquals(10_000L, LyricClock.computeInterpolatedPositionMs(buffering, 2_500L))
    }

    @Test
    fun pluginManifest_andHostAllowance() {
        val json = """
            {
              "id": "demo",
              "name": "Demo Plugin",
              "version": "1.2.3",
              "permissions": ["net"],
              "hosts": ["*.example.com"],
              "sources": [{"id": "demo_src", "name": "演示源", "requires": ["search@1"]}]
            }
        """.trimIndent()
        val manifest = PluginManifestValidator.parseManifest(json)
        assertEquals("demo", manifest.id)
        assertTrue(PluginManifestValidator.manifestAllowsHost(manifest, "api.example.com"))
        assertFalse(PluginManifestValidator.manifestAllowsHost(manifest, "evil.org"))
    }

    @Test
    fun lxRuntime_parsesHeaderMetadata() {
        val script = """
            /**
             * @name 洛雪测试源
             * @description 描述信息
             * @version 2.0.1
             * @author Tester
             */
            globalThis.lx = {};
        """.trimIndent()
        val meta = LxRuntime.parseMetadata(script)
        assertNotNull(meta)
        assertEquals("洛雪测试源", meta.name)
        assertEquals("2.0.1", meta.version)
        assertEquals("Tester", meta.author)
    }
}
