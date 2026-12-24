package com.ella.music.ui.player

import com.ella.music.data.lyrics.LyricDocumentLoader
import com.ella.music.data.lyrics.display.preparePlaybackLyrics
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricRubyPart
import com.ella.music.data.model.TimedTextPart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OverwideWrapLayoutTest {

    private val fixedMeasurer = object : LyricTextMeasurer {
        override fun measureRun(text: String, style: MeasuredTextStyle): MeasuredRun =
            MeasuredRun(
                widthPx = text.length * style.fontSizeSp,
                heightPx = style.lineHeightSp,
                baselinePx = style.fontSizeSp,
                isRtl = false
            )
    }

    private fun loadTtml(xml: String) =
        requireNotNull(LyricDocumentLoader.load(xml, LyricSource.InMemory)) {
            "Expected TTML to load"
        }

    @Test
    fun overwideChineseSpanWrapsWithoutOrphaningTrailingPeriod() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xml:lang="zh"><body><div>
            <p begin="1s" end="9s"><span begin="1s" end="8s">一二三四五六七八九十甲乙丙丁戊己庚辛壬癸终点</span><span begin="8s" end="9s">。</span></p>
            </div></body></tt>
        """.trimIndent()
        val line = preparePlaybackLyrics(loadTtml(ttml)).lines.single()
        val style = LyricRenderStyle(primarySizeSp = 10f, fontScale = 1f)
        val maxWidth = 120f // fits 12 CJK chars
        val prepared = prepareVocalForRender(line, VocalRenderConfig())
        val plan = LyricLayoutEngine.layoutVocal(prepared, maxWidthPx = maxWidth, style = style, measurer = fixedMeasurer)

        assertEquals(2, plan.rows.size)
        assertTrue("All rows must fit maxWidth=$maxWidth, got ${plan.rows.map { it.widthPx }}", plan.rows.all { it.widthPx <= maxWidth })
        assertEquals(line.text, plan.blocks.joinToString("") { it.text })
        // Period stays with second row, not orphaned on a 3rd row.
        val lastRowBlocks = plan.blocks.filter { it.rowIndex == plan.rows.lastIndex }
        assertTrue(lastRowBlocks.any { it.text == "。" })
        assertTrue(lastRowBlocks.any { it.text.contains("终点") })
        // Tapping the wrapped second row of the Chinese span still seeks to source word start (1000ms).
        val secondRowSpanTarget = plan.wordTargets.first { it.rowIndex == 1 && it.partIndex == 0 }
        assertEquals(1_000L, secondRowSpanTarget.startMs)
    }

    @Test
    fun overwideEnglishPhraseWrapsAtSpacesWithoutCuttingWords() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xml:lang="en"><body><div>
            <p begin="26s" end="35s"><span begin="26s" end="34s">one two three four five six seven eight nine ten eleven twelve</span><span begin="34s" end="35s">!</span></p>
            </div></body></tt>
        """.trimIndent()
        val line = preparePlaybackLyrics(loadTtml(ttml)).lines.single()
        val style = LyricRenderStyle(primarySizeSp = 10f, fontScale = 1f)
        val maxWidth = 220f // fits 22 ASCII chars
        val prepared = prepareVocalForRender(line, VocalRenderConfig())
        val plan = LyricLayoutEngine.layoutVocal(prepared, maxWidthPx = maxWidth, style = style, measurer = fixedMeasurer)

        assertTrue("Expected >= 3 rows, got ${plan.rows.size}", plan.rows.size >= 3)
        assertTrue("All rows must fit maxWidth=$maxWidth, got ${plan.rows.map { it.widthPx }}", plan.rows.all { it.widthPx <= maxWidth })
        assertEquals(line.text, plan.blocks.joinToString("") { it.text })
        // Every wrapped chunk of part 0 begins and ends at whole words (no mid-word cut).
        val phraseBlocks = plan.blocks.filter { it.partIndex == 0 }
        val knownWords = setOf("one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve")
        phraseBlocks.forEach { block ->
            val wordsInBlock = block.text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            assertTrue("Found cut word in '${block.text}'", wordsInBlock.all { it in knownWords })
        }
        // All phrase chunks seek back to 26000ms.
        assertTrue(plan.wordTargets.filter { it.partIndex == 0 }.all { it.startMs == 26_000L })
    }

    @Test
    fun trailingExclamationDoesNotOrphanWhenOverwidePhraseEndsNearLimit() {
        val text = "one two three four five six seven eight nine ten eleven twelve"
        val line = LyricLine(
            timeMs = 26_000L,
            endMs = 35_000L,
            text = "$text!",
            parts = listOf(
                TimedTextPart(0, text.length, text, 26_000L, 34_000L, 26_000L, 34_000L),
                TimedTextPart(text.length, text.length + 1, "!", 34_000L, 35_000L, 34_000L, 35_000L)
            )
        )
        // "nine ten eleven twelve" is 22 chars = 220px (exact limit), so reserving "!" (10px)
        // pulls "twelve" onto the final row together with "!".
        val plan = LyricLayoutEngine.layoutVocal(
            prepareVocalForRender(line, VocalRenderConfig()), maxWidthPx = 220f,
            style = LyricRenderStyle(primarySizeSp = 10f, fontScale = 1f),
            measurer = fixedMeasurer
        )
        val lastRowText = plan.blocks.filter { it.rowIndex == plan.rows.lastIndex }.joinToString("") { it.text }
        assertTrue("Expected '!' to stay attached to 'twelve', got '$lastRowText'", lastRowText.contains("twelve!"))
    }

    @Test
    fun sevenCharSevenRubySplitsProportionallyAndLateFifthSyllableWaits() {
        val text = "春风又绿江南岸"
        val rubies = listOf(
            LyricRubyPart("1", 1_000L, 1_500L),
            LyricRubyPart("2", 1_500L, 2_000L),
            LyricRubyPart("3", 2_000L, 2_500L),
            LyricRubyPart("4", 2_500L, 3_000L),
            LyricRubyPart("5", 6_500L, 7_000L), // late start!
            LyricRubyPart("6", 7_000L, 7_500L),
            LyricRubyPart("7", 7_500L, 8_000L)
        )
        val line = LyricLine(
            timeMs = 1_000L,
            endMs = 8_000L,
            text = text,
            parts = listOf(
                TimedTextPart(0, text.length, text, sourceStartMs = 1_000L, sourceEndMs = 8_000L, startMs = 1_000L, endMs = 8_000L, ruby = rubies)
            )
        )
        val style = LyricRenderStyle(primarySizeSp = 10f, fontScale = 1f, showRuby = true)
        val prepared = prepareVocalForRender(line, VocalRenderConfig(showRuby = true))
        val plan = LyricLayoutEngine.layoutVocal(prepared, maxWidthPx = 40f, style = style, measurer = fixedMeasurer)

        assertEquals(2, plan.rows.size)
        assertTrue(plan.rows.all { it.widthPx <= 40f })
        assertEquals(text, plan.blocks.joinToString("") { it.text })
        assertEquals(listOf("1", "2", "3", "4", "5", "6", "7"), plan.blocks.flatMap { it.rubyRuns }.map { it.text })
        assertTrue(plan.blocks[0].rubyRuns.isNotEmpty() && plan.blocks[1].rubyRuns.isNotEmpty())

        // Body chunks cover [1000, 8000] contiguously without gaps or overlap.
        assertEquals(1_000L, plan.blocks[0].startMs)
        assertEquals(plan.blocks[0].endMs, plan.blocks[1].startMs)
        assertTrue(plan.blocks[0].endMs!! in 1_001L..7_999L)
        assertEquals(8_000L, plan.blocks[1].endMs)

        // Second row click still jumps to source word start (1000ms).
        assertEquals(1_000L, plan.wordTargets.first { it.rowIndex == 1 }.startMs)

        // Late 5th Ruby syllable keeps its authored 6500..7000ms window in sweep plan.
        val sweep = LyricLayoutEngine.buildSweepPlan(plan)
        val fifthSeg = sweep.ruby!!.segments.first { seg ->
            plan.blocks[seg.blockIndex].rubyRuns[seg.runIndex].text == "5"
        }
        assertEquals(6_500.0, fifthSeg.fromMs, 0.1)
        assertEquals(7_000.0, fifthSeg.untilMs, 0.1)
        assertEquals(0f, fifthSeg.fraction(5_500L), 0.001f)
        assertEquals(0.5f, fifthSeg.fraction(6_750L), 0.001f)
    }

    @Test
    fun wrappedRubyDistributionPreservesAllSyllablesWithoutDropsOrDuplicates() {
        val text = "春风又绿江南岸"
        val rubies = (1..6).map { LyricRubyPart("$it", it * 1_000L, (it + 1) * 1_000L) }
        val line = LyricLine(
            timeMs = 1_000L,
            endMs = 7_000L,
            text = text,
            parts = listOf(TimedTextPart(0, text.length, text, 1_000L, 7_000L, 1_000L, 7_000L, rubies))
        )
        val style = LyricRenderStyle(primarySizeSp = 10f, fontScale = 1f, showRuby = true)
        val plan = LyricLayoutEngine.layoutVocal(prepareVocalForRender(line, VocalRenderConfig(showRuby = true)), maxWidthPx = 40f, style = style, measurer = fixedMeasurer)

        assertEquals(2, plan.rows.size)
        assertTrue(plan.rows.all { it.widthPx <= 40f })
        assertEquals(text, plan.blocks.joinToString("") { it.text })
        assertEquals(listOf("1", "2", "3", "4", "5", "6"), plan.blocks.flatMap { it.rubyRuns }.map { it.text })
        assertTrue(plan.blocks[0].rubyRuns.isNotEmpty() && plan.blocks[1].rubyRuns.isNotEmpty())
    }

    @Test
    fun wrapsWhenOnlyRubyExceedsWidth() {
        val text = "明日"
        val rubies = (1..4).map { LyricRubyPart("あした", it * 1_000L, (it + 1) * 1_000L) }
        val line = LyricLine(
            timeMs = 1_000L,
            endMs = 5_000L,
            text = text,
            parts = listOf(TimedTextPart(0, text.length, text, 1_000L, 5_000L, 1_000L, 5_000L, rubies))
        )
        // Body is 2 * 10 = 20px (fits easily in 80px), while Ruby is 4 * 3 * 8.5 = 102px (> 80px).
        val style = LyricRenderStyle(primarySizeSp = 10f, fontScale = 1f, rubyScale = 0.85f, showRuby = true)
        val plan = LyricLayoutEngine.layoutVocal(prepareVocalForRender(line, VocalRenderConfig(showRuby = true)), maxWidthPx = 80f, style = style, measurer = fixedMeasurer)

        assertEquals(2, plan.rows.size)
        assertTrue("Expected every row <= 80px, got ${plan.rows.map { it.widthPx }}", plan.rows.all { it.widthPx <= 80f })
        assertEquals("明", plan.blocks[0].text)
        assertEquals("日", plan.blocks[1].text)
        assertEquals(2, plan.blocks[0].rubyRuns.size)
        assertEquals(2, plan.blocks[1].rubyRuns.size)
    }

    @Test
    fun changingFontSizeReflowsRowsAndSingleLineNeverSplits() {
        val text = "一二三四五六七八九十"
        val line = LyricLine(
            timeMs = 1_000L,
            endMs = 5_000L,
            text = text,
            parts = listOf(TimedTextPart(0, text.length, text, 1_000L, 5_000L, 1_000L, 5_000L))
        )
        val prepared = prepareVocalForRender(line, VocalRenderConfig())
        val small = LyricLayoutEngine.layoutVocal(
            prepared, maxWidthPx = 100f,
            style = LyricRenderStyle(primarySizeSp = 10f, fontScale = 1f),
            measurer = fixedMeasurer
        )
        val large = LyricLayoutEngine.layoutVocal(
            prepared, maxWidthPx = 100f,
            style = LyricRenderStyle(primarySizeSp = 20f, fontScale = 1f),
            measurer = fixedMeasurer
        )
        val single = LyricLayoutEngine.layoutVocal(
            prepared, maxWidthPx = 100f,
            style = LyricRenderStyle(primarySizeSp = 20f, fontScale = 1f),
            measurer = fixedMeasurer,
            singleLine = true
        )
        assertEquals(1, small.rows.size)
        assertEquals(2, large.rows.size)
        assertEquals(1, single.rows.size)
        assertEquals(1, single.blocks.size)
    }

    @Test
    fun normalWordThatFitsOnNextRowMovesWholeWithoutSplitting() {
        val line = LyricLine(
            timeMs = 1_000L,
            endMs = 5_000L,
            text = "你好 美好世界",
            parts = listOf(
                TimedTextPart(0, 3, "你好 ", 1_000L, 2_000L, 1_000L, 2_000L),
                TimedTextPart(3, 7, "美好世界", 2_000L, 5_000L, 2_000L, 5_000L)
            )
        )
        val plan = LyricLayoutEngine.layoutVocal(
            prepareVocalForRender(line, VocalRenderConfig()), maxWidthPx = 50f, // fits 5 chars: "你好 " (3) + "美好世界" (4) > 5, but "美好世界" (4) fits whole on row 2
            style = LyricRenderStyle(primarySizeSp = 10f, fontScale = 1f),
            measurer = fixedMeasurer
        )
        assertEquals(2, plan.rows.size)
        assertEquals(2, plan.blocks.size)
        assertEquals("你好 ", plan.blocks[0].text)
        assertEquals("美好世界", plan.blocks[1].text)
        assertEquals(0, plan.blocks[0].rowIndex)
        assertEquals(1, plan.blocks[1].rowIndex)
    }
}
