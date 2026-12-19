package com.ella.music.data.lyrics.document

/**
 * Exact origin of a loaded lyric document. Internal locating details (paths, URIs, tag keys,
 * value indices, digests) stay strictly internal and must never be formatted directly into UI text.
 */
internal sealed interface LyricSource {
    val isReadOnly: Boolean

    data class ExternalFile(
        val path: String,
        val displayName: String,
        val formatHint: LyricFormat? = null,
        val contentDigest: String? = null
    ) : LyricSource {
        override val isReadOnly: Boolean = false
    }

    data class ExternalDocumentUri(
        val uri: String,
        val displayName: String,
        val formatHint: LyricFormat? = null,
        val contentDigest: String? = null
    ) : LyricSource {
        override val isReadOnly: Boolean = false
    }

    data class EmbeddedTag(
        val songPath: String,
        val tagKey: String,
        val valueIndex: Int = 0,
        val isDedicatedTtmlKey: Boolean = false,
        val isAmbiguousMergedValue: Boolean = false,
        val contentDigest: String? = null,
        val keyValueCount: Int = 1
    ) : LyricSource {
        override val isReadOnly: Boolean = isAmbiguousMergedValue
    }

    data class EmbeddedStpp(
        val songPath: String,
        val contentDigest: String? = null
    ) : LyricSource {
        override val isReadOnly: Boolean = true
    }

    data class RemoteSidecarCache(
        val songPath: String,
        val remoteUrl: String,
        val displayName: String
    ) : LyricSource {
        override val isReadOnly: Boolean = true
    }

    data class Online(
        val provider: String,
        val songId: String? = null
    ) : LyricSource {
        override val isReadOnly: Boolean = true
    }

    data object InMemory : LyricSource {
        override val isReadOnly: Boolean = true
    }
}

internal enum class ReadFindingCode {
    UNREPRESENTED_STRUCTURE,
    DUPLICATE_LINE_KEY,
    DANGLING_HEADER_REFERENCE,
    AMBIGUOUS_BACKGROUND_REFERENCE,
    AMBIGUOUS_RUBY_PAIRING,
    SKIPPED_UNPLAYABLE_LINE,
    SUB_MILLISECOND_PRECISION,
    ESTIMATED_TIMING,
    ADAPTER_INFERRED_COMPANION,
    PARSE_ERROR
}

internal data class ReadFinding(
    val code: ReadFindingCode,
    val lineId: String? = null,
    val lineIndex: Int? = null,
    val timeMs: Long? = null,
    val trackRef: String? = null,
    val detail: String? = null,
    val blocksInPlaceOverwrite: Boolean = false
)

internal data class LoadedLyrics(
    val document: LyricDocument,
    val source: LyricSource,
    val findings: List<ReadFinding> = emptyList()
)
