package com.ella.music.data.parser

/**
 * Pure text-level lyric line filters shared by readers, document playability checks,
 * display projection, and playback blacklist filtering.
 */
object LyricTextFilters {

    private val lrcTimePattern = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")

    private val creditPrefixPattern = Regex(
        "^(作词|作詞|作曲|编曲|編曲|原唱|翻唱|制作|製作|演唱|录音|錄音|混音|监制|監製|企划|企劃|出品|填词|填詞|歌手|歌|曲|词|詞|Lyrics|Music|Arrangement|Compose[rd]?|Vocal|Mix|Produce[rd]?)[：:]",
        RegexOption.IGNORE_CASE
    )

    fun isPlaceholderOnlyLine(line: String): Boolean =
        lrcTimePattern.replace(line.cleanLyricText(), "")
            .replace(Regex("""\s+"""), "")
            .let { it == "//" || it == "／／" }

    fun isIgnorableRawLyricLine(line: String): Boolean {
        val trimmed = line.trim()
        if (trimmed.isBlank()) return true
        if (lrcGenericMetaPattern.matches(trimmed)) return true
        val withoutTimes = lrcTimePattern.replace(trimmed, "").trim()
        if (isPlaceholderOnlyLine(trimmed)) return true
        return withoutTimes != trimmed && (
            withoutTimes.isBlank() ||
                isPlaceholderOnlyLine(withoutTimes)
            )
    }

    fun isHeaderTagLine(line: String): Boolean {
        val trimmed = line.trim()
        val withoutTimes = lrcTimePattern.replace(trimmed, "").trim()
        val content = withoutTimes.takeIf { it.isNotBlank() } ?: trimmed
        return content.startsWith("[kana:", ignoreCase = true) ||
            content.startsWith("[trans:", ignoreCase = true) ||
            content.startsWith("[roma:", ignoreCase = true)
    }

    fun isLyricExtraInfoLine(line: String): Boolean =
        creditPrefixPattern.containsMatchIn(
            lrcTimePattern.replace(line.trim(), "").trim()
        )
}
