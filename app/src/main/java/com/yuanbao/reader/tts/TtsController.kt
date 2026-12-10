package com.yuanbao.reader.tts

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

data class TtsState(
    val playing: Boolean = false,
    val segmentIndex: Int = 0,
    val segmentCount: Int = 0,
    val rate: Float = 1.0f,
    val pitch: Float = 1.0f,
    val timerLeftSec: Int = 0,
    val engine: String = "local"
)

/** 本机 TTS 逐段朗读 + 定时停止；HttpTTS 由 HttpTtsEngine 独立提供。 */
class TtsController(ctx: Context) {

    private val handler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ready = false
    private var segments: List<String> = emptyList()
    private var index = 0
    private var playing = false
    private var listener: (TtsState) -> Unit = {}
    private var timerRunnable: Runnable? = null
    private var timerLeft = 0
    private var rate = 1.0f
    private var pitch = 1.0f

    init {
        tts = TextToSpeech(ctx.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) {
                tts?.language = Locale.SIMPLIFIED_CHINESE
                tts?.setSpeechRate(rate)
                tts?.setPitch(pitch)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) { }
                    override fun onDone(utteranceId: String?) { onSegmentDone() }
                    override fun onError(utteranceId: String?) { onSegmentDone() }
                })
            }
            emit()
        }
    }

    fun onState(l: (TtsState) -> Unit) { listener = l; emit() }

    private fun emit() {
        handler.post {
            listener(TtsState(playing, index, segments.size, rate, pitch, timerLeft,
                if (ready) "local" else "init"))
        }
    }

    fun play(paragraphs: List<String>, fromIndex: Int = 0) {
        segments = paragraphs.filter { it.isNotBlank() && !it.startsWith("\u0000IMG:") }
        index = fromIndex.coerceIn(0, (segments.size - 1).coerceAtLeast(0))
        playing = true
        speakCurrent()
        emit()
    }

    private fun speakCurrent() {
        if (!playing || !ready) return
        val text = segments.getOrNull(index) ?: run { stop(); return }
        val b = Bundle().apply {
            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, "yd_$index")
        }
        tts?.speak(text.take(3900), TextToSpeech.QUEUE_FLUSH, b, "yd_$index")
    }

    private fun onSegmentDone() {
        if (!playing) return
        if (index + 1 < segments.size) {
            index++
            speakCurrent()
            emit()
        } else {
            stop()
        }
    }

    fun next() {
        if (index + 1 < segments.size) { index++; if (playing) speakCurrent(); emit() }
    }

    fun prev() {
        if (index > 0) { index--; if (playing) speakCurrent(); emit() }
    }

    fun pause() {
        playing = false
        tts?.stop()
        emit()
    }

    fun resume() {
        if (segments.isEmpty()) return
        playing = true
        speakCurrent()
        emit()
    }

    fun stop() {
        playing = false
        tts?.stop()
        cancelTimer()
        timerLeft = 0
        emit()
    }

    fun setRate(v: Float) {
        rate = v.coerceIn(0.5f, 2.0f)
        tts?.setSpeechRate(rate)
        if (playing) speakCurrent()
        emit()
    }

    fun setPitch(v: Float) {
        pitch = v.coerceIn(0.5f, 2.0f)
        tts?.setPitch(pitch)
        if (playing) speakCurrent()
        emit()
    }

    /** 定时停止：倒计时每秒回调一次，到 0 自动停止朗读。 */
    fun setSleepTimer(minutes: Int) {
        cancelTimer()
        if (minutes <= 0) { timerLeft = 0; emit(); return }
        timerLeft = minutes * 60
        val r = object : Runnable {
            override fun run() {
                timerLeft--
                if (timerLeft <= 0) { stop(); return }
                emit()
                handler.postDelayed(this, 1000L)
            }
        }
        timerRunnable = r
        handler.postDelayed(r, 1000L)
        emit()
    }

    private fun cancelTimer() {
        timerRunnable?.let { handler.removeCallbacks(it) }
        timerRunnable = null
    }

    fun release() {
        cancelTimer()
        playing = false
        try { tts?.stop(); tts?.shutdown() } catch (e: Exception) { }
        tts = null
    }
}
