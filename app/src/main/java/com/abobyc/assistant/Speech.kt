package com.abobyc.assistant

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.k2fsa.sherpa.onnx.*
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

class VoiceInfo(val key: String, val name: String, val desc: String)

/** Нейроголоса Piper внутри приложения: работают без интернета. */
object Neural {
    /** model — папка голоса; tempo — скорость речи; up — высота (1 = как записан голос). */
    class Style(val key: String, val name: String, val desc: String, val model: String, val tempo: Float, val up: Float)

    val styles = listOf(
        Style("irina", "Ирина", "Женский, ровный и тёплый", "irina", 1f, 1f),
        Style("denis", "Денис", "Мужской, чёткий", "denis", 1f, 1f),
        Style("dmitri", "Дмитрий", "Мужской, спокойный", "dmitri", 1f, 1f),
        Style("ruslan", "Руслан", "Мужской, глубокий", "ruslan", 1f, 1f),
        Style("irina-soft", "Ирина · мягкая", "Медленнее, для вечера", "irina", 0.9f, 1f),
        Style("irina-live", "Ирина · бодрая", "Быстрее и живее", "irina", 1.14f, 1f),
        Style("dmitri-anchor", "Дмитрий · диктор", "Размеренно, как в новостях", "dmitri", 0.9f, 1f),
        Style("denis-fast", "Денис · быстрый", "Короткие ответы без пауз", "denis", 1.2f, 1f),
        Style("ruslan-bass", "Руслан · бас", "Ниже и медленнее", "ruslan", 0.94f, 0.93f)
    )

    var app: Context? = null
    private val engines = HashMap<String, OfflineTts>()
    private val missing = HashSet<String>()

    fun has(c: Context, model: String): Boolean {
        if (missing.contains(model)) return false
        val ok = try {
            c.assets.list("voice-$model").orEmpty().isNotEmpty()
        } catch (e: Exception) {
            false
        }
        if (!ok) missing.add(model)
        return ok
    }

    fun available(c: Context): List<Style> = styles.filter { has(c, it.model) }

    fun byKey(key: String): Style? = styles.firstOrNull { it.key == key }

    private fun copy(c: Context, path: String, out: File) {
        val list = c.assets.list(path).orEmpty()
        if (list.isEmpty()) {
            out.parentFile?.mkdirs()
            c.assets.open(path).use { i -> out.outputStream().use { i.copyTo(it) } }
        } else for (n in list) copy(c, "$path/$n", File(out, n))
    }

    @Synchronized
    fun engine(c: Context, m: String): OfflineTts {
        engines[m]?.let { return it }
        val dir = File(c.filesDir, "voice-$m")
        val ready = File(dir, "ready")
        if (!ready.exists()) {
            copy(c, "voice-$m", dir)
            ready.writeText("1")
        }
        val vits = OfflineTtsVitsModelConfig(
            model = "$dir/ru_RU-$m-medium.onnx", tokens = "$dir/tokens.txt", dataDir = "$dir/espeak-ng-data"
        )
        val cfg = OfflineTtsConfig(model = OfflineTtsModelConfig(vits = vits, numThreads = 2))
        return OfflineTts(config = cfg).also { engines[m] = it }
    }
}

/** Озвучка ответов: нейроголоса по предложениям (начинает говорить сразу) и голоса телефона. */
object Speaker {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var ctx: Context? = null
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()

    @Volatile
    private var gen = 0

    @Volatile
    var speaking = false
        private set

    private var track: AudioTrack? = null
    private var focus: AudioFocusRequest? = null

    private fun systemVoices(): List<android.speech.tts.Voice> = try {
        tts?.voices.orEmpty()
            .filter { it.locale.language == "ru" && !it.features.contains("notInstalled") }
            .sortedWith(compareByDescending<android.speech.tts.Voice> { it.quality }.thenBy { it.name })
    } catch (e: Exception) {
        emptyList()
    }

