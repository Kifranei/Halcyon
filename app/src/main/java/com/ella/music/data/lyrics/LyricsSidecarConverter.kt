package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.document.CompanionKind
import com.ella.music.data.lyrics.document.CompanionOrigin
import com.ella.music.data.lyrics.document.CompanionTrack
import com.ella.music.data.lyrics.document.DocumentLine
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.document.TrackPart
import com.ella.music.data.lyrics.export.DocumentFormatWriters
import com.ella.music.data.lyrics.export.DocumentWriteOptions
import com.ella.music.data.lyrics.export.ExportFormat
import com.ella.music.data.parser.cleanLyricText
import com.ella.music.data.parser.excludesPronunciationInference
import com.ella.music.data.parser.hasCjk
import com.ella.music.data.parser.isMusicSymbolOnly
import com.ella.music.data.parser.looksLikeCjkReading
import com.ella.music.data.parser.usesOnlyRomanizationLetters
import com.ella.music.plugin.source.PluginLyricsRenderOptions
import com.ella.music.plugin.source.PluginLyricsResult
import com.ella.music.plugin.source.toLyricDocument

/** External lyric file formats the online-lyrics match sheet can write next to a song. */
enum class LyricsSidecarFormat(val extension: String) {
    LRC("lrc"),
    TTML("ttml")
}

/**
 * Pure conversions that produce the text of an external (sidecar) lyric file. All conversions
 * operate strictly on [LyricDocument] and [DocumentFormatWriters] (never via display `LyricLine`).
 */
object LyricsSidecarConverter {

    fun looksLikeTtml(text: String): Boolean =
        text.contains("<tt", ignoreCase = true) && text.contains("</tt", ignoreCase = true)

