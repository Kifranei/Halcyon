package com.ella.music.data.netease

import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.formats.YrcDocumentReader
import org.json.JSONObject

internal data class NeteaseLyrics(val original: String, val translation: String, val pronunciation: String)

internal fun parseNeteaseLyricsResponse(root: JSONObject): NeteaseLyrics {
    fun lyric(key: String) = root.optJSONObject(key)?.optString("lyric")?.takeUnless { it == "null" }.orEmpty()
    val yrc = lyric("yrc").takeIf {
        YrcDocumentReader.read(it, LyricSource.Online(provider = "netease"))?.document?.lines?.isNotEmpty() == true
    }.orEmpty()
    return NeteaseLyrics(
        original = yrc.ifBlank { lyric("lrc") },
        translation = (if (yrc.isNotBlank()) lyric("ytlrc") else "").ifBlank { lyric("tlyric") },
        pronunciation = (if (yrc.isNotBlank()) lyric("yromalrc") else "").ifBlank { lyric("romalrc") }
    )
}
