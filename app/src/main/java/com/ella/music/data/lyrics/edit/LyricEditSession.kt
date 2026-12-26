package com.ella.music.data.lyrics.edit

import com.ella.music.data.lyrics.document.expandedTimingBounds

import com.ella.music.data.lyrics.document.CompanionKind
import com.ella.music.data.lyrics.document.CompanionOrigin
import com.ella.music.data.lyrics.document.CompanionTrack
import com.ella.music.data.lyrics.document.DocumentLine
import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricAgent
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricDocumentSemantics
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.document.LyricTimingKind
import com.ella.music.data.lyrics.document.RubyPart
import com.ella.music.data.lyrics.document.TextUnit
import com.ella.music.data.lyrics.document.TrackPart
import com.ella.music.data.lyrics.document.Vocal
import com.ella.music.data.lyrics.export.ExportFormat
import java.util.concurrent.atomic.AtomicLong

internal enum class EditRejectionReason {
    LINE_NOT_FOUND,
    WORD_NOT_FOUND,
    FIELD_READ_ONLY,
    NEGATIVE_TIME,
    INVALID_TIME_RANGE,
    EMPTY_INPUT
}

internal sealed interface EditResult {
    data object Applied : EditResult
    data object NoOp : EditResult
    data class Rejected(val reason: EditRejectionReason) : EditResult
}

internal data class LyricEditState(
    val loaded: LoadedLyrics,
    val baselineDocument: LyricDocument,
    val revision: Long = 0L,
    val selectedLineId: String? = loaded.document.lines.firstOrNull()?.id,
    val selectedWordIndex: Int = 0,
    val isWordMode: Boolean = false,
    val syncSameStartLines: Boolean = false,
    val isBlankDraftMode: Boolean = false,
    val draftRawText: String = "",
    val pendingWordDraftLineId: String? = null,
    val pendingWordDraftText: String = "",
    val canUndo: Boolean = false,
    val canRedo: Boolean = false
) {
    val document: LyricDocument get() = loaded.document
    val source: LyricSource get() = loaded.source

    val hasUnsavedChanges: Boolean
        get() = if (isBlankDraftMode) {
            draftRawText.isNotBlank()
        } else {
            pendingWordDraftText.isNotBlank() ||
                !LyricDocumentSemantics.areSemanticallyEqual(baselineDocument, loaded.document)
        }

    val selectedLine: DocumentLine?
        get() = selectedLineId?.let { id -> document.lines.firstOrNull { it.id == id } }
}

/**
 * Pure Kotlin editing session operating directly on [LoadedLyrics] and [LyricDocument].
 *
 * Guarantees:
 * - All timestamps live on the file timeline (`audioPositionMs + document.fileOffsetMs`).
 * - Up to 32-step undo/redo history with monotonic [LyricEditState.revision].
 * - Per-field simple/complex boundaries via [LyricEditComplexity]: complex Ruby/multi-track/
 *   multi-background fields are preserved verbatim while still allowing timing shifts.
 * - Atomic negative-time rejection: a shift that would push any timestamp below 0 is rejected
 *   whole without partial clamping.
 * - Independent background vocals and null explicit line end times are never fabricated or overwritten.
 */
