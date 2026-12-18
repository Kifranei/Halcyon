package com.ella.music.data.lyrics

import com.ella.music.R
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.edit.TargetInspectionResult
import com.ella.music.data.lyrics.edit.WriteIntent
import com.ella.music.data.lyrics.edit.WriteTargetIdentity
import com.ella.music.data.lyrics.edit.WriteTargetSnapshot
import com.ella.music.data.lyrics.export.ExportFormat
import com.ella.music.data.lyrics.export.ExportLossDetail
import com.ella.music.data.lyrics.export.ExportPlanner
import com.ella.music.data.lyrics.export.FormatWriteResult
import com.ella.music.data.model.Song
import com.ella.music.plugin.source.PluginLyricsLine
import com.ella.music.plugin.source.PluginLyricsRenderFormat
import com.ella.music.plugin.source.PluginLyricsRenderOptions
import com.ella.music.plugin.source.PluginLyricsResult
import com.ella.music.plugin.source.PluginLyricsWord
import com.ella.music.plugin.source.PluginSearchHit
import com.ella.music.plugin.source.PluginSongSearchResult
import com.ella.music.plugin.source.toLyricDocument
import com.ella.music.ui.components.LyricExportLossFormatter
import com.ella.music.viewmodel.PluginLyricsMatchSessionStore
import java.io.ByteArrayInputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricExportLossFormatterTest {
    private val testSource = LyricSource.Online("test")

    @Test
    fun lossFormatterMapsRubyAndAgentRoleToConcreteLabels() {
        val richTtml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:tts="http://www.w3.org/ns/ttml#styling" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <head><metadata><ttm:agent xml:id="v1" type="person"/><ttm:agent xml:id="v1000" type="group"/></metadata></head>
              <body><div>
                <p begin="00:00:01.000" end="00:00:03.000" ttm:agent="v1">
                  <span begin="00:00:01.000" end="00:00:02.000"><span tts:ruby="container"><span tts:ruby="base">花火</span><span tts:ruby="text">はなび</span></span></span>
                  <span begin="00:00:02.000" end="00:00:03.000">咲く</span>
                  <span ttm:role="x-bg" begin="00:00:02.500" end="00:00:03.000">(ah)</span>
                </p>
                <p begin="00:00:04.000" end="00:00:06.000" ttm:agent="v1000">次の行</p>
              </div></body>
            </tt>
        """.trimIndent()
        val doc = LyricDocumentLoader.load(richTtml, testSource)!!.document
        val verified = ExportPlanner.generateAndVerify(doc, ExportFormat.LRC)!!
        val resIds = LyricExportLossFormatter.collectConcreteLossResIds(verified.impact)
        assertTrue("Ruby must map to concrete ruby label", R.string.lyric_loss_item_ruby in resIds)
        assertTrue("Agent role must map to concrete singer role label", R.string.lyric_loss_item_agent_role in resIds)
        assertTrue("Word timing must map to concrete word timing label", R.string.lyric_loss_item_word_timing in resIds)
        assertTrue("Background role loss must map to concrete background role label", R.string.lyric_loss_item_background_role in resIds)
    }
}
