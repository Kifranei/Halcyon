package com.ella.music.data.lyrics.display

import com.ella.music.data.model.GroupBackgroundMode
import com.ella.music.data.model.LyricGroup
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.VocalRole

/**
 * Builds [LyricGroup] descriptors referencing indices in [lines] without duplicating lyric text.
 * Opening metadata lines are excluded from vocal groups.
 */
internal fun buildLyricGroups(lines: List<LyricLine>): List<LyricGroup> {
    if (lines.isEmpty()) return emptyList()
    val grouped = linkedMapOf<String, MutableList<Int>>()
    lines.forEachIndexed { index, line ->
        if (line.role == VocalRole.OPENING_METADATA) return@forEachIndexed
        val key = line.groupId.ifBlank { line.id.ifBlank { "idx:$index" } }
        grouped.getOrPut(key) { mutableListOf() }.add(index)
    }
    return grouped.entries.map { (groupId, indices) ->
        val primaryIndex = indices.firstOrNull { !lines[it].isBackground }
        val backgroundIndices = indices.filter { lines[it].isBackground }
        val mode = when {
            primaryIndex == null -> GroupBackgroundMode.STANDALONE_BACKGROUND
            backgroundIndices.isEmpty() -> GroupBackgroundMode.NONE
            backgroundIndices.size == 1 -> GroupBackgroundMode.EXPANDABLE_SINGLE
            else -> GroupBackgroundMode.INDEPENDENT_MULTI
        }
        LyricGroup(
            groupId = groupId,
            primaryIndex = primaryIndex,
            backgroundIndices = backgroundIndices,
            backgroundMode = mode
        )
    }
}

/**
 * Places a lone associated background immediately after its primary vocal so expandable single
 * background groups stay adjacent. Multiple backgrounds and standalone backgrounds keep
 * chronological order.
 */
internal fun List<LyricLine>.withAssociatedBackgroundOrder(): List<LyricLine> {
    if (size < 2) return this
    val groups = filter { it.groupId.isNotBlank() && !it.isOpeningMetadata }.groupBy { it.groupId }
    val attachedByPrimaryId = mutableMapOf<String, LyricLine>()
    val attachedBgIds = mutableSetOf<String>()
    groups.values.forEach { group ->
        val primary = group.singleOrNull { !it.isBackground }
        val background = group.singleOrNull { it.isBackground }
        if (primary != null && background != null && primary.id.isNotBlank() && background.id.isNotBlank()) {
            attachedByPrimaryId[primary.id] = background
            attachedBgIds += background.id
        }
    }
    if (attachedBgIds.isEmpty()) return this
    return buildList(size) {
        for (line in this@withAssociatedBackgroundOrder) {
            if (line.id in attachedBgIds) continue
            add(line)
            attachedByPrimaryId[line.id]?.let { add(it) }
        }
    }
}
