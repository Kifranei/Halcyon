package com.ella.music.data.lyrics.display

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricRubyPart
import com.ella.music.data.model.SelectedCompanionTrack
import com.ella.music.data.model.TimedTextPart

private val graphemeClusterRegex = Regex("\\X")

internal fun String.hasSingableContent(): Boolean =
    codePoints().anyMatch { Character.isLetterOrDigit(it) }

internal fun String.visibleSingableGraphemeCount(): Int =
    graphemeClusterRegex.findAll(this).count { it.value.hasSingableContent() }

internal data class TimingSlot(
    val startMs: Long?,
    val endMs: Long?,
    val weight: Int,
    val minInnerStartMs: Long? = null,
    val maxInnerEndMs: Long? = null
)

internal data class AllocatedTimeRange(
    val startMs: Long?,
    val endMs: Long?
)

private data class OpenGapEntry(
    val slotIndex: Int,
    val fillStart: Boolean,
    val fillEnd: Boolean,
    val weight: Int
)

/**
 * Pure internal timing allocator for a single sibling group (body words, one word's Ruby list,
 * or one companion track).
 *
 * Rules:
 * - If no slot has any authored endpoint, returns all nulls so rendering can decide via faux timing.
 * - Authored endpoints (including zero-duration `start == end`) are preserved as fixed boundaries.
 * - Contiguous missing endpoints between two boundaries are allocated together proportionally by
 *   weight using cumulative rounding.
 * - Blank/punctuation slots (`weight == 0`) take no duration and light up instantaneously.
 * - Never invents an intro from 0 ms when both left sibling and parent start are missing.
 * - Leaves missing slots static (`null`) when neighbors overlap with no legal gap.
 */
