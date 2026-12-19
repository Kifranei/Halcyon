package com.ella.music.data.lyrics.document

/**
 * Semantic equality helpers for [LyricDocument].
 *
 * Ignores session-local IDs ([DocumentLine.id], [Vocal.id]) and plain-text fallback markers so
 * documents can be compared across edits, undo/redo, and read -> write -> read round-trips.
 */
internal object LyricDocumentSemantics {

    fun areSemanticallyEqual(a: LyricDocument, b: LyricDocument): Boolean {
        if (a.language != b.language) return false
        if (a.timingKind != b.timingKind) return false
        if (a.fileOffsetMs != b.fileOffsetMs) return false
        if (a.metadata.title != b.metadata.title) return false
        if (a.metadata.artist != b.metadata.artist) return false
        if (a.metadata.album != b.metadata.album) return false
        if (a.metadata.songwriters != b.metadata.songwriters) return false
        if (a.agents != b.agents) return false
        if (a.lines.size != b.lines.size) return false
        return a.lines.indices.all { idx ->
            areLinesEqual(a.lines[idx], b.lines[idx])
        }
    }

    fun areLinesEqual(a: DocumentLine, b: DocumentLine): Boolean {
        if (a.sourceKey != b.sourceKey) return false
        if (a.sourceXmlId != b.sourceXmlId) return false
        if (a.startMs != b.startMs) return false
        if (a.endMs != b.endMs) return false
        if (a.divIndex != b.divIndex) return false
        if (a.songPart != b.songPart) return false
        if (!areVocalsEqual(a.primary, b.primary)) return false
        if (a.backgrounds.size != b.backgrounds.size) return false
        return a.backgrounds.indices.all { idx ->
            areVocalsEqual(a.backgrounds[idx], b.backgrounds[idx])
        }
    }

    fun areVocalsEqual(a: Vocal?, b: Vocal?): Boolean {
        if (a == null && b == null) return true
        if (a == null || b == null) return false
        if (a.sourceXmlId != b.sourceXmlId) return false
        if (a.agentIds != b.agentIds) return false
        if (a.startMs != b.startMs) return false
        if (a.endMs != b.endMs) return false
        if (a.units != b.units) return false
        if (!areTracksEqual(a.translations, b.translations)) return false
        if (!areTracksEqual(a.transliterations, b.transliterations)) return false
        return true
    }

    private fun areTracksEqual(a: List<CompanionTrack>, b: List<CompanionTrack>): Boolean {
        if (a.size != b.size) return false
        return a.indices.all { idx ->
            val ta = a[idx]
            val tb = b[idx]
            ta.kind == tb.kind &&
                ta.language == tb.language &&
                ta.origin == tb.origin &&
                ta.type == tb.type &&
                ta.parts == tb.parts &&
                ta.fullText() == tb.fullText()
        }
    }
}
