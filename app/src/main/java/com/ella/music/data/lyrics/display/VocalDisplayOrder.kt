package com.ella.music.data.lyrics.display

import com.ella.music.data.model.LyricLine

/** A lone associated background occupies a measured row immediately after its primary.
 * Multiple backgrounds and backgrounds without a reliable primary keep chronological slots.
 */
internal fun List<LyricLine>.withAssociatedBackgroundOrder(): List<LyricLine> {
    val groups = filter { it.origin != null }.groupBy { it.origin!!.groupId }
    val attached = groups.values.mapNotNull { group ->
        val primary = group.singleOrNull { it.origin?.background == false }
        val background = group.singleOrNull { it.origin?.background == true }
        if (primary != null && background != null) primary.origin!!.id to background else null
    }.toMap()
    val attachedIds = attached.values.map { it.origin!!.id }.toSet()
    return buildList {
        for (line in this@withAssociatedBackgroundOrder) {
            if (line.origin?.id in attachedIds) continue
            add(line)
            attached[line.origin?.id]?.let { add(it) }
        }
    }
}
