package com.yuanbao.reader.tts

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.content.ContextCompat
import java.util.Locale

data class TtsState(
    val playing: Boolean = false,
    val segmentIndex: Int = 0,
    val segmentCount: Int = 0,
    val rate: Float = 1.0f,
    val pitch: Float = 1.0f,
    val timerLeftSec: Int = 0,
    val engine: String = "local",
    /** 分句流式队列：当前句文本、句序号、总句数 */
    val currentSentence: String = "",
    val sentenceIndex: Int = 0,
    val sentenceCount: Int = 0,
    /** 是否已挂前台服务（锁屏/切后台继续朗读） */
    val background: Boolean = false
)

/**
 * 本机 TTS 控制器。
 *
 * v3.0：段落播放之外新增「分句队列」——先按句末标点切句，逐句请求引擎、
 * 逐句回调高亮、任意时刻可打断跳句。这不是网络流式音频（Android 平台 TTS
 * 不提供音频流接口），但解决了「整段 3900 字一次性喂给引擎、无法定位/打断」的问题。
 * 配合 TtsForegroundService + MediaSession 实现后台保活与耳机线控。
 */
class TtsController(private val appCtx: Context) {

    private val handler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ready = false
    private var segments: List<String> = emptyList()
    private var sentences: List<String> = emptyList()
    private var index = 0
    private var playing = false
    private var streaming = false
    private var background = false
    private var listener: (TtsState) -> Unit = {}
    private var sentenceListener: (String, Int, Int) -> Unit = { _, _, _ -> }
    private var timerRunnable: Runnable? = null
    private var timerLeft = 0
    private var rate = 1.0f
    private var pitch = 1.0f

    init {
        tts = TextToSpeech(appCtx.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) {
                tts?.language = Locale.SIMPLIFIED_CHINESE
                tts?.setSpeechRate(rate)
                tts?.setPitch(pitch)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) { emitCurrentSentence() }
                    override fun onDone(utteranceId: String?) { onSegmentDone() }
                    override fun onError(utteranceId: String?) { onSegmentDone() }
                })
            }
            emit()
        }
    }

    fun onState(l: (TtsState) -> Unit) { listener = l; emit() }
    fun onSentence(l: (String, Int, Int) -> Unit) { sentenceListener = l }

    private fun currentList(): List<String> = if (streaming) sentences else segments
    private fun activeIndex(): Int = if (streaming) index else index

    private fun emit() {
        handler.post {
            listener(TtsState(
                playing = playing,
                segmentIndex = index,
                segmentCount = currentList().size,
                rate = rate, pitch = pitch, timerLeftSec = timerLeft,
                engine = if (ready) "local" else "init",
                currentSentence = if (streaming) sentences.getOrNull(index) ?: "" else "",
                sentenceIndex = if (streaming) index else 0,
                sentenceCount = if (streaming) sentences.size else 0,
                background = background
            ))
        }
    }

    private fun emitCurrentSentence() {
        if (!streaming) return
        val s = sentences.getOrNull(index) ?: return
        handler.post { sentenceListener(s, index, sentences.size) }
    }

    /** 段落模式（保留旧调用点）。 */
    fun play(paragraphs: List<String>, fromIndex: Int = 0) {
        streaming = false
        segments = paragraphs.filter { it.isNotBlank() && !it.startsWith("\u0000IMG:") }
        sentences = emptyList()
        index = fromIndex.coerceIn(0, (segments.size - 1).coerceAtLeast(0))
        playing = true
        speakCurrent(); emit()
    }

    /** 分句流式模式：按句末标点 + 换行切句，长句再按 180 字硬切防止引擎截断。 */
    fun playStreaming(paragraphs: List<String>, fromIndex: Int = 0) {
        streaming = true
        sentences = splitSentences(paragraphs)
        segments = emptyList()
        index = fromIndex.coerceIn(0, (sentences.size - 1).coerceAtLeast(0))
        playing = true
        speakCurrent(); emit()
    }

    private fun splitSentences(paragraphs: List<String>): List<String> {
        val out = mutableListOf<String>()
        paragraphs.filter { it.isNotBlank() && !it.startsWith("\u0000IMG:") }.forEach { p ->
            var buf = StringBuilder()
            p.forEach { ch ->
                buf.append(ch)
                if (ch in "。！？!?；;\n" || buf.length >= 180) {
                    val s = buf.toString().trim()
                    if (s.isNotBlank()) out.add(s)
                    buf = StringBuilder()
                }
            }
            val tail = buf.toString().trim()
            if (tail.isNotBlank()) out.add(tail)
        }
        return out
    }

    private fun speakCurrent() {
        if (!playing || !ready) return
        val list = currentList()
        val text = list.getOrNull(index) ?: run { stop(); return }
        val b = Bundle().apply {
            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, "yd_$index")
        }
        // 分句后单句远小于引擎上限，仍保留截断保护
        tts?.speak(text.take(3900), TextToSpeech.QUEUE_FLUSH, b, "yd_$index")
    }

    private fun onSegmentDone() {
        if (!playing) return
        val list = currentList()
        if (index + 1 < list.size) {
            index++
            speakCurrent(); emit()
        } else stop()
    }

    fun next() {
        if (index + 1 < currentList().size) {
            index++
            if (playing) speakCurrent()
            emit()
        }
    }

    fun prev() {
        if (index > 0) {
            index--
            if (playing) speakCurrent()
            emit()
        }
    }

    fun pause() { playing = false; tts?.stop(); emit() }

    fun resume() {
        if (currentList().isEmpty()) return
        playing = true; speakCurrent(); emit()
    }

    fun stop() {
        playing = false
        tts?.stop()
        cancelTimer(); timerLeft = 0
        emit()
    }

    fun toggle(): Boolean {
        if (playing) pause() else {
            if (currentList().isEmpty()) return false
            resume()
        }
        return playing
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

    /** 挂前台服务：锁屏 / 切后台继续朗读，通知栏与耳机线控同时生效。 */
    fun setBackground(enabled: Boolean) {
        background = enabled
        if (enabled) TtsForegroundService.start(appCtx, this)
        else TtsForegroundService.stop(appCtx)
        emit()
    }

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

    /** 供前台服务在 MediaSession 回调里读当前状态，刷新通知。 */
    fun snapshot(): TtsState = TtsState(
        playing, index, currentList().size, rate, pitch, timerLeft,
        if (ready) "local" else "init",
        if (streaming) sentences.getOrNull(index) ?: "" else "",
        if (streaming) index else 0,
        if (streaming) sentences.size else 0,
        background
    )

    fun release() {
        cancelTimer()
        playing = false
        if (background) TtsForegroundService.stop(appCtx)
        try { tts?.stop(); tts?.shutdown() } catch (e: Exception) { }
        tts = null
    }

    private fun Context.startServiceCompat(intent: android.content.Intent) {
        ContextCompat.startForegroundService(this, intent)
    }
}
