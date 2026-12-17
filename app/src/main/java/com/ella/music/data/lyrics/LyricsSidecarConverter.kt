package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.export.DocumentWriteOptions
import com.ella.music.data.lyrics.export.ExportFormat
import com.ella.music.data.lyrics.export.ExportPlanner
import com.ella.music.plugin.source.PluginLyricsRenderOptions

/** External lyric file formats the online-lyrics match sheet can write next to a song. */
enum class LyricsSidecarFormat(val extension: String) {
    LRC("lrc"),
    TTML("ttml")
}

/**
 * Pure conversions that produce the text of an external (sidecar) lyric file.
 *
 * All conversions operate strictly on [LyricDocument] through [ExportPlanner.generateAndVerify].
 * Display-time heuristics (such as same-timestamp LRC role guessing or synthetic line end times)
 * are never applied when generating files.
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
        return ExportPlanner.generateAndVerify(
            document = document,
            format = exportFormat,
            options = DocumentWriteOptions(
                includeTranslation = options.includeTranslation,
                includeRomanization = options.includeRomanization,
                stripCreditHeaders = true,
                emitSameTimestampRomanization = options.includeRomanization
            )
        )?.text?.trim().orEmpty()
    }

    internal fun documentToTtml(
        document: LyricDocument,
        options: PluginLyricsRenderOptions = PluginLyricsRenderOptions()
    ): String {
        val docWithSpace = document.copy(xmlSpacePreserve = true)
        return ExportPlanner.generateAndVerify(
            document = docWithSpace,
            format = ExportFormat.TTML,
            options = DocumentWriteOptions(
                includeTranslation = options.includeTranslation,
                includeRomanization = options.includeRomanization,
                stripCreditHeaders = true
            )
        )?.text?.trim().orEmpty()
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
