package com.ella.music.ui.player

import java.text.Bidi

internal data class ParagraphBidiInfo(
    val paragraphIsRtl: Boolean,
    val baseLevel: Int,
    val levels: IntArray,
    val requiresBidiReordering: Boolean
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParagraphBidiInfo) return false
        return paragraphIsRtl == other.paragraphIsRtl &&
            baseLevel == other.baseLevel &&
            requiresBidiReordering == other.requiresBidiReordering &&
            levels.contentEquals(other.levels)
    }

    override fun hashCode(): Int {
        var result = paragraphIsRtl.hashCode()
        result = 31 * result + baseLevel
        result = 31 * result + levels.contentHashCode()
        result = 31 * result + requiresBidiReordering.hashCode()
        return result
    }
}

internal fun resolveParagraphIsRtl(text: String, fallbackRtl: Boolean = false): Boolean {
    if (text.isEmpty()) return fallbackRtl
    val flags = if (fallbackRtl) Bidi.DIRECTION_DEFAULT_RIGHT_TO_LEFT else Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT
    return !Bidi(text, flags).baseIsLeftToRight()
}

internal fun analyzeParagraphBidi(text: String, fallbackRtl: Boolean = false): ParagraphBidiInfo {
    if (text.isEmpty()) {
        return ParagraphBidiInfo(
            paragraphIsRtl = fallbackRtl,
            baseLevel = if (fallbackRtl) 1 else 0,
            levels = IntArray(0),
            requiresBidiReordering = false
        )
    }
    val flags = if (fallbackRtl) Bidi.DIRECTION_DEFAULT_RIGHT_TO_LEFT else Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT
    val bidi = Bidi(text, flags)
    val baseLevel = bidi.baseLevel
    val paragraphIsRtl = !bidi.baseIsLeftToRight()
    val levels = IntArray(text.length) { i -> bidi.getLevelAt(i) }
    val requiresBidiReordering = paragraphIsRtl || levels.any { it > 0 }
    return ParagraphBidiInfo(
        paragraphIsRtl = paragraphIsRtl,
        baseLevel = baseLevel,
        levels = levels,
        requiresBidiReordering = requiresBidiReordering
    )
}

internal fun reorderVisualIndicesL2(levels: IntArray): IntArray {
    val indices = IntArray(levels.size) { it }
    if (levels.size <= 1) return indices

    var maxLevel = 0
    var minOddLevel = Int.MAX_VALUE
    for (level in levels) {
        if (level > maxLevel) maxLevel = level
        if ((level and 1) == 1 && level < minOddLevel) {
            minOddLevel = level
        }
    }
    if (minOddLevel == Int.MAX_VALUE) return indices

    for (level in maxLevel downTo minOddLevel) {
        var i = 0
        while (i < indices.size) {
            if (levels[indices[i]] >= level) {
                var j = i + 1
                while (j < indices.size && levels[indices[j]] >= level) {
                    j++
                }
                reverseIntSlice(indices, i, j - 1)
                i = j
            } else {
                i++
            }
        }
    }
    return indices
}

private fun reverseIntSlice(array: IntArray, startInclusive: Int, endInclusive: Int) {
    var left = startInclusive
    var right = endInclusive
    while (left < right) {
        val tmp = array[left]
        array[left] = array[right]
        array[right] = tmp
        left++
        right--
    }
}
