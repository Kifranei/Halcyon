package com.ella.music.data.lyrics.document

/** Expand existing parents only. Background association is not temporal containment. */
internal fun LyricDocument.expandedTimingBounds(): LyricDocument {
    var changed = false
    val expandedLines = lines.map { line ->
        val primary = line.primary?.expandedTimingBounds()
        var bgChanged = false
        val backgrounds = line.backgrounds.map { bg ->
            bg.expandedTimingBounds().also { if (it !== bg) bgChanged = true }
        }
        val newStart = line.startMs.expandStart(listOfNotNull(primary?.startMs))
        val newEnd = line.endMs.expandEnd(listOfNotNull(primary?.endMs))
        if (primary === line.primary && !bgChanged && newStart == line.startMs && newEnd == line.endMs) {
            line
        } else {
            changed = true
            line.copy(
                primary = primary,
                backgrounds = if (bgChanged) backgrounds else line.backgrounds,
                startMs = newStart,
                endMs = newEnd
            )
        }
    }
    return if (changed) copy(lines = expandedLines) else this
}

private fun Vocal.expandedTimingBounds(): Vocal {
    var unitChanged = false
    val expandedUnits = units.map { unit ->
        val newStart = unit.startMs.expandStart(unit.rubies.mapNotNull { it.startMs })
        val newEnd = unit.endMs.expandEnd(unit.rubies.mapNotNull { it.endMs })
        if (newStart == unit.startMs && newEnd == unit.endMs) {
            unit
        } else {
            unitChanged = true
            unit.copy(startMs = newStart, endMs = newEnd)
        }
    }
    val parts = (translations + transliterations).flatMap { it.parts }
    val newStart = startMs.expandStart(expandedUnits.mapNotNull { it.startMs } + parts.mapNotNull { it.startMs })
    val newEnd = endMs.expandEnd(expandedUnits.mapNotNull { it.endMs } + parts.mapNotNull { it.endMs })
    return if (!unitChanged && newStart == startMs && newEnd == endMs) {
        this
    } else {
        copy(
            units = if (unitChanged) expandedUnits else units,
            startMs = newStart,
            endMs = newEnd
        )
    }
}

private fun Long?.expandStart(children: List<Long>): Long? = this?.let { parent -> minOf(parent, children.minOrNull() ?: parent) }
private fun Long?.expandEnd(children: List<Long>): Long? = this?.let { parent -> maxOf(parent, children.maxOrNull() ?: parent) }

/** Full-song containers include every actual vocal, even when a primary has an explicit end. */
internal fun DocumentLine.containerEndMs(): Long? = listOfNotNull(endMs,
    primary?.endMs, primary?.units?.mapNotNull { it.endMs }?.maxOrNull(),
    backgrounds.flatMap { bg -> listOfNotNull(bg.endMs, bg.units.mapNotNull { it.endMs }.maxOrNull()) }.maxOrNull()).maxOrNull()
