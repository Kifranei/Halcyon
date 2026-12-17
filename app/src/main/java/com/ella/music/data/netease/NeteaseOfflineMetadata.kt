package com.ella.music.data.netease

import com.ella.music.data.lyrics.LyricDocumentLoader
import com.ella.music.data.lyrics.OnlineCompanionMatcher
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.ttml.TtmlReader
import com.ella.music.data.lyrics.ttml.TtmlWriter
import com.ella.music.data.metadata.AudioTagInfo
import com.ella.music.data.model.Song
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

internal fun encodeOfflineNeteaseKey(detail: JSONObject, song: Song): String {
    val artists = detail.optJSONArray("ar") ?: detail.optJSONArray("artists") ?: JSONArray()
    val pairs = JSONArray().apply {
        for (i in 0 until artists.length()) {
            val artist = artists.getJSONObject(i)
            put(JSONArray().put(artist.optString("name")).put(artist.optLong("id")))
        }
    }
    val payload = JSONObject().put("musicId", song.onlineId.toLong())
        .put("musicName", song.title).put("artist", pairs)
        .put("albumId", kotlin.math.abs(song.albumId)).put("album", song.album)
        .put("mvId", song.onlineMvId.toLongOrNull() ?: 0)
        .put("duration", song.duration).put("albumPic", song.coverUrl)
        .put("alias", detail.optJSONArray("alia") ?: JSONArray())
        .put("transNames", detail.optJSONArray("tns") ?: JSONArray())
    val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
    cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec("#14ljk_!\\]&0U<'(".toByteArray(), "AES"))
    return "163 key(Don't modify):" + Base64.getEncoder().encodeToString(cipher.doFinal("music:$payload".toByteArray()))
}

internal fun offlineNeteaseTags(detail: JSONObject, song: Song, lyrics: NeteaseLyrics): AudioTagInfo {
    val key = encodeOfflineNeteaseKey(detail, song)
    val published = detail.optLong("publishTime")
    return AudioTagInfo(
        title = song.title, artist = song.artist, album = song.album,
        albumArtist = song.albumArtist.ifBlank { song.artist },
        trackNumber = detail.optInt("no").takeIf { it > 0 },
        discNumber = detail.optString("cd").toIntOrNull(),
        year = published.takeIf { it > 0 }?.let { java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneOffset.UTC).year.toString() },
        composer = detail.optString("composer").takeIf { it.isNotBlank() },
        lyricist = detail.optString("lyricist").takeIf { it.isNotBlank() },
        producer = detail.optString("producer").takeIf { it.isNotBlank() },
        comment = key, neteaseKey = key, lyrics = lyrics.original,
        ttmlLyrics = offlineNeteaseTtml(lyrics),
        customTags = buildMap {
            put("163KEY", listOf(key))
            put("NETEASE_METADATA", listOf(detail.toString()))
            put("NETEASE_SONG_ID", listOf(song.onlineId))
            if (song.onlineMvId.isNotBlank()) put("NETEASE_MV_ID", listOf(song.onlineMvId))
            if (lyrics.translation.isNotBlank()) put("LYRICS_TRANSLATION", listOf(lyrics.translation))
            if (lyrics.pronunciation.isNotBlank()) put("LYRICS_ROMANIZATION", listOf(lyrics.pronunciation))
            detail.optString("copyright").takeIf { it.isNotBlank() }?.let { put("COPYRIGHT", listOf(it)) }
        }
    )
}

internal fun offlineNeteaseTtml(lyrics: NeteaseLyrics): String? {
    val source = LyricSource.Online(provider = "netease")
    val loaded = LyricDocumentLoader.loadOnlineWithCompanions(
        rawLyrics = lyrics.original,
        onlineTranslation = lyrics.translation.takeIf { it.isNotBlank() },
        onlinePronunciation = lyrics.pronunciation.takeIf { it.isNotBlank() },
        source = source,
        toleranceMs = OnlineCompanionMatcher.DEFAULT_ONLINE_TOLERANCE_MS
    ) ?: return null
    val doc = loaded.document.copy(xmlSpacePreserve = true)
    if (doc.lines.isEmpty()) return null
    val ttml = TtmlWriter.write(doc)
    val reread = TtmlReader.read(ttml, source)?.document ?: return null
    if (!verifyOfflineNeteaseTtmlRoundTrip(doc, reread)) return null
    return ttml
}

/**
 * Verifies that synthesized offline TTML preserves primary text and explicit word timing
 * when re-read by [TtmlReader]. Returns false if any primary text or real word timing diverges.
 */
internal fun verifyOfflineNeteaseTtmlRoundTrip(
    expected: LyricDocument,
    actual: LyricDocument
): Boolean {
    val expectedPrimaries = expected.lines.mapNotNull { line ->
        val primary = line.primary ?: return@mapNotNull null
        if (primary.fullText().isBlank() || line.effectiveStartMs() == null) return@mapNotNull null
        primary
    }
    val actualPrimaries = actual.lines.mapNotNull { line ->
        val primary = line.primary ?: return@mapNotNull null
        if (primary.fullText().isBlank() || line.effectiveStartMs() == null) return@mapNotNull null
        primary
    }
    if (expectedPrimaries.size != actualPrimaries.size) return false
    for (i in expectedPrimaries.indices) {
        val exp = expectedPrimaries[i]
        val act = actualPrimaries[i]
        if (exp.fullText() != act.fullText()) return false
        if (exp.hasExplicitWordTiming()) {
            if (!act.hasExplicitWordTiming()) return false
            val expTimed = exp.units.filter { it.hasExplicitTiming }
            val actTimed = act.units.filter { it.hasExplicitTiming }
            if (expTimed.size != actTimed.size) return false
            for (w in expTimed.indices) {
                if (expTimed[w].text != actTimed[w].text) return false
                if (expTimed[w].startMs != actTimed[w].startMs) return false
                if (expTimed[w].endMs != actTimed[w].endMs) return false
            }
        }
    }
    return true
}
