package com.ella.music.data.lyrics.document

/** Expand existing parents only. Background association is not temporal containment. */
internal fun LyricDocument.expandedTimingBounds(): LyricDocument = copy(lines = lines.map { line ->
    val primary = line.primary?.expandedTimingBounds()
    val backgrounds = line.backgrounds.map { it.expandedTimingBounds() }
    line.copy(
        primary = primary,
        backgrounds = backgrounds,
        startMs = line.startMs.expandStart(listOfNotNull(primary?.startMs)),
        endMs = line.endMs.expandEnd(listOfNotNull(primary?.endMs))
    )
})

private fun Vocal.expandedTimingBounds(): Vocal {
    val expandedUnits = units.map { unit ->
        unit.copy(startMs = unit.startMs.expandStart(unit.rubies.mapNotNull { it.startMs }),
            endMs = unit.endMs.expandEnd(unit.rubies.mapNotNull { it.endMs }))
    }
    val parts = (translations + transliterations).flatMap { it.parts }
    return copy(units = expandedUnits,
        startMs = startMs.expandStart(expandedUnits.mapNotNull { it.startMs } + parts.mapNotNull { it.startMs }),
        endMs = endMs.expandEnd(expandedUnits.mapNotNull { it.endMs } + parts.mapNotNull { it.endMs }))
}

private fun Long?.expandStart(children: List<Long>): Long? = this?.let { parent -> minOf(parent, children.minOrNull() ?: parent) }
private fun Long?.expandEnd(children: List<Long>): Long? = this?.let { parent -> maxOf(parent, children.maxOrNull() ?: parent) }

/** Full-song containers include every actual vocal, even when a primary has an explicit end. */
internal fun DocumentLine.containerEndMs(): Long? = listOfNotNull(endMs,
    primary?.endMs, primary?.units?.mapNotNull { it.endMs }?.maxOrNull(),
    backgrounds.flatMap { bg -> listOfNotNull(bg.endMs, bg.units.mapNotNull { it.endMs }.maxOrNull()) }.maxOrNull()).maxOrNull()
