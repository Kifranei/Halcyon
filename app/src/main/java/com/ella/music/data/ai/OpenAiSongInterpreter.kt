package com.ella.music.data.ai

import android.content.Context
import com.ella.music.data.AppNetworkLoggingInterceptor
import com.ella.music.data.lyrics.document.LyricAgent
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.Vocal
import com.ella.music.data.model.AudioInfo
import com.ella.music.data.model.Song
import com.ella.music.data.model.SongTagInfo
import com.ella.music.data.parser.cleanLyricSecondaryText
import com.ella.music.data.parser.cleanLyricText
import com.ella.music.data.requireHttpsRequests
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class OpenAiSongInterpretationConfig(
    val apiKey: String,
    val baseUrl: String,
    val model: String,
    val protocol: AiApiProtocol = AiApiProtocol.Compatible
)

internal data class OpenAiSongInterpretationInput(
    val song: Song,
    val tagInfo: SongTagInfo,
    val audioInfo: AudioInfo?,
    val audioInfoText: String,
    val lyricDocument: LyricDocument? = null
)

internal class OpenAiSongInterpreter(
    private val context: Context,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .requireHttpsRequests()
        .addInterceptor(AppNetworkLoggingInterceptor("OpenAISongInterpretation"))
        .build()
) {
    suspend fun interpret(
        config: OpenAiSongInterpretationConfig,
        input: OpenAiSongInterpretationInput
    ): String {
        return AiProviderClient(context, client).completeChat(
            config = config,
            systemPrompt = buildSystemPrompt(),
            userPrompt = buildPrompt(input),
            temperature = 0.72,
            topP = 0.92,
            maxTokens = 1400
        )
    }

    private fun buildSystemPrompt(): String =
        "你是一个认真但不装腔的音乐评论助手。请用中文解读歌曲，尊重用户提供的歌词和标签信息，" +
            "不要编造确定的创作背景；如果只是推测，请明确说是推测。"

    internal fun buildPrompt(input: OpenAiSongInterpretationInput): String {
        val song = input.song
        val tag = input.tagInfo
        val metadata = JSONObject()
            .put("标题", tag.title.ifBlank { song.title })
            .put("艺术家", tag.artist.ifBlank { song.artist })
            .put("专辑", tag.album.ifBlank { song.album })
            .put("专辑艺术家", tag.albumArtist.ifBlank { song.albumArtist })
            .put("流派", tag.genre.ifBlank { song.genre })
            .put("年份", tag.year.ifBlank { song.year })
            .put("作曲", tag.composer.ifBlank { song.composer })
            .put("编曲", tag.arranger.ifBlank { song.arranger })
            .put("作词", tag.lyricist.ifBlank { song.lyricist })
            .put("制作人", tag.producer.ifBlank { song.producer })
            .put("注释", tag.displayComment)
            .put("时长", song.durationText)
            .put("音频信息", input.audioInfoText)
            .put("文件名", song.fileName.ifBlank { song.path.substringAfterLast('/') })

        val lyricsText = input.lyricDocument?.toAiPromptLyrics().orEmpty()
        return buildString {
            appendLine("请根据下面的歌曲信息和歌词做一次 AI 解读。")
            appendLine()
            appendLine("要求：")
            appendLine("1. 分成「整体印象」「歌词与意象」「情绪/声音」「可能的聆听角度」「一句话总结」。")
            appendLine("2. 如果歌词为空，请主要基于歌曲标签做谨慎解读。")
            appendLine("3. 如果歌词有翻译、和声或背景人声，也一起考虑。")
            appendLine("4. 不要把文件名、码率等技术信息硬解释成创作意图。")
            appendLine()
            appendLine("歌曲信息：")
            appendLine(metadata.toString(2))
            appendLine()
            appendLine("歌词：")
            appendLine(lyricsText.ifBlank { "（未找到歌词）" })
        }
    }
}

internal fun LyricDocument.toAiPromptLyrics(): String {
    val agentMap = agents.associateBy { it.id }
    val hasMultipleAgents = agents.size > 1 ||
        lines.flatMap { line ->
            (line.primary?.agentIds.orEmpty() + line.backgrounds.flatMap { it.agentIds })
        }.distinct().size > 1

    val formattedLines = lines.mapNotNull { line ->
        val primaryText = line.primary?.fullText()?.cleanLyricText()?.takeIf { it.isNotBlank() }
        val nonBlankBgs = line.backgrounds.filter { it.fullText().cleanLyricText().isNotBlank() }
        if (primaryText == null && nonBlankBgs.isEmpty()) return@mapNotNull null

        val startMs = line.effectiveStartMs()?.let { (it - fileOffsetMs).coerceAtLeast(0L) }
        val parts = buildList {
            if (startMs != null) add(startMs.toMinuteSecond())
            if (hasMultipleAgents) {
                val roleIds = line.primary?.agentIds?.takeIf { it.isNotEmpty() }
                    ?: nonBlankBgs.firstOrNull()?.agentIds.orEmpty()
                roleIds.formatAiAgentRole(agentMap)?.let { add("[$it]") }
            }
            if (primaryText != null) {
                add(primaryText)
                line.primary.formatCompanionTexts(prefix = "译：", isTranslation = true).forEach(::add)
                line.primary.formatCompanionTexts(prefix = "音：", isTranslation = false).forEach(::add)
            }
            nonBlankBgs.forEachIndexed { bgIndex, bg ->
                val bgLabel = if (nonBlankBgs.size > 1) "和声${bgIndex + 1}" else "和声"
                val bgText = bg.fullText().cleanLyricText()
                add("$bgLabel：$bgText")
                bg.formatCompanionTexts(prefix = "${bgLabel}译：", isTranslation = true).forEach(::add)
                bg.formatCompanionTexts(prefix = "${bgLabel}音：", isTranslation = false).forEach(::add)
            }
        }
        parts.joinToString(" | ").takeIf { it.isNotBlank() }
    }

    val raw = formattedLines.take(180).joinToString("\n")
    return if (raw.length <= 12_000) raw else raw.take(12_000) + "\n（歌词过长，已截断）"
}

private fun Vocal.formatCompanionTexts(prefix: String, isTranslation: Boolean): List<String> {
    val tracks = if (isTranslation) translations else transliterations
    val cleaned = tracks.mapNotNull { track ->
        val text = track.fullText().cleanLyricSecondaryText().takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val lang = track.language?.trim()?.takeIf { it.isNotBlank() }
        lang to text
    }.distinctBy { it.second }
    if (cleaned.isEmpty()) return emptyList()
    val includeLang = cleaned.size > 1 && cleaned.any { it.first != null }
    return cleaned.map { (lang, text) ->
        if (includeLang && lang != null) "${prefix.removeSuffix("：")}($lang)：$text" else "$prefix$text"
    }
}

private fun List<String>.formatAiAgentRole(agentMap: Map<String, LyricAgent>): String? {
    if (isEmpty()) return null
    val labels = mapNotNull { id ->
        val agent = agentMap[id]
        agent?.name?.trim()?.takeIf { it.isNotBlank() } ?: id.trim().takeIf { it.isNotBlank() }
    }.distinct()
    return labels.joinToString(" / ").takeIf { it.isNotBlank() }
}

private fun Long.toMinuteSecond(): String {
    val totalSeconds = (this / 1000).coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "%02d:%02d".format(minutes, seconds)
}