internal fun allocateInternalTimings(
    slots: List<TimingSlot>,
    parentStartMs: Long?,
    parentEndMs: Long?
): List<AllocatedTimeRange> {
    if (slots.isEmpty()) return emptyList()
    val hasAnyAuthoredEndpoint = slots.any { it.startMs != null || it.endMs != null }
    if (!hasAnyAuthoredEndpoint) {
        return List(slots.size) { AllocatedTimeRange(null, null) }
    }

    val outStart = Array<Long?>(slots.size) { slots[it].startMs }
    val outEnd = Array<Long?>(slots.size) { slots[it].endMs }

    val openEntries = mutableListOf<OpenGapEntry>()
    var gapLeft: Long? = null
    var hasLeftSibling = false

    fun flushGap(gapRight: Long?) {
        if (openEntries.isEmpty()) {
            return
        }
        val effectiveLeft = when {
            gapLeft != null && parentStartMs != null -> maxOf(gapLeft!!, parentStartMs)
            gapLeft != null -> gapLeft
            else -> parentStartMs
        }
        val effectiveRight = when {
            gapRight != null && parentEndMs != null -> minOf(gapRight, parentEndMs)
            gapRight != null -> gapRight
            else -> parentEndMs
        }

        val resolvedLeft: Long?
        val resolvedRight: Long?
        when {
            effectiveLeft == null && effectiveRight == null -> {
                openEntries.clear()
                return
            }
            effectiveLeft == null -> {
                resolvedLeft = effectiveRight
                resolvedRight = effectiveRight
            }
            effectiveRight == null -> {
                resolvedLeft = effectiveLeft
                resolvedRight = effectiveLeft
            }
            else -> {
                resolvedLeft = effectiveLeft
                resolvedRight = effectiveRight
            }
        }

        if (resolvedLeft == null || resolvedRight == null || resolvedLeft > resolvedRight) {
            openEntries.clear()
            return
        }

        val totalWeight = openEntries.sumOf { it.weight.coerceAtLeast(0).toLong() }
        val span = resolvedRight - resolvedLeft

        if (totalWeight <= 0L) {
            // Only blanks / punctuation in this gap: attach instantaneously to the adjacent boundary.
            val instant = if (hasLeftSibling) resolvedLeft else resolvedRight
            for (entry in openEntries) {
                if (entry.fillStart) outStart[entry.slotIndex] = instant
                if (entry.fillEnd) outEnd[entry.slotIndex] = instant
            }
        } else {
            var elapsedWeight = 0L
            var cursor = resolvedLeft
            for (entry in openEntries) {
                val w = entry.weight.coerceAtLeast(0).toLong()
                val segStart = cursor
                val segEnd = if (w == 0L) {
                    segStart
                } else {
                    elapsedWeight += w
                    if (elapsedWeight == totalWeight) {
                        resolvedRight
                    } else {
                        resolvedLeft + (span * elapsedWeight) / totalWeight
                    }
                }
                if (entry.fillStart) outStart[entry.slotIndex] = segStart
                if (entry.fillEnd) outEnd[entry.slotIndex] = segEnd
                cursor = segEnd
            }
        }

        openEntries.clear()
    }

    for (i in slots.indices) {
        val slot = slots[i]
        val rawStart = slot.startMs
        val rawEnd = slot.endMs
        val hasValidPair = rawStart != null && rawEnd != null && rawEnd >= rawStart

        when {
            hasValidPair -> {
                flushGap(rawStart)
                gapLeft = rawEnd
                hasLeftSibling = true
            }
            rawStart != null && rawEnd == null -> {
                flushGap(rawStart)
                gapLeft = rawStart
                hasLeftSibling = true
                openEntries += OpenGapEntry(
                    slotIndex = i,
                    fillStart = false,
                    fillEnd = true,
                    weight = slot.weight
                )
            }
            rawStart == null && rawEnd != null -> {
                openEntries += OpenGapEntry(
                    slotIndex = i,
                    fillStart = true,
                    fillEnd = false,
                    weight = slot.weight
                )
                flushGap(rawEnd)
                gapLeft = rawEnd
                hasLeftSibling = true
            }
            rawStart != null && rawEnd != null -> {
                // Invalid inverted authored pair (rawEnd < rawStart): keep untouched, don't corrupt gap.
                flushGap(null)
                gapLeft = null
                hasLeftSibling = false
            }
            else -> {
                openEntries += OpenGapEntry(
                    slotIndex = i,
                    fillStart = true,
                    fillEnd = true,
                    weight = slot.weight
                )
            }
        }
    }
    flushGap(null)

    return List(slots.size) { i ->
        val slot = slots[i]
        var s = outStart[i]
        var e = outEnd[i]

        // Missing endpoints must still contain any known real child timestamps.
        if (slot.startMs == null && slot.minInnerStartMs != null) {
            s = if (s == null) slot.minInnerStartMs else minOf(s, slot.minInnerStartMs)
        }
        if (slot.endMs == null && slot.maxInnerEndMs != null) {
            e = if (e == null) slot.maxInnerEndMs else maxOf(e, slot.maxInnerEndMs)
        }

        // Guard against inverted inferred endpoints without modifying authored pairs.
        val isAuthoredPair = slot.startMs != null && slot.endMs != null
        if (!isAuthoredPair && s != null && e != null && e < s) {
            if (slot.startMs == null && slot.endMs != null) s = null
            else if (slot.endMs == null && slot.startMs != null) e = null
            else {
                s = null
                e = null
            }
        }
        AllocatedTimeRange(startMs = s, endMs = e)
    }
}

/**
 * Allocates internal playback timestamps for a vocal's body parts, each word's Ruby list,
 * and companion tracks using the resolved vocal interval `[timeMs, endMs]`.
 * Never mutates `sourceStartMs` or `sourceEndMs`.
 */
internal fun LyricLine.withAllocatedInternalTimings(): LyricLine {
    if (!hasTiming) return this
    val parentStart: Long? = timeMs
    val parentEnd: Long? = endMs.coerceAtLeast(timeMs)

    val preferSourceBody = id.isNotBlank() || parts.any { it.sourceStartMs != null || it.sourceEndMs != null }
    val updatedParts = if (parts.isEmpty()) {
        parts
    } else {
        allocateBodyParts(parts, parentStart, parentEnd, preferSourceBody)
    }
    val updatedPron = pronunciationTrack?.let { it.withAllocatedTimings(parentStart, parentEnd) }
    val updatedTrans = translationTrack?.let { it.withAllocatedTimings(parentStart, parentEnd) }

    return copy(
        parts = updatedParts,
        pronunciationTrack = updatedPron,
        translationTrack = updatedTrans
    )
}

