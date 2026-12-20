package com.ella.music.ui.player

/** Shared row breaks for measured words, readings, static text and hit targets. */
internal data class LayoutPlan(val rows: List<IntRange>, val widths: List<Int>, val baselines: List<Int> = emptyList())

/** Keep shaped words together, expose CJK breaks, and never split a grapheme cluster. */
internal fun staticLyricLayoutUnits(text: String): List<String> {
    val units = mutableListOf<String>()
    val pending = StringBuilder()
    fun flush() {
        if (pending.isNotEmpty()) {
            units += pending.toString()
            pending.clear()
        }
    }
    Regex("\\X").findAll(text).forEach { match ->
        val cluster = match.value
        val script = Character.UnicodeScript.of(cluster.codePointAt(0))
        val cjk = script in setOf(Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA,
            Character.UnicodeScript.KATAKANA, Character.UnicodeScript.HANGUL)
        when {
            cluster.all { it.isWhitespace() } -> {
                if (pending.isNotEmpty()) pending.append(cluster)
                else if (units.isNotEmpty()) units[units.lastIndex] += cluster
                else pending.append(cluster)
                if ('\n' in cluster) flush()
            }
            cjk -> { flush(); units += cluster }
            else -> {
                if (pending.lastOrNull()?.isWhitespace() == true) flush()
                pending.append(cluster)
            }
        }
    }
    flush()
    return units
}

internal fun balancedLyricRows(
    widths: IntArray,
    breakBefore: BooleanArray,
    availableWidth: Int,
    texts: List<String> = emptyList()
): List<IntRange> {
    if (widths.isEmpty()) return emptyList()
    val n = widths.size
    val limit = availableWidth.coerceAtLeast(1)
    val prefix = LongArray(n + 1)
    widths.forEachIndexed { i, width -> prefix[i + 1] = prefix[i] + width.coerceAtLeast(0) }
    val forced = BooleanArray(n + 1) { i -> i in 1 until n &&
        (texts.getOrNull(i - 1)?.endsWith('\n') == true || texts.getOrNull(i)?.startsWith('\n') == true) }
    val allowed = BooleanArray(n + 1) { i -> i == 0 || i == n || forced[i] || breakBefore.getOrNull(i) != false }
    // An over-wide indivisible run may break at its measured subunits.
    var run = 0
    for (i in 1..n) if (allowed[i]) {
        if (prefix[i] - prefix[run] > limit) for (j in run + 1 until i) allowed[j] = true
        run = i
    }
    if (allowed.count { it } > 122) return greedyBalancedTail(widths, allowed, forced, limit)
    val counts = IntArray(n + 1) { Int.MAX_VALUE / 2 }
    val lonely = IntArray(n + 1) { Int.MAX_VALUE / 2 }
    val costs = DoubleArray(n + 1) { Double.POSITIVE_INFINITY }
    val previous = IntArray(n + 1) { -1 }
    counts[0] = 0; lonely[0] = 0; costs[0] = 0.0
    for (end in 1..n) {
        if (!allowed[end]) continue
        for (start in end - 1 downTo 0) {
            val width = prefix[end] - prefix[start]
            if (width > limit && start < end - 1) break
            if (start < end - 1 && forced[start + 1]) break
            if (!allowed[start] || previous[start] < 0 && start != 0) continue
            val singleCharacter = if (texts.size == n) texts.subList(start,end).joinToString("").trim().codePointCount(0,
                texts.subList(start,end).joinToString("").trim().length) == 1 else false
            val orphan = if (end == n && start > 0 && (singleCharacter || width * 4 < limit)) 1 else 0
            val c = counts[start] + 1
            val l = lonely[start] + orphan
            val score = costs[start] + (limit - width).toDouble().let { it * it }
            if (c < counts[end] || c == counts[end] && (l < lonely[end] || l == lonely[end] && score < costs[end])) {
                counts[end] = c; lonely[end] = l; costs[end] = score; previous[end] = start
            }
        }
    }
    if (previous[n] < 0) return greedyBalancedTail(widths, allowed, forced, limit)
    val rows = mutableListOf<IntRange>()
    var end = n
    while (end > 0) { val start = previous[end]; rows += start until end; end = start }
    return rows.asReversed()
}

private fun greedyBalancedTail(widths: IntArray, allowed: BooleanArray, forced: BooleanArray, limit: Int): List<IntRange> {
    val rows = mutableListOf<IntRange>()
    var start = 0
    while (start < widths.size) {
        var end = start
        var width = 0L
        var candidate = start + 1
        while (end < widths.size && (end == start || width + widths[end] <= limit) && (end == start || !forced[end])) {
            width += widths[end++]
            if (allowed[end]) candidate = end
        }
        rows += start until candidate
        start = candidate
    }
    if (rows.size >= 2) {
        val a = rows[rows.lastIndex - 1].first
        val b = rows.last().last + 1
        if ((a + 1 until b).none { forced[it] }) {
            val total = (a until b).sumOf { widths[it].toLong() }
            var left = 0L
            var best = Long.MAX_VALUE
            var cut = rows.last().first
            for (i in a + 1 until b) {
                left += widths[i - 1]
                val right = total - left
                if (allowed[i] && left <= limit && right <= limit && kotlin.math.abs(left - right) < best) {
                    best = kotlin.math.abs(left - right); cut = i
                }
            }
            rows[rows.lastIndex - 1] = a until cut
            rows[rows.lastIndex] = cut until b
        }
    }
    return rows
}
