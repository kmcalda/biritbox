package com.biritbox.tv.media

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.biritbox.tv.R

class ScoreSounds(context: Context) {
    private val pool = SoundPool.Builder()
        .setMaxStreams(3)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()

    private val applause = pool.load(context, R.raw.score_applause, 1)
    private val chime = pool.load(context, R.raw.score_chime, 1)
    private val tick = pool.load(context, R.raw.score_tick, 1)
    private val go = pool.load(context, R.raw.score_go, 1)

    private var applauseStream = 0

    fun playScore() {
        applauseStream = pool.play(applause, 0.62f, 0.62f, 1, 0, 1f)
        pool.play(chime, 0.32f, 0.32f, 1, 0, 1f)
    }

    fun stopScore() {
        if (applauseStream != 0) {
            pool.stop(applauseStream)
            applauseStream = 0
        }
    }

    fun playTick() {
        pool.play(tick, 0.45f, 0.45f, 1, 0, 1f)
    }

    fun playGo() {
        pool.play(go, 0.55f, 0.55f, 1, 0, 1f)
    }

    fun release() {
        pool.release()
    }
}
