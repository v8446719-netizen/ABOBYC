package com.abobyc.assistant

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Связывает разбор фразы, выполнение и ИИ. Колбэк всегда вызывается в главном потоке. */
object Brain {
    private val main = Handler(Looper.getMainLooper())
    private val slow = setOf("OPEN", "SETTING", "URL", "SEARCH", "CALL", "SMS", "NAV", "ALARMS_UI", "MAPS", "MAPSEARCH", "PLAY")
    private val toggles = setOf("TORCH", "DND", "SETTING")

    @Volatile
    private var lastAct: Act? = null

    private fun resolve(a: Act): Act {
        if (a.kind != "BARE") return a
        val l = lastAct
        if (l != null) return l.copy(n = a.n)
        return Act("SAY", "Что именно? Например: «выключи фонарик»")
    }

    fun handle(ctx: Context, prefs: Prefs, raw: String, done: (String) -> Unit) {
        val text = Extras.reorder(raw)
        if (Extras.handle(ctx, text, done)) return
        if (ScreenHelp.handle(prefs, text, done)) return
        if (Briefing.handle(ctx, text, done)) return
        // Вопросы и длинные фразы понимает ИИ; диктовка остаётся как есть
        val t = text.trim()
        val dictation = Regex("^(?:напиши|отправь|скинь|введи|напечатай|впиши|напомни)", RegexOption.IGNORE_CASE).containsMatchIn(t)
        val command = Regex("^(?:открой|включи|выключи|поставь|установи|нажми|прокрути|найди|позвони)", RegexOption.IGNORE_CASE).containsMatchIn(t)
        if (prefs.ai && !command && !dictation && (t.endsWith("?") || t.split(Regex("\\s+")).size > 12)) {
            viaAi(ctx, prefs, text, done)
            return
        }
        val acts = ArrayList<Act>()
        for (a in Parser.parse(text)) acts.add(resolve(a))
        val anyUnknown = acts.any { it.kind == "UNKNOWN" }
        if (anyUnknown && prefs.ai) {
            viaAi(ctx, prefs, text, done)
            return
        }
        if (anyUnknown && acts.all { it.kind == "UNKNOWN" }) {
            done("Не понял команду. Скажите «что ты умеешь» или включите ИИ в настройках.")
            return
        }
        runList(ctx, prefs, acts, 0, ArrayList(), "", done)
    }

    private fun viaAi(ctx: Context, prefs: Prefs, text: String, done: (String) -> Unit) {
        val all = prefs.chat()
        var end = all.size
        if (end > 0 && all[end - 1].role == "u" && all[end - 1].text == text) end--
        val hist = ArrayList<Msg>()
        for (i in maxOf(0, end - 8) until end) hist.add(all[i])
        Ai.apps = Exec.appLabels(ctx)
        Ai.ask(prefs, hist, text) { r ->
            val er = r.error
            if (er != null) {
                done("⚠ " + er)
            } else if (r.actions.isEmpty()) {
                done(if (r.reply.isNotEmpty()) r.reply else "Не знаю, что ответить.")
            } else {
                runList(ctx, prefs, r.actions, 0, ArrayList(), r.reply, done)
            }
        }
    }

    private fun runList(
        ctx: Context, prefs: Prefs, acts: List<Act>, idx: Int,
        out: MutableList<String>, head: String, done: (String) -> Unit
    ) {
        if (idx >= acts.size) {
            val body = out.joinToString("\n")
            done(if (head.isEmpty()) body else if (body.isEmpty()) head else head + "\n" + body)
            return
        }
        val a = acts[idx]
        val isLast = idx == acts.size - 1
        if (a.kind == "WEATHER") {
            val city = if (a.arg.isNotBlank()) a.arg else prefs.city
            if (city.isBlank()) {
                out.add("✗ Укажите город: «погода в Москве» или задайте его в настройках")
                main.postDelayed({ runList(ctx, prefs, acts, idx + 1, out, head, done) }, 100L)
            } else {
                Weather.fetch(city) { txt ->
                    out.add("✓ " + txt)
                    main.postDelayed({ runList(ctx, prefs, acts, idx + 1, out, head, done) }, 100L)
                }
            }
            return
        }
        val r = Exec.run(ctx, a)
        if (r.ok && toggles.contains(a.kind)) lastAct = a
        out.add((if (r.ok) "✓ " else "✗ ") + r.msg)
        val delay = if (!isLast && slow.contains(a.kind)) 1500L else 120L
        main.postDelayed({ runList(ctx, prefs, acts, idx + 1, out, head, done) }, delay)
    }
}

/** Озвучка ответов. */
object Speaker {
    private var tts: TextToSpeech? = null
    private var ready = false

    private val base = Neural.names + "Голос телефона"
    private var style = 0

    private fun system(): List<android.speech.tts.Voice> = try {
        tts?.voices.orEmpty()
            .filter { it.locale.language == "ru" && !it.features.contains("notInstalled") }
            .sortedWith(compareByDescending<android.speech.tts.Voice> { it.quality }.thenBy { it.name })
    } catch (e: Exception) {
        emptyList()
    }

    val names: Array<String>
        get() = (base + system().mapIndexed { i, v ->
            "Голос " + (i + 1) + if (v.isNetworkConnectionRequired) " (нужен интернет)" else ""
        }).toTypedArray()

    fun setStyle(i: Int) {
        style = i.coerceAtLeast(0)
    }

    fun init(ctx: Context) {
        Neural.app = ctx.applicationContext
        setStyle(Prefs(ctx).voice)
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
        val t = text.replace("✓", "").replace("✗", "").replace("⚠", "").replace("**", "").replace("\n", ". ").trim()
        if (t.isEmpty()) return
        if (style < Neural.names.size) {
            Neural.speak(t, style)
            return
        }
        val chosen = system().getOrNull(style - base.size)
        val normal = chosen ?: tts?.defaultVoice
        if (normal != null) tts?.setVoice(normal)
        tts?.setPitch(1f)
        tts?.setSpeechRate(1f)
        tts?.speak(t.take(300), TextToSpeech.QUEUE_FLUSH, null, "abobyc")
    }
}
