package com.abobyc.assistant

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/** Связывает разбор фразы, выполнение и ИИ-ответ. Колбэк всегда вызывается в главном потоке. */
object Brain {
    private val main = Handler(Looper.getMainLooper())
    private val slow = setOf("OPEN", "SETTING", "URL", "SEARCH", "CALL", "SMS", "NAV", "ALARMS_UI")

    fun handle(ctx: Context, prefs: Prefs, text: String, done: (String) -> Unit) {
        val acts = Parser.parse(text)
        val allUnknown = acts.all { it.kind == "UNKNOWN" }
        if (allUnknown) {
            if (prefs.ai) {
                Ai.ask(text, done)
            } else {
                done("Не понял команду. Скажите «что ты умеешь» или включите ИИ-ответы в настройках.")
            }
            return
        }
        runList(ctx, acts, 0, ArrayList(), done)
    }

    private fun runList(ctx: Context, acts: List<Act>, idx: Int, out: MutableList<String>, done: (String) -> Unit) {
        if (idx >= acts.size) {
            done(out.joinToString("\n"))
            return
        }
        val a = acts[idx]
        val r = Exec.run(ctx, a)
        out.add((if (r.ok) "✓ " else "✗ ") + r.msg)
        val last = idx == acts.size - 1
        val delay = if (!last && slow.contains(a.kind)) 1500L else 120L
        main.postDelayed({ runList(ctx, acts, idx + 1, out, done) }, delay)
    }
}

/** Бесплатный ИИ-ответ без ключа (сторонний сервис pollinations.ai). Может быть нестабилен. */
object Ai {
    fun ask(prompt: String, cb: (String) -> Unit) {
        Thread {
            var out = ""
            try {
                val p = URLEncoder.encode(prompt.take(800), "UTF-8").replace("+", "%20")
                val sys = URLEncoder.encode(
                    "Ты — голосовой ассистент ABOBYC на Android. Отвечай по-русски, коротко и по делу.", "UTF-8"
                ).replace("+", "%20")
                val url = URL("https://text.pollinations.ai/" + p + "?system=" + sys)
                val c = url.openConnection() as HttpURLConnection
                c.connectTimeout = 15000
                c.readTimeout = 40000
                c.setRequestProperty("User-Agent", "ABOBYC/0.1")
                val code = c.responseCode
                out = if (code in 200..299) {
                    c.inputStream.bufferedReader().use { it.readText() }.trim()
                } else {
                    "ИИ вернул ошибку $code"
                }
                c.disconnect()
            } catch (e: Exception) {
                out = "ИИ сейчас недоступен (" + (e.message ?: "нет сети") + ")"
            }
            if (out.isEmpty()) out = "Пустой ответ от ИИ"
            Handler(Looper.getMainLooper()).post { cb(out) }
        }.start()
    }
}

/** Озвучка ответов. */
object Speaker {
    private var tts: TextToSpeech? = null
    private var ready = false

    fun init(ctx: Context) {
        if (tts != null) return
        tts = TextToSpeech(ctx.applicationContext) { st ->
            if (st == TextToSpeech.SUCCESS) {
                tts?.setLanguage(Locale("ru", "RU"))
                ready = true
            }
        }
    }

    fun say(text: String) {
        if (!ready) return
        val t = text.replace("✓", "").replace("✗", "").replace("\n", ". ").trim()
        if (t.isEmpty()) return
        tts?.speak(t.take(300), TextToSpeech.QUEUE_FLUSH, null, "abobyc")
    }
}
