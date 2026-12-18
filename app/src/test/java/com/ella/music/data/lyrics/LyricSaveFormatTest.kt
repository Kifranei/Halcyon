package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.export.ExportFormat
import com.ella.music.viewmodel.toLyricFormat
import org.junit.Assert.assertEquals
import org.junit.Test

class LyricSaveFormatTest {

    @Test
    fun exportFormatToLyricFormatMapsAllFormatsAccurately() {
        assertEquals(LyricFormat.TTML, ExportFormat.TTML.toLyricFormat())
        assertEquals(LyricFormat.LRC, ExportFormat.LRC.toLyricFormat())
        assertEquals(LyricFormat.ELRC, ExportFormat.ELRC.toLyricFormat())
        assertEquals(LyricFormat.ELRC, ExportFormat.WORD_LRC.toLyricFormat())
    }
}