    /** Converts arbitrary lyric text (LRC variants or TTML) to [target]; same-kind input is kept as is. */
    fun convert(
        text: String,
        target: LyricsSidecarFormat,
        options: PluginLyricsRenderOptions = PluginLyricsRenderOptions()
    ): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return ""
        val sourceIsTtml = looksLikeTtml(trimmed)
        return when (target) {
            LyricsSidecarFormat.TTML -> {
                if (sourceIsTtml) trimmed
                else {
                    val doc = LyricDocumentLoader.load(trimmed, LyricSource.Online("plugin"))?.document
                        ?: return ""
                    documentToTtml(doc, options)
                }
            }
            LyricsSidecarFormat.LRC -> {
                if (!sourceIsTtml) trimmed
                else {
                    val doc = LyricDocumentLoader.load(trimmed, LyricSource.Online("plugin"))?.document
                        ?: return ""
                    documentToLrc(doc, options)
                }
            }
        }
    }

    internal fun documentToLrc(
        document: LyricDocument,
        options: PluginLyricsRenderOptions = PluginLyricsRenderOptions()
    ): String {
        val hasWordTiming = document.lines.any { line ->
            line.primary?.hasExplicitWordTiming() == true ||
                line.backgrounds.any { it.hasExplicitWordTiming() }
        }
        val exportFormat = if (hasWordTiming) ExportFormat.ELRC else ExportFormat.LRC
        return DocumentFormatWriters.write(
            document = document,
            format = exportFormat,
            options = DocumentWriteOptions(
                includeTranslation = options.includeTranslation,
                includeRomanization = options.includeRomanization,
                stripCreditHeaders = true,
                emitSameTimestampRomanization = options.includeRomanization
            )
        ).text.trim()
    }

    internal fun documentToTtml(
        document: LyricDocument,
        options: PluginLyricsRenderOptions = PluginLyricsRenderOptions()
    ): String {
        val grouped = if (document.sourceFormat == LyricFormat.LRC || document.sourceFormat == LyricFormat.ELRC) {
            groupSameTimestampDocumentLinesForTtml(document)
        } else {
            document
        }
        val withEnds = fillImplicitLineEndsForTtml(grouped).copy(xmlSpacePreserve = true)
        return DocumentFormatWriters.write(
            document = withEnds,
            format = ExportFormat.TTML,
            options = DocumentWriteOptions(
                includeTranslation = options.includeTranslation,
                includeRomanization = options.includeRomanization,
                stripCreditHeaders = true
            )
        ).text.trim()
    }

    /**
     * Sidecar text for the online-lyrics match sheet.
     *
     * Rules:
     * - Unmodified + same kind as preview -> keep preview verbatim.
     * - Unmodified + cross-format -> render from [result]'s [LyricDocument] (raw TTML passes
     *   through when no companion filtering is needed).
     * - Edited (`previewEdited == true`):
     *   - Blank -> returns `""` (never falls back to [result]).
     *   - Same kind -> returns edited preview verbatim.
     *   - Cross-format -> parses ONLY the edited preview; returns `""` on failure (never falls back).
     */
    fun fromMatchedLyrics(
        target: LyricsSidecarFormat,
        previewText: String,
        result: PluginLyricsResult?,
        options: PluginLyricsRenderOptions = PluginLyricsRenderOptions(),
        previewEdited: Boolean = false
    ): String {
        val preview = previewText.trim()
        if (previewEdited) {
            if (preview.isEmpty()) return ""
            val previewIsTtml = looksLikeTtml(preview)
            if (target == LyricsSidecarFormat.TTML && previewIsTtml) return preview
            if (target == LyricsSidecarFormat.LRC && !previewIsTtml) return preview
            return convert(preview, target, options)
        }

        if (preview.isNotEmpty()) {
            val previewIsTtml = looksLikeTtml(preview)
            if (target == LyricsSidecarFormat.TTML && previewIsTtml) return preview
            if (target == LyricsSidecarFormat.LRC && !previewIsTtml) return preview
        }

        if (result != null) {
            val rendered = when (target) {
                LyricsSidecarFormat.TTML -> {
                    result.rawTtml.trim()
                        .takeIf {
                            it.isNotEmpty() && looksLikeTtml(it) &&
                                options.includeTranslation && options.includeRomanization
                        }
                        ?: result.toLyricDocument()?.let { documentToTtml(it, options) }.orEmpty()
                }
                LyricsSidecarFormat.LRC -> {
                    result.toLyricDocument()?.let { documentToLrc(it, options) }.orEmpty()
                }
            }
            if (rendered.isNotBlank()) return rendered.trim()
        }
        return convert(preview, target, options)
    }

    /**
     * Pure document-level same-timestamp grouping used solely when converting a single-file
     * LRC/ELRC document to TTML so same-ms translation/pronunciation lines become proper
     * TTML companion spans instead of separate `<p>` lines.
     */
    private fun groupSameTimestampDocumentLinesForTtml(document: LyricDocument): LyricDocument {
        val groupedLines = mutableListOf<DocumentLine>()
        val mainLines = document.lines.filter { it.primary != null && it.primary.fullText().isNotBlank() }
        val standaloneBgLines = document.lines.filter { it.primary == null || it.primary.fullText().isBlank() }

        val byTime = mainLines.groupBy { it.effectiveStartMs() }
        byTime.forEach { (_, group) ->
            if (group.size <= 1) {
                groupedLines += group
                return@forEach
            }
            val distinctAgents = group.mapNotNull { it.primary?.agentIds?.singleOrNull() }.distinct()
            if (distinctAgents.size >= 2) {
                groupedLines += group
                return@forEach
            }
            if (group.count { it.primary?.hasExplicitWordTiming() == true && it.primary.fullText().cleanLyricText().isNotBlank() } >= 2) {
                groupedLines += group
                return@forEach
            }

            val primaryLine = group.singleOrNull { it.primary?.hasExplicitWordTiming() == true }
                ?: group.firstOrNull { !it.primary?.fullText().orEmpty().cleanLyricText().isMusicSymbolOnly() }
                ?: group.first()
            val primaryVocal = primaryLine.primary ?: return@forEach
            val primaryText = primaryVocal.fullText().cleanLyricText()
            val remaining = group.filter { it !== primaryLine }

            val pronLine = if (primaryText.hasCjk() && primaryVocal.transliterations.isEmpty()) {
                remaining.firstOrNull { cand ->
                    val text = cand.primary?.fullText().orEmpty().cleanLyricText()
                    text.isNotBlank() &&
                        !text.excludesPronunciationInference() &&
                        (text.usesOnlyRomanizationLetters() || text.looksLikeCjkReading())
                }
            } else {
                null
            }
            val transLine = if (primaryVocal.translations.isEmpty()) {
                remaining.firstOrNull { it !== pronLine && it.primary?.fullText().orEmpty().cleanLyricText().isNotBlank() }
            } else {
                null
            }

            val newTransliterations = if (pronLine?.primary != null) {
                val pVocal = pronLine.primary
                val parts = if (pVocal.hasExplicitWordTiming()) {
                    pVocal.units.map { TrackPart(it.text, it.startMs, it.endMs) }
                } else emptyList()
                primaryVocal.transliterations + CompanionTrack(
                    kind = CompanionKind.TRANSLITERATION,
                    origin = CompanionOrigin.INLINE,
                    order = primaryVocal.transliterations.size,
                    parts = parts,
                    rawText = pVocal.fullText().trim()
                )
            } else primaryVocal.transliterations

            val newTranslations = if (transLine?.primary != null) {
                primaryVocal.translations + CompanionTrack(
                    kind = CompanionKind.TRANSLATION,
                    origin = CompanionOrigin.INLINE,
                    order = primaryVocal.translations.size,
                    rawText = transLine.primary.fullText().trim()
                )
            } else primaryVocal.translations

            val mergedBackgrounds = group.flatMap { it.backgrounds }
            groupedLines += primaryLine.copy(
                primary = primaryVocal.copy(
                    translations = newTranslations,
                    transliterations = newTransliterations
                ),
                backgrounds = mergedBackgrounds
            )
        }

        groupedLines += standaloneBgLines
        val sorted = groupedLines.sortedBy { it.effectiveStartMs() ?: Long.MAX_VALUE }
        return document.copy(lines = sorted)
    }

    private fun fillImplicitLineEndsForTtml(document: LyricDocument): LyricDocument {
        val sorted = document.lines.sortedBy { it.effectiveStartMs() ?: Long.MAX_VALUE }
        val updated = sorted.mapIndexed { idx, line ->
            val primary = line.primary ?: return@mapIndexed line
            val start = line.effectiveStartMs() ?: return@mapIndexed line
            val hasExplicitEnd = (line.endMs ?: primary.endMs) != null
            if (hasExplicitEnd || primary.hasExplicitWordTiming()) return@mapIndexed line
            val nextStart = sorted.getOrNull(idx + 1)?.effectiveStartMs()?.takeIf { it > start }
            if (nextStart != null) {
                line.copy(endMs = nextStart, primary = primary.copy(endMs = nextStart))
            } else {
                line
            }
        }
        return document.copy(lines = updated)
    }
}

