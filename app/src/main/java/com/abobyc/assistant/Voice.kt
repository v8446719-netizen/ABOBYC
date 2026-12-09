package com.abobyc.assistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/** Распознавание речи (бесплатный системный сервис Google). */
class Voice(private val ctx: Context, private val cb: Callback) {

    interface Callback {
        fun onState(listening: Boolean)
        fun onPartial(t: String)
        fun onResult(t: String)
        fun onError(msg: String)
    }

    private var sr: SpeechRecognizer? = null

    fun start() {
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) {
            cb.onError("Распознавание речи недоступно: включите приложение Google")
            return
        }
        if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            cb.onError("Нет разрешения на микрофон")
            return
        }
        release()
        val r = SpeechRecognizer.createSpeechRecognizer(ctx)
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                cb.onState(true)
            }

            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                cb.onState(false)
                val m = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Не расслышал, повторите"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Нет разрешения на микрофон"
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Нет сети для распознавания речи"
                    else -> "Ошибка распознавания ($error)"
                }
                cb.onError(m)
            }

            override fun onResults(results: Bundle?) {
                cb.onState(false)
                val l = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val t = if (l != null && l.isNotEmpty()) l[0] else ""
                cb.onResult(t)
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val l = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (l != null && l.isNotEmpty()) cb.onPartial(l[0])
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        sr = r
        r.startListening(i)
    }

    /** Остановить и сообщить об этом. */
    fun stop() {
        release()
        cb.onState(false)
    }

    /** Остановить без колбэков (при закрытии экрана или службы). */
    fun release() {
        val r = sr
        sr = null
        if (r != null) {
            try {
                r.cancel()
                r.destroy()
            } catch (e: Exception) {
            }
        }
    }
}
