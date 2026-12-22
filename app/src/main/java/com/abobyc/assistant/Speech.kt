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
        Style("jarvis", "Джарвис", "Мужской, спокойный, как у дворецкого", "dmitri", 0.97f, 0.91f),
        Style("miku", "Мику", "Высокий, звонкий, в стиле аниме", "irina", 1.08f, 1.3f),
        Style("astra", "Астра", "Женский, мягкий и ясный", "irina", 0.98f, 1.1f),
        Style("yuki", "Юки", "Аниме-девушка, бодрый и ясный", "irina", 1.05f, 1.22f)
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
    fun engine(c: Context, m: String, english: Boolean = false): OfflineTts {
        // en.onnx — тот же голос с английским разбором текста (создаётся при сборке)
        val en = english && c.assets.list("voice-$m").orEmpty().contains("en.onnx")
        val id = if (en) "$m-en" else m
        engines[id]?.let { return it }
        // Убираем распакованные голоса прошлых версий, чтобы не занимали память
        for (old in listOf("irina", "dmitri", "denis", "ruslan")) File(c.filesDir, "voice-$old").deleteRecursively()
        // Общие данные произношения — одна копия на все голоса
        val espeak = File(c.filesDir, "tts-espeak")
        if (!File(espeak, "ready").exists()) {
            copy(c, "espeak-ng-data", espeak)
            File(espeak, "ready").writeText("1")
        }
        val dir = File(c.filesDir, "tts-$m")
        val ready = File(dir, "ready")
        if (!ready.exists()) {
            copy(c, "voice-$m", dir)
            ready.writeText("1")
        }
        // после обновления приложения папка голоса уже есть, а английской модели в ней ещё нет
        if (en && !File(dir, "en.onnx").exists()) copy(c, "voice-$m/en.onnx", File(dir, "en.onnx"))
        val vits = OfflineTtsVitsModelConfig(
            model = if (en) "$dir/en.onnx" else "$dir/ru_RU-$m-medium.onnx", tokens = "$dir/tokens.txt", dataDir = espeak.absolutePath
        )
        val cfg = OfflineTtsConfig(model = OfflineTtsModelConfig(vits = vits, numThreads = 2))
        return OfflineTts(config = cfg).also { engines[id] = it }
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
    private var player: android.media.MediaPlayer? = null

    /** Готовые записи для «Мику»: фраза (только буквы) → файл в assets/miku. */
    private val mikuClips = mapOf(
        "слушаю" to "slushayu",
        "готово" to "gotovo",
        "отправил" to "otpravil",
        "отправитьсообщениескажитедаилинет" to "otpravit",
        "приветтакзвучитэтотголос" to "privet"
    )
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
            player?.release()
        } catch (e: Exception) {
        }
        player = null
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

    /** Голос Джарвиса: плывущий металлический призвук (флэнджер), короткое эхо и чуть больше чёткости. */
    private fun film(s: FloatArray, rate: Int) {
        val line = FloatArray(s.size)
        for (i in s.indices) {
            val lfo = 0.5 - 0.5 * Math.cos(2.0 * Math.PI * 0.25 * i / rate)
            val pos = i - (0.004 + 0.003 * lfo) * rate
            var d = 0f
            if (pos >= 0) {
                val a = pos.toInt()
                val k = (pos - a).toFloat()
                d = line[a] * (1f - k) + line[a + 1] * k
            }
            line[i] = s[i] + 0.75f * d
            s[i] = (s[i] + 0.71f * d) / 1.71f
        }
        val near = rate * 6 / 1000
        val mid = rate * 12 / 1000
        val far = rate * 45 / 1000
        for (i in s.indices.reversed()) {
            var v = s[i]
            if (i >= near) v += 0.6f * s[i - near]
            if (i >= mid) v += 0.35f * s[i - mid]
            if (i >= far) v += 0.2f * s[i - far]
            s[i] = v * 0.7f
        }
        // подъём верхних частот и защита от перегруза
        val k = (1.0 - Math.exp(-2.0 * Math.PI * 2500.0 / rate)).toFloat()
        var lp = 0f
        var peak = 0f
        for (i in s.indices) {
            lp += k * (s[i] - lp)
            s[i] = s[i] + 0.5f * (s[i] - lp)
            peak = maxOf(peak, Math.abs(s[i]))
        }
        if (peak > 0.95f) for (i in s.indices) s[i] *= 0.95f / peak
    }

    /** Подтягивает высоту голоса к нотам, как у вокалоида. Темп не меняется. */
    private fun notes(s: FloatArray, rate: Int, target: Double, snap: Boolean) {
        val n = s.size
        val lo = rate / 500
        val hi = rate / 130
        val win = hi * 2
        if (n < win + hi) return
        val src = s.copyOf()
        val out = FloatArray(n)
        val norm = FloatArray(n)

        // период основного тона около позиции m; 0 — тона нет (согласная или тишина)
        fun period(m: Int): Int {
            val a = (m - win / 2).coerceIn(0, n - win - hi)
            var e = 0f
            for (i in 0 until win) e += src[a + i] * src[a + i]
            if (e / win < 0.0001f) return 0
            var lagEnergy = 0f
            for (i in 0 until win) lagEnergy += src[a + lo + i] * src[a + lo + i]
            var best = 0.5
            var lag = 0
            for (l in lo until hi) {
                var c = 0f
                var i = 0
                while (i < win) {
                    c += src[a + i] * src[a + l + i]
                    i += 2
                }
                val r = 2.0 * c / Math.sqrt(e.toDouble() * lagEnergy + 1e-12)
                if (r > best) {
                    best = r
                    lag = l
                }
                lagEnergy += src[a + l + win] * src[a + l + win] - src[a + l] * src[a + l]
            }
            return lag
        }

        val pos = ArrayList<Int>()
        val len = ArrayList<Int>()
        val voiced = ArrayList<Boolean>()
        var m = 0
        while (m < n) {
            var t = period(m)
            val v = t > 0
            if (!v) t = rate / 200
            if (pos.isNotEmpty() && v) {
                val d = t / 5
                var top = maxOf(0, m - d)
                for (i in top..minOf(n - 1, m + d)) if (src[i] > src[top]) top = i
                m = maxOf(top, pos.last() + t / 2)
            }
            if (m >= n) break
            pos.add(m)
            len.add(t)
            voiced.add(v)
            m += t
        }
        if (pos.isEmpty()) return

        // во сколько раз поднять голос, чтобы средняя высота стала как у вокала (около 290 Гц)
        val periods = len.filterIndexed { i, _ -> voiced[i] }.sorted()
        val lift = if (periods.isEmpty()) 1.0
        else (target * periods[periods.size / 2] / rate).coerceIn(0.85, 1.5)

        var at = 0.0
        var idx = 0
        while (at < n) {
            while (idx + 1 < pos.size && Math.abs(pos[idx + 1] - at) <= Math.abs(pos[idx] - at)) idx++
            val t = len[idx]
            var step = t.toDouble()
            if (voiced[idx]) {
                val note = Math.round(12.0 * Math.log(rate.toDouble() * lift / t / 440.0) / Math.log(2.0))
                step = if (snap) rate / (440.0 * Math.pow(2.0, note / 12.0)) else t / lift
            }
            for (k in -t until t) {
                val j = at.toInt() + k
                val q = pos[idx] + k
                if (j in 0 until n && q in 0 until n) {
                    val h = (0.5 + 0.5 * Math.cos(Math.PI * k / t)).toFloat()
                    out[j] += h * src[q]
                    norm[j] += h
                }
            }
            at += step
        }
        for (i in 0 until n) s[i] = out[i] / maxOf(norm[i], 1f)
    }

    /** Голос Мику: без низов, лёгкое «раздвоение» как у вокалоида, металлический блеск. */
    private fun vocaloid(s: FloatArray, rate: Int) {
        notes(s, rate, 290.0, true)
        // срезаем низкие частоты, чтобы голос стал тонким
        val kLow = (1.0 - Math.exp(-2.0 * Math.PI * 250.0 / rate)).toFloat()
        var low = 0f
        for (i in s.indices) {
            low += kLow * (s[i] - low)
            s[i] = s[i] - low
        }
        val dry = s.copyOf()
        val comb = rate * 3 / 1000
        for (i in s.indices) {
            val pos = i - (0.012 + 0.0015 * Math.sin(2.0 * Math.PI * 1.5 * i / rate)) * rate
            var v = dry[i]
            if (pos >= 0) {
                val a = pos.toInt()
                val k = (pos - a).toFloat()
                v += 0.45f * (dry[a] * (1f - k) + dry[a + 1] * k)
            }
            if (i >= comb) v += 0.3f * dry[i - comb]
            s[i] = v * 0.65f
        }
        val kHigh = (1.0 - Math.exp(-2.0 * Math.PI * 3000.0 / rate)).toFloat()
        var lp = 0f
        var peak = 0f
        for (i in s.indices) {
            lp += kHigh * (s[i] - lp)
            s[i] = s[i] + 0.6f * (s[i] - lp)
            peak = maxOf(peak, Math.abs(s[i]))
        }
        if (peak > 0.95f) for (i in s.indices) s[i] *= 0.95f / peak
    }

    /** Подгоняет тембр под образец: сравнивает громкость пяти полос частот и выравнивает их. */
    private fun matchTone(s: FloatArray, rate: Int) {
        val freqs = doubleArrayOf(300.0, 600.0, 1200.0, 2400.0, 4800.0)
        // относительная громкость тех же полос в образце, дБ
        val target = doubleArrayOf(6.2, 5.2, -1.1, -3.6, -6.7)

        fun filter(x: FloatArray, b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double) {
            var x1 = 0.0
            var x2 = 0.0
            var y1 = 0.0
            var y2 = 0.0
            for (i in x.indices) {
                val v = x[i].toDouble()
                val y = (b0 * v + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2) / a0
                x2 = x1
                x1 = v
                y2 = y1
                y1 = y
                x[i] = y.toFloat()
            }
        }

        val level = DoubleArray(freqs.size)
        for (n in freqs.indices) {
            val w = 2.0 * Math.PI * freqs[n] / rate
            val alpha = Math.sin(w) / (2.0 * 1.414)
            val band = s.copyOf()
            filter(band, alpha, 0.0, -alpha, 1.0 + alpha, -2.0 * Math.cos(w), 1.0 - alpha)
            var e = 1e-9
            for (v in band) e += v * v
            level[n] = 10.0 * Math.log10(e)
        }
        val mean = level.average()
        for (n in freqs.indices) {
            val gain = ((target[n] - (level[n] - mean)) * 0.8).coerceIn(-8.0, 8.0)
            val a = Math.pow(10.0, gain / 40.0)
            val w = 2.0 * Math.PI * freqs[n] / rate
            val alpha = Math.sin(w) / (2.0 * 1.2)
            val c = -2.0 * Math.cos(w)
            filter(s, 1.0 + alpha * a, c, 1.0 - alpha * a, 1.0 + alpha / a, c, 1.0 - alpha / a)
        }
        var peak = 0f
        for (v in s) peak = maxOf(peak, Math.abs(v))
        if (peak > 0.95f) for (i in s.indices) s[i] *= 0.95f / peak
    }

    /** Средняя громкость отрезка. */
    private fun rms(s: FloatArray): Float {
        var e = 0.0
        for (v in s) e += (v * v).toDouble()
        return if (s.isEmpty()) 0f else Math.sqrt(e / s.size).toFloat()
    }

    /** Возвращает громкость, какой она была до эффекта, не допуская перегруза. */
    private fun restore(s: FloatArray, before: Float) {
        val now = rms(s)
        if (now < 0.00001f) return
        var peak = 0f
        for (v in s) peak = maxOf(peak, Math.abs(v))
        val g = minOf(before / now, 0.95f / maxOf(peak, 0.00001f), 4f)
        for (i in s.indices) s[i] *= g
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
        if (key == "miku" && playClip(c, t, my, finish)) return
        val st = Neural.byKey(key)
        if (st != null && Neural.has(c, st.model)) {
            speakNeural(c, st, t, prefs.voiceSpeed, my, finish)
        } else {
            speakSystem(c, key, t, prefs, my, finish)
        }
    }

    /** Играет готовую запись, если она есть для этой фразы. false — озвучить обычным голосом. */
    private fun playClip(c: Context, text: String, my: Int, finish: () -> Unit): Boolean {
        val name = mikuClips[text.lowercase(Locale("ru", "RU")).filter { it.isLetter() }] ?: return false
        var p: android.media.MediaPlayer? = null
        return try {
            val mp = android.media.MediaPlayer()
            p = mp
            mp.setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
            )
            c.assets.openFd("miku/$name.mp3").use { mp.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
            mp.prepare()
            mp.setOnCompletionListener {
                if (my == gen) {
                    it.release()
                    player = null
                }
                finish()
            }
            requestFocus(c)
            player = mp
            mp.start()
            true
        } catch (e: Exception) {
            p?.release()
            player = null
            false
        }
    }

    private fun speakNeural(c: Context, st: Neural.Style, text: String, userSpeed: Float, my: Int, finish: () -> Unit) {
        requestFocus(c)
        worker.execute {
            var tr: AudioTrack? = null
            try {
                var frames = 0L
                var rate = 0
                for (chunk in chunks(text)) {
                    if (my != gen) break
                    val up = st.up
                    // английские фразы читает тот же голос, только по английским правилам
                    val a = Neural.engine(c, st.model, isEnglish(chunk)).generate(chunk, 0, (st.tempo * userSpeed.coerceIn(0.6f, 1.6f)) / up)
                    if (my != gen) break
                    val samples = a.samples
                    polish(samples)
                    val playRate = (a.sampleRate * up).toInt()
                    if (st.key == "jarvis") film(samples, playRate)
                    val loud = rms(samples)
                    if (st.key == "miku") vocaloid(samples, playRate)
                    // Астра: высота как в образце, без прыжков по нотам, чтобы речь осталась естественной
                    if (st.key == "astra") {
                        notes(samples, playRate, 280.0, false)
                        matchTone(samples, playRate)
                    }
                    if (st.key == "miku" || st.key == "astra") restore(samples, loud)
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
            if (isEnglish(p)) t.language = Locale.US
            else if (v != null) t.voice = v
            else t.language = Locale("ru", "RU")
            t.speak(p, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, id)
        }
    }
}
