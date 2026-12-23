package com.ella.music.viewmodel

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.Song
import com.ella.music.data.model.TimedTextPart
import com.ella.music.data.model.VocalRole
import com.ella.music.data.parser.hasCjk
import java.io.File

private val openingLyricTokens = linkedMapOf(
    "<Title>" to { song: Song -> song.title },
    "<Artist>" to { song: Song -> song.artist },
    "<Album>" to { song: Song -> song.album },
    "<Genre>" to { song: Song -> song.genre },
    "<Year>" to { song: Song -> song.year },
    "<Folder>" to { song: Song -> File(song.path).parentFile?.name.orEmpty() },
    "<Composer>" to { song: Song -> song.composer },
    "<Lyricist>" to { song: Song -> song.lyricist },
    "<Producer>" to { song: Song -> song.producer },
    "<Arranger>" to { song: Song -> song.arranger },
    "<歌曲名>" to { song: Song -> song.title },
    "<艺术家>" to { song: Song -> song.artist },
    "<专辑>" to { song: Song -> song.album },
    "<流派>" to { song: Song -> song.genre },
    "<年份>" to { song: Song -> song.year },
    "<文件夹>" to { song: Song -> File(song.path).parentFile?.name.orEmpty() },
    "<作曲家>" to { song: Song -> song.composer },
    "<作词家>" to { song: Song -> song.lyricist },
    "<制作人>" to { song: Song -> song.producer },
    "<编曲家>" to { song: Song -> song.arranger },
    "<藝術家>" to { song: Song -> song.artist },
    "<專輯>" to { song: Song -> song.album },
    "<流派>" to { song: Song -> song.genre },
    "<年份>" to { song: Song -> song.year },
    "<文件夾>" to { song: Song -> File(song.path).parentFile?.name.orEmpty() },
    "<作曲家>" to { song: Song -> song.composer },
    "<作詞家>" to { song: Song -> song.lyricist },
    "<製作人>" to { song: Song -> song.producer },
    "<編曲家>" to { song: Song -> song.arranger }
)

internal fun renderOpeningLyricTemplate(template: String, song: Song): String {
    var result = template.trim()
    openingLyricTokens.forEach { (token, value) -> result = result.replace(token, value(song).trim()) }
    return result
        .replace(Regex("[ \\t]{2,}"), " ")
        .replace(Regex("\\s*([-–—·|/])\\s*(?=$|[-–—·|/])"), "")
        .trim(' ', '-', '–', '—', '·', '|', '/')
}

private val openingChunkRegex = Regex("""\S+\s*""")

private fun openingLyricParts(text: String, endMs: Long): List<TimedTextPart> {
    if (text.isEmpty()) return emptyList()
    val chunks = mutableListOf<String>()
    openingChunkRegex.findAll(text).forEach { match ->
        val token = match.value
        val word = token.trimEnd()
        val trailingWs = token.substring(word.length)
        if (word.hasCjk()) {
            word.forEachIndexed { index, char ->
                chunks.add(char.toString() + if (index == word.lastIndex) trailingWs else "")
            }
        } else {
            chunks.add(token)
        }
    }
    if (chunks.size <= 1) {
        return listOf(
            TimedTextPart(
                from = 0,
                until = text.length,
                text = text,
                sourceStartMs = null,
                sourceEndMs = null,
                startMs = 0L,
                endMs = endMs
            )
        )
    }
    val totalWeight = chunks.sumOf { it.length }.coerceAtLeast(1)
    var charOffset = 0
    var cursor = 0L
    return chunks.map { chunk ->
        val from = charOffset
        charOffset += chunk.length
        val start = cursor
        cursor = start + endMs * chunk.length / totalWeight
        TimedTextPart(
            from = from,
            until = charOffset,
            text = chunk,
            sourceStartMs = null,
            sourceEndMs = null,
            startMs = start,
            endMs = cursor.coerceAtMost(endMs)
        )
    }
}

internal fun List<LyricLine>.withOpeningMetadataLine(
    song: Song,
    template: String,
    fallbackWhenEmpty: Boolean = false
): List<LyricLine> {
    if (template.isBlank()) return this
    val text = renderOpeningLyricTemplate(template, song)
    if (text.isBlank()) return this
    if (isEmpty()) {
        if (!fallbackWhenEmpty) return this
        val endMs = song.duration.coerceAtLeast(1L)
        val parts = openingLyricParts(text, endMs)
        return listOf(
            LyricLine(
                timeMs = 0L,
                text = text,
                endMs = endMs,
                id = "opening",
                groupId = "opening",
                role = VocalRole.OPENING_METADATA,
                hasTiming = true,
                parts = parts,
                hasExplicitWordTiming = parts.size > 1
            )
        )
    }
    val firstTimed = firstOrNull { it.hasTiming } ?: return this
    val firstStartMs = firstTimed.timeMs
    if (firstStartMs <= 0L) return this
    val parts = openingLyricParts(text, firstStartMs)
    val opening = LyricLine(
        timeMs = 0L,
        text = text,
        endMs = firstStartMs,
        id = "opening",
        groupId = "opening",
        role = VocalRole.OPENING_METADATA,
        hasTiming = true,
        parts = parts,
        hasExplicitWordTiming = parts.size > 1
    )
    return listOf(opening) + this
}
