package com.abobyc.assistant

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.k2fsa.sherpa.onnx.*
import java.io.File
import java.util.concurrent.Executors

/** Нейроголос Piper, работает без интернета внутри приложения. */
object Neural {
    private class Style(val name: String, val model: String, val up: Float, val tempo: Float)

    private val styles = listOf(
        Style("Ирина", "irina", 1f, 1f), Style("Дмитрий", "dmitri", 1f, 1f),
        Style("Певица-андроид", "irina", 1.18f, 1.08f), Style("Дворецкий", "dmitri", 0.92f, 0.95f),
        Style("Аниме", "irina", 1.13f, 1.05f), Style("Девочка", "irina", 1.08f, 1f),
        Style("Спокойная", "irina", 0.95f, 0.85f), Style("Бодрая", "irina", 1.05f, 1.25f),
        Style("Бас", "dmitri", 0.86f, 0.92f), Style("Парень", "dmitri", 1.1f, 1.08f),
        Style("Диктор", "dmitri", 1f, 0.88f), Style("Мультяшка", "dmitri", 1.2f, 1.1f)
    )
    val names: List<String> get() = styles.map { it.name }
    var app: Context? = null
    private val engines = HashMap<String, OfflineTts>()
    private var track: AudioTrack? = null
    private val worker = Executors.newSingleThreadExecutor()

    private fun copy(c: Context, path: String, out: File) {
        val list = c.assets.list(path).orEmpty()
        if (list.isEmpty()) {
            out.parentFile?.mkdirs()
            c.assets.open(path).use { i -> out.outputStream().use { i.copyTo(it) } }
        } else for (n in list) copy(c, "$path/$n", File(out, n))
    }

    private fun engine(c: Context, m: String): OfflineTts {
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

    fun speak(text: String, index: Int) {
        val c = app ?: return
        worker.execute {
            try {
                val s = styles[index]
                val up = s.up
                val a = engine(c, s.model).generate(text, 0, s.tempo / up)
                track?.release()
                val t = AudioTrack(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).build(),
                    AudioFormat.Builder().setSampleRate((a.sampleRate * up).toInt())
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
                    maxOf(4, a.samples.size * 4), AudioTrack.MODE_STATIC, 0
                )
                // Мягкая громкость без резких пиков
                var peak = 0.01f
                for (x in a.samples) peak = maxOf(peak, kotlin.math.abs(x))
                val gain = minOf(1f, 0.7f / peak)
                for (i in a.samples.indices) a.samples[i] *= gain
                t.write(a.samples, 0, a.samples.size, AudioTrack.WRITE_BLOCKING)
                t.play()
                track = t
            } catch (e: Throwable) {
                android.util.Log.e("ABOBYC", "voice", e)
            }
        }
    }
}
