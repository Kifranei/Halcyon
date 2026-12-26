package com.ella.music.data.lyrics.document

import com.ella.music.data.parser.LyricTextFilters
import com.ella.music.data.parser.cleanLyricText
import com.ella.music.data.parser.isIgnorableLyricText

internal enum class LyricFormat {
    TTML,
    LRC,
    ELRC,
    YRC,
    QRC,
    KRC,
    LYRICIFY,
    PLAIN_TEXT,
    UNKNOWN
}

internal enum class LyricTimingKind {
    WORD,
    LINE,
    NONE
}

internal data class LyricAgent(
    val id: String,
    val type: String = "person",
    val name: String? = null
)

internal data class LyricMetadata(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val customEntries: List<Pair<String, String>> = emptyList(),
    val songwriters: List<String> = emptyList()
)

internal data class RubyPart(
    val text: String,
    val startMs: Long? = null,
    val endMs: Long? = null
)

internal data class TextUnit(
    val text: String,
    val startMs: Long? = null,
    val endMs: Long? = null,
    val rubies: List<RubyPart> = emptyList(),
    val hasExplicitTiming: Boolean = startMs != null || endMs != null,
    val isLineBreak: Boolean = false
)

internal enum class CompanionKind {
    TRANSLATION,
    TRANSLITERATION
}

internal enum class CompanionOrigin {
    HEADER,
    INLINE,
    MERGED_LINE,
    ONLINE
}

internal data class TrackPart(
    val text: String,
    val startMs: Long? = null,
    val endMs: Long? = null
)

internal data class CompanionTrack(
    val kind: CompanionKind,
    val language: String? = null,
    val origin: CompanionOrigin,
    val order: Int = 0,
    val type: String? = null,
    val parts: List<TrackPart> = emptyList(),
    val rawText: String? = null
) {
    fun fullText(): String =
        rawText ?: parts.joinToString("") { it.text }

    fun hasTimedParts(): Boolean =
        parts.any { it.startMs != null || it.endMs != null }
}

internal data class Vocal(
    val id: String,
    val sourceXmlId: String? = null,
    val agentIds: List<String> = emptyList(),
    val startMs: Long? = null,
    val endMs: Long? = null,
    val units: List<TextUnit> = emptyList(),
    val translations: List<CompanionTrack> = emptyList(),
    val transliterations: List<CompanionTrack> = emptyList(),
    val isTimingEstimated: Boolean = false
) {
    fun fullText(): String = buildString {
        units.forEach { unit ->
            if (unit.isLineBreak) append('\n') else append(unit.text)
        }
    }

    fun hasExplicitWordTiming(): Boolean =
        units.any { (it.hasExplicitTiming || it.startMs != null || it.endMs != null) && it.text.isNotBlank() }

    fun hasRuby(): Boolean =
        units.any { it.rubies.isNotEmpty() }

    fun hasPlayablePrimaryText(ignoreHeaderTags: Boolean = false): Boolean {
        val cleaned = fullText().cleanLyricText()
        if (cleaned.isBlank() || cleaned.isIgnorableLyricText()) return false
        if (ignoreHeaderTags && LyricTextFilters.isHeaderTagLine(cleaned)) return false
        return true
    }

    fun hasPlayableBackgroundText(): Boolean {
        val cleaned = fullText()
            .cleanLyricText()
            .replace(Regex("""^[（(]+\s*"""), "")
            .replace(Regex("""\s*[）)]+$"""), "")
            .cleanLyricText()
        return cleaned.isNotBlank() && !cleaned.isIgnorableLyricText()
    }
}

internal data class DocumentLine(
    val id: String,
    val sourceKey: String? = null,
    val sourceXmlId: String? = null,
    val startMs: Long? = null,
    val endMs: Long? = null,
    val primary: Vocal? = null,
    val backgrounds: List<Vocal> = emptyList(),
    val divIndex: Int = 0,
    val songPart: String? = null,
    val xmlSpacePreserve: Boolean = false
) {
    fun effectiveStartMs(): Long? =
        startMs
            ?: primary?.startMs
            ?: primary?.units?.mapNotNull { it.startMs }?.minOrNull()
            ?: backgrounds.mapNotNull { bg ->
                bg.startMs ?: bg.units.mapNotNull { it.startMs }.minOrNull()
            }.minOrNull()

    /** Editor range belongs to this primary vocal. Whole-song containers use containerEndMs. */
    fun effectiveEndMs(): Long? = endMs ?: primary?.let { vocal ->
        vocal.endMs ?: vocal.units.lastOrNull { !it.isLineBreak && it.text.isNotBlank() }
            ?.endMs?.let { vocal.units.mapNotNull { it.endMs }.maxOrNull() }
    } ?: if (primary == null) backgrounds.mapNotNull { vocal ->
        vocal.endMs ?: vocal.units.lastOrNull { !it.isLineBreak && it.text.isNotBlank() }
            ?.endMs?.let { vocal.units.mapNotNull { it.endMs }.maxOrNull() }
    }.maxOrNull() else null

    fun hasSingableContent(): Boolean {
        val hasPrimary = primary != null && primary.fullText().isNotBlank()
        val hasBg = backgrounds.any { it.fullText().isNotBlank() }
        return hasPrimary || hasBg
    }

    fun hasPlayableContent(ignoreHeaderTags: Boolean = false): Boolean {
        val hasPrimary = primary?.hasPlayablePrimaryText(ignoreHeaderTags) == true
        val hasBg = backgrounds.any { it.hasPlayableBackgroundText() }
        return hasPrimary || hasBg
    }
}

/**
 * Unified intermediate lyric document model.
 *
 * All timestamps in [LyricDocument] live on the **file timeline** (before applying [fileOffsetMs]
 * or user playback offset). Session IDs ([DocumentLine.id], [Vocal.id]) are assigned on read and
 * preserved across edits/undo, but are never exported or compared across independent reads.
 */
internal data class LyricDocument(
    val sourceFormat: LyricFormat,
    val language: String? = null,
    val timingKind: LyricTimingKind = LyricTimingKind.LINE,
    val metadata: LyricMetadata = LyricMetadata(),
    val fileOffsetMs: Long = 0L,
    val agents: List<LyricAgent> = emptyList(),
    val lines: List<DocumentLine> = emptyList(),
    val xmlSpacePreserve: Boolean = false,
    val isPlainTextFallback: Boolean = false
) {
    fun isPlayable(ignoreHeaderTags: Boolean = false): Boolean =
        lines.any { it.hasPlayableContent(ignoreHeaderTags) && it.effectiveStartMs() != null }
}
