package com.coda.android

import com.coda.android.core.app.ShareLinkParser
import com.coda.android.core.app.ShareResourceKind
import com.coda.android.core.app.TASTE_MODE_HYBRID
import com.coda.android.core.app.TASTE_MODE_LOCAL
import com.coda.android.core.app.createTastePreferenceFromMode
import com.coda.android.core.app.isSongOwnedOrDisliked
import com.coda.android.core.app.songSignature
import com.coda.android.core.app.toggleItemSelection
import com.coda.android.core.crypto.HostCrypto
import com.coda.android.core.decryption.AudioContainer
import com.coda.android.core.decryption.ContentDecryption
import com.coda.android.core.decryption.QMCDecryptor
import com.coda.android.core.model.AppThemeId
import com.coda.android.core.model.ArtistCredit
import com.coda.android.core.model.BackupPayload
import com.coda.android.core.model.DislikedSongEntry
import com.coda.android.core.model.LyricsData
import com.coda.android.core.model.PersistedPlayerState
import com.coda.android.core.model.PlayMode
import com.coda.android.core.model.Song
import com.coda.android.core.model.SourceSelectionMode
import com.coda.android.core.model.TimedLyricLine
import com.coda.android.core.model.AudioQuality
import com.coda.android.core.player.AudioStreamValidator
import com.coda.android.core.player.LyricParser
import com.coda.android.core.player.SourceHealthTracker
import com.coda.android.core.player.selectBestCrossPlatformMatch
import com.coda.android.core.player.SwitchCandidate
import com.coda.android.core.player.SwitchCandidateKind
import com.coda.android.core.player.buildSmartRecommendations
import com.coda.android.core.player.scoreCandidateMatch
import com.coda.android.core.player.shouldPreservePositionOnSwitch
import com.coda.android.core.plugins.PluginManifestValidator
import com.coda.android.core.plugins.isNewerVersion
import com.coda.android.core.plugins.looksForeignLyrics
import com.coda.android.core.plugins.resolveCrossPlatformMatch
import com.coda.android.ui.theme.paletteFor
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import com.coda.android.core.player.LyricClock
import com.coda.android.core.player.LyricClockAnchor
import com.coda.android.core.player.LyricParser
import com.coda.android.core.plugins.IncomingImportKind
import com.coda.android.core.plugins.LxRuntime
import com.coda.android.core.plugins.LxRuntimeStatusInfo
import com.coda.android.core.plugins.LxSourceDecl
import com.coda.android.core.plugins.PluginManifestValidator
import com.coda.android.core.plugins.PluginRuntimeStatus
import com.coda.android.core.plugins.RuntimeRunState
import com.coda.android.core.plugins.classifyIncomingImport
import com.coda.android.core.plugins.extractUrlsFromMultilineText
import com.coda.android.core.plugins.formatLxPlatformsSummary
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

    @Test
    fun shareLinkParser_parsesMajorPlatformsAndShortUrls() {
        val ne = ShareLinkParser.parseMusicShareUrl("分享歌单 https://music.163.com/#/playlist?id=12345678 快听")
        assertEquals("netease", ne?.provider)
        assertEquals(ShareResourceKind.PLAYLIST, ne?.kind)
        assertEquals("12345678", ne?.id)

        val qq = ShareLinkParser.parseMusicShareUrl("https://y.qq.com/n/ryqq/songDetail/0039MnYb0qxYhV")
        assertEquals("qq", qq?.provider)
        assertEquals(ShareResourceKind.SONG, qq?.kind)
        assertEquals("0039MnYb0qxYhV", qq?.id)

        val kg = ShareLinkParser.parseMusicShareUrl("https://www.kugou.com/yy/special/single/987654.html")
        assertEquals("kugou", kg?.provider)
        assertEquals(ShareResourceKind.PLAYLIST, kg?.kind)

        val kw = ShareLinkParser.parseMusicShareUrl("https://www.kuwo.cn/album_detail/556677")
        assertEquals("kuwo", kw?.provider)
        assertEquals(ShareResourceKind.ALBUM, kw?.kind)

        val am = ShareLinkParser.parseMusicShareUrl("https://music.apple.com/cn/playlist/test/pl.u-abc123")
        assertEquals("applemusic", am?.provider)
        assertEquals("pl.u-abc123", am?.id)

        assertTrue(ShareLinkParser.isKnownShortMusicUrl("https://163cn.tv/abcXYZ"))
    }

    @Test
    fun sourceSwitcher_scoresPreservesPositionAndSorts() {
        val ref = Song(id = "1", provider = "netease", title = "晴天", artists = listOf(ArtistCredit(name = "周杰伦")), durationMs = 269_000L)
        val same = Song(id = "2", provider = "qq", title = "晴天 (Live)", artists = listOf(ArtistCredit(name = "周杰伦")), durationMs = 272_000L)
        val diff = Song(id = "3", provider = "qq", title = "七里香", artists = listOf(ArtistCredit(name = "周杰伦")), durationMs = 299_000L)
        assertTrue(scoreCandidateMatch(ref, same) > scoreCandidateMatch(ref, diff))
        assertTrue(shouldPreservePositionOnSwitch(ref, same))
        assertFalse(shouldPreservePositionOnSwitch(ref, diff))

        val cLow = SwitchCandidate("k1", SwitchCandidateKind.PLATFORM_SONG, "qq", "QQ", same, "QQ", "FLAC", 272_000L, 120, false, readinessTier = 1)
        val cHigh = SwitchCandidate("k2", SwitchCandidateKind.PLATFORM_SONG, "kugou", "酷狗", same, "酷狗", "FLAC", 272_000L, 100, false, readinessTier = 2)
        val sorted = buildSmartRecommendations(mapOf("qq" to listOf(cLow), "kugou" to listOf(cHigh)), emptyList(), listOf("qq", "kugou"))
        assertEquals("k2", sorted.first().key)
    }

    @Test
    fun localTasteRecommender_signatureDedupAndToggle() {
        val s1 = Song(id = "1", provider = "netease", title = "晴天 (Remastered)", artists = listOf(ArtistCredit(name = "周杰伦")))
        val s2 = Song(id = "99", provider = "qq", title = "晴天", artists = listOf(ArtistCredit(name = "周杰伦 / 其他")))
        assertEquals(songSignature(s1), songSignature(s2))

        val localCfg = createTastePreferenceFromMode(TASTE_MODE_LOCAL)
        assertFalse(localCfg.includePlatformLiked)
        val hybridCfg = createTastePreferenceFromMode(TASTE_MODE_HYBRID)
        assertTrue(hybridCfg.includePlatformLiked)

        val disliked = listOf(DislikedSongEntry(key = "netease:1", signature = songSignature(s1), title = "晴天"))
        assertTrue(isSongOwnedOrDisliked(s2, emptySet(), emptySet(), disliked))

        val (mode, ids) = toggleItemSelection("all", emptyList(), listOf("a", "b", "c"), "b")
        assertEquals("selected", mode)
        assertEquals(listOf("a", "c"), ids)
    }

    @Test
    fun persistedPlayerState_roundTripSerialization() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val st = PersistedPlayerState(
            queue = listOf(Song(id = "10", provider = "netease", title = "稻香")),
            currentIndex = 0,
            positionMs = 45_200L,
            playMode = PlayMode.SHUFFLE,
            playbackSpeed = 1.25f,
            volume = 0.8f,
            sourceMode = SourceSelectionMode.OFFICIAL_ONLY
        )
        val decoded = json.decodeFromString<PersistedPlayerState>(json.encodeToString(st))
        assertEquals(45_200L, decoded.positionMs)
        assertEquals(PlayMode.SHUFFLE, decoded.playMode)
        assertEquals(SourceSelectionMode.OFFICIAL_ONLY, decoded.sourceMode)
        assertEquals("稻香", decoded.queue.first().title)
    }

    @Test
    fun looksForeignLyrics_distinguishesChineseAndForeignText() {
        val cnLines = listOf(
            TimedLyricLine(0L, 3000L, "故事的小黄花 从出生那年就飘着"),
            TimedLyricLine(3000L, 6000L, "童年的荡秋千 随记忆一直晃到现在")
        )
        assertFalse(looksForeignLyrics(cnLines))

        val enLines = listOf(
            TimedLyricLine(0L, 3000L, "You are a million miles away tonight"),
            TimedLyricLine(3000L, 6000L, "I say you light up every single day")
        )
        assertTrue(looksForeignLyrics(enLines))

        val jpLines = listOf(
            TimedLyricLine(0L, 3000L, "君の名は いつまでも忘れないよ"),
            TimedLyricLine(3000L, 6000L, "この空の向こうへ走り出す")
        )
        assertTrue(looksForeignLyrics(jpLines))
    }

    @Test
    fun formatLxPlatformsSummary_andRuntimeStatusDefaults() {
        assertEquals("", formatLxPlatformsSummary(emptyList()))
        val summary = formatLxPlatformsSummary(
            listOf(
                LxSourceDecl("wy", "Netease", listOf("128k", "320k", "flac")),
                LxSourceDecl("tx", "QQ", listOf("128k", "320k")),
                LxSourceDecl("kg", "Kugou", emptyList()),
                LxSourceDecl("custom", "自定义源", listOf("flac24bit"))
            )
        )
        assertEquals("网易(flac) · QQ(320k) · 酷狗 · 自定义源(flac24bit)", summary)

        val pStatus = PluginRuntimeStatus("demo", RuntimeRunState.RUNNING, listOf("netease"))
        assertEquals(RuntimeRunState.RUNNING, pStatus.state)
        assertEquals("", pStatus.lastError)

        val lxStatus = LxRuntimeStatusInfo("lx1", RuntimeRunState.INITIALIZING)
        assertEquals(RuntimeRunState.INITIALIZING, lxStatus.state)
        assertEquals(null, lxStatus.lastResolveOk)
    }

    @Test
    fun unifiedAudioStreamValidator_andVersionMismatch() {
        assertTrue(AudioStreamValidator.evaluateMetadata("https://a.com/x.mp3", true, 240_000L, 320_000, 5_000_000L, 240_000L).isTrialOrIncomplete)
        assertTrue(AudioStreamValidator.evaluateMetadata("https://a.com/trial/x.mp3", false, 240_000L, 320_000, 5_000_000L, 240_000L).isTrialOrIncomplete)
        assertTrue(AudioStreamValidator.evaluateMetadata("https://a.com/x.mp3", false, 30_000L, 128_000, 480_000L, 240_000L).isTrialOrIncomplete)
        assertTrue(AudioStreamValidator.evaluateMetadata("https://a.com/x.mp3", false, 240_000L, 64_000, 1_900_000L, 240_000L).isTrialOrIncomplete)
        assertTrue(AudioStreamValidator.evaluateMetadata("https://a.com/x.mp3", false, 240_000L, 320_000, 250_000L, 240_000L).isTrialOrIncomplete)
        assertFalse(AudioStreamValidator.evaluateMetadata("https://a.com/x.flac", false, 240_000L, 900_000, 25_000_000L, 240_000L).isTrialOrIncomplete)
        assertTrue(AudioStreamValidator.evaluateActualDuration(30_000L, 210_000L))
        assertFalse(AudioStreamValidator.evaluateActualDuration(205_000L, 210_000L))
        assertTrue(AudioStreamValidator.isVersionMismatch("晴天", "晴天 (DJ版)"))
        assertFalse(AudioStreamValidator.isVersionMismatch("晴天 (Live)", "晴天 (Live)"))
        assertEquals(listOf("flac", "320k", "128k"), AudioStreamValidator.qualityFallbackChainForLx(AudioQuality.LOSSLESS))

        val orig = Song(id = "1", provider = "netease", title = "晴天", artists = listOf(ArtistCredit(name = "周杰伦")), durationMs = 269_000L)
        val dj = Song(id = "2", provider = "qq", title = "晴天 (DJ Remix)", artists = listOf(ArtistCredit(name = "周杰伦")), durationMs = 269_000L)
        val good = Song(id = "3", provider = "qq", title = "晴天", artists = listOf(ArtistCredit(name = "周杰伦")), durationMs = 269_500L)
        assertTrue(scoreCandidateMatch(orig, good) > scoreCandidateMatch(orig, dj))
        assertEquals("3", selectBestCrossPlatformMatch(orig, listOf(dj, good))?.id)
    }

    @Test
    fun sourceHealthTracker_cooldownAndRanking() {
        val tracker = SourceHealthTracker()
        tracker.recordFailure("lx:bad", 1_000L)
        assertFalse(tracker.isInCooldown("lx:bad", 1_500L))
        tracker.recordFailure("lx:bad", 2_000L)
        assertTrue(tracker.isInCooldown("lx:bad", 3_000L))
        assertFalse(tracker.isInCooldown("lx:bad", 2_000L + SourceHealthTracker.COOLDOWN_DURATION_MS + 1L))
        tracker.recordSuccess("lx:fast", 150L, 3_000L)
        tracker.recordSuccess("lx:slow", 1_800L, 3_000L)
        assertEquals(listOf("lx:fast", "lx:slow", "lx:bad"), tracker.rankSources(listOf("lx:bad", "lx:slow", "lx:fast"), 3_500L))
        tracker.recordSuccess("lx:bad", 200L, 4_000L)
        assertFalse(tracker.isInCooldown("lx:bad", 4_100L))
        tracker.recordTrackFailure("wy:1", "official:qq", 10_000L)
        assertTrue(tracker.hasRecentTrackFailure("wy:1", "official:qq", 20_000L))
        assertFalse(tracker.hasRecentTrackFailure("wy:1", "official:qq", 10_000L + SourceHealthTracker.TRACK_FAILURE_TTL_MS + 1L))
    }

    @Test
    fun v044_bitrateUnits_pluginId_zipLimit_andLyricOutroClamp() {
        assertFalse(AudioStreamValidator.evaluateMetadata("https://a.com/x.mp3", false, 240_000L, 320, 9_600_000L, 240_000L).isTrialOrIncomplete)
        assertFalse(AudioStreamValidator.evaluateMetadata("https://a.com/x.flac", false, 240_000L, 999, 28_000_000L, 240_000L).isTrialOrIncomplete)
        val lowKbps = AudioStreamValidator.evaluateMetadata("https://a.com/x.mp3", false, 240_000L, 64, 1_900_000L, 240_000L)
        assertTrue(lowKbps.isTrialOrIncomplete && lowKbps.reason.contains("64kbps"))
        assertFalse(AudioStreamValidator.evaluateMetadata("https://a.com/x.mp3", false, 240L, 320, 9_600_000L, 240_000L).isTrialOrIncomplete)

        assertTrue(PluginManifestValidator.isValidPluginId("com.example.music_1"))
        assertFalse(PluginManifestValidator.isValidPluginId("../escape"))
        assertFalse(PluginManifestValidator.isValidPluginId(".."))
        assertFalse(PluginManifestValidator.isValidPluginId("bad/id"))

        val baos = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(baos).use { zos ->
            for (i in 0..PluginManifestValidator.MAX_ZIP_ENTRIES) {
                zos.putNextEntry(java.util.zip.ZipEntry("f$i.txt"))
                zos.write("x".toByteArray())
                zos.closeEntry()
            }
        }
        var rejected = false
        try {
            PluginManifestValidator.unpackCodaPlugin(baos.toByteArray())
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)

        val yrcLines = LyricParser.parseLyricsData(
            LyricsData(yrc = "[0,30000](0,500,0)你(500,15000,0)好\n[30000,2000](30000,500,0)再(30500,500,0)见")
        )
        assertEquals(2, yrcLines.size)
        assertEquals(6_000L, yrcLines[0].words.last().durationMs)

        val lrcLines = LyricParser.parseLyricsData(
            LyricsData(lrc = "[00:10.00]短句\n[00:45.00]尾奏前最后一句歌词用来验证软结束时间\n")
        )
        assertEquals(2, lrcLines.size)
        assertTrue((lrcLines[0].endMs - lrcLines[0].startMs) in 2_500L..8_000L)
        assertTrue((lrcLines[1].endMs - lrcLines[1].startMs) in 2_500L..8_000L)
    }
}
