package com.liread.app.reader

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/**
 * 系统 TTS 朗读封装：
 * - 自动按句子切块，避免超长文本被引擎截断
 * - 支持语速（speechRate）与音量（utterance volume）
 * - 一句话播完自动接着播，整页播完回调 onFinish，阅读器据此自动翻页
 */
class TtsController(context: Context) {

    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())

    private var engine: TextToSpeech? = null
    private var ready = false
    private var pendingStart: (() -> Unit)? = null

    private var pieces: List<Piece> = emptyList()
    private var cursor = 0
    private var onFinish: (() -> Unit)? = null
    private var onRange: ((start: Int, end: Int) -> Unit)? = null

    private data class Piece(val start: Int, val end: Int, val text: String)

    var rate: Float = 1.0f
        private set
    var volume: Float = 1.0f
        private set

    var isSpeaking by mutableStateOf(false)
        private set

    private val listener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) = Unit

        override fun onDone(utteranceId: String?) {
            main.post { playNext() }
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) {
            main.post {
                isSpeaking = false
                onFinish = null
            }
        }
    }

    private fun ensureEngine() {
        if (engine != null) return
        engine = TextToSpeech(appContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) {
                engine?.setOnUtteranceProgressListener(listener)
                engine?.setSpeechRate(rate)
                val start = pendingStart
                pendingStart = null
                start?.invoke()
            } else {
                isSpeaking = false
            }
        }
    }

    fun setRate(value: Float) {
        rate = value.coerceIn(0.4f, 2.5f)
        engine?.setSpeechRate(rate)
    }

    fun setVolume(value: Float) {
        volume = value.coerceIn(0f, 1f)
    }

    /** 开始朗读一段文本；onRange 会给出当前正在朗读的字符区间（相对传入文本） */
    fun speak(
        text: String,
        onRange: ((start: Int, end: Int) -> Unit)? = null,
        onFinish: () -> Unit
    ) {
        stopInternal()
        val chunks = split(text)
        if (chunks.isEmpty()) return
        this.onFinish = onFinish
        this.onRange = onRange
        pieces = chunks
        cursor = 0
        isSpeaking = true
        applyLanguage(text)
        if (ready) {
            playNext()
        } else {
            pendingStart = { playNext() }
            ensureEngine()
        }
    }

    fun stop() = stopInternal()

    private fun stopInternal() {
        isSpeaking = false
        onFinish = null
        onRange = null
        pieces = emptyList()
        cursor = 0
        runCatching { engine?.stop() }
    }

    fun shutdown() {
        stopInternal()
        runCatching { engine?.shutdown() }
        engine = null
        ready = false
    }

    private fun applyLanguage(text: String) {
        val tts = engine ?: return
        val hasCjk = text.any { it.code in 0x4E00..0x9FFF }
        val target = if (hasCjk) Locale.CHINA else Locale.US
        runCatching {
            val result = tts.setLanguage(target)
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts.setLanguage(Locale.getDefault())
            }
        }
    }

    private fun playNext() {
        val tts = engine
        if (!isSpeaking || tts == null) return
        if (cursor >= pieces.size) {
            isSpeaking = false
            val callback = onFinish
            onFinish = null
            callback?.invoke()
            return
        }
        val piece = pieces[cursor]
        val id = "liread_$cursor"
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume)
            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, id)
        }
        cursor++
        onRange?.invoke(piece.start, piece.end)
        tts.setSpeechRate(rate)
        val result = tts.speak(piece.text, TextToSpeech.QUEUE_FLUSH, params, id)
        if (result != TextToSpeech.SUCCESS) {
            isSpeaking = false
        }
    }

    /** 按句切分，同时记录每句在原文本中的字符区间，用于朗读高亮 */
    private fun split(text: String): List<Piece> {
        val pieces = ArrayList<Piece>()
        var start = text.indexOfFirst { !it.isWhitespace() }
        if (start < 0) return pieces

        var i = start
        while (i < text.length) {
            val ch = text[i]
            val length = i - start + 1
            val cut = (ch in ENDERS && length >= 120) ||
                length >= 600 ||
                (ch == '\n' && length >= 60)

            if (cut) {
                val end = i + 1
                val raw = text.substring(start, end)
                if (raw.isNotBlank()) pieces.add(Piece(start, end, raw.trim()))

                var next = end
                while (next < text.length && text[next].isWhitespace()) next++
                if (next >= text.length) break
                start = next
                i = next
                continue
            }
            i++
        }

        if (start < text.length) {
            val raw = text.substring(start)
            if (raw.isNotBlank()) pieces.add(Piece(start, text.length, raw.trim()))
        }
        return pieces
    }

    private companion object {
        val ENDERS = charArrayOf('。', '！', '？', '；', '!', '?', ';', '…', '.')
    }
}