    fun voices(c: Context): List<VoiceInfo> {
        val out = ArrayList<VoiceInfo>()
        for (s in Neural.available(c)) out.add(VoiceInfo(s.key, s.name, s.desc))
        for ((i, v) in systemVoices().withIndex()) {
            val online = if (v.isNetworkConnectionRequired) " · нужен интернет" else " · на телефоне"
            out.add(VoiceInfo("sys:" + v.name, "Голос телефона " + (i + 1), "Google" + online))
        }
        if (systemVoices().isEmpty()) out.add(VoiceInfo("sys:", "Голос телефона", "Системный синтезатор"))
        return out
    }

    fun init(c: Context) {
        val a = c.applicationContext
        ctx = a
        Neural.app = a
        if (tts != null) return
        tts = TextToSpeech(a) { st ->
            if (st == TextToSpeech.SUCCESS) {
                tts?.language = Locale("ru", "RU")
                ready = true
            }
        }
        // Заранее распаковываем выбранный голос, чтобы первый ответ не ждал
        worker.execute {
            try {
                val st = Neural.byKey(Prefs(a).voiceKey)
                if (st != null && Neural.has(a, st.model)) Neural.engine(a, st.model)
            } catch (e: Throwable) {
                Log.add("голос: не распаковался " + (e.message ?: ""))
            }
        }
    }

    fun stop() {
        gen++
        speaking = false
        try {
            track?.pause()
            track?.flush()
            track?.release()
        } catch (e: Exception) {
        }
        track = null
        try {
            tts?.stop()
        } catch (e: Exception) {
        }
        abandonFocus()
    }

    /** Приводит текст к тому, что удобно произносить. */
    fun clean(text: String): String {
        var t = text
        t = t.replace(Regex("https?://\\S+"), " ссылка ")
        t = t.replace("**", "").replace("`", "")
        t = t.replace(Regex("[✓✗⚠🗑🪙🎲🌅☀️🌆🌙📅🔋🔌😴✨•]"), " ")
        t = t.replace(Regex("[\\p{So}\\p{Cs}\\uFE0F]"), " ")
        t = t.replace(Regex("(?<![\\d])\\+(\\d)"), "плюс $1")
        t = t.replace(Regex("(?<![\\w])-(\\d)"), "минус $1")
        t = t.replace("°", " градусов").replace("%", " процентов").replace("м/с", " метров в секунду")
        t = t.replace(Regex("\\s*\\n+\\s*"), ". ").replace(Regex("\\.{2,}"), ".").replace(Regex("\\s+"), " ")
        t = t.replace(Regex("\\.\\s*\\."), ".")
        return t.trim().take(900)
    }

