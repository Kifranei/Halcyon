package com.ella.music.data.parser

import com.ella.music.data.model.VocalRole
import com.ella.music.data.model.TimedTextPart
import com.ella.music.data.lyrics.loadAndProjectTtml
import com.ella.music.data.lyrics.loadAndProjectLyrics

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.primaryEndMs
import com.ella.music.ui.player.PreparedPronunciation
import com.ella.music.ui.player.SegmentTiming
import com.ella.music.ui.player.VocalRenderConfig
import com.ella.music.ui.player.prepareVocalForRender
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EllaLyricsParserTest {
    @Test
    fun enhancedLrcKeepsExplicitSpacesAcrossCjkAndLatinTokens() {
        val result = loadAndProjectLyrics(
            """
            [00:12.829]<00:12.829>二<00:13.538>人を<00:14.198>近<00:15.009>付<00:15.306>け<00:15.720>る<00:16.024>よ<00:16.431> Day<00:17.144> by<00:17.857> day<00:18.591>
            """.trimIndent()
        )

        assertEquals("二人を近付けるよ Day by day", result.lyrics.single().text)
        assertEquals(
            listOf("二", "人を", "近", "付", "け", "る", "よ", " Day", " by", " day"),
            result.lyrics.single().parts.map { it.text }
        )
    }

    @Test
    fun nearbyTimedCreditLinesStayIndependentInsteadOfBecomingTranslations() {
        val result = loadAndProjectLyrics(
            """
            [00:00.000]狂风卷奔云飙 - 黄国俊/江得胜
            [00:00.210]词：徐进良
            [00:00.420]曲：郭子
            [00:07.500]狂风卷奔云飙
            """.trimIndent()
        )

        assertEquals(
            listOf("狂风卷奔云飙 - 黄国俊/江得胜", "词：徐进良", "曲：郭子", "狂风卷奔云飙"),
            result.lyrics.map { it.text }
        )
        assertEquals(listOf(null, null, null, null), result.lyrics.map { it.translation })
    }

    @Test
    fun placeholderOnlyTimedLinesAreIgnored() {
        val result = loadAndProjectLyrics(
            """
            [00:00.539]花篝り (篝火) - 滴草由实 (しずくさ ゆみ)
            [00:00.539]//
            [00:04.097]词：滴草由実
            [00:04.097]//
            [00:05.785]曲：大野愛果
            [00:05.785]//
            """.trimIndent()
        )

        assertEquals(
            listOf("花篝り (篝火) - 滴草由实 (しずくさ ゆみ)", "词：滴草由実", "曲：大野愛果"),
            result.lyrics.map { it.text }
        )
        assertEquals(listOf(539L, 4_097L, 5_785L), result.lyrics.map { it.timeMs })
    }

    @Test
    fun translationHeaderAndPlaceholderBlockAreIgnored() {
        val result = loadAndProjectLyrics(
            """
            [04:16.712](I need your love)
            [trans:]
            [00:00.724]//
            [00:07.960]//
            [00:10.204]//
            """.trimIndent()
        )

        assertEquals(listOf("(I need your love)"), result.lyrics.map { it.text })
        assertEquals(listOf(256_712L), result.lyrics.map { it.timeMs })
    }

    @Test
    fun untimedLinesDoNotAttachToPreviousLyricLine() {
        val result = loadAndProjectLyrics(
            """
            [00:01.00]第一句
            [trans:]
            无时间戳翻译
            [00:03.00]第二句
            """.trimIndent()
        )

        assertEquals(listOf("第一句", "第二句"), result.lyrics.map { it.text })
        assertEquals(listOf(null, null), result.lyrics.map { it.translation })
    }

    @Test
    fun synchronizedCreditAndCopyrightLinesArePreserved() {
        val result = loadAndProjectLyrics(
            """
            [00:01.00]QQ音乐享有本翻译作品的著作权
            [00:02.00]作词：Someone
            [00:03.00]正常歌词
            """.trimIndent()
        )

        assertEquals(
            listOf("QQ音乐享有本翻译作品的著作权", "作词：Someone", "正常歌词"),
            result.lyrics.map { it.text }
        )
        assertEquals(listOf(1_000L, 2_000L, 3_000L), result.lyrics.map { it.timeMs })
    }

    @Test
    fun dashSpaceCreditLinesAreNotMergedAsPronunciation() {
        val exactCredit = loadAndProjectLyrics("[00:00.00]- 仓木麻衣 (くらき まい)")
        assertEquals("- 仓木麻衣 (くらき まい)", exactCredit.lyrics.single().text)
        assertEquals(null, exactCredit.lyrics.single().pronunciation)
        assertEquals(null, exactCredit.lyrics.single().translation)

        val merged = loadAndProjectLyrics(
            """
            [00:01.00]仓木麻衣
            [00:01.00]- cang mu ma yi
            """.trimIndent()
        )
        assertEquals(1, merged.lyrics.size)
        assertEquals("仓木麻衣", merged.lyrics.single().text)
        assertEquals(null, merged.lyrics.single().pronunciation)
        assertEquals("- cang mu ma yi", merged.lyrics.single().translation)
    }


    @Test
    fun twoLineTimestampGroupsUseInputOrderAsOriginalThenTranslation() {
        val result = loadAndProjectLyrics(
            """
            [00:00.00]Secret, voice of my heart (秘密，我的心声)
            [00:00.00]- 仓木麻衣 (くらき まい)
            [00:01.00]Next original
            [00:01.00]下一行翻译
            """.trimIndent()
        )

        assertEquals(2, result.lyrics.size)
        assertEquals("Secret, voice of my heart (秘密，我的心声)", result.lyrics[0].text)
        assertEquals("- 仓木麻衣 (くらき まい)", result.lyrics[0].translation)
        assertEquals(null, result.lyrics[0].pronunciation)
        assertEquals("Next original", result.lyrics[1].text)
        assertEquals("下一行翻译", result.lyrics[1].translation)
    }


    @Test
    fun twoLineTimestampGroupsKeepRecognizedPronunciation() {
        val result = loadAndProjectLyrics(
            """
            [00:00.00]倉木麻衣
            [00:00.00]ku ra ki ma i
            [00:01.00]次の行
            [00:01.00]下一行翻译
            """.trimIndent()
        )

        assertEquals(2, result.lyrics.size)
        assertEquals("倉木麻衣", result.lyrics[0].text)
        assertEquals("ku ra ki ma i", result.lyrics[0].pronunciation)
        assertEquals(null, result.lyrics[0].translation)
    }

    @Test
    fun sameTimestampWordLineAndBlankPronunciationAttachTranslation() {
        val result = loadAndProjectLyrics(
            """
            [00:41.373] <00:41.373>wake <00:41.949>me <00:42.502>up <00:43.040>
            [00:41.373]
            [00:41.373]叫醒我
            """.trimIndent()
        )

        assertEquals(1, result.lyrics.size)
        assertEquals("wake me up", result.lyrics.single().text)
        assertEquals("叫醒我", result.lyrics.single().translation)
        assertEquals(listOf("wake ", "me ", "up"), result.lyrics.single().parts.map { it.text })
    }

    @Test
    fun appleMusicTtmlKeepsPhraseLevelFuriganaOnCompoundKanji() {
        val result = loadAndProjectLyrics(
            """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" itunes:timing="Word">
              <head>
                <metadata>
                  <iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal">
                    <transliterations>
                      <transliteration xml:lang="ja">
                        <text for="L14">
                          <span begin="0:58.888" end="0:59.158">あなた</span>
                          <span begin="0:59.293" end="0:59.563">あなた</span>
                          <span begin="0:59.701" end="1:00.404">まこと</span>
                        </text>
                      </transliteration>
                    </transliterations>
                  </iTunesMetadata>
                </metadata>
              </head>
              <body>
                <div>
                  <p begin="0:58.888" end="1:00.913" itunes:key="L14">
                    <span begin="0:58.888" end="0:59.158">貴方</span>
                    <span begin="0:59.158" end="0:59.293">の</span>
                    <span begin="0:59.293" end="0:59.563">貴方</span>
                    <span begin="0:59.563" end="0:59.701">の</span>
                    <span begin="0:59.701" end="1:00.404">誠</span>
                    <span begin="1:00.404" end="1:00.913">は</span>
                  </p>
                </div>
              </body>
            </tt>
            """.trimIndent()
        )

        val line = result.lyrics.single()
        assertEquals(listOf("貴方", "の", "貴方", "の", "誠", "は"), line.parts.map { it.text })
        assertEquals(listOf("あなた", "あなた", "まこと"), line.pronunciationTrack!!.parts.filter { it.text.isNotBlank() }.map { it.text.trim() })
        val prepared = prepareVocalForRender(
            line,
            VocalRenderConfig(showPronunciation = true, alignPronunciation = true)
        )
        assertTrue(prepared.pronunciation is PreparedPronunciation.Inline)
        assertEquals(
            listOf("あなた", "", "あなた", "", "まこと", ""),
            prepared.segments.map { seg -> seg.inlinePronRuns.joinToString("") { it.text } }
        )
    }

    @Test
    fun appleMusicTtmlKeepsPerKanjiFuriganaTimings() {
        val result = loadAndProjectLyrics(
            """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" itunes:timing="Word">
              <head>
                <metadata>
                  <iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal">
                    <transliterations>
                      <transliteration xml:lang="en-Latn">
                        <text for="L8">
                          <span begin="0:18.718" end="0:19.254">かぜ</span>
                          <span begin="0:19.459" end="0:19.775">か</span>
                        </text>
                        <text for="L17">
                          <span begin="0:59.806" end="0:59.907">み</span>
                          <span begin="0:59.907" end="1:00.444">まも</span>
                        </text>
                      </transliteration>
                    </transliterations>
                  </iTunesMetadata>
                </metadata>
              </head>
              <body>
                <div>
                  <p begin="0:17.601" end="0:20.913" itunes:key="L8">
                    <span begin="0:17.601" end="0:18.114">OK!</span>
                    <span begin="0:18.718" end="0:19.254">風</span>
                    <span begin="0:19.254" end="0:19.459">が</span>
                    <span begin="0:19.459" end="0:19.775">変</span>
                    <span begin="0:19.775" end="0:20.179">わっ</span>
                    <span begin="0:20.179" end="0:20.506">て</span>
                    <span begin="0:20.506" end="0:20.913">も</span>
                  </p>
                  <p begin="0:59.292" end="1:03.362" itunes:key="L17">
                    <span begin="0:59.292" end="0:59.493">みん</span>
                    <span begin="0:59.493" end="0:59.595">な</span>
                    <span begin="0:59.595" end="0:59.806">を</span>
                    <span begin="0:59.806" end="0:59.907">見</span>
                    <span begin="0:59.907" end="1:00.444">守</span>
                    <span begin="0:59.907" end="1:00.457">っ</span>
                    <span begin="1:00.457" end="1:03.362">てくれてるよ</span>
                  </p>
                </div>
              </body>
            </tt>
            """.trimIndent()
        )

        val wind = result.lyrics.first { it.text.contains("風") }
        assertEquals(listOf("かぜ", "か"), wind.pronunciationTrack!!.parts.filter { it.text.isNotBlank() }.map { it.text.trim() })
        val watch = result.lyrics.first { it.text.contains("見守") }
        assertEquals(listOf("み", "まも"), watch.pronunciationTrack!!.parts.filter { it.text.isNotBlank() }.map { it.text.trim() })
    }

    @Test
    fun appleMusicTtmlProjectsPhraseRomanizationOntoCharacters() {
        val result = loadAndProjectLyrics(
            """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" itunes:timing="Word">
              <body>
                <div>
                  <p begin="0:01.000" end="0:03.000" itunes:key="L1">
                    <span begin="0:01.000" end="0:03.000">春娇与志明</span>
                  </p>
                </div>
              </body>
              <head>
                <metadata>
                  <iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal">
                    <transliterations>
                      <transliteration xml:lang="zh-Latn-pinyin">
                        <text for="L1">
                          <span begin="0:01.000" end="0:01.350">chūn</span>
                          <span begin="0:01.350" end="0:01.700">jiāo</span>
                          <span begin="0:01.700" end="0:02.050">yǔ</span>
                          <span begin="0:02.050" end="0:02.400">zhì</span>
                          <span begin="0:02.400" end="0:03.000">míng</span>
                        </text>
                      </transliteration>
                    </transliterations>
                  </iTunesMetadata>
                </metadata>
              </head>
            </tt>
            """.trimIndent()
        )

        val line = result.lyrics.single()
        // Decision #2: A single timed span covering a line is treated as a 1-word timed lyric,
        // while the transliteration track still provides five timed syllables.
        assertTrue(line.hasAuthoredBodyTiming)
        assertEquals(1, line.parts.size)
        val pronParts = line.pronunciationTrack!!.parts.filter { it.text.isNotBlank() }
        assertEquals(listOf("chūn", "jiāo", "yǔ", "zhì", "míng"), pronParts.map { it.text.trim() })
        assertEquals(
            listOf(1_000L, 1_350L, 1_700L, 2_050L, 2_400L),
            pronParts.map { it.startMs }
        )
    }

    @Test
    fun appleMusicTtmlKeepsTimedInlineRomanizationInsteadOfFlatteningIt() {
        val result = loadAndProjectLyrics(
            """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body>
                <div>
                  <p begin="0:04.000" end="0:06.000">
                    <span begin="0:04.000" end="0:06.000">春娇与志明</span>
                    <span ttm:role="x-roman">
                      <span begin="0:04.000" end="0:04.400">chūn</span>
                      <span begin="0:04.400" end="0:04.800">jiāo</span>
                      <span begin="0:04.800" end="0:05.200">yǔ</span>
                      <span begin="0:05.200" end="0:05.600">zhì</span>
                      <span begin="0:05.600" end="0:06.000">míng</span>
                    </span>
                  </p>
                </div>
              </body>
            </tt>
            """.trimIndent()
        )

        val line = result.lyrics.single()
        val pronParts = line.pronunciationTrack!!.parts.filter { it.text.isNotBlank() }
        assertEquals(listOf("chūn", "jiāo", "yǔ", "zhì", "míng"), pronParts.map { it.text.trim() })
        assertEquals(listOf(4_000L, 4_400L, 4_800L, 5_200L, 5_600L), pronParts.map { it.startMs })
    }

    @Test
    fun sameTimestampKanaCompanionIsPronunciationNotTranslation() {
        val result = loadAndProjectLyrics(
            """
            [00:12.00]OK! 風が 変わっても
            [00:12.00]かぜか
            [00:12.00]OK! 就算风向改变
            """.trimIndent()
        )

        assertEquals(1, result.lyrics.size)
        assertEquals("OK! 風が 変わっても", result.lyrics.single().text)
        assertEquals("かぜか", result.lyrics.single().pronunciation)
        assertEquals("OK! 就算风向改变", result.lyrics.single().translation)
    }

    @Test
    fun sameTimestampWordLineRomanizationAndTranslationAreMerged() {
        val result = loadAndProjectLyrics(
            """
            [00:21.853] <00:21.853>覚<00:22.261>醒 <00:22.719>READY <00:23.379>OK <00:23.935>
            [00:21.853]ka ku se i READY OK
            [00:21.853]该觉醒了 Ready，ok？
            """.trimIndent()
        )

        assertEquals(1, result.lyrics.size)
        assertEquals("覚醒 READY OK", result.lyrics.single().text)
        assertEquals("ka ku se i READY OK", result.lyrics.single().pronunciation)
        assertEquals("该觉醒了 Ready，ok？", result.lyrics.single().translation)
    }

    @Test
    fun sameTimestampTwoLineRomajiIsKeptAsPronunciation() {
        val result = loadAndProjectLyrics(
            """
            [00:12.000]風が変わっても
            [00:12.000]kaze ga kawattemo
            """.trimIndent()
        )

        assertEquals(1, result.lyrics.size)
        assertEquals("風が変わっても", result.lyrics.single().text)
        assertEquals("kaze ga kawattemo", result.lyrics.single().pronunciation)
        assertEquals(null, result.lyrics.single().translation)
    }

    @Test
    fun dashSpaceCompanionsAreNeverInferredAsPronunciation() {
        val title = "ふたりピノキオ (双人匹诺曹)"
        for (companion in listOf("- harmoe", "- ハルモエ", "- ka ze", "- chūn xiāo")) {
            val pair = loadAndProjectLyrics("[00:00.00]$title\n[00:00.00]  $companion").lyrics.single()
            assertEquals(title, pair.text)
            assertEquals(null, pair.pronunciation)
            assertTrue(pair.pronunciationTrack?.parts.orEmpty().isEmpty())
            assertEquals(companion, pair.translation)

            // Three-line groups used to infer any Latin companion as a reading as well.
            val triple = loadAndProjectLyrics("[00:00.00]風が変わっても\n[00:00.00]$companion\n[00:00.00]就算风向改变").lyrics.single()
            assertEquals(null, triple.pronunciation)
            assertTrue(triple.pronunciationTrack?.parts.orEmpty().isEmpty())
            assertTrue(triple.translation.orEmpty().lineSequence().contains(companion))
        }
    }

    @Test
    fun sameTimestampVietnameseLyricKeepsChineseCompanionAsTranslation() {
        // "Dạ Vũ": the sung Vietnamese row carries the karaoke timings, the Chinese row is the
        // translation. Vietnamese acutes and graves overlap with pinyin tone marks, which used
        // to demote the whole lyric to ruby text above its own translation.
        val result = loadAndProjectLyrics(
            """
            [00:19.425]Khi [00:20.189]màn [00:20.758]đêm [00:21.253]vừa [00:21.764]buông[00:22.495]
            [00:19.425]当夜幕降临[00:22.256]
            """.trimIndent()
        )

        assertEquals(1, result.lyrics.size)
        assertEquals("Khi màn đêm vừa buông", result.lyrics.single().text)
        assertEquals("当夜幕降临", result.lyrics.single().translation)
        assertEquals(null, result.lyrics.single().pronunciation)
    }

    @Test
    fun sameTimestampLatinLyricWithoutReadingShapeStaysPrimary() {
        // No Vietnamese-only letter here, so the script gate passes; the syllable check is what
        // has to reject it, because "nơi"/"vực" do not decompose into pinyin or romaji.
        val result = loadAndProjectLyrics(
            """
            [00:31.776]Noi vuc sau khong ten
            [00:31.776]在无名的深渊里
            """.trimIndent()
        )

        assertEquals(1, result.lyrics.size)
        assertEquals("Noi vuc sau khong ten", result.lyrics.single().text)
        assertEquals("在无名的深渊里", result.lyrics.single().translation)
        assertEquals(null, result.lyrics.single().pronunciation)
    }

    @Test
    fun sameTimestampTonedPinyinStaysPronunciation() {
        val result = loadAndProjectLyrics(
            """
            [00:12.000]春宵雨至明
            [00:12.000]chūn xiāo yǔ zhì míng
            """.trimIndent()
        )

        assertEquals(1, result.lyrics.size)
        assertEquals("春宵雨至明", result.lyrics.single().text)
        assertEquals("chūn xiāo yǔ zhì míng", result.lyrics.single().pronunciation)
        assertEquals(null, result.lyrics.single().translation)
    }

    @Test
    fun sameTimestampTwoLineEnglishTranslationIsNotMisclassifiedAsPronunciation() {
        val result = loadAndProjectLyrics(
            """
            [00:12.000]風が変わっても
            [00:12.000]Even when the wind changes
            """.trimIndent()
        )

        assertEquals(1, result.lyrics.size)
        assertEquals("風が変わっても", result.lyrics.single().text)
        assertEquals(null, result.lyrics.single().pronunciation)
        assertEquals("Even when the wind changes", result.lyrics.single().translation)
    }

    @Test
    fun sameTimestampJapaneseWordLineKeepsChineseAsTranslation() {
        val result = loadAndProjectLyrics(
            """
            [00:00.698]揺[00:01.546]籃[00:02.762]の[00:03.541]う[00:04.652]た[00:05.182]を[00:05.669][00:06.452]カ[00:07.165]ナ[00:07.485]リ[00:07.972]ヤ[00:08.701]が[00:09.501]歌[00:10.604]う[00:11.132]よ[00:11.677]
            [00:00.698]树上的金丝雀 轻唱着摇篮曲[00:12.508]
            """.trimIndent()
        )

        assertEquals(1, result.lyrics.size)
        assertEquals("揺籃のうたをカナリヤが歌うよ", result.lyrics.single().text)
        assertEquals("树上的金丝雀 轻唱着摇篮曲", result.lyrics.single().translation)
        assertEquals("揺", result.lyrics.single().parts.first().text)
    }

    @Test
    fun kugouKrcWordTimingAndTranslationAreParsed() {
        val result = loadAndProjectLyrics(
            """
            [language:eyJjb250ZW50IjpbeyJ0eXBlIjoxLCJseXJpY0NvbnRlbnQiOltbIuS9oOWlveS4lueVjCJdXX1dfQ==]
            [1000,2000]<0,500,0>Hel<500,500,0>lo
            """.trimIndent()
        )

        assertEquals(1, result.lyrics.size)
        assertEquals("Hello", result.lyrics.single().text)
        assertEquals("你好世界", result.lyrics.single().translation)
        assertEquals(listOf("Hel", "lo"), result.lyrics.single().parts.map { it.text })
        assertEquals(listOf(1000L, 1500L), result.lyrics.single().parts.map { it.startMs })
    }

    @Test
    fun ttmlPreservesLatinWordSpacesAndDropsPlaceholders() {
        val result = loadAndProjectLyrics(
            """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body>
                <div>
                  <p begin="00:00.000" end="00:04.000">
                    <span begin="00:00.000" end="00:01.000">That</span>
                    <span begin="00:01.000" end="00:02.000">we</span>
                    <span begin="00:02.000" end="00:03.000">shoot</span>
                    <span begin="00:03.000" end="00:04.000">across</span>
                    <span ttm:role="x-translation">我们划过天际</span>
                  </p>
                  <p begin="00:05.000" end="00:06.000">//</p>
                </div>
              </body>
            </tt>
            """.trimIndent()
        )

        assertEquals(1, result.lyrics.size)
        assertEquals("That we shoot across", result.lyrics.single().text)
        assertEquals("我们划过天际", result.lyrics.single().translation)
        assertEquals(listOf("That", " we", " shoot", " across"), result.lyrics.single().parts.map { it.text })
    }

    @Test
    fun ttmlKeepsSplitLatinSyllablesInsideWordsJoined() {
        val result = loadAndProjectLyrics(
            """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body>
                <div>
                  <p begin="00:03.470" end="00:05.920">
                    <span begin="00:03.470" end="00:03.566">I</span> <span begin="00:03.611" end="00:03.766">know</span> <span begin="00:03.766" end="00:03.912">that</span> <span begin="00:03.939" end="00:04.103">I&apos;m</span> <span begin="00:04.103" end="00:04.241">a</span> <span begin="00:04.241" end="00:04.621">hand</span><span begin="00:04.621" end="00:04.914">ful,</span> <span begin="00:04.945" end="00:05.229">ba</span><span begin="00:05.255" end="00:05.507">by,</span> <span begin="00:05.590" end="00:05.920">uh</span><span ttm:role="x-translation">我知道我是个麻烦精 宝贝 啊</span>
                  </p>
                  <p begin="00:06.097" end="00:08.515">
                    <span begin="00:06.097" end="00:06.201">I</span> <span begin="00:06.249" end="00:06.397">know</span> <span begin="00:06.434" end="00:06.557">I</span> <span begin="00:06.587" end="00:06.740">ne</span><span begin="00:06.740" end="00:06.919">ver</span> <span begin="00:06.919" end="00:07.221">think</span> <span begin="00:07.249" end="00:07.462">be</span><span begin="00:07.462" end="00:07.851">fore</span> <span begin="00:07.878" end="00:08.111">I</span> <span begin="00:08.168" end="00:08.515">jump</span><span ttm:role="x-translation">我知道我不会三思而后行</span>
                  </p>
                </div>
              </body>
            </tt>
            """.trimIndent()
        )

        assertEquals(
            listOf(
                "I know that I'm a handful, baby, uh",
                "I know I never think before I jump"
            ),
            result.lyrics.map { it.text }
        )
        assertEquals(
            listOf(
                "我知道我是个麻烦精 宝贝 啊",
                "我知道我不会三思而后行"
            ),
            result.lyrics.map { it.translation }
        )
    }

    @Test
    fun ttmlPreservesLeadingSpacesEmbeddedInTimedSpans() {
        val result = loadAndProjectLyrics(
            """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body>
                <div>
                  <p begin="00:00.313" end="00:01.968">
                    <span begin="00:00.313" end="00:00.776">Runnin'</span><span begin="00:00.776" end="00:00.976"> through</span><span begin="00:00.976" end="00:01.208"> this</span><span begin="00:01.208" end="00:01.611"> strange</span><span begin="00:01.611" end="00:01.968"> life</span>
                    <span ttm:role="x-translation">在奇怪的生活里奔波</span>
                  </p>
                  <p begin="00:01.979" end="00:03.714">
                    <span begin="00:01.979" end="00:02.429">Chasin'</span><span begin="00:02.429" end="00:02.645"> all</span><span begin="00:02.645" end="00:02.893"> them</span><span begin="00:02.893" end="00:03.328"> green</span><span begin="00:03.328" end="00:03.714"> lights</span>
                    <span ttm:role="x-translation">追逐一个又一个绿灯</span>
                  </p>
                </div>
              </body>
            </tt>
            """.trimIndent()
        )

        assertEquals(
            listOf("Runnin' through this strange life", "Chasin' all them green lights"),
            result.lyrics.map { it.text }
        )
        assertEquals(
            listOf(
                listOf("Runnin'", " through", " this", " strange", " life"),
                listOf("Chasin'", " all", " them", " green", " lights")
            ),
            result.lyrics.map { line -> line.parts.map { it.text } }
        )
    }

    @Test
    fun elrcAgentPrefixesAreHiddenAndKeptAsAlignment() {
        val result = loadAndProjectLyrics(
            """
            [00:01.000]<00:01.000>v1:<00:01.100>Hello <00:01.600>again
            [00:02.000]<00:02.000>v2:<00:02.100>Answer <00:02.600>line
            """.trimIndent()
        )

        assertEquals(listOf("Hello again", "Answer line"), result.lyrics.map { it.text })
        assertEquals(listOf("v1", "v2"), result.lyrics.map { it.agent })
        assertEquals(listOf("Hello ", "again"), result.lyrics.first().parts.map { it.text })
    }

    @Test
    fun elrcStandaloneSpaceTokensBecomeDisplaySpaces() {
        val result = loadAndProjectLyrics(
            """
            [00:04.722]Love[00:05.201] [00:05.201]hits[00:05.838] [00:05.838]hard[00:06.297] [00:06.297]I[00:06.716] [00:06.716]know[00:07.511]
            """.trimIndent()
        )

        assertEquals(1, result.lyrics.size)
        assertEquals("Love hits hard I know", result.lyrics.single().text)
        assertEquals(
            listOf("Love", " ", "hits", " ", "hard", " ", "I", " ", "know"),
            result.lyrics.single().parts.map { it.text }
        )
    }

    @Test
    fun duetPrimaryEndMsPreservesOverlapAcrossAgents() {
        val first = LyricLine(
            timeMs = 1_000L,
            text = "パッと花火が",
            parts = listOf(TimedTextPart(0, 6, "パッと花火が", 1_000L, 2_400L, 1_000L, 2_400L)),
            agent = "v1"
        )
        val second = LyricLine(
            timeMs = 1_800L,
            text = "パッと花火が",
            parts = listOf(TimedTextPart(0, 6, "パッと花火が", 1_800L, 2_800L, 1_800L, 2_800L)),
            agent = "v2"
        )

        assertEquals(2_400L, first.primaryEndMs(nextLine = second))
    }

    @Test
    fun ttmlBackgroundParenthesesAreTrimmedAndTranslationSeparated() {
        val result = loadAndProjectLyrics(
            """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body>
                <div>
                  <p begin="00:01.000" end="00:03.000">
                    <span begin="00:01.000" end="00:02.000">To get respect from</span>
                    <span ttm:role="x-translation">他人的尊重</span>
                    <span ttm:role="x-bg" begin="00:02.000" end="00:03.000">
                      <span begin="00:02.000" end="00:03.000">(Baby</span>
                      <span ttm:role="x-translation">宝贝</span>
                    </span>
                  </p>
                </div>
              </body>
            </tt>
            """.trimIndent()
        )

        assertEquals(2, result.lyrics.size)
        val primary = result.lyrics.single { it.role == VocalRole.PRIMARY }
        val bg = result.lyrics.single { it.role == VocalRole.BACKGROUND }
        assertEquals("To get respect from", primary.text)
        assertEquals("他人的尊重", primary.translation)
        assertEquals("Baby", bg.text)
        assertEquals("宝贝", bg.translation)
        assertEquals(listOf("Baby"), bg.parts.map { it.text })
    }

    @Test
    fun ttmlTranslationPreservesIntentionalCjkSpaces() {
        val result = loadAndProjectLyrics(
            """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body>
                <div>
                  <p begin="00:01.000" end="00:03.000">
                    <span begin="00:01.000" end="00:02.000">We will overcome.</span>
                    <span begin="00:02.000" end="00:03.000"> Your salvation has begun</span>
                    <span ttm:role="x-translation">我们会征服一切 你的救赎才刚刚开始</span>
                  </p>
                </div>
              </body>
            </tt>
            """.trimIndent()
        )

        assertEquals(1, result.lyrics.size)
        assertEquals("我们会征服一切 你的救赎才刚刚开始", result.lyrics.single().translation)
    }

    @Test
    fun lrcUntimedTranslationPreservesIntentionalCjkSpaces() {
        val result = loadAndProjectLyrics(
            """
            [00:01.000]We will overcome. Your salvation has begun
            我们会征服一切 你的救赎才刚刚开始
            """.trimIndent()
        )

        assertEquals(1, result.lyrics.size)
        assertEquals("我们会征服一切 你的救赎才刚刚开始", result.lyrics.single().translation)
    }

    @Test
    fun ellaTtmlFallbackTrimsStandaloneBackgroundParentheses() {
        val result = loadAndProjectLyrics(
            """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body>
                <div>
                  <p begin="00:03.000" end="00:04.000">
                    <span ttm:role="x-bg" begin="00:03.000" end="00:04.000">
                      <span begin="00:03.000" end="00:04.000">(Yeah</span>
                    </span>
                  </p>
                </div>
              </body>
            </tt>
            """.trimIndent()
        )

        requireNotNull(result)
        assertEquals(1, result.lyrics.size)
        assertEquals(VocalRole.BACKGROUND, result.lyrics[0].role)
        assertEquals("Yeah", result.lyrics[0].text)
        assertEquals(listOf("Yeah"), result.lyrics[0].parts.map { it.text })
    }

    @Test
    fun htmlWrappedLrcFileParsesCorrectly() {
        val htmlContent = """
            <html>
            <style>div{min-height:1em;}</style>
            <body>[ti:Kiss Land]<br/>[ar:The Weeknd]<br/>[00:20.58]v1: &lt;00:20.584&gt;When &lt;00:20.822&gt;I &lt;00:21.012&gt;got &lt;00:21.392&gt;on &lt;00:21.645&gt;stage<br/>[00:26.67]v1: &lt;00:26.678&gt;Don&#39;t &lt;00:26.970&gt;worry</body>
            </html>
        """.trimIndent()

        val result = loadAndProjectLyrics(htmlContent)
        assertEquals("Kiss Land", result.title)
        assertEquals("The Weeknd", result.artist)
        assertEquals(2, result.lyrics.size)
        assertEquals("When I got on stage", result.lyrics[0].text)
        assertEquals("Don't worry", result.lyrics[1].text)
        assertEquals(5, result.lyrics[0].parts.filter { it.text.isNotBlank() }.size)
        assertEquals("When", result.lyrics[0].parts[0].text.trim())
    }

    @Test
    fun backgroundLyricsWithSameTimestampArePreserved() {
        val lrc = """
            [01:24.04]v1: <01:24.040>Oh<01:25.051>
            [bg: <01:24.040>Oh, <01:24.787>nothings's <01:25.137>gonna <01:25.342>change <01:25.557>my <01:25.700>love <01:25.819>for <01:25.943>you<01:26.500>]
        """.trimIndent()

        val result = loadAndProjectLyrics(lrc)
        assertEquals(2, result.lyrics.size)
        val line = result.lyrics.single { it.role == VocalRole.PRIMARY }
        val bg = result.lyrics.single { it.role == VocalRole.BACKGROUND }
        assertEquals("Oh", line.text)
        assertEquals("v1", line.agent)
        assertEquals("Oh, nothings's gonna change my love for you", bg.text)
        assertTrue(bg.parts.isNotEmpty())
        assertEquals("Oh,", bg.parts[0].text.trim())
        assertEquals(84040L, bg.timeMs)
        assertEquals(86500L, bg.endMs)
    }

    @Test
    fun delayedBackgroundLyricsAttachToPrimaryLine() {
        val lrc = """
            [01:37.10]v1: <01:37.109>Let <01:37.400>it <01:37.600>out<01:38.610>
            [bg: <01:37.717>Nothings's <01:37.911>gonna <01:38.089>change<01:38.500>]
        """.trimIndent()

        val result = loadAndProjectLyrics(lrc)
        assertEquals(2, result.lyrics.size)
        val line = result.lyrics.single { it.role == VocalRole.PRIMARY }
        val bg = result.lyrics.single { it.role == VocalRole.BACKGROUND }
        assertEquals("Let it out", line.text)
        assertEquals("Nothings's gonna change", bg.text)
        assertEquals(3, bg.parts.filter { it.text.isNotBlank() }.size)
        assertEquals(97717L, bg.timeMs)
    }

    @Test
    fun arabicEnhancedLrcWithDuetParsesCorrectly() {
        val lrc = """
            [00:35.37]v1: <00:35.375>ما <00:35.794>كل <00:36.356>الناس <00:37.130>بتقدر <00:38.255>تنسى <00:39.804>تنسى<00:41.526>
            [01:02.20]v2: <01:02.200>ارجعلي <01:03.024>انا <01:03.397>قلبي <01:04.611>معاك<01:05.499>
        """.trimIndent()

        val result = loadAndProjectLyrics(lrc)
        assertEquals(2, result.lyrics.size)
        assertEquals("v1", result.lyrics[0].agent)
        assertEquals("v2", result.lyrics[1].agent)
        assertEquals("ما كل الناس بتقدر تنسى تنسى", result.lyrics[0].text)
        assertEquals("ارجعلي انا قلبي معاك", result.lyrics[1].text)
        assertTrue(result.lyrics[0].text.isRtlText())
        assertTrue(result.lyrics[1].text.isRtlText())
        assertEquals(6, result.lyrics[0].parts.filter { it.text.isNotBlank() }.size)
        assertEquals("ما", result.lyrics[0].parts[0].text.trim())
    }

    @Test
    fun rtlTextDetectionWorksForVariousScripts() {
        assertTrue("مرحبا بكم".isRtlText())
        assertTrue("שלום עליכם".isRtlText())
        assertTrue("  123: [v1] مرحبا".isRtlText())
        assertFalse("Hello World".isRtlText())
        assertFalse("你好世界".isRtlText())
        assertFalse("こんにちは".isRtlText())
        assertFalse("안녕하세요".isRtlText())
        assertFalse("123456".isRtlText())
        assertFalse("".isRtlText())
    }

    @Test
    fun ttmlHyphenatedSyllablesKeepTheirOriginalJoin() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body>
                <div>
                  <p begin="00:03:30.820" end="00:03:34.900" ttm:agent="v2">
                    <span begin="00:03:30.820" end="00:03:32.480">When </span>
                    <span begin="00:03:32.480" end="00:03:32.740">I </span>
                    <span begin="00:03:32.740" end="00:03:33.200">see </span>
                    <span begin="00:03:33.200" end="00:03:33.720">you </span>
                    <span begin="00:03:33.720" end="00:03:34.900">again</span>
                    <span ttm:role="x-bg" begin="00:03:33.720" end="00:03:34.900">
                      <span begin="00:03:33.720" end="00:03:34.000">(Uh-</span>
                      <span begin="00:03:34.000" end="00:03:34.900">huh)</span>
                    </span>
                  </p>
                </div>
              </body>
            </tt>
        """.trimIndent()
        val result = loadAndProjectTtml(ttml)!!
        val line = result.lyrics.single { it.role == VocalRole.PRIMARY }
        val bg = result.lyrics.single { it.role == VocalRole.BACKGROUND }
        assertEquals("When I see you again", line.text)
        assertEquals("Uh-huh", bg.text)
        assertEquals(listOf("Uh-", "huh"), bg.parts.map { it.text })
    }

    @Test
    fun lineTimedLyricsWithStartAndEndTimesStayLineTimedUntilFauxTimingIsEnabled() {
        val lrcWithTrailingEnd = loadAndProjectLyrics(
            """
            [00:12.34]树上的金丝雀 轻唱着摇篮曲[00:15.67]
            [00:16.00]Even when the wind changes[00:19.50]
            """.trimIndent()
        ).lyrics
        assertEquals(2, lrcWithTrailingEnd.size)
        assertTrue(lrcWithTrailingEnd.all { !it.hasAuthoredBodyTiming })
        assertEquals(listOf(12_340L, 16_000L), lrcWithTrailingEnd.map { it.timeMs })
        assertEquals(listOf(15_670L, 19_500L), lrcWithTrailingEnd.map { it.endMs })

        // Decision #2: a single timed span covering a line is treated as a 1-word timed lyric,
        // whereas plain line-timed LRC without inline word tags stays line-timed.
        val elrcSingleSpanLines = loadAndProjectLyrics(
            """
            [00:01.00]<00:01.00>春宵雨至明<00:03.50>
            [00:04.00]<00:04.00>Hello world<00:06.00>
            [00:07.00]Even when the wind changes<00:10.50>
            """.trimIndent()
        ).lyrics
        assertTrue(elrcSingleSpanLines.all { it.hasAuthoredBodyTiming && it.parts.size == 1 })
        assertEquals(listOf(3_500L, 6_000L, 10_500L), elrcSingleSpanLines.map { it.endMs })

        val singleSpanYrc = loadAndProjectLyrics(
            """
            [12000,3000](12000,3000,0)路过人间 也才几十年
            [15500,2500]却为了爱 勇于蹉跎岁月
            """.trimIndent()
        ).lyrics
        assertEquals(2, singleSpanYrc.size)
        assertTrue(singleSpanYrc[0].hasAuthoredBodyTiming && singleSpanYrc[0].parts.size == 1)
        assertFalse(singleSpanYrc[1].hasAuthoredBodyTiming)
        assertEquals(listOf(15_000L, 18_000L), singleSpanYrc.map { it.endMs })

        val fauxPrepared = lrcWithTrailingEnd.map {
            prepareVocalForRender(it, VocalRenderConfig(fauxWordTimingEnabled = true))
        }
        assertTrue(fauxPrepared.all { it.segments.size > 1 && it.isBodyKaraoke })
        val lastTiming = fauxPrepared.first().segments.last().timing as SegmentTiming.Timed
        assertEquals(15_670L, lastTiming.endMs)
    }

    @Test
    fun downloadsFolderActualFilesParseCorrectly() {
        val htmlFile = java.io.File("C:/Users/Croilan/Downloads/Kiss.Land.Lyrics.html")
        if (htmlFile.exists()) {
            val result = loadAndProjectLyrics(htmlFile.readText())
            assertTrue("Expected parsed lyrics from Kiss.Land.Lyrics.html", result.lyrics.isNotEmpty())
            assertTrue("Expected background vocals parsed", result.lyrics.any { it.role == VocalRole.BACKGROUND })
        }
    }
}
