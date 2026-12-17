package com.ella.music.data.lyrics

import com.ella.music.data.lx.LxLyricPayload
import com.ella.music.data.lx.formatLxLyricsForDownload
import com.ella.music.data.lyrics.display.PlaybackDisplayPreferences
import com.ella.music.data.lyrics.display.projectDocumentToLines
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.netease.NeteaseLyrics
import com.ella.music.data.netease.offlineNeteaseTtml
import com.ella.music.data.netease.verifyOfflineNeteaseTtmlRoundTrip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineCompanionMatcherAndNeteaseLxTest {

    private val onlineSource = LyricSource.Online(provider = "test")

    private fun project(raw: String, tr: String? = null, pron: String? = null, toleranceMs: Long = 500L) =
        projectDocumentToLines(
            LyricDocumentLoader.loadOnlineWithCompanions(
                rawLyrics = raw,
                onlineTranslation = tr,
                onlinePronunciation = pron,
                source = onlineSource,
                toleranceMs = toleranceMs
            )!!.document,
            PlaybackDisplayPreferences()
        )

    @Test
    fun exactZeroMsHitIsConsumedFirstAndNeverStolenByEarlierLine() {
        val main = "[00:01.000]Line A\n[00:01.020]Line B"
        val tr = "[00:01.020]译文 B"
        val lines = project(main, tr)
        assertEquals(2, lines.size)
        assertNull(lines[0].translation)
        assertEquals("译文 B", lines[1].translation)
    }

    @Test
    fun singleCompanionIsNeverReusedAcrossMultiplePrimaries() {
        val main = "[00:01.000]First\n[00:01.200]Second"
        val tr = "[00:01.050]Only One"
        val lines = project(main, tr)
        assertEquals(2, lines.size)
        assertEquals("Only One", lines[0].translation)
        assertNull(lines[1].translation)
    }

    @Test
    fun localContentionMaximizesMatchCountBeforeMinimizingDelta() {
        // p0=1000, p1=1200; c0=1050, c1=1500 (tolerance 500ms)
        // Greedy closest to c0 could still match (p0,c0) + (p1,c1) = 2 matches.
        // Harder contention: p0=1000, p1=1300; c0=1120, c1=1600 (tolerance 500ms)
        // Matching (p0,c0) + (p1,c1) -> 2 matches (delta 120+300=420) beats matching only (p1,c0) -> 1 match (delta 180).
        val main = "[00:01.000]P0\n[00:01.300]P1"
        val tr = "[00:01.120]C0\n[00:01.600]C1"
        val lines = project(main, tr)
        assertEquals("C0", lines[0].translation)
        assertEquals("C1", lines[1].translation)
    }

    @Test
    fun equidistantSymmetricTieAwardsEarlierUnmatchedPrimary() {
        val main = "[00:01.000]Earlier\n[00:01.400]Later"
        val tr = "[00:01.200]Middle"
        val lines = project(main, tr)
        assertEquals("Middle", lines[0].translation)
        assertNull(lines[1].translation)
    }

    @Test
    fun toleranceBoundariesAt500vs501And1500vs1501() {
        val main = "[00:10.000]Anchor"
        assertEquals("In500", project(main, "[00:10.500]In500", toleranceMs = 500L).single().translation)
        assertNull(project(main, "[00:10.501]Out501", toleranceMs = 500L).single().translation)

        assertEquals("In1500", project(main, "[00:11.500]In1500", toleranceMs = 1500L).single().translation)
        assertNull(project(main, "[00:11.501]Out1501", toleranceMs = 1500L).single().translation)
    }

    @Test
    fun differentOffsetsAlignOnSharedTimelineWithoutEarlyZeroClampAndConvertWordTimes() {
        // Main file: offset=500ms, line at 300ms -> normalized = -200ms (NOT clamped to 0!)
        // Companion file: offset=1000ms, line at 800ms -> normalized = -200ms -> exact 0ms match!
        // Companion word at 800..1200ms -> converted to main file timeline: 800 + (500 - 1000) = 300..700ms.
        val main = "[offset:500]\n[00:00.300]Hello\n[00:05.500]World"
        val tr = "[offset:1000]\n[00:00.800]你好\n[00:06.000]世界"
        val pron = "[offset:1000]\n[00:06.000]<00:06.000>wo<00:06.200>rld<00:06.500>"

        val loaded = LyricDocumentLoader.loadOnlineWithCompanions(main, tr, pron, onlineSource)!!
        assertEquals("你好", loaded.document.lines[0].primary!!.translations.single().fullText())
        assertEquals("世界", loaded.document.lines[1].primary!!.translations.single().fullText())
        val pronParts = loaded.document.lines[1].primary!!.transliterations.single().parts
        assertEquals(2, pronParts.size)
        // Converted to main file timeline (offsetDelta = 500 - 1000 = -500)
        assertEquals(5500L, pronParts[0].startMs)
        assertEquals(5700L, pronParts[0].endMs)
        assertEquals(5700L, pronParts[1].startMs)
        assertEquals(6000L, pronParts[1].endMs)
    }

    @Test
    fun duplicateTimestampsPairOneToOneInDocumentOrderAndUnmatchedCompanionsAreOmitted() {
        val main = "[00:02.000]First\n[00:02.000]Second"
        val tr = "[00:02.000]第一\n[00:02.000]第二\n[00:02.000]多余\n[00:09.000]孤立译文"
        val loaded = LyricDocumentLoader.loadOnlineWithCompanions(main, tr, null, onlineSource)!!
        assertEquals(2, loaded.document.lines.size)
        assertEquals("第一", loaded.document.lines[0].primary!!.translations.single().fullText())
        assertEquals("第二", loaded.document.lines[1].primary!!.translations.single().fullText())
    }

    @Test
    fun singleLrcLinesTwentyMsApartStayIndependentRecords() {
        val singleLrc = "[00:05.000]Original\n[00:05.020]Separate line"
        val loaded = LyricDocumentLoader.load(singleLrc, LyricSource.ExternalFile("a.lrc", "a.lrc"))!!
        val projected = projectDocumentToLines(loaded.document, PlaybackDisplayPreferences())
        assertEquals(2, projected.size)
        assertEquals("Original", projected[0].text)
        assertNull(projected[0].translation)
        assertEquals("Separate line", projected[1].text)
    }

    @Test
    fun offlineNeteaseTtmlRoundTripVerifierCatchesMissingWordsOrChangedText() {
        val lyrics = NeteaseLyrics(
            original = "[1000,1500](1000,700,0)Hel(1700,800,0)lo",
            translation = "[00:01.000]你好",
            pronunciation = "[00:01.000]he lo"
        )
        val ttml = offlineNeteaseTtml(lyrics)
        assertNotNull(ttml)
        assertTrue(ttml!!.contains("""xml:space="preserve""""))

        val loadedExpected = LyricDocumentLoader.loadOnlineWithCompanions(
            lyrics.original, lyrics.translation, lyrics.pronunciation, onlineSource
        )!!.document
        val tamperedTextDoc = loadedExpected.copy(
            lines = loadedExpected.lines.map { line ->
                line.copy(primary = line.primary!!.copy(units = line.primary!!.units.drop(1)))
            }
        )
        assertFalse(verifyOfflineNeteaseTtmlRoundTrip(loadedExpected, tamperedTextDoc))
    }

    @Test
    fun lxSplitTracksPairOnPlaybackAndExportSameTimestampLrcOnDownload() {
        val payloadOnlyOriginal = LxLyricPayload(original = "[00:01.00]Hello\n[00:05.00]World", translation = "")
        assertEquals(payloadOnlyOriginal.original, formatLxLyricsForDownload(payloadOnlyOriginal))

        val payloadWithTr = LxLyricPayload(
            original = "[00:01.00]Hello\n[00:05.00]World",
            translation = "[00:01.12]你好\n[00:05.00]世界"
        )
        val exported = formatLxLyricsForDownload(payloadWithTr)!!
        // Re-read the exported LRC and verify both lines pair with their translations cleanly
        val reread = LyricDocumentLoader.load(exported, LyricSource.EmbeddedTag("song.flac", "LYRICS"))!!
        val projected = projectDocumentToLines(reread.document, PlaybackDisplayPreferences())
        assertEquals(2, projected.size)
        assertEquals("Hello", projected[0].text)
        assertEquals("你好", projected[0].translation)
        assertEquals("World", projected[1].text)
        assertEquals("世界", projected[1].translation)
    }
}