    /** Делит на фразы: первая короткая — чтобы голос начал говорить как можно раньше. */
    private fun chunks(t: String): List<String> {
        val raw = t.split(Regex("(?<=[.!?…])\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
        val out = ArrayList<String>()
        for (r in raw) {
            if (r.length <= 220) {
                out.add(r)
            } else {
                var cur = StringBuilder()
                for (p in r.split(Regex("(?<=[,;:])\\s+"))) {
                    if (cur.length + p.length > 200 && cur.isNotEmpty()) {
                        out.add(cur.toString().trim())
                        cur = StringBuilder()
                    }
                    cur.append(p).append(' ')
                }
                if (cur.isNotBlank()) out.add(cur.toString().trim())
            }
        }
        return out
    }

    private fun requestFocus(c: Context) {
        try {
            val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attrs).build()
            am.requestAudioFocus(req)
            focus = req
        } catch (e: Exception) {
        }
    }

    private fun abandonFocus() {
        val c = ctx ?: return
        val f = focus ?: return
        focus = null
        try {
            (c.getSystemService(Context.AUDIO_SERVICE) as AudioManager).abandonAudioFocusRequest(f)
        } catch (e: Exception) {
        }
    }

    /** Выравнивает громкость, убирает щелчки на краях и мягко срезает пики. */
    private fun polish(s: FloatArray) {
        if (s.isEmpty()) return
        var mean = 0.0
        for (x in s) mean += x.toDouble()
        mean /= s.size
        var sum = 0.0
        for (i in s.indices) {
            s[i] = s[i] - mean.toFloat()
            sum += (s[i] * s[i]).toDouble()
        }
        var rms = Math.sqrt(sum / s.size).toFloat()
        if (rms < 0.001f) rms = 0.001f
        val gain = (0.11f / rms).coerceIn(0.7f, 2.2f)
        for (i in s.indices) {
            var v = s[i] * gain
            val a = Math.abs(v)
            if (a > 0.8f) v = Math.signum(v) * (0.8f + 0.2f * Math.tanh(((a - 0.8f) / 0.2f).toDouble()).toFloat())
            s[i] = v
        }
        val fade = minOf(s.size / 2, 180)
        for (i in 0 until fade) {
            val k = i / fade.toFloat()
            s[i] *= k
            s[s.size - 1 - i] *= k
        }
    }

    fun say(text: String, onDone: (() -> Unit)? = null) {
        val c = ctx
        if (c == null) {
            onDone?.invoke()
            return
        }
        val prefs = Prefs(c)
        val t = clean(text)
        if (t.isEmpty()) {
            onDone?.invoke()
            return
        }
        stop()
        val my = ++gen
        speaking = true
        val finish: () -> Unit = {
            main.post {
                if (my == gen) {
                    speaking = false
                    abandonFocus()
                    onDone?.invoke()
                }
            }
        }
        val key = prefs.voiceKey
        val st = Neural.byKey(key)
        if (st != null && Neural.has(c, st.model)) {
            speakNeural(c, st, t, prefs.voiceSpeed, my, finish)
        } else {
            speakSystem(c, key, t, prefs, my, finish)
        }
    }

    private fun speakNeural(c: Context, st: Neural.Style, text: String, userSpeed: Float, my: Int, finish: () -> Unit) {
        requestFocus(c)
        worker.execute {
            var tr: AudioTrack? = null
            try {
                val eng = Neural.engine(c, st.model)
                var frames = 0L
                var rate = 0
                for (chunk in chunks(text)) {
                    if (my != gen) break
                    val up = st.up
                    val a = eng.generate(chunk, 0, (st.tempo * userSpeed.coerceIn(0.6f, 1.6f)) / up)
                    if (my != gen) break
                    val samples = a.samples
                    polish(samples)
                    if (tr == null) {
                        rate = (a.sampleRate * up).toInt()
                        val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
                        tr = AudioTrack(
                            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                            AudioFormat.Builder().setSampleRate(rate)
                                .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
                            maxOf(min * 2, 16384), AudioTrack.MODE_STREAM, 0
                        )
                        track = tr
                        tr.play()
                    }
                    tr.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
                    frames += samples.size
                    // короткая пауза между фразами
                    val gap = FloatArray((rate * 0.11f).toInt())
                    tr.write(gap, 0, gap.size, AudioTrack.WRITE_BLOCKING)
                    frames += gap.size
                }
                val t0 = System.currentTimeMillis()
                val limit = (frames * 1000L / maxOf(rate, 1)) + 1500L
                while (tr != null && my == gen && tr.playbackHeadPosition < frames && System.currentTimeMillis() - t0 < limit) {
                    Thread.sleep(40)
                }
            } catch (e: Throwable) {
                Log.add("голос: ошибка " + (e.message ?: e.javaClass.simpleName))
            }
            try {
                if (my == gen) {
                    tr?.stop()
                    tr?.release()
                    if (track === tr) track = null
                }
            } catch (e: Exception) {
            }
            finish()
        }
    }

    private fun speakSystem(c: Context, key: String, text: String, prefs: Prefs, my: Int, finish: () -> Unit) {
        val t = tts
        if (t == null || !ready) {
            finish()
            return
        }
        requestFocus(c)
        val chosen = systemVoices().firstOrNull { "sys:" + it.name == key }
        val v = chosen ?: t.defaultVoice
        if (v != null) t.voice = v
        t.setPitch(prefs.voicePitch.coerceIn(0.6f, 1.6f))
        t.setSpeechRate(prefs.voiceSpeed.coerceIn(0.6f, 1.6f))
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                if (utteranceId == "ab_last") finish()
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                finish()
            }
        })
        val parts = chunks(text)
        for ((i, p) in parts.withIndex()) {
            val id = if (i == parts.size - 1) "ab_last" else "ab_$i"
            t.speak(p, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, id)
        }
    }
}
