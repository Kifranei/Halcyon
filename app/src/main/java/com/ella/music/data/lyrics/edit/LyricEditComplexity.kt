package com.ella.music.data.lyrics.edit

import com.ella.music.data.lyrics.document.CompanionTrack
import com.ella.music.data.lyrics.document.DocumentLine
import com.ella.music.data.lyrics.document.Vocal

internal enum class PrimaryTextEditability {
    SIMPLE_LINE,
    SIMPLE_WORD,
    COMPLEX_RUBY_READ_ONLY,
    NO_PRIMARY
}

internal enum class FieldEditability {
    SIMPLE,
    COMPLEX_READ_ONLY
}

internal data class LineEditability(
    val primaryText: PrimaryTextEditability,
    val translation: FieldEditability,
    val transliteration: FieldEditability,
    val background: FieldEditability,
    val agent: FieldEditability
) {
    val hasAnyComplexField: Boolean
        get() = primaryText == PrimaryTextEditability.COMPLEX_RUBY_READ_ONLY ||
            translation == FieldEditability.COMPLEX_READ_ONLY ||
            transliteration == FieldEditability.COMPLEX_READ_ONLY ||
            background == FieldEditability.COMPLEX_READ_ONLY ||
            agent == FieldEditability.COMPLEX_READ_ONLY
}

/**
 * Determines per-field editability for a [DocumentLine] without forcing an all-or-nothing lock.
 *
 * Rules:
 * - Primary text: editable in line mode when there is no Ruby; in word mode full text is read-only
 *   and edits go through word units or explicit re-tokenization; any Ruby makes text & Ruby read-only.
 * - Translation / Transliteration: editable when at most 1 plain track (no timed parts).
 * - Background: editable when at most 1 simple background (no word timing, Ruby, or companion tracks).
 * - Agent: editable when 0 or 1 agent ID; multi-agent combinations stay read-only.
 */
internal object LyricEditComplexity {

    fun analyze(line: DocumentLine, isWordMode: Boolean): LineEditability {
        val primary = line.primary
        val primaryEditability = when {
            primary == null -> PrimaryTextEditability.NO_PRIMARY
            primary.hasRuby() -> PrimaryTextEditability.COMPLEX_RUBY_READ_ONLY
            isWordMode || primary.hasExplicitWordTiming() -> PrimaryTextEditability.SIMPLE_WORD
            else -> PrimaryTextEditability.SIMPLE_LINE
        }

        val translationEditability = analyzeCompanionTracks(primary?.translations.orEmpty())
        val transliterationEditability = analyzeCompanionTracks(primary?.transliterations.orEmpty())
        val backgroundEditability = analyzeBackgrounds(line.backgrounds)

        val agentIds = primary?.agentIds ?: line.backgrounds.firstOrNull()?.agentIds.orEmpty()
        val agentEditability = if (agentIds.size <= 1) {
            FieldEditability.SIMPLE
        } else {
            FieldEditability.COMPLEX_READ_ONLY
        }

        return LineEditability(
            primaryText = primaryEditability,
            translation = translationEditability,
            transliteration = transliterationEditability,
            background = backgroundEditability,
            agent = agentEditability
        )
    }

    fun analyzeCompanionTracks(tracks: List<CompanionTrack>): FieldEditability {
        if (tracks.size > 1) return FieldEditability.COMPLEX_READ_ONLY
        if (tracks.any { it.hasTimedParts() }) return FieldEditability.COMPLEX_READ_ONLY
        return FieldEditability.SIMPLE
    }

    fun analyzeBackgrounds(backgrounds: List<Vocal>): FieldEditability {
        if (backgrounds.size > 1) return FieldEditability.COMPLEX_READ_ONLY
        val bg = backgrounds.firstOrNull() ?: return FieldEditability.SIMPLE
        if (bg.hasExplicitWordTiming() ||
            bg.hasRuby() ||
            bg.translations.isNotEmpty() ||
            bg.transliterations.isNotEmpty()
        ) {
            return FieldEditability.COMPLEX_READ_ONLY
        }
        return FieldEditability.SIMPLE
    }
}