internal class LyricEditSession(
    initialLoaded: LoadedLyrics,
    startInBlankDraftMode: Boolean = false
) {
    private data class HistorySnapshot(
        val document: LyricDocument,
        val selectedLineId: String?,
        val selectedWordIndex: Int,
        val isBlankDraftMode: Boolean,
        val draftRawText: String,
        val pendingWordDraftLineId: String?,
        val pendingWordDraftText: String
    )

    private val undoStack = ArrayDeque<HistorySnapshot>()
    private val redoStack = ArrayDeque<HistorySnapshot>()
    private val idCounter = AtomicLong(1L)

    var state: LyricEditState
        private set

    init {
        val prepared = LyricEditTokenizer.prepareForEditing(initialLoaded)
        val hasWordTiming = prepared.document.lines.any { it.primary?.hasExplicitWordTiming() == true }
        val isBlank = startInBlankDraftMode || (
            prepared.source == LyricSource.InMemory && prepared.document.lines.isEmpty()
        )
        state = LyricEditState(
            loaded = prepared,
            baselineDocument = prepared.document,
            revision = 0L,
            selectedLineId = prepared.document.lines.firstOrNull()?.id,
            selectedWordIndex = 0,
            isWordMode = hasWordTiming,
            syncSameStartLines = false,
            isBlankDraftMode = isBlank,
            draftRawText = "",
            pendingWordDraftLineId = null,
            canUndo = false,
            canRedo = false
        )
    }

    fun audioPositionToFileTimeMs(audioPositionMs: Long): Long =
        (audioPositionMs + state.document.fileOffsetMs).coerceAtLeast(0L)

    fun fileTimeToAudioPositionMs(fileTimeMs: Long): Long =
        (fileTimeMs - state.document.fileOffsetMs).coerceAtLeast(0L)

    fun lineEditability(lineId: String): LineEditability? {
        val line = state.document.lines.firstOrNull { it.id == lineId } ?: return null
        return LyricEditComplexity.analyze(line, isWordMode = state.isWordMode)
    }

    fun supportsSameStartGrouping(): Boolean =
        state.document.sourceFormat == LyricFormat.LRC || state.document.sourceFormat == LyricFormat.ELRC

    fun sameStartGroupLineIds(lineId: String): List<String> {
        if (!supportsSameStartGrouping()) return listOf(lineId)
        val target = state.document.lines.firstOrNull { it.id == lineId } ?: return emptyList()
        val start = target.effectiveStartMs() ?: return listOf(lineId)
        return state.document.lines
            .filter { it.effectiveStartMs() == start }
            .map { it.id }
    }

    fun hasSameStartPeers(lineId: String): Boolean = sameStartGroupLineIds(lineId).size > 1

    fun recommendedNewFormat(): ExportFormat {
        val doc = state.document
        val hasRichStructure = doc.metadata.songwriters.isNotEmpty() ||
            doc.agents.isNotEmpty() ||
            doc.lines.any { line ->
                line.backgrounds.isNotEmpty() ||
                    line.songPart != null ||
                    line.primary == null ||
                    line.primary.hasRuby() ||
                    line.primary.agentIds.isNotEmpty() ||
                    line.primary.transliterations.isNotEmpty() ||
                    line.primary.translations.size > 1 ||
                    line.primary.translations.any { it.hasTimedParts() }
            }
        if (hasRichStructure) return ExportFormat.TTML
        val hasWordTiming = doc.lines.any { it.primary?.hasExplicitWordTiming() == true }
        if (hasWordTiming || state.isWordMode) return ExportFormat.ELRC
        return ExportFormat.LRC
    }

    fun selectLine(lineId: String?, wordIndex: Int = 0) {
        val pendingId = state.pendingWordDraftLineId
        if (pendingId != null && lineId != pendingId) {
            resolvePendingWordDraft(pendingId)
        }
        val validId = lineId?.takeIf { id -> state.document.lines.any { it.id == id } }
        state = state.copy(
            selectedLineId = validId,
            selectedWordIndex = wordIndex.coerceAtLeast(0)
        )
    }

    fun selectWord(lineId: String, wordIndex: Int) {
        val pendingId = state.pendingWordDraftLineId
        if (pendingId != null && lineId != pendingId) {
            resolvePendingWordDraft(pendingId)
        }
        val line = state.document.lines.firstOrNull { it.id == lineId } ?: return
        val maxIdx = (displayWordUnits(line).size) - 1
        state = state.copy(
            selectedLineId = lineId,
            selectedWordIndex = wordIndex.coerceIn(0, maxIdx.coerceAtLeast(0))
        )
    }

    fun setWordMode(enabled: Boolean) {
        if (!enabled) {
            state.pendingWordDraftLineId?.let { resolvePendingWordDraft(it) }
        }
        state = state.copy(isWordMode = enabled, selectedWordIndex = 0)
    }

    /**
     * Returns word units for display in word mode without mutating [state.document] or pushing undo
     * history. Actual tokenization is materialized lazily on the first word-level edit.
     */
    fun displayWordUnits(line: DocumentLine): List<TextUnit> =
        materializeWordUnitsIfNeeded(line).primary?.units.orEmpty()

    fun setSyncSameStartLines(enabled: Boolean) {
        state = state.copy(syncSameStartLines = enabled)
    }

    fun updateDraftRawText(rawText: String) {
        if (!state.isBlankDraftMode) return
        state = state.copy(draftRawText = rawText)
    }

    fun confirmBlankDraft(rawText: String = state.draftRawText): EditResult {
        val parsedLines = rawText
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { lineText ->
                val lineId = nextId("line")
                DocumentLine(
                    id = lineId,
                    startMs = null,
                    endMs = null,
                    primary = Vocal(
                        id = nextId("vocal"),
                        startMs = null,
                        endMs = null,
                        units = listOf(
                            TextUnit(
                                text = lineText,
                                startMs = null,
                                endMs = null,
                                hasExplicitTiming = false
                            )
                        )
                    )
                )
            }
        if (parsedLines.isEmpty()) {
            return EditResult.Rejected(EditRejectionReason.EMPTY_INPUT)
        }
        val newDoc = state.document.copy(
            timingKind = LyricTimingKind.NONE,
            lines = parsedLines
        )
        pushUndoAndApply(
            newDocument = newDoc,
            newSelectedLineId = parsedLines.first().id,
            newSelectedWordIndex = 0,
            exitBlankDraft = true
        )
        return EditResult.Applied
    }

    fun undo(): Boolean {
        val previous = undoStack.removeLastOrNull() ?: return false
        redoStack.addLast(
            HistorySnapshot(
                document = state.document,
                selectedLineId = state.selectedLineId,
                selectedWordIndex = state.selectedWordIndex,
                isBlankDraftMode = state.isBlankDraftMode,
                draftRawText = state.draftRawText,
                pendingWordDraftLineId = state.pendingWordDraftLineId,
                pendingWordDraftText = state.pendingWordDraftText
            )
        )
        state = state.copy(
            loaded = state.loaded.copy(document = previous.document),
            revision = state.revision + 1L,
            selectedLineId = previous.selectedLineId,
            selectedWordIndex = previous.selectedWordIndex,
            isBlankDraftMode = previous.isBlankDraftMode,
            draftRawText = previous.draftRawText,
            pendingWordDraftLineId = previous.pendingWordDraftLineId,
            pendingWordDraftText = previous.pendingWordDraftText,
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty()
        )
        return true
    }

    fun redo(): Boolean {
        val next = redoStack.removeLastOrNull() ?: return false
        undoStack.addLast(
            HistorySnapshot(
                document = state.document,
                selectedLineId = state.selectedLineId,
                selectedWordIndex = state.selectedWordIndex,
                isBlankDraftMode = state.isBlankDraftMode,
                draftRawText = state.draftRawText,
                pendingWordDraftLineId = state.pendingWordDraftLineId,
                pendingWordDraftText = state.pendingWordDraftText
            )
        )
        state = state.copy(
            loaded = state.loaded.copy(document = next.document),
            revision = state.revision + 1L,
            selectedLineId = next.selectedLineId,
            selectedWordIndex = next.selectedWordIndex,
            isBlankDraftMode = next.isBlankDraftMode,
            draftRawText = next.draftRawText,
            pendingWordDraftLineId = next.pendingWordDraftLineId,
            pendingWordDraftText = next.pendingWordDraftText,
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty()
        )
        return true
    }

    fun markSaved(
        updatedLoaded: LoadedLyrics = state.loaded,
        savedBaselineDocument: LyricDocument = updatedLoaded.document
    ) {
        val prepared = LyricEditTokenizer.prepareForEditing(updatedLoaded)
        val keepSelection = state.selectedLineId?.takeIf { id ->
            prepared.document.lines.any { it.id == id }
        } ?: prepared.document.lines.firstOrNull()?.id
        state = state.copy(
            loaded = prepared,
            baselineDocument = savedBaselineDocument,
            selectedLineId = keepSelection,
            isBlankDraftMode = false,
            draftRawText = "",
            pendingWordDraftLineId = null,
            pendingWordDraftText = ""
        )
    }

    fun shiftLine(lineId: String, deltaMs: Long): EditResult {
        if (deltaMs == 0L) return EditResult.NoOp
        val targetIds = if (state.syncSameStartLines && supportsSameStartGrouping()) {
            sameStartGroupLineIds(lineId).toSet()
        } else {
            setOf(lineId)
        }
        if (targetIds.isEmpty() || state.document.lines.none { it.id == lineId }) {
            return EditResult.Rejected(EditRejectionReason.LINE_NOT_FOUND)
        }

        val updatedLines = ArrayList<DocumentLine>(state.document.lines.size)
        var changed = false
        for (line in state.document.lines) {
            if (line.id in targetIds) {
                val shifted = shiftDocumentLineAtomically(line, deltaMs)
                    ?: return EditResult.Rejected(EditRejectionReason.NEGATIVE_TIME)
                if (shifted != line) changed = true
                updatedLines += shifted
            } else {
                updatedLines += line
            }
        }
        if (!changed) return EditResult.NoOp
        pushUndoAndApply(state.document.copy(lines = updatedLines))
        return EditResult.Applied
    }

    fun shiftAllLines(deltaMs: Long): EditResult {
        if (deltaMs == 0L) return EditResult.NoOp
        val updatedLines = ArrayList<DocumentLine>(state.document.lines.size)
        var changed = false
        for (line in state.document.lines) {
            val shifted = shiftDocumentLineAtomically(line, deltaMs)
                ?: return EditResult.Rejected(EditRejectionReason.NEGATIVE_TIME)
            if (shifted != line) changed = true
            updatedLines += shifted
        }
        if (!changed) return EditResult.NoOp
        pushUndoAndApply(state.document.copy(lines = updatedLines))
        return EditResult.Applied
    }

    fun setLineStart(
        lineId: String,
        timeMs: Long,
        advanceToNext: Boolean = false
    ): EditResult {
        if (timeMs < 0L) return EditResult.Rejected(EditRejectionReason.NEGATIVE_TIME)
        val index = state.document.lines.indexOfFirst { it.id == lineId }
        if (index < 0) return EditResult.Rejected(EditRejectionReason.LINE_NOT_FOUND)
        val target = state.document.lines[index]
        val oldStart = target.effectiveStartMs()

        // If syncing same-start LRC/ELRC peers and target already has a start time, shift the whole group.
        if (oldStart != null && state.syncSameStartLines && hasSameStartPeers(lineId)) {
            val delta = timeMs - oldStart
            if (delta != 0L) {
                val res = shiftLine(lineId, delta)
                if (res is EditResult.Rejected) return res
            }
            if (advanceToNext) advanceSelectionFrom(index)
            return EditResult.Applied
        }

        val updatedLine = if (oldStart == null) {
            fillMissingLineStart(target, timeMs)
        } else {
            val hasInternalTimings = target.endMs != null ||
                target.primary?.hasExplicitWordTiming() == true ||
                target.primary?.hasRuby() == true ||
                target.backgrounds.isNotEmpty() ||
                target.primary?.translations?.any { it.hasTimedParts() } == true ||
                target.primary?.transliterations?.any { it.hasTimedParts() } == true
            if (hasInternalTimings) {
                val delta = timeMs - oldStart
                shiftDocumentLineAtomically(target, delta)
                    ?: return EditResult.Rejected(EditRejectionReason.NEGATIVE_TIME)
            } else {
                target.copy(
                    startMs = timeMs,
                    primary = target.primary?.copy(startMs = timeMs, isTimingEstimated = false)
                )
            }
        }

        val newLines = state.document.lines.toMutableList()
        newLines[index] = updatedLine
        val nextSelected = if (advanceToNext && index + 1 < newLines.size) {
            newLines[index + 1].id
        } else {
            state.selectedLineId
        }
        val newTimingKind = if (state.document.timingKind == LyricTimingKind.NONE) {
            LyricTimingKind.LINE
        } else {
            state.document.timingKind
        }
        pushUndoAndApply(
            newDocument = state.document.copy(timingKind = newTimingKind, lines = newLines),
            newSelectedLineId = nextSelected,
            newSelectedWordIndex = 0
        )
        return EditResult.Applied
    }

    fun setLineEnd(lineId: String, endMs: Long?): EditResult {
        if (endMs != null && endMs < 0L) return EditResult.Rejected(EditRejectionReason.NEGATIVE_TIME)
        val index = state.document.lines.indexOfFirst { it.id == lineId }
        if (index < 0) return EditResult.Rejected(EditRejectionReason.LINE_NOT_FOUND)
        val line = state.document.lines[index]
        val start = line.effectiveStartMs()
        if (endMs != null && start != null && endMs < start) {
            return EditResult.Rejected(EditRejectionReason.INVALID_TIME_RANGE)
        }
        val updated = line.copy(
            endMs = endMs,
            primary = line.primary?.copy(endMs = endMs)
        )
        val newLines = state.document.lines.toMutableList()
        newLines[index] = updated
        pushUndoAndApply(state.document.copy(lines = newLines))
        return EditResult.Applied
    }

    private fun materializeWordUnitsIfNeeded(line: DocumentLine): DocumentLine {
        val primary = line.primary ?: return line
        if (primary.hasRuby()) return line
        if (primary.units.size > 1 || primary.hasExplicitWordTiming()) return line
        val rawText = primary.fullText()
        val tokens = LyricEditTokenizer.tokenize(rawText)
        if (tokens.size <= 1) return line
        val newUnits = tokens.map { token ->
            TextUnit(text = token, startMs = null, endMs = null, hasExplicitTiming = false)
        }
        return line.copy(primary = primary.copy(units = newUnits))
    }

    fun stampWordStart(
        lineId: String,
        wordIndex: Int,
        timeMs: Long,
        advanceToNext: Boolean = false
    ): EditResult {
        if (timeMs < 0L) return EditResult.Rejected(EditRejectionReason.NEGATIVE_TIME)
        val lineIdx = state.document.lines.indexOfFirst { it.id == lineId }
        if (lineIdx < 0) return EditResult.Rejected(EditRejectionReason.LINE_NOT_FOUND)
        val line = materializeWordUnitsIfNeeded(state.document.lines[lineIdx])
        val primary = line.primary ?: return EditResult.Rejected(EditRejectionReason.WORD_NOT_FOUND)
        if (wordIndex !in primary.units.indices) {
            return EditResult.Rejected(EditRejectionReason.WORD_NOT_FOUND)
        }

        val units = primary.units.toMutableList()
        val targetUnit = units[wordIndex]
        val updatedEnd = targetUnit.endMs?.takeIf { it >= timeMs }
        units[wordIndex] = targetUnit.copy(
            startMs = timeMs,
            endMs = updatedEnd,
            hasExplicitTiming = true
        )

        // Chain previous word's end if it started before this word and had no end or overlapped.
        if (wordIndex > 0) {
            val prev = units[wordIndex - 1]
            if (prev.startMs != null && (prev.endMs == null || prev.endMs > timeMs)) {
                units[wordIndex - 1] = prev.copy(
                    endMs = timeMs.coerceAtLeast(prev.startMs),
                    hasExplicitTiming = true
                )
            }
        }

        val earliestUnitStart = units.mapNotNull { it.startMs }.minOrNull()
        val newLineStart = when {
            line.startMs == null -> earliestUnitStart
            earliestUnitStart != null && (wordIndex == 0 || earliestUnitStart < line.startMs) -> earliestUnitStart
            else -> line.startMs
        }
        val newPrimaryStart = when {
            primary.startMs == null -> earliestUnitStart
            earliestUnitStart != null && (wordIndex == 0 || earliestUnitStart < primary.startMs) -> earliestUnitStart
            else -> primary.startMs
        }
        // Never fabricate explicit line.endMs when it was null.
        val newLineEnd = line.endMs?.let { existingEnd ->
            val maxWordEnd = listOfNotNull(timeMs, updatedEnd).maxOrNull() ?: existingEnd
            if (maxWordEnd > existingEnd) maxWordEnd else existingEnd
        }

        val updatedPrimary = primary.copy(
            startMs = newPrimaryStart,
            endMs = primary.endMs?.let { existing ->
                if (newLineEnd != null && newLineEnd > existing) newLineEnd else existing
            },
            units = units,
            isTimingEstimated = false
        )
        val updatedLine = line.copy(
            startMs = newLineStart,
            endMs = newLineEnd,
            primary = updatedPrimary
        )

        val newLines = state.document.lines.toMutableList()
        newLines[lineIdx] = updatedLine

        var nextLineId: String? = lineId
        var nextWordIdx = wordIndex
        if (advanceToNext) {
            if (wordIndex + 1 < units.size) {
                nextWordIdx = wordIndex + 1
            } else if (lineIdx + 1 < newLines.size) {
                nextLineId = newLines[lineIdx + 1].id
                nextWordIdx = 0
            }
        }

        pushUndoAndApply(
            newDocument = state.document.copy(
                timingKind = LyricTimingKind.WORD,
                lines = newLines
            ),
            newSelectedLineId = nextLineId,
            newSelectedWordIndex = nextWordIdx
        )
        return EditResult.Applied
    }

    fun stampWordContinuous(lineId: String, wordIndex: Int, timeMs: Long): EditResult {
        if (timeMs < 0L) return EditResult.Rejected(EditRejectionReason.NEGATIVE_TIME)
        val lineIdx = state.document.lines.indexOfFirst { it.id == lineId }
        if (lineIdx < 0) return EditResult.Rejected(EditRejectionReason.LINE_NOT_FOUND)
        val line = materializeWordUnitsIfNeeded(state.document.lines[lineIdx])
        val primary = line.primary ?: return EditResult.Rejected(EditRejectionReason.WORD_NOT_FOUND)
        if (wordIndex !in primary.units.indices) {
            return EditResult.Rejected(EditRejectionReason.WORD_NOT_FOUND)
        }
        val unit = primary.units[wordIndex]
        if (unit.startMs != null && timeMs < unit.startMs) {
            return EditResult.Rejected(EditRejectionReason.INVALID_TIME_RANGE)
        }

        val units = primary.units.toMutableList()
        units[wordIndex] = unit.copy(
            startMs = unit.startMs ?: timeMs,
            endMs = timeMs,
            hasExplicitTiming = true
        )

        if (wordIndex + 1 < units.size) {
            val following = units[wordIndex + 1]
            units[wordIndex + 1] = following.copy(
                startMs = timeMs,
                endMs = following.endMs?.takeIf { it >= timeMs },
                hasExplicitTiming = true
            )
        }

        val earliestUnitStart = units.mapNotNull { it.startMs }.minOrNull()
        val newLineStart = line.startMs ?: earliestUnitStart
        val newPrimaryStart = primary.startMs ?: earliestUnitStart
        val newLineEnd = line.endMs?.let { existing -> if (timeMs > existing) timeMs else existing }
        val newPrimaryEnd = primary.endMs?.let { existing -> if (timeMs > existing) timeMs else existing }

        val updatedLine = line.copy(
            startMs = newLineStart,
            endMs = newLineEnd,
            primary = primary.copy(
                startMs = newPrimaryStart,
                endMs = newPrimaryEnd,
                units = units,
                isTimingEstimated = false
            )
        )
        val newLines = state.document.lines.toMutableList()
        newLines[lineIdx] = updatedLine

        var nextLineId: String? = lineId
        var nextWordIdx = wordIndex
        if (wordIndex + 1 < units.size) {
            nextWordIdx = wordIndex + 1
        } else if (lineIdx + 1 < newLines.size) {
            nextLineId = newLines[lineIdx + 1].id
            nextWordIdx = 0
        }

        pushUndoAndApply(
            newDocument = state.document.copy(
                timingKind = LyricTimingKind.WORD,
                lines = newLines
            ),
            newSelectedLineId = nextLineId,
            newSelectedWordIndex = nextWordIdx
        )
        return EditResult.Applied
    }

    fun stampWordEnd(
        lineId: String,
        wordIndex: Int,
        timeMs: Long,
        advanceToNext: Boolean = true
    ): EditResult {
        if (timeMs < 0L) return EditResult.Rejected(EditRejectionReason.NEGATIVE_TIME)
        val lineIdx = state.document.lines.indexOfFirst { it.id == lineId }
        if (lineIdx < 0) return EditResult.Rejected(EditRejectionReason.LINE_NOT_FOUND)
        val line = materializeWordUnitsIfNeeded(state.document.lines[lineIdx])
        val primary = line.primary ?: return EditResult.Rejected(EditRejectionReason.WORD_NOT_FOUND)
        if (wordIndex !in primary.units.indices) {
            return EditResult.Rejected(EditRejectionReason.WORD_NOT_FOUND)
        }
        val unit = primary.units[wordIndex]
        if (unit.startMs != null && timeMs < unit.startMs) {
            return EditResult.Rejected(EditRejectionReason.INVALID_TIME_RANGE)
        }

        val units = primary.units.toMutableList()
        units[wordIndex] = unit.copy(endMs = timeMs, hasExplicitTiming = true)

        // Never fabricate explicit line.endMs if it was null.
        val newLineEnd = line.endMs?.let { existing -> if (timeMs > existing) timeMs else existing }
        val newPrimaryEnd = primary.endMs?.let { existing -> if (timeMs > existing) timeMs else existing }

        val updatedLine = line.copy(
            endMs = newLineEnd,
            primary = primary.copy(endMs = newPrimaryEnd, units = units)
        )
        val newLines = state.document.lines.toMutableList()
        newLines[lineIdx] = updatedLine

        var nextLineId: String? = lineId
        var nextWordIdx = wordIndex
        if (advanceToNext) {
            if (wordIndex + 1 < units.size) {
                nextWordIdx = wordIndex + 1
            } else if (lineIdx + 1 < newLines.size) {
                nextLineId = newLines[lineIdx + 1].id
                nextWordIdx = 0
            }
        }

        pushUndoAndApply(
            newDocument = state.document.copy(lines = newLines),
            newSelectedLineId = nextLineId,
            newSelectedWordIndex = nextWordIdx
        )
        return EditResult.Applied
    }

    fun stampBackgroundStart(lineId: String, timeMs: Long): EditResult {
        if (timeMs < 0L) return EditResult.Rejected(EditRejectionReason.NEGATIVE_TIME)
        val lineIdx = state.document.lines.indexOfFirst { it.id == lineId }
        if (lineIdx < 0) return EditResult.Rejected(EditRejectionReason.LINE_NOT_FOUND)
        val line = state.document.lines[lineIdx]
        val editability = LyricEditComplexity.analyze(line, isWordMode = state.isWordMode)
        if (editability.background != FieldEditability.SIMPLE || line.backgrounds.size != 1) {
            return EditResult.Rejected(EditRejectionReason.FIELD_READ_ONLY)
        }
        val bg = line.backgrounds.first()
        val updatedBg = bg.copy(
            startMs = timeMs,
            endMs = bg.endMs?.takeIf { it >= timeMs },
            isTimingEstimated = false
        )
        val updatedLine = if (line.primary == null) {
            line.copy(
                startMs = timeMs,
                endMs = line.endMs?.takeIf { it >= timeMs },
                backgrounds = listOf(updatedBg)
            )
        } else {
            line.copy(backgrounds = listOf(updatedBg))
        }
        val newLines = state.document.lines.toMutableList()
        newLines[lineIdx] = updatedLine
        pushUndoAndApply(state.document.copy(lines = newLines))
        return EditResult.Applied
    }

    fun stampBackgroundEnd(lineId: String, timeMs: Long): EditResult {
        if (timeMs < 0L) return EditResult.Rejected(EditRejectionReason.NEGATIVE_TIME)
        val lineIdx = state.document.lines.indexOfFirst { it.id == lineId }
        if (lineIdx < 0) return EditResult.Rejected(EditRejectionReason.LINE_NOT_FOUND)
        val line = state.document.lines[lineIdx]
        val editability = LyricEditComplexity.analyze(line, isWordMode = state.isWordMode)
        if (editability.background != FieldEditability.SIMPLE || line.backgrounds.size != 1) {
            return EditResult.Rejected(EditRejectionReason.FIELD_READ_ONLY)
        }
        val bg = line.backgrounds.first()
        if (bg.startMs != null && timeMs < bg.startMs) {
            return EditResult.Rejected(EditRejectionReason.INVALID_TIME_RANGE)
        }
        val updatedBg = bg.copy(
            endMs = timeMs,
            isTimingEstimated = false
        )
        val updatedLine = if (line.primary == null) {
            line.copy(
                endMs = timeMs,
                backgrounds = listOf(updatedBg)
            )
        } else {
            line.copy(backgrounds = listOf(updatedBg))
        }
        val newLines = state.document.lines.toMutableList()
        newLines[lineIdx] = updatedLine
        pushUndoAndApply(state.document.copy(lines = newLines))
        return EditResult.Applied
    }

    fun shiftWord(lineId: String, wordIndex: Int, deltaMs: Long): EditResult {
        if (deltaMs == 0L) return EditResult.NoOp
        val lineIdx = state.document.lines.indexOfFirst { it.id == lineId }
        if (lineIdx < 0) return EditResult.Rejected(EditRejectionReason.LINE_NOT_FOUND)
        val line = materializeWordUnitsIfNeeded(state.document.lines[lineIdx])
        val primary = line.primary ?: return EditResult.Rejected(EditRejectionReason.WORD_NOT_FOUND)
        if (wordIndex !in primary.units.indices) {
            return EditResult.Rejected(EditRejectionReason.WORD_NOT_FOUND)
        }

        val unit = primary.units[wordIndex]
        val shiftedUnit = shiftTextUnitAtomically(unit, deltaMs)
            ?: return EditResult.Rejected(EditRejectionReason.NEGATIVE_TIME)
        if (shiftedUnit == unit) return EditResult.NoOp

        val units = primary.units.toMutableList()
        units[wordIndex] = shiftedUnit

        val newLineStart = if (line.startMs != null && unit.startMs == line.startMs && shiftedUnit.startMs != null) {
            units.mapNotNull { it.startMs }.minOrNull() ?: shiftedUnit.startMs
        } else {
            line.startMs
        }
        val newPrimaryStart = if (primary.startMs != null && unit.startMs == primary.startMs && shiftedUnit.startMs != null) {
            units.mapNotNull { it.startMs }.minOrNull() ?: shiftedUnit.startMs
        } else {
            primary.startMs
        }
        // Keep null line.endMs as null; only expand non-null line.endMs if shifted word exceeds it.
        val newLineEnd = line.endMs?.let { existing ->
            val maxEnd = shiftedUnit.endMs ?: shiftedUnit.startMs ?: existing
            if (maxEnd > existing) maxEnd else existing
        }

        val updatedLine = line.copy(
            startMs = newLineStart,
            endMs = newLineEnd,
            primary = primary.copy(
                startMs = newPrimaryStart,
                endMs = primary.endMs?.let { existing ->
                    if (newLineEnd != null && newLineEnd > existing) newLineEnd else existing
                },
                units = units
            )
        )
        val newLines = state.document.lines.toMutableList()
        newLines[lineIdx] = updatedLine
        pushUndoAndApply(state.document.copy(lines = newLines))
        return EditResult.Applied
    }

    fun updatePrimaryLineText(lineId: String, newText: String): EditResult {
        val lineIdx = state.document.lines.indexOfFirst { it.id == lineId }
        if (lineIdx < 0) return EditResult.Rejected(EditRejectionReason.LINE_NOT_FOUND)
        val line = state.document.lines[lineIdx]
        val editability = LyricEditComplexity.analyze(line, isWordMode = state.isWordMode)
        if (editability.primaryText != PrimaryTextEditability.SIMPLE_LINE) {
            return EditResult.Rejected(EditRejectionReason.FIELD_READ_ONLY)
        }
        val primary = line.primary ?: return EditResult.Rejected(EditRejectionReason.FIELD_READ_ONLY)
        if (primary.fullText() == newText) return EditResult.NoOp

        val newUnits = if (newText.isEmpty()) {
            emptyList()
        } else {
            listOf(TextUnit(text = newText, startMs = null, endMs = null, hasExplicitTiming = false))
        }
        val newLines = state.document.lines.toMutableList()
        newLines[lineIdx] = line.copy(primary = primary.copy(units = newUnits))
        pushUndoAndApply(state.document.copy(lines = newLines))
        return EditResult.Applied
    }

    fun updateWordText(lineId: String, wordIndex: Int, newText: String): EditResult {
        val lineIdx = state.document.lines.indexOfFirst { it.id == lineId }
        if (lineIdx < 0) return EditResult.Rejected(EditRejectionReason.LINE_NOT_FOUND)
        val line = materializeWordUnitsIfNeeded(state.document.lines[lineIdx])
        val editability = LyricEditComplexity.analyze(line, isWordMode = state.isWordMode)
        if (editability.primaryText != PrimaryTextEditability.SIMPLE_WORD) {
            return EditResult.Rejected(EditRejectionReason.FIELD_READ_ONLY)
        }
        val primary = line.primary ?: return EditResult.Rejected(EditRejectionReason.WORD_NOT_FOUND)
        if (wordIndex !in primary.units.indices) {
            return EditResult.Rejected(EditRejectionReason.WORD_NOT_FOUND)
        }
        if (primary.units[wordIndex].text == newText) return EditResult.NoOp

        val units = primary.units.toMutableList()
        units[wordIndex] = units[wordIndex].copy(text = newText)
        val newLines = state.document.lines.toMutableList()
        newLines[lineIdx] = line.copy(primary = primary.copy(units = units))
        pushUndoAndApply(state.document.copy(lines = newLines))
        return EditResult.Applied
    }

    fun deleteWord(lineId: String, wordIndex: Int): EditResult {
        val lineIdx = state.document.lines.indexOfFirst { it.id == lineId }
        if (lineIdx < 0) return EditResult.Rejected(EditRejectionReason.LINE_NOT_FOUND)
        val line = materializeWordUnitsIfNeeded(state.document.lines[lineIdx])
        val editability = LyricEditComplexity.analyze(line, isWordMode = state.isWordMode)
        if (editability.primaryText != PrimaryTextEditability.SIMPLE_WORD) {
            return EditResult.Rejected(EditRejectionReason.FIELD_READ_ONLY)
        }
        val primary = line.primary ?: return EditResult.Rejected(EditRejectionReason.WORD_NOT_FOUND)
        if (wordIndex !in primary.units.indices) {
            return EditResult.Rejected(EditRejectionReason.WORD_NOT_FOUND)
        }

        val units = primary.units.toMutableList()
        units.removeAt(wordIndex)
        val newLines = state.document.lines.toMutableList()
        newLines[lineIdx] = line.copy(primary = primary.copy(units = units))
        val clampedWordIdx = wordIndex.coerceAtMost((units.size - 1).coerceAtLeast(0))
        pushUndoAndApply(
            newDocument = state.document.copy(lines = newLines),
            newSelectedWordIndex = clampedWordIdx
        )
        return EditResult.Applied
    }

    fun retokenizePrimaryLine(lineId: String, newText: String): EditResult {
        val lineIdx = state.document.lines.indexOfFirst { it.id == lineId }
        if (lineIdx < 0) return EditResult.Rejected(EditRejectionReason.LINE_NOT_FOUND)
        val line = state.document.lines[lineIdx]
        val editability = LyricEditComplexity.analyze(line, isWordMode = state.isWordMode)
        if (editability.primaryText == PrimaryTextEditability.COMPLEX_RUBY_READ_ONLY ||
            editability.primaryText == PrimaryTextEditability.NO_PRIMARY
        ) {
            return EditResult.Rejected(EditRejectionReason.FIELD_READ_ONLY)
        }
        val primary = line.primary ?: return EditResult.Rejected(EditRejectionReason.FIELD_READ_ONLY)
        val start = line.effectiveStartMs()
        val end = line.effectiveEndMs() ?: start?.plus(2_500L)
        val newUnits = if (start != null && end != null && state.isWordMode) {
            LyricEditTokenizer.generateTimedUnits(newText, start, end)
        } else {
            LyricEditTokenizer.tokenize(newText).map { token ->
                TextUnit(text = token, startMs = null, endMs = null, hasExplicitTiming = false)
            }
        }
        val newLines = state.document.lines.toMutableList()
        newLines[lineIdx] = line.copy(primary = primary.copy(units = newUnits))
        pushUndoAndApply(
            newDocument = state.document.copy(lines = newLines),
            newSelectedWordIndex = 0
        )
        return EditResult.Applied
    }

    fun updateTranslation(lineId: String, newText: String): EditResult {
        val lineIdx = state.document.lines.indexOfFirst { it.id == lineId }
        if (lineIdx < 0) return EditResult.Rejected(EditRejectionReason.LINE_NOT_FOUND)
        val line = state.document.lines[lineIdx]
        val primary = line.primary ?: return EditResult.Rejected(EditRejectionReason.FIELD_READ_ONLY)
        val editability = LyricEditComplexity.analyze(line, isWordMode = state.isWordMode)
        if (editability.translation != FieldEditability.SIMPLE) {
            return EditResult.Rejected(EditRejectionReason.FIELD_READ_ONLY)
        }

        val currentText = primary.translations.firstOrNull()?.fullText().orEmpty()
        if (currentText == newText) return EditResult.NoOp

        val updatedTracks = if (newText.isBlank()) {
            emptyList()
        } else {
            val existing = primary.translations.firstOrNull()
            listOf(
                existing?.copy(
                    parts = listOf(TrackPart(text = newText)),
                    rawText = newText
                ) ?: CompanionTrack(
                    kind = CompanionKind.TRANSLATION,
                    origin = CompanionOrigin.INLINE,
                    parts = listOf(TrackPart(text = newText)),
                    rawText = newText
                )
            )
        }
        val newLines = state.document.lines.toMutableList()
        newLines[lineIdx] = line.copy(primary = primary.copy(translations = updatedTracks))
        pushUndoAndApply(state.document.copy(lines = newLines))
        return EditResult.Applied
    }

    fun updateTransliteration(lineId: String, newText: String): EditResult {
        val lineIdx = state.document.lines.indexOfFirst { it.id == lineId }
        if (lineIdx < 0) return EditResult.Rejected(EditRejectionReason.LINE_NOT_FOUND)
        val line = state.document.lines[lineIdx]
        val primary = line.primary ?: return EditResult.Rejected(EditRejectionReason.FIELD_READ_ONLY)
        val editability = LyricEditComplexity.analyze(line, isWordMode = state.isWordMode)
        if (editability.transliteration != FieldEditability.SIMPLE) {
            return EditResult.Rejected(EditRejectionReason.FIELD_READ_ONLY)
        }

        val currentText = primary.transliterations.firstOrNull()?.fullText().orEmpty()
        if (currentText == newText) return EditResult.NoOp

        val updatedTracks = if (newText.isBlank()) {
            emptyList()
        } else {
            val existing = primary.transliterations.firstOrNull()
            listOf(
                existing?.copy(
                    parts = listOf(TrackPart(text = newText)),
                    rawText = newText
                ) ?: CompanionTrack(
                    kind = CompanionKind.TRANSLITERATION,
                    origin = CompanionOrigin.INLINE,
                    parts = listOf(TrackPart(text = newText)),
                    rawText = newText
                )
            )
        }
        val newLines = state.document.lines.toMutableList()
        newLines[lineIdx] = line.copy(primary = primary.copy(transliterations = updatedTracks))
        pushUndoAndApply(state.document.copy(lines = newLines))
        return EditResult.Applied
    }

    fun updateSimpleBackground(lineId: String, newText: String): EditResult {
        val lineIdx = state.document.lines.indexOfFirst { it.id == lineId }
        if (lineIdx < 0) return EditResult.Rejected(EditRejectionReason.LINE_NOT_FOUND)
        val line = state.document.lines[lineIdx]
        val editability = LyricEditComplexity.analyze(line, isWordMode = state.isWordMode)
        if (editability.background != FieldEditability.SIMPLE) {
            return EditResult.Rejected(EditRejectionReason.FIELD_READ_ONLY)
        }

        val currentText = line.backgrounds.firstOrNull()?.fullText().orEmpty()
        if (currentText == newText) return EditResult.NoOp

        val updatedBgs = if (newText.isBlank()) {
            emptyList()
        } else {
            val existing = line.backgrounds.firstOrNull()
            val newUnits = listOf(TextUnit(text = newText, startMs = null, endMs = null, hasExplicitTiming = false))
            listOf(
                existing?.copy(units = newUnits) ?: Vocal(
                    id = nextId("bg"),
                    startMs = line.effectiveStartMs(),
                    endMs = line.endMs,
                    units = newUnits
                )
            )
        }
        val newLines = state.document.lines.toMutableList()
        newLines[lineIdx] = line.copy(backgrounds = updatedBgs)
        pushUndoAndApply(state.document.copy(lines = newLines))
        return EditResult.Applied
    }

    fun updateAgent(lineId: String, agentId: String?): EditResult {
        val lineIdx = state.document.lines.indexOfFirst { it.id == lineId }
        if (lineIdx < 0) return EditResult.Rejected(EditRejectionReason.LINE_NOT_FOUND)
        val line = state.document.lines[lineIdx]
        val editability = LyricEditComplexity.analyze(line, isWordMode = state.isWordMode)
        if (editability.agent != FieldEditability.SIMPLE) {
            return EditResult.Rejected(EditRejectionReason.FIELD_READ_ONLY)
        }
        val normalized = agentId?.trim()?.takeIf { it.isNotEmpty() }
        val newAgentIds = if (normalized == null) emptyList() else listOf(normalized)

        val updatedLine = if (line.primary != null) {
            if (line.primary.agentIds == newAgentIds) return EditResult.NoOp
            line.copy(primary = line.primary.copy(agentIds = newAgentIds))
        } else if (line.backgrounds.isNotEmpty()) {
            if (line.backgrounds.first().agentIds == newAgentIds) return EditResult.NoOp
            val updatedBgs = line.backgrounds.mapIndexed { idx, bg ->
                if (idx == 0) bg.copy(agentIds = newAgentIds) else bg
            }
            line.copy(backgrounds = updatedBgs)
        } else {
            return EditResult.NoOp
        }

        val updatedAgents = if (normalized != null && state.document.agents.none { it.id == normalized }) {
            state.document.agents + LyricAgent(id = normalized)
        } else {
            state.document.agents
        }

        val newLines = state.document.lines.toMutableList()
        newLines[lineIdx] = updatedLine
        pushUndoAndApply(state.document.copy(agents = updatedAgents, lines = newLines))
        return EditResult.Applied
    }

    fun insertLineBefore(
        beforeLineId: String?,
        text: String = "",
        startMs: Long? = null,
        asWordDraft: Boolean = state.isWordMode && text.isEmpty()
    ): EditResult {
        val newLines = state.document.lines
        val insertIdx = beforeLineId?.let { id ->
            val idx = newLines.indexOfFirst { it.id == id }
            if (idx >= 0) idx else 0
        } ?: 0
        return insertLineAt(insertIdx, text, startMs, asWordDraft)
    }

    fun insertLineAfter(
        afterLineId: String?,
        text: String = "",
        startMs: Long? = null,
        asWordDraft: Boolean = state.isWordMode && text.isEmpty()
    ): EditResult {
        val newLines = state.document.lines
        val insertIdx = afterLineId?.let { id ->
            val idx = newLines.indexOfFirst { it.id == id }
            if (idx >= 0) idx + 1 else newLines.size
        } ?: newLines.size
        return insertLineAt(insertIdx, text, startMs, asWordDraft)
    }

    private fun insertLineAt(
        insertIdx: Int,
        text: String,
        startMs: Long?,
        asWordDraft: Boolean
    ): EditResult {
        if (startMs != null && startMs < 0L) return EditResult.Rejected(EditRejectionReason.NEGATIVE_TIME)
        val newLine = DocumentLine(
            id = nextId("line"),
            startMs = startMs,
            endMs = null,
            primary = Vocal(
                id = nextId("vocal"),
                startMs = startMs,
                endMs = null,
                units = if (text.isEmpty()) {
                    emptyList()
                } else {
                    listOf(TextUnit(text = text, startMs = null, endMs = null, hasExplicitTiming = false))
                }
            )
        )
        val newLines = state.document.lines.toMutableList()
        newLines.add(insertIdx.coerceIn(0, newLines.size), newLine)
        pushUndoAndApply(
            newDocument = state.document.copy(lines = newLines),
            newSelectedLineId = newLine.id,
            newSelectedWordIndex = 0,
            exitBlankDraft = true,
            newPendingWordDraftLineId = if (asWordDraft) newLine.id else null,
            newPendingWordDraftText = ""
        )
        return EditResult.Applied
    }

    fun updatePendingWordDraftText(lineId: String, text: String) {
        if (state.pendingWordDraftLineId != lineId) return
        if (state.pendingWordDraftText == text) return
        state = state.copy(pendingWordDraftText = text)
    }

    /**
     * Resolves the currently pending word draft line (if any):
     * - non-blank text is tokenized and committed into the line's word units;
     * - blank text removes the empty draft line cleanly.
     */
    fun resolvePendingWordDraft(lineId: String? = state.pendingWordDraftLineId): EditResult {
        val targetId = lineId ?: return EditResult.NoOp
        if (state.pendingWordDraftLineId != targetId) return EditResult.NoOp
        val text = state.pendingWordDraftText
        return if (text.isNotBlank()) {
            commitWordDraftLine(targetId, text)
        } else {
            discardEmptyWordDraftLine(targetId)
        }
    }

    fun commitWordDraftLine(lineId: String, text: String): EditResult {
        val lineIdx = state.document.lines.indexOfFirst { it.id == lineId }
        if (lineIdx < 0) return EditResult.Rejected(EditRejectionReason.LINE_NOT_FOUND)
        if (text.isBlank()) {
            return discardEmptyWordDraftLine(lineId)
        }
        val line = state.document.lines[lineIdx]
        val primary = line.primary ?: return EditResult.Rejected(EditRejectionReason.FIELD_READ_ONLY)
        val tokens = LyricEditTokenizer.tokenize(text)
        val newUnits = tokens.map { token ->
            TextUnit(text = token, startMs = null, endMs = null, hasExplicitTiming = false)
        }
        val newLines = state.document.lines.toMutableList()
        newLines[lineIdx] = line.copy(primary = primary.copy(units = newUnits))
        if (state.pendingWordDraftLineId == lineId && primary.units.isEmpty()) {
            state = state.copy(
                loaded = state.loaded.copy(document = state.document.copy(lines = newLines)),
                revision = state.revision + 1L,
                selectedLineId = lineId,
                selectedWordIndex = 0,
                pendingWordDraftLineId = null,
                pendingWordDraftText = ""
            )
        } else {
            pushUndoAndApply(
                newDocument = state.document.copy(lines = newLines),
                newSelectedLineId = lineId,
                newSelectedWordIndex = 0,
                newPendingWordDraftLineId = null,
                newPendingWordDraftText = ""
            )
        }
        return EditResult.Applied
    }

    fun discardEmptyWordDraftLine(lineId: String): EditResult {
        if (state.pendingWordDraftLineId != lineId) return EditResult.NoOp
        val idx = state.document.lines.indexOfFirst { it.id == lineId }
        if (idx < 0) {
            state = state.copy(pendingWordDraftLineId = null, pendingWordDraftText = "")
            return EditResult.NoOp
        }
        val line = state.document.lines[idx]
        if (!line.primary?.fullText().isNullOrBlank()) {
            state = state.copy(pendingWordDraftLineId = null, pendingWordDraftText = "")
            return EditResult.NoOp
        }
        val preInsert = undoStack.lastOrNull()
        if (preInsert != null && preInsert.document.lines.none { it.id == lineId }) {
            undoStack.removeLast()
            state = state.copy(
                loaded = state.loaded.copy(document = preInsert.document),
                revision = state.revision + 1L,
                selectedLineId = preInsert.selectedLineId,
                selectedWordIndex = preInsert.selectedWordIndex,
                isBlankDraftMode = preInsert.isBlankDraftMode,
                draftRawText = preInsert.draftRawText,
                pendingWordDraftLineId = preInsert.pendingWordDraftLineId,
                pendingWordDraftText = preInsert.pendingWordDraftText,
                canUndo = undoStack.isNotEmpty()
            )
            return EditResult.Applied
        }
        val newLines = state.document.lines.toMutableList().also { it.removeAt(idx) }
        val nextSelected = when {
            newLines.isEmpty() -> null
            idx < newLines.size -> newLines[idx].id
            else -> newLines.last().id
        }
        state = state.copy(
            loaded = state.loaded.copy(document = state.document.copy(lines = newLines)),
            revision = state.revision + 1L,
            selectedLineId = nextSelected,
            selectedWordIndex = 0,
            isBlankDraftMode = newLines.isEmpty(),
            pendingWordDraftLineId = null,
            pendingWordDraftText = ""
        )
        return EditResult.Applied
    }

    fun deleteLine(lineId: String): EditResult {
        val idx = state.document.lines.indexOfFirst { it.id == lineId }
        if (idx < 0) return EditResult.Rejected(EditRejectionReason.LINE_NOT_FOUND)
        val newLines = state.document.lines.toMutableList()
        newLines.removeAt(idx)
        val nextSelected = when {
            newLines.isEmpty() -> null
            idx < newLines.size -> newLines[idx].id
            else -> newLines.last().id
        }
        val enterBlankDraft = newLines.isEmpty()
        val clearingPendingDraft = state.pendingWordDraftLineId == lineId
        pushUndoAndApply(
            newDocument = state.document.copy(lines = newLines),
            newSelectedLineId = nextSelected,
            newSelectedWordIndex = 0,
            enterBlankDraft = enterBlankDraft,
            newPendingWordDraftLineId = if (clearingPendingDraft) null else state.pendingWordDraftLineId,
            newPendingWordDraftText = if (clearingPendingDraft) "" else state.pendingWordDraftText
        )
        return EditResult.Applied
    }

    private fun advanceSelectionFrom(currentIndex: Int) {
        val lines = state.document.lines
        if (currentIndex + 1 < lines.size) {
            state = state.copy(
                selectedLineId = lines[currentIndex + 1].id,
                selectedWordIndex = 0
            )
        }
    }

    private fun fillMissingLineStart(line: DocumentLine, timeMs: Long): DocumentLine {
        val updatedPrimary = line.primary?.copy(
            startMs = timeMs,
            isTimingEstimated = false
        )
        val updatedBgs = if (line.primary == null && line.backgrounds.size == 1) {
            listOf(line.backgrounds.first().copy(startMs = timeMs, isTimingEstimated = false))
        } else {
            line.backgrounds
        }
        return line.copy(
            startMs = timeMs,
            primary = updatedPrimary,
            backgrounds = updatedBgs
        )
    }

    private fun shiftDocumentLineAtomically(line: DocumentLine, deltaMs: Long): DocumentLine? {
        val newStart = shiftNullable(line.startMs, deltaMs) ?: return null
        val newEnd = shiftNullable(line.endMs, deltaMs) ?: return null
        val newPrimary = if (line.primary != null) {
            shiftVocalAtomically(line.primary, deltaMs) ?: return null
        } else {
            null
        }
        val newBgs = ArrayList<Vocal>(line.backgrounds.size)
        for (bg in line.backgrounds) {
            newBgs += shiftVocalAtomically(bg, deltaMs) ?: return null
        }
        return line.copy(
            startMs = newStart.value,
            endMs = newEnd.value,
            primary = newPrimary,
            backgrounds = newBgs
        )
    }

    private fun shiftVocalAtomically(vocal: Vocal, deltaMs: Long): Vocal? {
        val newStart = shiftNullable(vocal.startMs, deltaMs) ?: return null
        val newEnd = shiftNullable(vocal.endMs, deltaMs) ?: return null
        val newUnits = ArrayList<TextUnit>(vocal.units.size)
        for (unit in vocal.units) {
            newUnits += shiftTextUnitAtomically(unit, deltaMs) ?: return null
        }
        val newTranslations = ArrayList<CompanionTrack>(vocal.translations.size)
        for (track in vocal.translations) {
            newTranslations += shiftCompanionTrackAtomically(track, deltaMs) ?: return null
        }
        val newTransliterations = ArrayList<CompanionTrack>(vocal.transliterations.size)
        for (track in vocal.transliterations) {
            newTransliterations += shiftCompanionTrackAtomically(track, deltaMs) ?: return null
        }
        return vocal.copy(
            startMs = newStart.value,
            endMs = newEnd.value,
            units = newUnits,
            translations = newTranslations,
            transliterations = newTransliterations
        )
    }

    private fun shiftTextUnitAtomically(unit: TextUnit, deltaMs: Long): TextUnit? {
        val newStart = shiftNullable(unit.startMs, deltaMs) ?: return null
        val newEnd = shiftNullable(unit.endMs, deltaMs) ?: return null
        val newRubies = ArrayList<RubyPart>(unit.rubies.size)
        for (ruby in unit.rubies) {
            val rStart = shiftNullable(ruby.startMs, deltaMs) ?: return null
            val rEnd = shiftNullable(ruby.endMs, deltaMs) ?: return null
            newRubies += ruby.copy(startMs = rStart.value, endMs = rEnd.value)
        }
        return unit.copy(
            startMs = newStart.value,
            endMs = newEnd.value,
            rubies = newRubies
        )
    }

    private fun shiftCompanionTrackAtomically(track: CompanionTrack, deltaMs: Long): CompanionTrack? {
        if (track.parts.isEmpty()) return track
        val newParts = ArrayList<TrackPart>(track.parts.size)
        for (part in track.parts) {
            val pStart = shiftNullable(part.startMs, deltaMs) ?: return null
            val pEnd = shiftNullable(part.endMs, deltaMs) ?: return null
            newParts += part.copy(startMs = pStart.value, endMs = pEnd.value)
        }
        return track.copy(parts = newParts)
    }

    private data class ShiftedNullable(val value: Long?)

    private fun shiftNullable(value: Long?, deltaMs: Long): ShiftedNullable? {
        if (value == null) return ShiftedNullable(null)
        val shifted = value + deltaMs
        if (shifted < 0L) return null
        return ShiftedNullable(shifted)
    }

    private fun pushUndoAndApply(
        newDocument: LyricDocument,
        newSelectedLineId: String? = state.selectedLineId,
        newSelectedWordIndex: Int = state.selectedWordIndex,
        exitBlankDraft: Boolean = false,
        enterBlankDraft: Boolean = false,
        newPendingWordDraftLineId: String? = state.pendingWordDraftLineId,
        newPendingWordDraftText: String = state.pendingWordDraftText
    ) {
        undoStack.addLast(
            HistorySnapshot(
                document = state.document,
                selectedLineId = state.selectedLineId,
                selectedWordIndex = state.selectedWordIndex,
                isBlankDraftMode = state.isBlankDraftMode,
                draftRawText = state.draftRawText,
                pendingWordDraftLineId = state.pendingWordDraftLineId,
                pendingWordDraftText = state.pendingWordDraftText
            )
        )
        while (undoStack.size > MAX_UNDO_STEPS) {
            undoStack.removeFirst()
        }
        redoStack.clear()
        val nextBlankDraft = when {
            enterBlankDraft -> true
            exitBlankDraft -> false
            else -> state.isBlankDraftMode
        }
        state = state.copy(
            loaded = state.loaded.copy(document = newDocument.expandedTimingBounds()),
            revision = state.revision + 1L,
            selectedLineId = newSelectedLineId,
            selectedWordIndex = newSelectedWordIndex,
            isBlankDraftMode = nextBlankDraft,
            draftRawText = if (exitBlankDraft || enterBlankDraft) "" else state.draftRawText,
            pendingWordDraftLineId = newPendingWordDraftLineId,
            pendingWordDraftText = newPendingWordDraftText,
            canUndo = undoStack.isNotEmpty(),
            canRedo = false
        )
    }

    private fun nextId(prefix: String): String =
        "${prefix}_edit_${idCounter.getAndIncrement()}"

    companion object {
        const val MAX_UNDO_STEPS = 32
    }
}
