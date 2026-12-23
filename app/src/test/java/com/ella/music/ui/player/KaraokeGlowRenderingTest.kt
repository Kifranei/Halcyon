package com.ella.music.ui.player

import com.ella.music.data.model.TimedTextPart

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ella.music.data.model.playlistIdentityKey
import com.ella.music.data.model.LyricLine
import com.ella.music.data.SettingsManager
import com.ella.music.R
import sh.calvin.reorderable.ReorderableItem
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.ella.music.ui.poster.PosterLyricScene
import com.ella.music.ui.poster.PosterLyricStyle
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.first
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import org.robolectric.RuntimeEnvironment
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w840dp-h400dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KaraokeGlowRenderingTest {
    val compose = createComposeRule()
    private val settingsFixture = object : ExternalResource() {
        private lateinit var scope: CoroutineScope
        private lateinit var delegate: Any
        private lateinit var cachedStore: java.lang.reflect.Field

        override fun before() {
            val context = RuntimeEnvironment.getApplication()
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val delegateField = Class.forName("com.ella.music.data.SettingsManagerKt")
                .getDeclaredField("dataStore\$delegate").apply { isAccessible = true }
            delegate = delegateField.get(null)
            cachedStore = delegate.javaClass.declaredFields.single {
                DataStore::class.java.isAssignableFrom(it.type)
            }.apply { isAccessible = true }
            val file = File(context.filesDir, "datastore/karaoke-${System.nanoTime()}.preferences_pb")
            val store = PreferenceDataStoreFactory.create(scope = scope, produceFile = { file })
            cachedStore.set(delegate, store)
            SettingsManager::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
            boundedSettings { store.data.first() }
        }

        override fun after() {
            // This outer rule runs after Compose has disposed its collectors and activity.
            try {
                boundedSettings { scope.coroutineContext[Job]?.cancelAndJoin() }
            } finally {
                cachedStore.set(delegate, null)
                SettingsManager::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
            }
        }
    }
    @get:Rule val rules: RuleChain = RuleChain.outerRule(settingsFixture).around(compose)

    private fun <T> boundedSettings(block: suspend () -> T): T = runBlocking {
        withTimeout(5_000L) { block() }
    }

    @Test fun stableClockFramesDoNotRecomposeOrRemeasureTheWholeLine() {
        val clock = mutableLongStateOf(1_100L)
        val line = LyricLine(
            timeMs = 1_000L,
            text = "stable sweep",
            parts = listOf(
                TimedTextPart(0, 7, "stable ", 1_000L, 2_000L, 1_000L, 2_000L),
                TimedTextPart(7, 12, "sweep", 2_000L, 3_000L, 2_000L, 3_000L)
            ),
            endMs = 3_000L
        )
        compose.setContent {
            AppleMusicSingleLyricLine(line, Long.MIN_VALUE, false, false,
                fontFamily=FontFamily.SansSerif, fontWeight=FontWeight.Bold,
                fontScale=1f, secondaryFontScale=1f, primaryTextSizeSp=32f,
                secondaryTextSizeSp=SettingsManager.LYRIC_COMPACT_SECONDARY_TEXT_SIZE_DEFAULT_SP.toFloat(),
                lyricTextAlign=SettingsManager.PLAYER_LYRIC_ALIGN_LEFT,contentColor=Color.White,
                wordLiftEnabled=false,singleLine=false,currentPositionState=clock,
                modifier=Modifier.testTag("stable-line"))
        }
        compose.onNodeWithTag("stable-line").captureToImage()
        val metrics=com.ella.music.player.LyricRenderMetrics
        val before=Triple(metrics.compositions,metrics.measurements,metrics.trajectories)
        for(ms in listOf(1_200L,1_400L,1_600L,1_800L)) {
            compose.runOnIdle { clock.longValue=ms }
            compose.onNodeWithTag("stable-line").captureToImage()
        }
        assertEquals(before,Triple(metrics.compositions,metrics.measurements,metrics.trajectories))
    }

    @Test fun timedReadingHoldsItsFillInGapsAndRewindsWithTheClock() {
        val clock = mutableLongStateOf(0L)
        compose.setContent {
            TimedReadingText(
                text = "na na",
                segments = listOf(
                    PreparedPronSegment(0, 2, "na", SegmentTiming.Timed(100, 200)),
                    PreparedPronSegment(3, 5, "na", SegmentTiming.Timed(400, 500))
                ),
                position = clock,
                active = true,
                style = TextStyle(color = Color.White, fontSize = 30.sp),
                unsungAlpha = 0.25f,
                modifier = Modifier.testTag("reading").background(Color.Black)
            )
        }
        fun brightness(ms: Long): Long {
            compose.runOnIdle { clock.longValue = ms }
            val image = compose.onNodeWithTag("reading").captureToImage().asAndroidBitmap()
            return (0 until image.height).sumOf { y ->
                (0 until image.width).sumOf { x -> (image.getPixel(x, y) and 255).toLong() }
            }
        }
        val before = brightness(0L)
        val measures = com.ella.music.player.LyricRenderMetrics.measurements
        val trajectories = com.ella.music.player.LyricRenderMetrics.trajectories
        val gap = brightness(210L)
        assertTrue(gap > before)
        assertEquals(gap, brightness(390L))
        assertTrue(brightness(500L) > gap)
        assertEquals(before, brightness(0L))
        assertEquals(measures, com.ella.music.player.LyricRenderMetrics.measurements)
        assertEquals(trajectories, com.ella.music.player.LyricRenderMetrics.trajectories)
    }

    @Test fun appBackgroundReadsOnlineArtworkAndChangesColorWithTheCover() {
        val context = RuntimeEnvironment.getApplication()
        val redCover = File.createTempFile("online-cover-red", ".png", context.cacheDir)
        val greenCover = File.createTempFile("online-cover-green", ".png", context.cacheDir)
        try {
            for ((file, color) in listOf(redCover to android.graphics.Color.RED, greenCover to android.graphics.Color.GREEN)) {
                val bitmap = android.graphics.Bitmap.createBitmap(24, 24, android.graphics.Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(color)
                file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            }
            val song = com.ella.music.data.model.Song(123, "Online track", "Artist", "Album", 0, 180000,
                "halcyon-netease://song/123", "Online track.mp3", onlineSource = "netease", onlineId = "123",
                coverUrl = redCover.toURI().toString())
            val red = loadAppNowPlayingCoverBitmap(context, song) { null }
            assertNotNull(red)
            val redPalette = PlayerPalette.from(red)
            assertTrue(redPalette.accent.red > redPalette.accent.blue + 0.3f)
            val green = loadAppNowPlayingCoverBitmap(context, song.copy(coverUrl = greenCover.toURI().toString())) { null }
            assertNotNull(green)
            val greenPalette = PlayerPalette.from(green)
            assertTrue(greenPalette.accent.green > greenPalette.accent.red + 0.3f)
            assertNotEquals(redPalette, greenPalette)
            assertSame(red, loadAppNowPlayingCoverBitmap(context, song) { red })
        } finally {
            clearPlayerPaletteMemoryCache()
            redCover.delete()
            greenCover.delete()
        }
    }

    @Test fun aCachedNeteasePreviewIsLabelledAndExplainsItsPlaybackLimit() {
        val context = RuntimeEnvironment.getApplication()
        val info = com.ella.music.data.netease.NeteaseStreamInfo("", "exhigh", "mp3", 320000, 44100, isTrial = true)
        context.getSharedPreferences("netease_served_quality", android.content.Context.MODE_PRIVATE).edit()
            .putString(com.ella.music.data.netease.NeteaseStreamCache.cacheKey("123"),
                com.ella.music.data.netease.encodeNeteaseServedQuality(info)).commit()
        val store = com.ella.music.data.netease.NeteaseLibraryStore.getInstance(context)
        val audio = store.audioInfoFor("123")
        val song = com.ella.music.data.model.Song(123, "Preview track", "Artist", "Album", 0, 180000,
            "halcyon-netease://song/123", "Preview track.mp3", onlineSource = "netease", onlineId = "123")
        compose.setContent {
            androidx.compose.runtime.CompositionLocalProvider(LocalPlayerSurfaceActive provides false) {
                MiuixTheme {
                    PlayerProgressBlock(currentPosition = 10000, duration = 30000, song = song, audioInfo = audio,
                        bluetoothDeviceName = null, palette = PlayerPalette.Default, allowTapSeek = false,
                        showTotalDuration = true, onSeek = {}, progressStyleOverride = SettingsManager.PLAYER_PROGRESS_STYLE_GLOW)
                }
            }
        }
        compose.onNodeWithText(context.getString(R.string.netease_trial_playback_badge), substring = true)
            .assertIsDisplayed().performTouchInput { click(center) }
        assertEquals(context.getString(R.string.netease_trial_playback_hint), org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
    }

    @Test fun lyricViewportTransitionSoftensOnlyTheConfiguredTopBoundary() {
        val feather = mutableStateOf(false)
        compose.setContent {
            Box(Modifier.size(240.dp, 240.dp).background(Color.Black).testTag("viewport-feather")) {
                androidx.compose.foundation.Canvas(Modifier.size(240.dp, 240.dp).then(
                    if (feather.value) Modifier.miniLyricsEdgeFeather(topEdgeHeight = 16.dp, bottomEdgeHeight = 0.dp)
                    else Modifier
                )) {
                    for (x in 0..20) drawRect(Color.White,
                        topLeft = androidx.compose.ui.geometry.Offset(x * 12.dp.toPx(), 0f),
                        size = androidx.compose.ui.geometry.Size(4.dp.toPx(), size.height))
                }
            }
        }
        val plain = compose.onNodeWithTag("viewport-feather").captureToImage().asAndroidBitmap()
        compose.runOnIdle { feather.value = true }
        val softened = compose.onNodeWithTag("viewport-feather").captureToImage().asAndroidBitmap()
        val edgePixels = plain.height * 16 / 240
        var edgeChanges = 0
        for (y in 0 until plain.height) for (x in 0 until plain.width) {
            if (y < edgePixels) {
                if (plain.getPixel(x, y) != softened.getPixel(x, y)) edgeChanges++
            } else {
                assertEquals("The centre and bottom must remain unchanged at $x,$y", plain.getPixel(x, y), softened.getPixel(x, y))
            }
        }
        assertTrue("The top must fade and soften into its background", edgeChanges > 100)
    }

    @Test fun miniLyricRowsRemainSharpRegardlessOfTheirTimelineDistance() {
        val blur = mutableStateOf(true)
        val lines = (0 until 6).map { LyricLine(it * 10000L, "VISIBLE ROW $it", endMs = (it + 1) * 10000L) }
        compose.setContent {
            MiuixTheme {
                Box(Modifier.size(360.dp, 300.dp).background(Color.Black).testTag("mini-sharp-rows")) {
                    // Freeze the frame clock while retaining the playing-row styling.
                    AppleMusicLyricsView(lines, 0, 1000, isPlaying = true, pageVisible = false,
                        showTranslation = false, showPronunciation = false,
                        fontFamily = null, fontWeight = FontWeight.Bold, fontScale = 1f, secondaryFontScale = 1f,
                        primaryTextSizeSp = 24f, secondaryTextSizeSp = 18f,
                        lyricTextAlign = SettingsManager.PLAYER_LYRIC_ALIGN_LEFT,
                        contentColor = Color.White, wordLiftEnabled = false,
                        onLineClick = {}, onLineLongClick = {},
                        topContentPadding = 0.dp, bottomContentPadding = 0.dp, focusOffsetDp = 0.dp,
                        useFocusLeadingPadding = false, lineSpacing = 16.dp,
                        nonCurrentLineBlurEnabled = blur.value, edgeFeatherEnabled = false,
                        userScrollEnabled = false)
                }
            }
        }
        compose.onNodeWithText("VISIBLE ROW 2").assertIsDisplayed()
        val normal = compose.onNodeWithTag("mini-sharp-rows").captureToImage().asAndroidBitmap()
        compose.runOnIdle { blur.value = false }
        val sharp = compose.onNodeWithTag("mini-sharp-rows").captureToImage().asAndroidBitmap()
        assertTrue("Visible mini rows must not acquire distance-based blur", normal.sameAs(sharp))
    }

    @Test fun reorderEdgesScrollBothWaysAtABoundedSpeedAndStopWhenPulledBack() {
        lateinit var listState: androidx.compose.foundation.lazy.LazyListState
        var rowHeightPx = 0
        var shallowInsetPx = 0f
        compose.setContent {
            with(androidx.compose.ui.platform.LocalDensity.current) {
                rowHeightPx = 60.dp.roundToPx()
                shallowInsetPx = 44.dp.toPx()
            }
            var rows by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf((0 until 60).toList()) }
            listState = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = 10)
            val reorder = com.ella.music.ui.components.rememberEllaReorderableLazyListState(listState) { from, to ->
                rows = rows.toMutableList().apply { add(to.index, removeAt(from.index)) }
            }
            MiuixTheme {
                androidx.compose.foundation.lazy.LazyColumn(state = listState,
                    modifier = Modifier.size(840.dp, 400.dp).testTag("reorder-area")) {
                    items(count = rows.size, key = { rows[it] }) { index ->
                        ReorderableItem(state = reorder, key = rows[index]) {
                            Box(Modifier.size(840.dp, 60.dp).draggableHandle(
                                dragGestureDetector = com.ella.music.ui.playlist.ImmediateOrLongPressDragGestureDetector)
                                .testTag("reorder-handle-${rows[index]}")) {
                                top.yukonga.miuix.kmp.basic.Text("Row ${rows[index]}")
                            }
                        }
                    }
                }
            }
        }
        val bounds = compose.onNodeWithTag("reorder-area").fetchSemanticsNode().boundsInRoot
        val start = compose.onNodeWithTag("reorder-handle-12").fetchSemanticsNode().boundsInRoot.center
        compose.mainClock.autoAdvance = false
        compose.onRoot().performTouchInput { down(start) }
        compose.mainClock.advanceTimeByFrame()
        fun scrollPosition() = listState.firstVisibleItemIndex * rowHeightPx + listState.firstVisibleItemScrollOffset
        compose.onRoot().performTouchInput { moveTo(androidx.compose.ui.geometry.Offset(start.x, bounds.bottom - shallowInsetPx)) }
        val slowStart = scrollPosition()
        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()
        val slowDistance = scrollPosition() - slowStart
        assertTrue("Entering the edge region must start slow scrolling: $slowDistance", slowDistance > 0)
        assertTrue("Entering the edge region must not jump through rows: $slowDistance", slowDistance < rowHeightPx * 2)
        compose.onRoot().performTouchInput { moveTo(androidx.compose.ui.geometry.Offset(start.x, bounds.bottom - 6f)) }
        val fastStart = scrollPosition()
        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()
        val fastDistance = scrollPosition() - fastStart
        val downIndex = listState.firstVisibleItemIndex
        assertTrue("The lower edge must scroll forward", downIndex > 10)
        assertTrue("Approaching the edge must accelerate: slow=$slowDistance fast=$fastDistance", fastDistance > slowDistance * 2)
        assertTrue("Holding an edge must stay bounded by viewport-relative speed", fastDistance < bounds.height * 2f)
        compose.onRoot().performTouchInput { moveTo(androidx.compose.ui.geometry.Offset(start.x, bounds.bottom - shallowInsetPx)) }
        compose.mainClock.advanceTimeBy(112)
        val pulledBackStart = scrollPosition()
        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()
        val pulledBackDistance = scrollPosition() - pulledBackStart
        assertTrue("Pulling back inside the edge region must quickly slow down: $pulledBackDistance vs $fastDistance",
            pulledBackDistance > 0 && pulledBackDistance < fastDistance / 2)
        compose.onRoot().performTouchInput { moveTo(androidx.compose.ui.geometry.Offset(start.x, bounds.center.y)) }
        compose.mainClock.advanceTimeBy(100)
        val stopped = listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        compose.mainClock.advanceTimeBy(400)
        assertEquals("Pulling back into the list must stop edge scrolling", stopped,
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset)
        compose.onRoot().performTouchInput { moveTo(androidx.compose.ui.geometry.Offset(start.x, bounds.top + 6f)) }
        compose.mainClock.advanceTimeBy(800)
        compose.waitForIdle()
        assertTrue("The upper edge must scroll backward", listState.firstVisibleItemIndex < downIndex)
        compose.onRoot().performTouchInput { up() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    @Test fun draggingThePlayingQueueEntryDoesNotRecenterTheListAfterEveryMove() {
        val songs = (0 until 40).map { com.ella.music.data.model.Song(it.toLong(), "Queue $it", "Artist", "Album", 0, 1000, "/$it.flac", "$it.flac") }
        var committedTo = -1
        compose.setContent {
            MiuixTheme {
                PlayerQueueMenu(playlist = songs, currentSongKey = songs.first().playlistIdentityKey(),
                    currentQueueIndexHint = 0, shuffleEnabled = false, repeatMode = 0, queueLocked = false,
                    onCyclePlaybackMode = {}, onToggleQueueLock = {}, onSongClick = {}, onRemoveSong = {},
                    onMoveSong = { _, to -> committedTo = to }, onRandomizeQueue = {}, onAddQueueToPlaylist = {},
                    onClearQueue = {}, modifier = Modifier.size(840.dp, 400.dp))
            }
        }
        val handleCenter = compose.onAllNodesWithText("☰", useUnmergedTree = true).onFirst().fetchSemanticsNode().boundsInRoot.center
        compose.onRoot().performTouchInput { down(handleCenter) }
        compose.mainClock.advanceTimeBy(650)
        compose.waitForIdle()
        compose.onRoot().performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(0f, 1f)) }
        compose.waitForIdle()
        compose.onRoot().performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(0f, 420f), delayMillis = 400) }
        compose.waitForIdle()
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()
        assertTrue("The current song must have crossed at least one row: $committedTo", committedTo > 0)
        compose.onNodeWithText("Queue 1").assertIsDisplayed()
    }

    @Test fun clockColorDefaultsToCoverAndPersistsAllThreeOptions() {
        val settings = SettingsManager.getInstance(RuntimeEnvironment.getApplication())
        boundedSettings {
            settings.setPlayerClockColor(-1)
            assertEquals(SettingsManager.PLAYER_CLOCK_COLOR_COVER, settings.playerClockColor.first())
            for (color in 0..2) {
                settings.setPlayerClockColor(color)
                assertEquals(color, settings.playerClockColor.first())
                val exported = settings.exportSettingsJson()
                settings.setPlayerClockColor(-1)
                settings.restoreSettingsJson(exported)
                assertEquals(color, settings.playerClockColor.first())
            }
        }
        val accent = Color(0xFFFF7733)
        assertEquals(androidx.compose.ui.graphics.lerp(accent, Color.White, 0.45f), landscapeClockTint(accent, 0))
        assertEquals(Color.White, landscapeClockTint(accent, 1))
        assertEquals(Color(0xFFD3D3D3), landscapeClockTint(accent, 2))
    }

    @Test fun wordAlignedLatinWordsWithPunctuationRenderSeparateKanaInTheSharedLyricLine() {
        boundedSettings {
            SettingsManager.getInstance(RuntimeEnvironment.getApplication()).setLyricPronunciationWordAligned(true)
        }
        val lines = punctuatedLatinRubyLines()
        val line = mutableStateOf(lines.first())
        val base = TextStyle(fontSize = 32.sp, fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Start)
        val rubyStyle = TextStyle(fontSize = 12.sp, fontFamily = FontFamily.SansSerif, color = Color.White)
        val renderStyle = LyricRenderStyle(
            primarySizeSp = 32f,
            fontScale = 1f,
            rubyScale = 12f / 32f,
            showRuby = true,
            showPronunciation = true,
            pronunciationAligned = true,
            pronunciationBelow = false
        )
        lateinit var textMeasurer: androidx.compose.ui.text.TextMeasurer
        lateinit var density: androidx.compose.ui.unit.Density
        compose.setContent {
            textMeasurer = rememberTextMeasurer()
            density = androidx.compose.ui.platform.LocalDensity.current
            Box(Modifier.size(640.dp, 180.dp).background(Color.Black).testTag("punctuation-ruby")) {
                AppleMusicSingleLyricLine(line = line.value, currentPositionMs = line.value.timeMs,
                    showTranslation = false, showPronunciation = true,
                    fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold,
                    fontScale = 1f, secondaryFontScale = 1f,
                    primaryTextSizeSp = 32f, secondaryTextSizeSp = 20f,
                    lyricTextAlign = SettingsManager.PLAYER_LYRIC_ALIGN_LEFT, contentColor = Color.White,
                    wordLiftEnabled = false, singleLine = false, interactive = false)
            }
        }
        for ((index, kana) in listOf("ライ", "ワイ").withIndex()) {
            compose.runOnIdle { line.value = lines[index] }
            compose.waitForIdle()
            val layoutMeasurer = ComposeLyricTextMeasurer(textMeasurer, base, rubyStyle)
            val maxWidthPx = with(density) { 640.dp.toPx() }
            val prepared = prepareVocalForRender(
                lines[index],
                VocalRenderConfig(
                    showRuby = true,
                    showPronunciation = true,
                    alignPronunciation = true
                )
            )
            val plan = LyricLayoutEngine.layoutVocal(
                prepared = prepared,
                maxWidthPx = maxWidthPx,
                style = renderStyle,
                measurer = layoutMeasurer,
                singleLine = false,
                textAlign = TextAlign.Start
            )
            assertTrue("Expected aligned inline pronunciation layout", plan.pronunciationInlineAligned)
            val annotationRuns = plan.blocks.flatMap { it.inlinePronunciationRuns }
            assertEquals("Expected 4 separate reading runs", 4, annotationRuns.size)
            assertTrue(annotationRuns.all { it.text == kana })
            assertTrue(annotationRuns.none { it.text == kana.repeat(4) })
            assertTrue(
                "Each reading must be positioned separately above its own word",
                annotationRuns.zipWithNext().all { (first, next) -> first.bounds.right < next.bounds.left }
            )
            val image = compose.onNodeWithTag("punctuation-ruby").captureToImage().asAndroidBitmap()
            val output = File("build/outputs/latin-ruby-punctuation/${if (index == 0) "lie" else "why"}-ruby.png")
            output.parentFile?.mkdirs()
            output.outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        // A timed Latin reading of a Latin lyric still uses a normal, separate secondary row.
        val latinReading = lines.first().copy(
            pronunciationTrack = com.ella.music.data.model.SelectedCompanionTrack(
                text = "lie lie lie lie",
                parts = lines.first().pronunciationTrack!!.parts.map { it.copy(text = "lie") }
            )
        )
        compose.runOnIdle { line.value = latinReading }
        compose.onNodeWithText("lie lie lie lie").assertExists()
        compose.onAllNodesWithText("lie").assertCountEquals(0)
    }

    @Test fun kanaCentersOnTheWordExcludingItsCommaOrQuestionMark() {
        val base = TextStyle(fontSize = 32.sp, fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Start)
        val rubyStyle = TextStyle(fontSize = 12.sp, fontFamily = FontFamily.SansSerif, color = Color.White)
        lateinit var textMeasurer: androidx.compose.ui.text.TextMeasurer
        lateinit var density: androidx.compose.ui.unit.Density
        var expectedHalfWidth = 0f
        compose.setContent {
            textMeasurer = rememberTextMeasurer()
            density = androidx.compose.ui.platform.LocalDensity.current
            expectedHalfWidth = textMeasurer.measure("Lie", base).size.width / 2f
            Box(Modifier.size(640.dp, 180.dp))
        }
        compose.waitForIdle()
        val layoutMeasurer = ComposeLyricTextMeasurer(textMeasurer, base, rubyStyle)
        val maxWidthPx = with(density) { 640.dp.toPx() }
        for (mark in listOf(",", "?", "，", "？")) for (rubyBelow in listOf(false, true)) {
            val fullText = "Lie$mark "
            val line = LyricLine(
                timeMs = 16147,
                endMs = 16340,
                text = fullText,
                parts = listOf(TimedTextPart(0, fullText.length, fullText, 16147, 16340, 16147, 16340)),
                pronunciationTrack = com.ella.music.data.model.SelectedCompanionTrack(
                    text = "ライ",
                    parts = listOf(TimedTextPart(0, 2, "ライ", 16147, 16291, 16147, 16291))
                )
            )
            val renderStyle = LyricRenderStyle(
                primarySizeSp = 32f,
                fontScale = 1f,
                rubyScale = 12f / 32f,
                showRuby = false,
                showPronunciation = true,
                pronunciationAligned = true,
                pronunciationBelow = rubyBelow
            )
            val prepared = prepareVocalForRender(
                line,
                VocalRenderConfig(showRuby = false, showPronunciation = true, alignPronunciation = true)
            )
            val plan = LyricLayoutEngine.layoutVocal(
                prepared = prepared,
                maxWidthPx = maxWidthPx,
                style = renderStyle,
                measurer = layoutMeasurer,
                singleLine = true,
                textAlign = TextAlign.Start
            )
            val block = plan.blocks.single()
            val reading = block.inlinePronunciationRuns.single()
            assertEquals("Edge punctuation must not move the kana away from Lie",
                block.bounds.left + expectedHalfWidth, reading.bounds.center.x, 1.5f)
            if (rubyBelow) {
                assertTrue("Reading should be below body when rubyBelow=true", reading.bounds.top >= block.bounds.bottom - 0.5f)
            } else {
                assertTrue("Reading should be above body when rubyBelow=false", reading.bounds.bottom <= block.bounds.top + 0.5f)
            }
        }
    }

    @Test fun kanaCentersOnVisibleSoRatherThanItsTrailingSeparator() {
        val base = TextStyle(fontSize = 32.sp, fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Start)
        val rubyStyle = TextStyle(fontSize = 12.sp, fontFamily = FontFamily.SansSerif, color = Color.White)
        val below = mutableStateOf(false)
        lateinit var textMeasurer: androidx.compose.ui.text.TextMeasurer
        lateinit var density: androidx.compose.ui.unit.Density
        var expectedHalfWidth = 0f
        val line = LyricLine(
            timeMs = 77130,
            endMs = 79880,
            text = "So 桜",
            parts = listOf(
                TimedTextPart(0, 2, "So", 77130, 77320, 77130, 77320),
                TimedTextPart(2, 4, " 桜", 78970, 79880, 78970, 79880)
            ),
            pronunciationTrack = com.ella.music.data.model.SelectedCompanionTrack(
                text = "ソー さくら",
                parts = listOf(
                    TimedTextPart(0, 2, "ソー", 77130, 77320, 77130, 77320),
                    TimedTextPart(3, 6, "さくら", 78970, 79880, 78970, 79880)
                )
            )
        )
        val prepared = prepareVocalForRender(
            line,
            VocalRenderConfig(showRuby = false, showPronunciation = true, alignPronunciation = true)
        )
        compose.setContent {
            textMeasurer = rememberTextMeasurer()
            density = androidx.compose.ui.platform.LocalDensity.current
            expectedHalfWidth = textMeasurer.measure("So", base).size.width / 2f
            Box(Modifier.size(640.dp, 180.dp).background(Color.Black)) {
                TimedLyricText(
                    prepared = prepared,
                    positionMs = 78000, active = false, style = base, contentColor = Color.White,
                    wordLiftEnabled = false, singleLine = true,
                    rubyStyle = rubyStyle, rubyBelow = below.value,
                    modifier = Modifier.testTag("ruby-line")
                )
            }
        }
        fun checkAlignment(rubyBelow: Boolean) {
            compose.waitForIdle()
            val layoutMeasurer = ComposeLyricTextMeasurer(textMeasurer, base, rubyStyle)
            val maxWidthPx = with(density) { 640.dp.toPx() }
            val renderStyle = LyricRenderStyle(
                primarySizeSp = 32f,
                fontScale = 1f,
                rubyScale = 12f / 32f,
                showRuby = false,
                showPronunciation = true,
                pronunciationAligned = true,
                pronunciationBelow = rubyBelow
            )
            val plan = LyricLayoutEngine.layoutVocal(
                prepared = prepared,
                maxWidthPx = maxWidthPx,
                style = renderStyle,
                measurer = layoutMeasurer,
                singleLine = true,
                textAlign = TextAlign.Start
            )
            val soBlock = plan.blocks.first()
            val reading = soBlock.inlinePronunciationRuns.single()
            assertEquals("Ruby belongs over So, excluding the trailing space",
                soBlock.bounds.left + expectedHalfWidth, reading.bounds.center.x, 1.5f)
            if (rubyBelow) {
                assertTrue("Reading should be below body when rubyBelow=true", reading.bounds.top >= soBlock.bounds.bottom - 0.5f)
            } else {
                assertTrue("Reading should be above body when rubyBelow=false", reading.bounds.bottom <= soBlock.bounds.top + 0.5f)
            }
        }
        checkAlignment(false)
        val image = compose.onNodeWithTag("ruby-line").captureToImage().asAndroidBitmap()
        val output = File("build/outputs/ruby-alignment/so-ruby.png")
        output.parentFile?.mkdirs()
        output.outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        compose.runOnIdle { below.value = true }
        checkAlignment(true)
    }

    @Test fun theaterPalettesIgnoreTheNormalPlayersRainbowSetting() {
        val settings = SettingsManager.getInstance(RuntimeEnvironment.getApplication())
        val style = mutableStateOf(PosterLyricStyle.Glow)
        val position = mutableLongStateOf(1000L)
        val time = mutableFloatStateOf(0f)
        val line = LyricLine(
            timeMs = 0L,
            text = "Weave that prosaic poem",
            parts = listOf(
                TimedTextPart(0, 6, "Weave ", 0, 800, 0, 800),
                TimedTextPart(6, 11, "that ", 800, 1500, 800, 1500),
                TimedTextPart(11, 19, "prosaic ", 1500, 2500, 1500, 2500),
                TimedTextPart(19, 23, "poem", 2500, 3500, 2500, 3500)
            ),
            endMs = 3500
        )
        fun rainbow(enabled: Boolean) {
            println("theater palette scene=${style.value} rainbow=$enabled: begin")
            boundedSettings {
                settings.setLyricRainbowEnabled(enabled)
                settings.lyricRainbowEnabled.first { it == enabled }
            }
            compose.waitForIdle()
            println("theater palette scene=${style.value} rainbow=$enabled: done")
        }
        compose.setContent {
            Box(Modifier.size(640.dp, 360.dp).testTag("theater-palette")) {
                PosterLyricScene(style.value, listOf(line), 0, position, time, "", false, false)
            }
        }
        for (scene in PosterLyricStyle.entries) {
            compose.runOnIdle { style.value = scene }
            rainbow(false)
            val original = compose.onNodeWithTag("theater-palette").captureToImage().asAndroidBitmap()
            rainbow(true)
            val configured = compose.onNodeWithTag("theater-palette").captureToImage().asAndroidBitmap()
            assertTrue("$scene must retain its own lyric colors", original.sameAs(configured))
            val output = File("build/outputs/poster-wall-preview/theater-${scene.name.lowercase()}.png")
            output.parentFile.mkdirs()
            output.outputStream().use { configured.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        rainbow(false)
    }

    @Test fun goldenGlowWaitsUntilTheRevealActuallyReachesAGlyphStroke() {
        val glow = mutableStateOf(false)
        val position = mutableLongStateOf(40L)
        val glowLine = LyricLine(0, "M", parts = listOf(TimedTextPart(0, 1, "M", 0, 4000, 0, 4000)), endMs = 4000)
        val glowPrepared = prepareVocalForRender(glowLine, VocalRenderConfig())
        compose.setContent {
            Box(Modifier.size(240.dp, 100.dp).background(Color.Black).testTag("glow-onset")) {
                TimedLyricText(glowPrepared, 40, true,
                    TextStyle(color = Color.White, fontSize = 42.sp, fontWeight = FontWeight.Bold),
                    Color.White, false, positionClock = position,
                    glowColor = if (glow.value) Color(0xFFFFDF92) else null, glowRadius = 36f)
            }
        }
        compose.waitForIdle()
        val plain = compose.onNodeWithTag("glow-onset").captureToImage().asAndroidBitmap()
        compose.runOnIdle { glow.value = true }
        compose.waitForIdle()
        val onset = compose.onNodeWithTag("glow-onset").captureToImage().asAndroidBitmap()
        assertTrue("A reveal still in the glyph's left bearing must not light its golden outline", plain.sameAs(onset))
        compose.runOnIdle { position.longValue = 2500 }
        compose.waitForIdle()
        val sung = compose.onNodeWithTag("glow-onset").captureToImage().asAndroidBitmap()
        compose.runOnIdle { glow.value = false }
        compose.waitForIdle()
        val sungWithoutGlow = compose.onNodeWithTag("glow-onset").captureToImage().asAndroidBitmap()
        assertFalse("Once the stroke is revealed it must still produce a golden bloom", sung.sameAs(sungWithoutGlow))
    }

    @Test fun aCompletedWordsGoldenHaloDoesNotTintTheNextUnsungGlyph() {
        val glow = mutableStateOf(false)
        val position = mutableLongStateOf(1000)
        var wordWidth = 0
        val haloLine = LyricLine(
            timeMs = 0L,
            endMs = 3500L,
            text = "错错",
            parts = listOf(
                TimedTextPart(0, 1, "错", 0, 100, 0, 100),
                TimedTextPart(1, 2, "错", 2000, 3500, 2000, 3500)
            )
        )
        val haloPrepared = prepareVocalForRender(haloLine, VocalRenderConfig())
        compose.setContent {
            val style = TextStyle(color = Color.White, fontSize = 42.sp,
                fontWeight = FontWeight.Bold, textAlign = TextAlign.Start)
            wordWidth = rememberTextMeasurer().measure("错", style).size.width
            Box(Modifier.size(240.dp, 100.dp).background(Color.Black).testTag("glow-render")) {
                TimedLyricText(haloPrepared,
                    1000, true, style, Color.White, false, positionClock = position,
                    glowColor = if (glow.value) Color(0xFFFFDF92) else null, glowRadius = 36f)
            }
        }
        compose.waitForIdle()
        val plain = compose.onNodeWithTag("glow-render").captureToImage().asAndroidBitmap()
        compose.runOnIdle { glow.value = true }
        compose.waitForIdle()
        val golden = compose.onNodeWithTag("glow-render").captureToImage().asAndroidBitmap()
        var sungChanges = 0
        var futureChanges = 0
        for (y in 0 until plain.height) for (x in 0 until plain.width) {
            if (plain.getPixel(x, y) != golden.getPixel(x, y)) {
                if (x < wordWidth) sungChanges++ else if (x > wordWidth + 1) futureChanges++
            }
        }
        assertTrue("The sung glyph should retain its golden halo", sungChanges > 50)
        assertEquals("The unsung glyph must keep exactly its neutral dim rendering", 0, futureChanges)
        compose.runOnIdle { position.longValue = 2700 }
        compose.waitForIdle()
        val singing = compose.onNodeWithTag("glow-render").captureToImage().asAndroidBitmap()
        var newlyLit = 0
        for (y in 0 until plain.height) for (x in wordWidth + 2 until plain.width) {
            if (singing.getPixel(x, y) != golden.getPixel(x, y)) newlyLit++
        }
        assertTrue("The next glyph should light up only after its onset", newlyLit > 50)
    }

    private fun renderRainbowWord(sustainGlow: Float): (Long) -> Bitmap {
        val clock = mutableLongStateOf(603L)
        val rainbowLine = LyricLine(
            timeMs = 603L,
            endMs = 1827L,
            text = "生命",
            parts = listOf(TimedTextPart(0, 2, "生命", 603, 1827, 603, 1827))
        )
        val rainbowPrepared = prepareVocalForRender(rainbowLine, VocalRenderConfig())
        compose.setContent {
            CompositionLocalProvider(LocalReferenceLyricMotion provides true) {
                Box(Modifier.size(150.dp, 80.dp).background(Color.Black).testTag("rainbow")) {
                    TimedLyricText(
                        rainbowPrepared, 603, true,
                        TextStyle(color = Color.White, fontSize = 42.sp, fontWeight = FontWeight.Bold),
                        Color.White, false, sustainThresholdMs = 1200, sustainGlowScale = sustainGlow,
                        unsungAlpha = 0.36f, positionClock = clock,
                        renderStyle = LyricRenderStyle(rainbowEnabled = true)
                    )
                }
            }
        }
        return { ms ->
            compose.runOnIdle { clock.longValue = ms }
            compose.onNodeWithTag("rainbow").captureToImage().asAndroidBitmap()
        }
    }

    private fun Bitmap.rainbowPixels(): Int {
        val pixels = IntArray(width * height)
        getPixels(pixels, 0, width, 0, 0, width, height)
        // Separate saturated rainbow strokes from the gray base and white halo.
        return pixels.count { pixel ->
            val r = android.graphics.Color.red(pixel)
            val g = android.graphics.Color.green(pixel)
            val b = android.graphics.Color.blue(pixel)
            maxOf(r, g, b) - minOf(r, g, b) > 150
        }
    }

    @Test fun rainbowLongNoteStaysOpaqueThroughItsGlowAndAfterItEnds() {
        val frame = renderRainbowWord(1f)
        // Keep the same layout through the halo release. A fresh layout hides paint leakage.
        for (ms in listOf(1923L, 2240L, 2260L, 3151L)) {
            val colored = frame(ms).rainbowPixels()
            assertTrue("Expected visible rainbow text at $ms ms, got $colored colored pixels", colored > 100)
        }
    }

    @Test fun rainbowPartialSweepPaintsItsRevealedHalfAtFullOpacity() {
        val frame = renderRainbowWord(0f)
        val partial = frame(1215L).rainbowPixels()
        val completed = frame(3151L).rainbowPixels()
        assertTrue("Expected some but not all glyphs to be bright: $partial of $completed", partial in 100 until completed)
    }
}
