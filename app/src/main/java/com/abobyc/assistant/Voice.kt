package com.abobyc.assistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * Распознавание речи с «умным слухом».
 *
 * Системный распознаватель сам заканчивает запись после любого услышанного слова, поэтому раньше
 * достаточно было фоновой фразы, чтобы всё выключилось. Теперь сессия живёт, пока не истечёт время:
 * если пришёл шум, далёкий голос или слово с низкой уверенностью — запись молча перезапускается.
 * Порог подстраивается под шум вокруг и под громкость вашего голоса.
 */
class Voice(private val ctx: Context, private val cb: Callback) {
    /** Чужой сервис распознавания (лучше Google). Наш собственный — заглушка для цифрового помощника. */
    /** Все сервисы распознавания на телефоне, лучший первым. */
    private fun recognizers(): List<android.content.ComponentName> {
        val found = app.packageManager
            .queryIntentServices(Intent(android.speech.RecognitionService.SERVICE_INTERFACE), 0)
            .map { it.serviceInfo }
            .filter { it.packageName != app.packageName }
        return found.sortedBy {
            when {
                it.packageName == "com.google.android.googlequicksearchbox" -> 0
                it.packageName.startsWith("com.google.") -> 1
                else -> 2
            }
        }.map { android.content.ComponentName(it.packageName, it.name) }
    }

    /** На разных телефонах работает разное: что сломалось, то в этот запуск больше не берём. */
    companion object {
        private var localBroken = false
        private var picked = 0
    }

    private var usingLocal = false
    private var faults = 0
    private var switched = 0
    private var localMisses = 0

    /** Пробует другой способ распознавания. false, если пробовать больше нечего. */
    private fun another(error: Int): Boolean {
        if (usingLocal) {
            localBroken = true
            Log.add("слух: на устройстве не работает (" + error + "), перехожу на обычное")
        } else {
            val count = recognizers().size
            if (count < 2 || switched >= count - 1) return false
            switched++
            picked++
            Log.add("слух: пробую другой сервис распознавания (" + error + ")")
        }
        main.postDelayed({ begin() }, 250L)
        return true
    }

    /** Некоторые телефоны не сообщают громкость: тогда по ней ничего не отбрасываем. */
    private fun hasLevels(): Boolean = frames > 8 && peak - floor > 1f

    interface Callback {
        fun onState(listening: Boolean)
        fun onPartial(t: String)
        fun onResult(t: String)
        fun onError(msg: String)
        fun onLevel(db: Float) {}
        fun onIgnored(reason: String) {}
    }

    private val app = ctx.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val prefs = Prefs(app)
    private val audio = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private var sr: SpeechRecognizer? = null
    private var active = false
    private var wakeMode = false
    private var announced = false
    private var spoke = false
    private var waitSec = 10
    private var deadline = 0L
    private var gen = 0
    private var muted = false

    // состояние одной попытки
    private var frames = 0
    private var floor = 0f
    private var peak = -100f
    private var loudFrames = 0
    private var level = 2
    private var vocab: List<String> = emptyList()

    val isActive: Boolean get() = active

    /** Последний частичный текст: по нему сами решаем, что фраза закончена. */
    private var lastPartial = ""

    /** Явные короткие команды: после них долго ждать незачем. */
    private val quick = Regex(
        "^(?:[\\p{L}]+[, ]+)?(?:позвони(?:ть)?|набери|вызови|открой|открыть|запусти|включи|выключи|call|dial|open|launch)\\s+\\S+.*",
        RegexOption.IGNORE_CASE
    )

    /** Распознаватель не ответил после остановки: берём то, что уже услышано. */
    private val forceRun = Runnable { takePartial() }

    /** Текст перестал меняться: заканчиваем слушать, даже если вокруг шумно. */
    private val finishRun = Runnable {
        if (!active || wakeMode) return@Runnable
        try {
            sr?.stopListening()
        } catch (e: Exception) {
        }
        main.postDelayed(forceRun, 1500L)
    }

    private fun takePartial(): Boolean {
        val t = lastPartial
        if (!active || wakeMode || t.isBlank()) return false
        lastPartial = ""
        active = false
        gen++
        stopRecognizer()
        unmute()
        cb.onState(false)
        cb.onResult(Vocab.snap(t, vocab))
        return true
    }

    private val margin = floatArrayOf(0f, 1.4f, 2.4f, 3.4f, 4.4f)
    private val needFrames = intArrayOf(0, 2, 3, 5, 7)
    private val needConf = floatArrayOf(0f, 0f, 0.30f, 0.45f, 0.60f)