/** Pure document-id / file-name helpers for sidecar files (no Android framework calls). */
object LyricsSidecarPaths {
    internal fun candidateNames(audioFileName: String, preferTtml: Boolean): List<String> {
        val base = audioFileName.substringBeforeLast('.')
        if (base.isBlank()) return emptyList()
        return if (preferTtml) listOf("$base.ttml") else listOf("$base.lrc", "$base.elrc")
    }

    /** `song.flac` -> `song.lrc`; a name without extension just gets one appended. */
    fun sidecarFileName(audioFileName: String, format: LyricsSidecarFormat): String? {
        val name = audioFileName.substringAfterLast('/').trim()
        if (name.isEmpty()) return null
        val base = name.substringBeforeLast('.', name).ifEmpty { name }
        return "$base.${format.extension}"
    }

    /**
     * Maps a filesystem path to an ExternalStorageProvider document id:
     * `/storage/emulated/0/Music/A` -> `primary:Music/A`, `/storage/1234-ABCD/Music` -> `1234-ABCD:Music`.
     */
    fun storagePathToDocumentId(path: String): String? {
        var normalized = path.replace('\\', '/').trimEnd('/')
        if (normalized.equals("/sdcard", ignoreCase = true) || normalized.startsWith("/sdcard/", ignoreCase = true)) {
            normalized = "/storage/emulated/0" + normalized.substring("/sdcard".length)
        }
        val primaryPrefix = "/storage/emulated/0"
        if (normalized.equals(primaryPrefix, ignoreCase = true) ||
            normalized.startsWith("$primaryPrefix/", ignoreCase = true)
        ) {
            val relative = normalized.substring(primaryPrefix.length).trimStart('/')
            return "primary:$relative"
        }
        val match = Regex("""^/storage/([^/]+)(?:/(.*))?$""").matchEntire(normalized) ?: return null
        val volume = match.groupValues[1]
        if (volume.equals("emulated", ignoreCase = true) || volume.equals("self", ignoreCase = true)) return null
        return "$volume:${match.groupValues[2].trim('/')}"
    }

    /** `vol:Music/a.flac` -> `vol:Music`; `vol:a.flac` -> `vol:`. */
    fun parentDocumentId(documentId: String): String? {
        val colon = documentId.indexOf(':')
        if (colon < 0) return null
        val relative = documentId.substring(colon + 1).trim('/')
        if (relative.isEmpty()) return null
        val volume = documentId.substring(0, colon + 1)
        val parentRelative = relative.substringBeforeLast('/', "")
        return volume + parentRelative
    }

    fun childDocumentId(parentDocumentId: String, childName: String): String =
        if (parentDocumentId.endsWith(':')) parentDocumentId + childName else "$parentDocumentId/$childName"

    /** Whether a granted tree (by its tree document id) contains [documentId]. */
    fun treeCovers(treeDocumentId: String, documentId: String): Boolean {
        val tree = treeDocumentId.trimEnd('/')
        if (documentId.equals(tree, ignoreCase = true)) return true
        return if (tree.endsWith(':')) {
            documentId.startsWith(tree, ignoreCase = true)
        } else {
            documentId.startsWith("$tree/", ignoreCase = true)
        }
    }
}
