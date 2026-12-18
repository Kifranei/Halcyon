package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.edit.TargetInspectionResult
import com.ella.music.data.lyrics.edit.TargetVerificationOutcome
import com.ella.music.data.lyrics.edit.WriteIntent
import com.ella.music.data.lyrics.edit.WriteTargetIdentity
import com.ella.music.data.lyrics.edit.WriteTargetSnapshot
import com.ella.music.data.lyrics.edit.audioTagValuesDigest
import com.ella.music.data.lyrics.edit.inspectAudioTagByKey
import com.ella.music.data.lyrics.edit.verifyTargetSnapshot
import com.ella.music.data.metadata.AudioTagInfo
import com.ella.music.data.model.Song
import com.ella.music.plugin.source.PluginLyricsRenderFormat
import com.ella.music.plugin.source.PluginLyricsRenderOptions
import com.ella.music.plugin.source.PluginLyricsResult
import com.ella.music.plugin.source.PluginSearchHit
import com.ella.music.plugin.source.PluginSongSearchResult
import com.ella.music.viewmodel.PluginLyricsMatchSessionStore
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioTagSnapshotTest {

    @Test
    fun ordinaryLyricsKeyHoldingTtmlIsInspectedAsOccupiedAndDetectsExternalModification() {
        val ttmlInLyricsKey = """
            <tt xmlns="http://www.w3.org/ns/ttml">
              <body><div><p begin="00:00:01.000" end="00:00:03.000">Old TTML in LYRICS</p></div></body>
            </tt>
        """.trimIndent()
        val flacInfo = AudioTagInfo(
            // AudioTagRepository clears `lyrics` when standard LYRICS key holds TTML
            lyrics = null,
            ttmlLyrics = ttmlInLyricsKey,
            customTags = mapOf("LYRICS" to listOf(ttmlInLyricsKey))
        )

        val lyricsKeyState = inspectAudioTagByKey(flacInfo, "LYRICS")
        assertTrue("Expected Occupied for LYRICS holding TTML, got $lyricsKeyState", lyricsKeyState is TargetInspectionResult.Occupied)
        val occupied = lyricsKeyState as TargetInspectionResult.Occupied
        assertEquals(1, occupied.keyValueCount)
        assertEquals(audioTagValuesDigest(listOf(ttmlInLyricsKey)), occupied.digest)

        // Meanwhile TTMLLYRIC key itself is empty on this file
        assertEquals(TargetInspectionResult.Empty, inspectAudioTagByKey(flacInfo, "TTMLLYRIC"))

        // Verify that external modification during permission dialog is caught
        val expectedSnapshot = WriteTargetSnapshot(
            target = WriteTargetIdentity.AudioTag("/music/a.flac", "LYRICS"),
            intent = WriteIntent.OVERWRITE,
            inspection = occupied
        )
        val mutatedInfo = flacInfo.copy(
            ttmlLyrics = ttmlInLyricsKey.replace("Old TTML", "Externally Edited"),
            customTags = mapOf("LYRICS" to listOf(ttmlInLyricsKey.replace("Old TTML", "Externally Edited")))
        )
        val currentSnapshot = WriteTargetSnapshot(
            target = WriteTargetIdentity.AudioTag("/music/a.flac", "LYRICS"),
            intent = WriteIntent.OVERWRITE,
            inspection = inspectAudioTagByKey(mutatedInfo, "LYRICS")
        )
        assertEquals(
            TargetVerificationOutcome.CONFLICT,
            verifyTargetSnapshot(expectedSnapshot, currentSnapshot)
        )
    }

    @Test
    fun multiValueTagDigestDetectsSecondValueChangeAndValueCountChange() {
        val base = AudioTagInfo(
            lyrics = "[00:01.00]First",
            customTags = mapOf("LYRICS" to listOf("[00:01.00]First", "[00:02.00]Second"))
        )
        val changedSecond = AudioTagInfo(
            lyrics = "[00:01.00]First",
            customTags = mapOf("LYRICS" to listOf("[00:01.00]First", "[00:02.00]Second-Modified"))
        )
        val addedThird = AudioTagInfo(
            lyrics = "[00:01.00]First",
            customTags = mapOf("LYRICS" to listOf("[00:01.00]First", "[00:02.00]Second", "[00:03.00]Third"))
        )

        val baseState = inspectAudioTagByKey(base, "LYRICS") as TargetInspectionResult.Occupied
        val changedState = inspectAudioTagByKey(changedSecond, "LYRICS") as TargetInspectionResult.Occupied
        val addedState = inspectAudioTagByKey(addedThird, "LYRICS") as TargetInspectionResult.Occupied

        assertEquals(2, baseState.keyValueCount)
        assertEquals(2, changedState.keyValueCount)
        assertEquals(3, addedState.keyValueCount)
        assertNotEquals(baseState.digest, changedState.digest)
        assertNotEquals(baseState.digest, addedState.digest)

        val baseSnap = WriteTargetSnapshot(WriteTargetIdentity.AudioTag("/a.flac", "LYRICS"), WriteIntent.OVERWRITE, baseState)
        val changedSnap = WriteTargetSnapshot(WriteTargetIdentity.AudioTag("/a.flac", "LYRICS"), WriteIntent.OVERWRITE, changedState)
        val addedSnap = WriteTargetSnapshot(WriteTargetIdentity.AudioTag("/a.flac", "LYRICS"), WriteIntent.OVERWRITE, addedState)

        assertEquals(TargetVerificationOutcome.ALLOW_OVERWRITE, verifyTargetSnapshot(baseSnap, baseSnap))
        assertEquals(TargetVerificationOutcome.CONFLICT, verifyTargetSnapshot(baseSnap, changedSnap))
        assertEquals(TargetVerificationOutcome.CONFLICT, verifyTargetSnapshot(baseSnap, addedSnap))
    }
}