    /** Начать слушать. seconds — сколько ждать команду; в режиме вызова (wake) время не ограничено. */
    fun start(wake: Boolean = false, seconds: Int = -1) {
        if (!SpeechRecognizer.isRecognitionAvailable(app)) {
            cb.onError("Распознавание речи недоступно: включите приложение Google")
            return
        }
        if (app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            cb.onError("Нет разрешения на микрофон")
            return
        }
        stopRecognizer()
        faults = 0
        switched = 0
        localMisses = 0
        active = true
        wakeMode = wake
        announced = false
        spoke = false
        level = prefs.noise.coerceIn(0, 4)
        val sec = if (seconds > 0) seconds else prefs.listenSeconds.coerceIn(4, 30)
        waitSec = sec
        deadline = if (wake) Long.MAX_VALUE else System.currentTimeMillis() + sec * 1000L
        main.postDelayed({ begin() }, 120L)
    }

    /** Остановить по просьбе пользователя и сообщить об этом. */
    fun stop() {
        val was = active
        release()
        if (was) cb.onState(false)
    }

    /** Остановить без колбэков (закрытие экрана или службы). */
    fun release() {
        active = false
        gen++
        main.removeCallbacksAndMessages(null)
        stopRecognizer()
        unmute()
    }

    private fun stopRecognizer() {
        main.removeCallbacks(finishRun)
        main.removeCallbacks(forceRun)
        val r = sr
        sr = null
        if (r != null) {
            try {
                r.setRecognitionListener(null)
                r.cancel()
                r.destroy()
            } catch (e: Exception) {
            }
        }
    }

