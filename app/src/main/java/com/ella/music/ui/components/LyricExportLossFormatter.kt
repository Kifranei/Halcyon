package com.ella.music.ui.components

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.ella.music.R
import com.ella.music.data.lyrics.edit.OverwriteRisk
import com.ella.music.data.lyrics.export.ExportLossDetail
import com.ella.music.data.lyrics.export.ImpactSummary

/**
 * Shared concrete loss description formatter used by both [com.ella.music.LyricTimingEditorScreen]
 * and [com.ella.music.ui.player.PluginLyricsMatchSheet].
 *
 * Maps each [ExportLossDetail] to its specific user-facing loss item (e.g., Ruby annotations,
 * singer role labels, word-level timing) and merges them into a single clear "Will lose: ..."
 * sentence rather than showing isolated or ambiguous category names.
 */
internal object LyricExportLossFormatter {

    fun collectConcreteLossResIds(impact: ImpactSummary?): List<Int> {
        if (impact == null || impact.items.isEmpty()) return emptyList()
        val result = LinkedHashSet<Int>()
        for (item in impact.items) {
            when (item.detail) {
                ExportLossDetail.RUBY -> result += R.string.lyric_loss_item_ruby
                ExportLossDetail.TRANSLITERATION -> result += R.string.lyric_loss_item_transliteration
                ExportLossDetail.EXTRA_TRANSLATIONS -> result += R.string.lyric_loss_item_extra_translations
                ExportLossDetail.BACKGROUND_VOCALS,
                ExportLossDetail.EXTRA_BACKGROUNDS -> result += R.string.lyric_loss_item_background
                ExportLossDetail.BACKGROUND_PROMOTED_TO_MAIN -> result += R.string.lyric_loss_item_background_role
                ExportLossDetail.WORD_TIMING,
                ExportLossDetail.WORD_GAPS_OR_OVERLAPS,
                ExportLossDetail.LINE_TIMING_TO_INLINE -> result += R.string.lyric_loss_item_word_timing
                ExportLossDetail.AGENT_ROLE -> result += R.string.lyric_loss_item_agent_role
                ExportLossDetail.COMPANION_ROLE_AMBIGUOUS,
                ExportLossDetail.LANGUAGE_TAG -> result += R.string.lyric_loss_item_language_or_track
                ExportLossDetail.CENTISECOND_ROUNDING,
                ExportLossDetail.ROUNDING_COLLISION -> result += R.string.lyric_loss_item_precision
                ExportLossDetail.UNREPRESENTED_SOURCE_INFO -> result += R.string.lyric_loss_item_source_info
            }
        }
        return result.toList()
    }

    fun formatLossSentence(context: Context, impact: ImpactSummary?): String? {
        val resIds = collectConcreteLossResIds(impact)
        if (resIds.isEmpty()) return null
        val sep = context.getString(R.string.lyric_loss_item_separator)
        val joined = resIds.joinToString(sep) { context.getString(it) }
        return context.getString(R.string.lyric_loss_will_lose_summary, joined)
    }

    fun formatEditorWarningLines(
        context: Context,
        impact: ImpactSummary?,
        overwriteRisks: Set<OverwriteRisk> = emptySet()
    ): List<String> {
        val lines = mutableListOf<String>()
        if (OverwriteRisk.MULTI_VALUE_SAME_KEY in overwriteRisks) {
            lines += context.getString(R.string.lyric_timing_editor_loss_multi_value_tag)
        }
        if (OverwriteRisk.TARGET_TAG_OCCUPIED in overwriteRisks) {
            lines += context.getString(R.string.lyric_timing_editor_loss_target_tag_occupied)
        }
        if (OverwriteRisk.EXTERNAL_EXTENSION_MISMATCH in overwriteRisks) {
            lines += context.getString(R.string.lyric_timing_editor_loss_external_extension_mismatch)
        }
        formatLossSentence(context, impact)?.let { lines += it }
        if (impact?.hasSourceRisk == true && lines.isEmpty()) {
            lines += context.getString(R.string.lyric_timing_editor_loss_structure)
        } else if (lines.isEmpty()) {
            lines += context.getString(R.string.lyric_timing_editor_loss_structure)
        }
        return lines.distinct()
    }

    fun formatMatchWriteWarningLines(
        context: Context,
        targetLabel: String,
        targetHasExistingContent: Boolean,
        targetMultiValueConflict: Boolean,
        impact: ImpactSummary?
    ): List<String> {
        val lines = mutableListOf<String>()
        lines += context.getString(R.string.lyric_match_confirm_write_target, targetLabel)
        if (targetMultiValueConflict) {
            lines += context.getString(R.string.lyric_timing_editor_loss_multi_value_tag)
        } else if (targetHasExistingContent) {
            lines += context.getString(R.string.lyric_match_confirm_overwrite_existing)
        }
        formatLossSentence(context, impact)?.let { lines += it }
        return lines.distinct()
    }
}

@Composable
internal fun rememberEditorWarningLines(
    impact: ImpactSummary?,
    overwriteRisks: Set<OverwriteRisk> = emptySet()
): List<String> {
    val context = LocalContext.current
    return LyricExportLossFormatter.formatEditorWarningLines(context, impact, overwriteRisks)
}
