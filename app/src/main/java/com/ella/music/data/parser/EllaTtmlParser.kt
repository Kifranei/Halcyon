package com.ella.music.data.parser

import com.ella.music.data.lyrics.LegacyLyricsProjection
import com.ella.music.data.lyrics.ttml.TtmlReader
import com.ella.music.data.lyrics.ttml.parseTtmlTimeExpressionMs

internal fun parseTtmlTimeExpression(
    raw: String,
    frameRate: Double = 30.0,
    tickRate: Double = 1.0,
    subFrameRate: Double = 1.0
): Long? = parseTtmlTimeExpressionMs(raw, frameRate, tickRate, subFrameRate)

internal fun parseTtml(content: String): LrcParser.LrcResult? {
    val loaded = TtmlReader.read(content) ?: return null
    return LegacyLyricsProjection.toLegacyResult(loaded.document)
}
