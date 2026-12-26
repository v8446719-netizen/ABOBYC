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

/** Нейроголоса Supertonic 3 внутри приложения: одна модель, у каждого голоса свой диктор. */
object Neural {
    /** sid — номер диктора в модели (0–4 женские, 5–9 мужские). */
    class Style(val key: String, val name: String, val desc: String, val sid: Int)

    val styles = listOf(
        Style("hana", "Хана", "Аниме-девочка, бодрая и звонкая", 1),
        Style("rin", "Рин", "Аниме-девочка, мягкая и спокойная", 4),
        Style("kai", "Кай", "Аниме-мальчик, молодой и дружелюбный", 8)
    )

    private const val DIR = "voice-supertonic"

    var app: Context? = null
    private var tts: OfflineTts? = null

    fun has(c: Context): Boolean = try {
        c.assets.list(DIR).orEmpty().isNotEmpty()
    } catch (e: Exception) {
        false
    }

    fun available(c: Context): List<Style> = if (has(c)) styles else emptyList()

    fun byKey(key: String): Style? = styles.firstOrNull { it.key == key }

    /** Загружает модель заранее в фоне, чтобы первая фраза не ждала. */
    fun warm(c: Context) {
        val a = c.applicationContext
        Thread {
            try {
                if (has(a)) engine(a)
            } catch (e: Throwable) {
                Log.add("голос: не загрузился " + (e.message ?: ""))
            }
        }.start()
    }

    val loaded: Boolean get() = tts != null

    @Synchronized
    fun engine(c: Context): OfflineTts {
        tts?.let { return it }
        // Убираем голоса прошлых версий, чтобы не занимали память
        for (old in listOf("irina", "dmitri", "denis", "ruslan", "espeak")) {
            File(c.filesDir, "voice-$old").deleteRecursively()
            File(c.filesDir, "tts-$old").deleteRecursively()
        }
        val dir = File(c.filesDir, "tts-supertonic")
        val ready = File(dir, "ready")
        if (!ready.exists()) {
            dir.deleteRecursively()
            dir.mkdirs()
            for (n in c.assets.list(DIR).orEmpty()) {
                c.assets.open("$DIR/$n").use { i -> File(dir, n).outputStream().use { i.copyTo(it) } }
            }
            ready.writeText("1")
        }
        val model = OfflineTtsSupertonicModelConfig(
            durationPredictor = "$dir/duration_predictor.int8.onnx",
            textEncoder = "$dir/text_encoder.int8.onnx",
            vectorEstimator = "$dir/vector_estimator.int8.onnx",
            vocoder = "$dir/vocoder.int8.onnx",
            ttsJson = "$dir/tts.json",
            unicodeIndexer = "$dir/unicode_indexer.bin",
            voiceStyle = "$dir/voice.bin"
        )
        val cfg = OfflineTtsConfig(model = OfflineTtsModelConfig(supertonic = model, numThreads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)))
        return OfflineTts(config = cfg).also { tts = it }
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

    private fun allSystemVoices(): List<android.speech.tts.Voice> = try {
        tts?.voices.orEmpty()
            .filter { it.locale.language == "ru" && !it.features.contains("notInstalled") }
            // сначала те, что работают без интернета
            .sortedWith(compareBy<android.speech.tts.Voice> { it.isNetworkConnectionRequired }.thenByDescending { it.quality }.thenBy { it.name })
    } catch (e: Exception) {
        emptyList()
    }

    /**
     * Голоса Google почти одинаковые (и каждый есть в двух копиях: на телефоне и по сети),
     * поэтому оставляем максимум один женский и один мужской.
     */
    private fun systemVoices(): List<Pair<String, android.speech.tts.Voice>> {
        val all = allSystemVoices()
        fun find(codes: List<String>) = codes.firstNotNullOfOrNull { code -> all.firstOrNull { it.name.contains("-x-$code-") } }
        val out = ArrayList<Pair<String, android.speech.tts.Voice>>()
        find(listOf("dfc", "ruc", "rue"))?.let { out.add("Google — женский" to it) }
        find(listOf("rud", "ruf"))?.let { out.add("Google — мужской" to it) }
        if (out.isEmpty()) all.firstOrNull()?.let { out.add("Голос телефона" to it) }
        return out
    }

    fun voices(c: Context): List<VoiceInfo> {
        val out = ArrayList<VoiceInfo>()
        for (s in Neural.available(c)) out.add(VoiceInfo(s.key, s.name, s.desc))
        val sys = systemVoices()
        for ((label, v) in sys) {
            val online = if (v.isNetworkConnectionRequired) "Нужен интернет" else "Работает на телефоне"
            out.add(VoiceInfo("sys:" + v.name, label, online))
        }
        if (sys.isEmpty()) out.add(VoiceInfo("sys:", "Голос телефона", "Системный синтезатор"))
        return out
    }

