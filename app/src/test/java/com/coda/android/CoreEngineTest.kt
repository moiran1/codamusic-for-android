package com.coda.android

import com.coda.android.core.crypto.HostCrypto
import com.coda.android.core.decryption.AudioContainer
import com.coda.android.core.decryption.ContentDecryption
import com.coda.android.core.decryption.QMCDecryptor
import com.coda.android.core.model.AppThemeId
import com.coda.android.core.model.ArtistCredit
import com.coda.android.core.model.BackupPayload
import com.coda.android.core.model.LyricsData
import com.coda.android.core.model.Song
import com.coda.android.core.plugins.isNewerVersion
import com.coda.android.core.plugins.resolveCrossPlatformMatch
import com.coda.android.ui.theme.paletteFor
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import com.coda.android.core.player.LyricClock
import com.coda.android.core.player.LyricClockAnchor
import com.coda.android.core.player.LyricParser
import com.coda.android.core.plugins.IncomingImportKind
import com.coda.android.core.plugins.LxRuntime
import com.coda.android.core.plugins.PluginManifestValidator
import com.coda.android.core.plugins.classifyIncomingImport
import com.coda.android.core.plugins.extractUrlsFromMultilineText
import com.coda.android.core.plugins.normalizeBytesLike
import com.coda.android.core.plugins.resolveNetTimeoutMs
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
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

    @Test
    fun normalizeBytesLike_handlesUtf8AndEnvelopes() {
        val utf8Sample = "你好Coda"
        assertArrayEquals(utf8Sample.toByteArray(Charsets.UTF_8), normalizeBytesLike(utf8Sample))

        val rawBytes = byteArrayOf(0x01, 0x0A, 0x7F.toByte(), 0xFF.toByte())
        val codaEnv = JSONObject().put("__codaBytes", HostCrypto.encodeBase64(rawBytes))
        assertArrayEquals(rawBytes, normalizeBytesLike(codaEnv))

        val b64Env = JSONObject().put("base64", HostCrypto.encodeBase64(rawBytes))
        assertArrayEquals(rawBytes, normalizeBytesLike(b64Env))

        val hexEnv = JSONObject().put("hex", "010a7fff")
        assertArrayEquals(rawBytes, normalizeBytesLike(hexEnv))

        val arrEnv = JSONArray().put(1).put(10).put(127).put(255)
        assertArrayEquals(rawBytes, normalizeBytesLike(arrEnv))

        assertArrayEquals(ByteArray(0), normalizeBytesLike(null))
        assertArrayEquals(ByteArray(0), normalizeBytesLike(JSONObject.NULL))
    }

    @Test
    fun resolveNetTimeoutMs_usesDefaultForZeroAndClampsBounds() {
        assertEquals(20_000L, resolveNetTimeoutMs(0L))
        assertEquals(15_000L, resolveNetTimeoutMs(-500L, defaultMs = 15_000L))
        assertEquals(3_000L, resolveNetTimeoutMs(100L))
        assertEquals(60_000L, resolveNetTimeoutMs(120_000L))
        assertEquals(30_000L, resolveNetTimeoutMs(45_000L, maxMs = 30_000L))
        assertEquals(12_000L, resolveNetTimeoutMs(12_000L))
    }

    @Test
    fun parsePluginIndex_supportsArrayAndObjectWithDownloadUrl() {
        val arrJson = """[{"id":"a","name":"插件A","version":"1.0.0","url":"https://example.com/a.codaplugin"}]"""
        val arrItems = PluginManifestValidator.parsePluginIndex(arrJson)
        assertEquals(1, arrItems.size)
        assertEquals("a", arrItems[0].id)
        assertEquals("https://example.com/a.codaplugin", arrItems[0].url)

        val objJson = """
            {
              "plugins": [
                {"id":"b","name":{"zh-Hans":"插件B"},"version":"2.0.0","downloadUrl":"https://example.com/b.codaplugin","description":"描述B"}
              ]
            }
        """.trimIndent()
        val objItems = PluginManifestValidator.parsePluginIndex(objJson)
        assertEquals(1, objItems.size)
        assertEquals("插件B", objItems[0].name)
        assertEquals("https://example.com/b.codaplugin", objItems[0].url)
        assertEquals("描述B", objItems[0].description)
    }

    @Test
    fun classifyIncomingImport_detectsPluginZipAndLxScript() {
        val zipBytes = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x00, 0x00)
        assertEquals(IncomingImportKind.CODA_PLUGIN, classifyIncomingImport("source.bin", zipBytes))
        assertEquals(IncomingImportKind.CODA_PLUGIN, classifyIncomingImport("demo.codaplugin", "text".toByteArray()))
        assertEquals(IncomingImportKind.CODA_PLUGIN, classifyIncomingImport("bundle.ZIP", ByteArray(0)))
        assertEquals(IncomingImportKind.LX_SCRIPT, classifyIncomingImport("music.js", "/* @name demo */".toByteArray()))
        assertEquals(IncomingImportKind.LX_SCRIPT, classifyIncomingImport("music.txt", "globalThis.lx".toByteArray()))
        assertEquals(IncomingImportKind.LX_SCRIPT, classifyIncomingImport(null, "globalThis.lx".toByteArray()))
    }

    @Test
    fun extractUrlsFromMultilineText_filtersAndDeduplicates() {
        val raw = """
            # 注释行
            https://example.com/a.js

            http://example.com/b.js
            https://example.com/a.js
            非链接文本
        """.trimIndent()
        assertEquals(
            listOf("https://example.com/a.js", "http://example.com/b.js"),
            extractUrlsFromMultilineText(raw)
        )
    }

    @Test
    fun appTheme_mapsLegacyIdsAndDaylightFlag() {
        assertEquals(AppThemeId.GLACIER, AppThemeId.fromRaw("OCEAN"))
        assertEquals(AppThemeId.VIOLET, AppThemeId.fromRaw("AMETHYST"))
        assertEquals(AppThemeId.CORAL, AppThemeId.fromRaw("AMBER"))
        assertEquals(AppThemeId.DAYLIGHT, AppThemeId.fromRaw("daylight"))
        assertTrue(paletteFor(AppThemeId.DAYLIGHT).isLight)
        assertFalse(paletteFor(AppThemeId.CORAL).isLight)
        assertFalse(paletteFor(AppThemeId.MONO).isLight)
    }

    @Test
    fun versionCompare_andCrossPlatformSongMatch() {
        assertTrue(isNewerVersion("0.1.2", "0.2.0"))
        assertTrue(isNewerVersion("v1.0.0", "1.0.1"))
        assertFalse(isNewerVersion("1.2.0", "1.2.0"))
        assertFalse(isNewerVersion("2.0.0", "1.9.9"))

        val target = Song(id = "1", provider = "netease", title = "晴天", artists = listOf(ArtistCredit(name = "周杰伦")), durationMs = 269_000L)
        val wrong = Song(id = "2", provider = "qq", title = "七里香", artists = listOf(ArtistCredit(name = "周杰伦")), durationMs = 299_000L)
        val right = Song(id = "3", provider = "qq", title = "晴天", artists = listOf(ArtistCredit(name = "周杰伦")), durationMs = 270_000L)
        assertEquals("3", resolveCrossPlatformMatch(target, listOf(wrong, right))?.id)
    }

    @Test
    fun backupPayload_roundTripSerialization() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val payload = BackupPayload(
            version = 1,
            exportedAt = 12345L,
            likedSongs = listOf(Song(id = "a", provider = "netease", title = "夜曲")),
            dislikedKeys = listOf("qq:bad"),
            pluginSources = listOf("https://example.com/index.json")
        )
        val raw = json.encodeToString(payload)
        val decoded = json.decodeFromString<BackupPayload>(raw)
        assertEquals(1, decoded.likedSongs.size)
        assertEquals("夜曲", decoded.likedSongs[0].title)
        assertEquals(listOf("qq:bad"), decoded.dislikedKeys)
    }
}