    private fun mute() {
        // пока ассистент говорит, звук не глушим, иначе ответ не слышно
        if (!prefs.muteBeeps || muted || Speaker.speaking) return
        try {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0)
            muted = true
            main.postDelayed({ unmute() }, 700L)
        } catch (e: Exception) {
        }
    }

    private fun unmute() {
        if (!muted) return
        muted = false
        try {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
        } catch (e: Exception) {
        }
    }

    private fun begin() {
        if (!active) return
        stopRecognizer()
        lastPartial = ""
        frames = 0
        floor = 0f
        peak = -100f
        loudFrames = 0
        vocab = try {
            Vocab.vocabulary(app)
        } catch (e: Exception) {
            emptyList()
        }
        val myGen = ++gen
        mute()
        usingLocal = Build.VERSION.SDK_INT >= 31 && prefs.onDevice && !localBroken &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(app)
        val r: SpeechRecognizer = try {
            if (Build.VERSION.SDK_INT >= 31 && usingLocal) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(app)
            } else {
                val all = recognizers()
                val other = if (all.isEmpty()) null else all[picked % all.size]
                if (other != null) SpeechRecognizer.createSpeechRecognizer(app, other)
                else SpeechRecognizer.createSpeechRecognizer(app)
            }
        } catch (e: Exception) {
            active = false
            cb.onState(false)
            cb.onError("Не удалось запустить распознавание")
            return
        }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (myGen != gen) return
                if (!announced) {
                    announced = true
                    if (!wakeMode) {
                        // отсчёт ожидания идёт с момента, когда микрофон готов
                        deadline = System.currentTimeMillis() + waitSec * 1000L
                        main.postDelayed({
                            if (active && !spoke && loudFrames < 3) {
                                release()
                                cb.onState(false)
                                cb.onError("Не расслышал, повторите")
                            }
                        }, waitSec * 1000L)
                    }
                    cb.onState(true)
                }
            }

            override fun onBeginningOfSpeech() {}

            override fun onRmsChanged(rmsdB: Float) {
                if (myGen != gen) return
                frames++
                // Фон: быстро опускаем вниз, медленно поднимаем вверх
                floor = if (frames <= 5) {
                    (floor * (frames - 1) + rmsdB) / frames
                } else if (rmsdB < floor) {
                    floor + (rmsdB - floor) * 0.25f
                } else {
                    floor + (rmsdB - floor) * 0.01f
                }
                if (rmsdB > peak) peak = rmsdB
                if (frames > 5 && rmsdB > floor + margin[level.coerceIn(0, 4)] + 1.2f) loudFrames++
                cb.onLevel(rmsdB)
            }

            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                if (myGen != gen || !active) return
                if (takePartial()) return
                handleError(error)
            }

            override fun onResults(results: Bundle?) {
                if (myGen != gen || !active) return
                main.removeCallbacks(finishRun)
                main.removeCallbacks(forceRun)
                val l = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val conf = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
                var idx = 0
                if (l != null && l.size > 1 && !wakeMode) idx = Vocab.pick(l, conf, vocab)
                var t = if (l != null && l.isNotEmpty()) l[idx] else ""
                if (!wakeMode && t.isNotBlank()) {
                    val sn = Vocab.snap(t, vocab)
                    if (sn != t) {
                        Log.add("слух: «" + t + "» → «" + sn + "»")
                        t = sn
                    }
                }
                val c = if (conf != null && idx < conf.size) conf[idx] else -1f
                val why = if (wakeMode) (if (t.isBlank()) "пусто" else null) else judge(t, c)
                if (why != null) {
                    Log.add("слух: пропустил «" + t + "» (" + why + ")")
                    cb.onIgnored(why)
                    retryOrFinish()
                    return
                }
                learn(c)
                active = false
                unmute()
                cb.onState(false)
                cb.onResult(t)
            }

            override fun onPartialResults(partialResults: Bundle?) {
                if (myGen != gen) return
                val l = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (l != null && l.isNotEmpty() && l[0].isNotBlank()) {
                    if (level >= 3 && hasLevels() && loudFrames < 2) return
                    spoke = true
                    if (!wakeMode && l[0] != lastPartial) {
                        lastPartial = l[0]
                        val pause = prefs.endSilenceMs.coerceIn(700, 3000).toLong()
                        main.removeCallbacks(finishRun)
                        main.removeCallbacks(forceRun)
                        main.postDelayed(finishRun, if (quick.matches(l[0].trim()) && !l[0].contains(" и ") && !l[0].contains("напиши")) minOf(pause, 1000L) else pause + 300L)
                    }
                    cb.onPartial(l[0])
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (prefs.appLang == 1) "en-US" else "ru-RU")
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 8)
        if (Build.VERSION.SDK_INT >= 33 && vocab.isNotEmpty()) {
            i.putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, ArrayList(vocab.filter { it.length <= 40 }.take(100)))
        }
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, app.packageName)
        if (usingLocal) i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        val sil = prefs.endSilenceMs.coerceIn(700, 3000).toLong()
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, sil)
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, (sil * 0.8f).toLong())
        sr = r
        try {
            r.startListening(i)
        } catch (e: Exception) {
            active = false
            cb.onState(false)
            cb.onError("Не удалось начать запись")
        }
    }

    /** Решает, настоящая ли это команда, а не фон. Возвращает причину отказа или null. */
    private fun judge(t: String, conf: Float): String? {
        if (t.isBlank()) return "пусто"
        if (level <= 0) return null
        val lv = level.coerceIn(0, 4)
        val words = t.trim().split(Regex("\\s+")).size
        // целая фраза — это команда; фильтр нужен от случайных одиночных слов
        if (words >= 2 && (conf !in 0f..1f || conf >= 0.2f)) return null
        if (!hasLevels()) return null
        if (loudFrames < needFrames[lv]) return "тихо или коротко"
        if (peak - floor < margin[lv]) return "голос не выше фона"
        val vp = prefs.voicePeak
        if (lv >= 3 && vp > 3f) {
            val min = if (lv == 4) vp * 0.72f else vp * 0.6f
            if (peak < min) return "далёкий голос"
        }
        if (conf in 0f..1f && conf < needConf[lv] && words <= 3) return "низкая уверенность"
        if (lv >= 3 && words == 1 && t.length < 4 && conf < 0.85f) return "случайный звук"
        return null
    }

    private fun learn(conf: Float) {
        if (conf in 0f..1f && conf < 0.5f) return
        if (peak < 3f) return
        val old = prefs.voicePeak
        prefs.voicePeak = if (old <= 0f) peak else old * 0.85f + peak * 0.15f
    }

    private fun retryOrFinish() {
        if (!active) return
        if (wakeMode || System.currentTimeMillis() < deadline) {
            main.postDelayed({ begin() }, 140L)
        } else {
            active = false
            unmute()
            cb.onState(false)
            cb.onError("Не расслышал, повторите")
        }
    }

    private fun handleError(error: Int) {
        val nothing = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
        // на устройстве без скачанного языка распознавание молча ничего не слышит
        if (usingLocal && (!nothing || (loudFrames >= 3 && ++localMisses >= 2))) {
            if (another(error)) return
        }
        // сервис не запускается или ему нельзя микрофон: пробуем следующий
        if (!usingLocal && (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS || error == 12 || error == 13 ||
                ((error == SpeechRecognizer.ERROR_CLIENT || error == 10 || error == 11) && ++faults >= 2))) {
            faults = 0
            if (another(error)) return
        }
        when (error) {
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> retryOrFinish()
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_CLIENT, 11 -> {
                if (wakeMode || System.currentTimeMillis() < deadline) {
                    main.postDelayed({ begin() }, 450L)
                } else {
                    fail("Служба речи занята, нажмите ещё раз")
                }
            }
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> fail("Дайте приложению Google разрешение на микрофон (Настройки → Приложения → Google)")
            12, 13 -> fail("Русский язык для распознавания недоступен: обновите приложение Google")
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER ->
                fail("Нет сети для распознавания речи. Включите офлайн-распознавание в настройках")
            else -> fail("Ошибка распознавания ($error)")
        }
    }

    private fun fail(msg: String) {
        active = false
        unmute()
        cb.onState(false)
        cb.onError(msg)
    }
}
