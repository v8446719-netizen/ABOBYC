package com.abobyc.assistant

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Связывает разбор фразы, выполнение и ИИ. Работает в фоновом потоке, чтобы ждать загрузки экранов:
 * «открой вк, открой чат, выбери первый чат и напиши привет» выполняется шаг за шагом.
 * Колбэки say (промежуточные слова) и done (итог) вызываются в главном потоке.
 */
object Brain {
    private val main = Handler(Looper.getMainLooper())
    private val slow = setOf("OPEN", "SETTING", "URL", "SEARCH", "CALL", "NAV", "ALARMS_UI", "MAPS", "MAPSEARCH", "PLAY", "OPEN_CHAT", "PICK", "CLICK")
    private val phoneKinds = setOf("TORCH", "ALARM", "TIMER", "BRIGHT_SET", "BRIGHT_DELTA", "VOL_SET", "VOL_DELTA", "SETTING", "DND", "MEDIA", "CALL", "SMS", "OPEN", "MSG")
    private val screenKinds = setOf("CLICK", "TYPE", "SCROLL", "PICK", "SEND", "OPEN_CHAT", "NAV")
    private val toggles = setOf("TORCH", "DND", "SETTING")

    @Volatile
    private var lastAct: Act? = null

    @Volatile
    var busy = false
        private set

    @Volatile
    private var stopFlag = false

    fun cancel() {
        stopFlag = true
        Agent.cancel = true
    }

    private fun resolve(a: Act): Act {
        if (a.kind != "BARE") return a
        val l = lastAct
        if (l != null) return l.copy(n = a.n)
        return Act("SAY", "Что именно? Например: «выключи фонарик»")
    }

    fun handle(ctx: Context, prefs: Prefs, raw: String, history: List<Msg>, say: (String) -> Unit, done: (String) -> Unit) {
        if (busy) {
            done("Ещё выполняю предыдущую команду. Скажите «стоп», чтобы остановить.")
            return
        }
        busy = true
        stopFlag = false
        Thread {
            val out = try {
                work(ctx.applicationContext, prefs, raw, history) { s -> main.post { say(s) } }
            } catch (e: Throwable) {
                Log.add("brain: " + e.toString())
                "⚠ Ошибка: " + (e.message ?: e.javaClass.simpleName)
            }
            busy = false
            main.post { done(out) }
        }.start()
    }

    private fun work(ctx: Context, prefs: Prefs, raw: String, history: List<Msg>, say: (String) -> Unit): String {
        val text = Extras.reorder(raw)
        var quick: String? = null
        if (Extras.handle(ctx, text) { quick = it }) return quick ?: ""
        if (ScreenHelp.matches(text)) return ScreenHelp.run(ctx, prefs, text, say)
        if (Briefing.handle(ctx, text) { quick = it }) return quick ?: ""

        val t = text.trim()
        val dictation = Regex("^(?:напиши|отправь|скинь|кинь|пошли|введи|напечатай|впиши|напомни|запомни)", RegexOption.IGNORE_CASE).containsMatchIn(t)
        val command = Regex("^(?:открой|включи|выключи|поставь|установи|нажми|прокрути|найди|позвони|выбери|запусти|зайди)", RegexOption.IGNORE_CASE).containsMatchIn(t)
        val longQuestion = t.endsWith("?") || t.split(Regex("\\s+")).size > 14
        if (prefs.ai && !command && !dictation && longQuestion) return viaAi(ctx, prefs, text, history, say)

        val acts = ArrayList<Act>()
        for (a in Parser.parse(text)) acts.add(resolve(a))
        val unknown = acts.any { it.kind == "UNKNOWN" }
        if (unknown && prefs.ai) return viaAi(ctx, prefs, text, history, say)
        if (unknown && acts.all { it.kind == "UNKNOWN" }) {
            return "Не понял команду. Скажите «что ты умеешь» или включите ИИ в настройках."
        }
        return runList(ctx, prefs, acts.filter { it.kind != "UNKNOWN" }, "", say)
    }

    private fun viaAi(ctx: Context, prefs: Prefs, text: String, history: List<Msg>, say: (String) -> Unit): String {
        val hist = ArrayList<Msg>()
        var end = history.size
        if (end > 0 && history[end - 1].role == "u" && history[end - 1].text == text) end--
        for (i in maxOf(0, end - 8) until end) hist.add(history[i])
        Ai.apps = Exec.appLabels(ctx)
        val r = Ai.complete(prefs, Ai.system(prefs), hist, text)
        val txt = r.first ?: return "⚠ " + (r.second ?: "ИИ не ответил")
        val res = Ai.parsePlanPublic(txt)
        if (res.actions.isEmpty()) return if (res.reply.isNotEmpty()) res.reply else "Не знаю, что ответить."
        if (res.reply.isNotEmpty()) say(res.reply)
        return runList(ctx, prefs, res.actions, res.reply, say)
    }

    private fun runList(ctx: Context, prefs: Prefs, acts: List<Act>, head: String, say: (String) -> Unit): String {
        val out = ArrayList<String>()
        for ((idx, a) in acts.withIndex()) {
            if (stopFlag) {
                out.add("✗ Остановлено")
                break
            }
            val isLast = idx == acts.size - 1
            if (a.kind == "WEATHER") {
                val city = if (a.arg.isNotBlank()) a.arg else prefs.city
                if (city.isBlank()) {
                    out.add("✗ Укажите город: «погода в Москве» или задайте его в настройках")
                } else {
                    val latch = CountDownLatch(1)
                    var txt = ""
                    Weather.fetch(city) {
                        txt = it
                        latch.countDown()
                    }
                    latch.await(20, TimeUnit.SECONDS)
                    out.add("✓ " + txt)
                }
                continue
            }
            if (a.kind == "AGENT") {
                val r = Agent.run(ctx, prefs, a.arg, 12, true, say)
                out.add((if (r.ok) "✓ " else "✗ ") + r.msg)
                if (!r.ok) break
                continue
            }
            if (a.kind == "READ_SCREEN") {
                out.add(ScreenHelp.run(ctx, prefs, if (a.arg.isNotBlank()) a.arg else "что на экране", say))
                continue
            }
            if (!prefs.phoneCommands && phoneKinds.contains(a.kind)) {
                out.add("✗ Команды телефона выключены (Вызов → Управление телефоном)")
                continue
            }
            if (!prefs.visualControl && screenKinds.contains(a.kind)) {
                out.add("✗ Визуальное управление выключено (Вызов → Управление телефоном)")
                continue
            }
            val r = Exec.run(ctx, a)
            if (r.ok && toggles.contains(a.kind)) lastAct = a
            if (r.msg.isNotEmpty()) out.add((if (r.ok) "✓ " else "✗ ") + r.msg)
            if (!r.ok && (a.kind == "OPEN" || a.kind == "MSG" || a.kind == "SMS" || a.kind == "OPEN_CHAT" || a.kind == "PICK")) {
                // цепочка зависит от этого шага: дальше идти нельзя
                if (!isLast) out.add("✗ Остальные шаги пропущены")
                break
            }
            if (!isLast) {
                val acc = AbobycAccess.inst
                if (slow.contains(a.kind)) {
                    if (acc != null) {
                        acc.settle(if (a.kind == "OPEN") 3500L else 1800L, 500L)
                    } else {
                        Thread.sleep(1600)
                    }
                } else {
                    Thread.sleep(150)
                }
            }
        }
        val body = out.joinToString("\n")
        return if (head.isEmpty()) body else if (body.isEmpty()) head else head + "\n" + body
    }
}
