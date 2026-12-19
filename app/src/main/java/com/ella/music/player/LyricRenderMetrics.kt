package com.ella.music.player

import android.util.Log
import com.ella.music.BuildConfig

/** Diagnostic builds only. Counters are deliberately not Compose state. */
internal object LyricRenderMetrics {
    var measurements = 0L; private set
    var trajectories = 0L; private set
    var compositions = 0L; private set
    var publications = 0L; private set
    private var lastFrameNs = 0L
    private var loggedAtNs = 0L
    private var frames = 0L
    private var maxFrameGapNs = 0L
    fun measured() { if (BuildConfig.DEBUG) measurements++ }
    fun trajectoryBuilt() { if (BuildConfig.DEBUG) trajectories++ }
    fun composed() { if (BuildConfig.DEBUG) compositions++ }
    fun published() { if (BuildConfig.DEBUG) publications++ }
    fun frame(frameNs: Long) {
        if (!BuildConfig.DEBUG || frameNs <= lastFrameNs) return
        if (lastFrameNs != 0L) maxFrameGapNs = maxOf(maxFrameGapNs, frameNs-lastFrameNs)
        lastFrameNs = frameNs
        frames++
        if (frameNs-loggedAtNs >= 2_000_000_000L) {
            Log.d("LyricRenderMetrics", "frames=$frames maxGapMs=${maxFrameGapNs/1_000_000.0} compositions=$compositions " +
                "measurements=$measurements trajectories=$trajectories publications=$publications")
            loggedAtNs = frameNs
            maxFrameGapNs = 0
        }
    }
}