private fun allocateBodyParts(
    parts: List<TimedTextPart>,
    parentStartMs: Long?,
    parentEndMs: Long?,
    preferSourcePresence: Boolean
): List<TimedTextPart> {
    val bodySlots = parts.map { part ->
        val rubyTimes = part.ruby.flatMap { listOfNotNull(it.startMs, it.endMs) }
        val rawStart = if (preferSourcePresence) {
            if (part.sourceStartMs != null) part.startMs else null
        } else {
            part.startMs
        }
        val rawEnd = if (preferSourcePresence) {
            if (part.sourceEndMs != null) part.endMs else null
        } else {
            part.endMs
        }
        TimingSlot(
            startMs = rawStart,
            endMs = rawEnd,
            weight = part.text.visibleSingableGraphemeCount(),
            minInnerStartMs = rubyTimes.minOrNull(),
            maxInnerEndMs = rubyTimes.maxOrNull()
        )
    }
    val allocatedBody = allocateInternalTimings(bodySlots, parentStartMs, parentEndMs)

    var changed = false
    val result = parts.mapIndexed { index, part ->
        val bodyRange = allocatedBody[index]
        val rubyParentStart = bodyRange.startMs ?: parentStartMs
        val rubyParentEnd = bodyRange.endMs ?: parentEndMs
        val updatedRuby = if (part.ruby.isNotEmpty()) {
            allocateRubyParts(part.ruby, rubyParentStart, rubyParentEnd)
        } else {
            part.ruby
        }
        val newStart = bodyRange.startMs
        val newEnd = bodyRange.endMs
        if (newStart != part.startMs || newEnd != part.endMs || updatedRuby !== part.ruby) {
            changed = true
            part.copy(startMs = newStart, endMs = newEnd, ruby = updatedRuby)
        } else {
            part
        }
    }
    return if (changed) result else parts
}

private fun allocateRubyParts(
    ruby: List<LyricRubyPart>,
    parentStartMs: Long?,
    parentEndMs: Long?
): List<LyricRubyPart> {
    if (ruby.none { it.startMs != null || it.endMs != null }) {
        // Entire Ruby group is untimed: leave untouched for the faux-word-timing switch.
        return ruby
    }
    val slots = ruby.map { syllable ->
        TimingSlot(
            startMs = syllable.startMs,
            endMs = syllable.endMs,
            weight = if (syllable.text.isNotBlank()) 1 else 0
        )
    }
    val allocated = allocateInternalTimings(slots, parentStartMs, parentEndMs)
    var changed = false
    val result = ruby.mapIndexed { index, syllable ->
        val range = allocated[index]
        if (range.startMs != syllable.startMs || range.endMs != syllable.endMs) {
            changed = true
            syllable.copy(startMs = range.startMs, endMs = range.endMs)
        } else {
            syllable
        }
    }
    return if (changed) result else ruby
}

private fun SelectedCompanionTrack.withAllocatedTimings(
    parentStartMs: Long?,
    parentEndMs: Long?
): SelectedCompanionTrack {
    if (parts.isEmpty()) return this
    val preferSource = parts.any { it.sourceStartMs != null || it.sourceEndMs != null }
    val hasAnyAuthored = if (preferSource) {
        parts.any { it.sourceStartMs != null || it.sourceEndMs != null }
    } else {
        parts.any { it.startMs != null || it.endMs != null }
    }
    if (!hasAnyAuthored) return this
    val slots = parts.map { part ->
        TimingSlot(
            startMs = if (preferSource) (if (part.sourceStartMs != null) part.startMs else null) else part.startMs,
            endMs = if (preferSource) (if (part.sourceEndMs != null) part.endMs else null) else part.endMs,
            weight = part.text.visibleSingableGraphemeCount()
        )
    }
    val allocated = allocateInternalTimings(slots, parentStartMs, parentEndMs)
    var changed = false
    val result = parts.mapIndexed { index, part ->
        val range = allocated[index]
        if (range.startMs != part.startMs || range.endMs != part.endMs) {
            changed = true
            part.copy(startMs = range.startMs, endMs = range.endMs)
        } else {
            part
        }
    }
    return if (changed) copy(parts = result) else this
}