    /** Мало памяти (до 4 ГБ): не делаем тяжёлую работу заранее. */
    fun weak(c: Context): Boolean {
        val info = android.app.ActivityManager.MemoryInfo()
        (c.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(info)
        return info.totalMem < 4500L * 1024 * 1024
    }

    fun init(c: Context) {
        val a = c.applicationContext
        ctx = a
        Neural.app = a
        // на слабом телефоне модель грузим только когда нужно что-то сказать
        if (Neural.byKey(Prefs(a).voiceKey) != null && !weak(a)) Neural.warm(a)
        if (tts != null) return
        tts = TextToSpeech(a) { st ->
            if (st == TextToSpeech.SUCCESS) {
                tts?.language = Locale("ru", "RU")
                ready = true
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

    /** true, если в тексте латинских букв больше, чем русских. */
    private fun isEnglish(t: String): Boolean {
        var latin = 0
        var cyrillic = 0
        for (ch in t) {
            if (ch in 'a'..'z' || ch in 'A'..'Z') latin++
            else if (ch in 'а'..'я' || ch in 'А'..'Я' || ch == 'ё' || ch == 'Ё') cyrillic++
        }
        return latin > cyrillic
    }

    /** Приводит текст к тому, что удобно произносить. */
    fun clean(text: String): String {
        var t = text
        val en = isEnglish(text.replace(Regex("https?://\\S+"), " "))
        t = t.replace(Regex("https?://\\S+"), if (en) " link " else " ссылка ")
        t = t.replace("**", "").replace("`", "")
        t = t.replace(Regex("[✓✗⚠🗑🪙🎲🌅☀️🌆🌙📅🔋🔌😴✨•]"), " ")
        t = t.replace(Regex("[\\p{So}\\p{Cs}\\uFE0F]"), " ")
        t = t.replace(Regex("(?<![\\d])\\+(\\d)"), if (en) "plus $1" else "плюс $1")
        t = t.replace(Regex("(?<![\\w])-(\\d)"), if (en) "minus $1" else "минус $1")
        t = t.replace("°", if (en) " degrees" else " градусов").replace("%", if (en) " percent" else " процентов")
            .replace("м/с", " метров в секунду")
        // на тире голос надолго замолкал
        t = t.replace(Regex("\\s+[-–—]+\\s+|[–—]"), " ")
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
        val t = clean(L.tr(text))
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
        if (st != null && Neural.has(c)) {
            speakNeural(c, st, t, prefs.voiceSpeed, my, finish)
        } else {
            speakSystem(c, key, t, prefs, my, finish)
        }
    }

    /** Первую длинную фразу делим по запятой, чтобы голос начал говорить раньше. */
    private fun quickStart(list: List<String>): List<String> {
        val first = list.firstOrNull() ?: return list
        if (first.length < 40) return list
        val cut = first.indexOf(", ", 10)
        if (cut < 0 || cut > first.length - 8) return list
        return listOf(first.substring(0, cut + 1), first.substring(cut + 2)) + list.drop(1)
    }

    /** Готовит звук фразы. Короткие фразы запоминаются и во второй раз звучат сразу. */
    private fun synth(c: Context, st: Neural.Style, chunk: String, userSpeed: Float, my: Int): Pair<FloatArray, Int>? {
        val steps = when (Prefs(c).powerMode) { 0 -> 3; 2 -> 6; else -> 4 }
        val speed = (userSpeed * 1.2f).coerceIn(0.7f, 1.9f)
        val saved = if (chunk.length > 140) null else {
            val key = java.security.MessageDigest.getInstance("SHA-1").digest("${st.sid}|$steps|$speed|$chunk".toByteArray())
                .joinToString("") { "%02x".format(it) }
            File(File(c.cacheDir, "tts").apply { mkdirs() }, key)
        }
        if (saved != null && saved.isFile) {
            try {
                val b = java.nio.ByteBuffer.wrap(saved.readBytes())
                val rate = b.int
                val samples = FloatArray(b.remaining() / 4) { b.float }
                if (rate > 0 && samples.isNotEmpty()) return Pair(samples, rate)
            } catch (e: Exception) {
                saved.delete()
            }
        }
        val started = System.currentTimeMillis()
        val cfg = GenerationConfig(
            sid = st.sid, numSteps = steps, speed = speed,
            extra = mapOf("lang" to if (isEnglish(chunk)) "en" else "ru")
        )
        val a = Neural.engine(c).generateWithConfigAndCallback(chunk, cfg) { _ -> if (my == gen) 1 else 0 }
        if (my != gen) return null
        val samples = trim(a.samples, a.sampleRate)
        polish(samples)
        Log.add("голос: фраза готова за " + (System.currentTimeMillis() - started) + " мс")
        if (saved != null) {
            try {
                val dir = saved.parentFile
                if ((dir?.list()?.size ?: 0) > 150) dir?.listFiles()?.forEach { it.delete() }
                val b = java.nio.ByteBuffer.allocate(4 + samples.size * 4)
                b.putInt(a.sampleRate)
                for (x in samples) b.putFloat(x)
                saved.writeBytes(b.array())
            } catch (e: Exception) {
            }
        }
        return Pair(samples, a.sampleRate)
    }

    /** Заранее готовит пробные фразы, чтобы выбор и проверка голоса не заставляли ждать. */
    fun prepare(c: Context, phrases: List<String>) {
        val app = c.applicationContext
        if (!Neural.has(app) || weak(app)) return
        val my = gen
        worker.execute {
            try {
                val prefs = Prefs(app)
                // только выбранный голос: остальные не греют телефон зря
                for (st in listOfNotNull(Neural.byKey(prefs.voiceKey))) {
                    for (p in phrases) {
                        for (chunk in quickStart(chunks(clean(L.tr(p))))) {
                            if (my != gen) return@execute
                            synth(app, st, chunk, prefs.voiceSpeed, my)
                        }
                    }
                }
            } catch (e: Throwable) {
                Log.add("голос: не подготовился " + (e.message ?: ""))
            }
        }
    }

    /** Проверка голоса: если модель ещё грузится, говорим об этом, чтобы не нажимали повторно. */
    fun preview(c: Context, text: String) {
        if (Neural.byKey(Prefs(c).voiceKey) != null && Neural.has(c) && !Neural.loaded) {
            android.widget.Toast.makeText(c, L.tr("Голос загружается, секунду…"), android.widget.Toast.LENGTH_SHORT).show()
        }
        say(text)
    }

    /** Убирает тишину в начале и конце куска: из-за неё паузы между фразами были длинными. */
    private fun trim(s: FloatArray, rate: Int): FloatArray {
        var from = 0
        var to = s.size - 1
        while (from < to && Math.abs(s[from]) < 0.008f) from++
        while (to > from && Math.abs(s[to]) < 0.008f) to--
        val keep = rate / 50
        return s.copyOfRange(maxOf(0, from - keep), minOf(s.size, to + keep + 1))
    }

    private fun speakNeural(c: Context, st: Neural.Style, text: String, userSpeed: Float, my: Int, finish: () -> Unit) {
        requestFocus(c)
        worker.execute {
            // следующая фраза готовится, пока звучит предыдущая, поэтому между ними нет молчания
            val queue = java.util.concurrent.LinkedBlockingQueue<Pair<FloatArray, Int>>()
            val end = Pair(FloatArray(0), 0)
            var player: Thread? = null
            try {
                for (chunk in quickStart(chunks(text))) {
                    if (my != gen) break
                    val part = synth(c, st, chunk, userSpeed, my) ?: break
                    queue.put(part)
                    if (player == null) player = Thread { play(queue, end, my, finish) }.also { it.start() }
                }
            } catch (e: Throwable) {
                Log.add("голос: ошибка " + (e.message ?: e.javaClass.simpleName))
                // нейроголос не смог: говорим голосом телефона, чтобы ответ не пропал
                if (player == null && my == gen) {
                    main.post { if (my == gen) speakSystem(c, "sys:", text, Prefs(c), my, finish) }
                    return@execute
                }
            }
            queue.put(end)
            if (player == null) finish()
        }
    }

    private fun play(queue: java.util.concurrent.LinkedBlockingQueue<Pair<FloatArray, Int>>, end: Pair<FloatArray, Int>, my: Int, finish: () -> Unit) {
        var tr: AudioTrack? = null
        try {
            var frames = 0L
            var rate = 0
            while (my == gen) {
                val part = queue.poll(100L, java.util.concurrent.TimeUnit.MILLISECONDS) ?: continue
                if (part === end) break
                if (tr == null) {
                    rate = part.second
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
                tr.write(part.first, 0, part.first.size, AudioTrack.WRITE_BLOCKING)
                // короткая пауза между фразами
                val gap = FloatArray((rate * 0.08f).toInt())
                tr.write(gap, 0, gap.size, AudioTrack.WRITE_BLOCKING)
                frames += part.first.size + gap.size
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

    private fun speakSystem(c: Context, key: String, text: String, prefs: Prefs, my: Int, finish: () -> Unit, tries: Int = 0) {
        val t = tts
        if (t == null || !ready) {
            // голос телефона ещё запускается: ждём, а не молчим
            if (tries < 15) main.postDelayed({ if (my == gen) speakSystem(c, key, text, prefs, my, finish, tries + 1) }, 200L)
            else finish()
            return
        }
        requestFocus(c)
        val chosen = allSystemVoices().firstOrNull { "sys:" + it.name == key }
        val v = chosen ?: systemVoices().firstOrNull()?.second ?: t.defaultVoice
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
            if (isEnglish(p)) t.language = Locale.US
            else if (v != null) t.voice = v
            else t.language = Locale("ru", "RU")
            t.speak(p, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, id)
        }
    }
}
