package com.abobyc.assistant

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Общий диалог для экрана и островка: слушает, думает, отвечает, сохраняет чат,
 * продолжает слушать после ответа и умеет ждать слово «абобус».
 */
object Dialogue {
    enum class State { IDLE, LISTEN, THINK, SPEAK }

    interface Listener {
        fun onState(s: State) {}
        fun onPartial(t: String) {}
        fun onLevel(db: Float) {}
        fun onChanged() {}
        fun onNotice(s: String) {}
        fun onAnswer(user: String, answer: String) {}
    }

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<Listener>()
    private var app: Context? = null
    private var voice: Voice? = null
    private var chats: Chats? = null

    @Volatile
    var state: State = State.IDLE
        private set

    var chatId: String = ""
        private set
    var temporary: Boolean = false
        private set
    val messages: MutableList<Msg> = ArrayList()

    private var voiceTurn = false
    private var wakeOn = false
    private var wakeRunning = false
    private var errorStreak = 0

    fun add(l: Listener) {
        if (!listeners.contains(l)) listeners.add(l)
    }

    fun remove(l: Listener) {
        listeners.remove(l)
    }

    fun init(ctx: Context) {
        if (app != null) return
        val a = ctx.applicationContext
        app = a
        chats = Chats(a)
        Speaker.init(a)
        voice = Voice(a, object : Voice.Callback {
            override fun onState(listening: Boolean) {
                if (!listening && state == State.LISTEN && !wakeRunning) {
                    // результат придёт отдельно; если нет — вернёмся в покой
                    main.postDelayed({ if (state == State.LISTEN && voice?.isActive != true) setState(State.IDLE) }, 400L)
                }
            }

            override fun onPartial(t: String) {
                for (l in listeners) l.onPartial(t)
            }

            override fun onResult(t: String) {
                errorStreak = 0
                if (wakeRunning) onWakeHeard(t) else onHeard(t)
            }

            override fun onError(msg: String) {
                if (wakeRunning) {
                    errorStreak++
                    wakeRunning = false
                    if (errorStreak < 6 && wakeOn) main.postDelayed({ resumeWake() }, 1500L)
                    else notice(msg)
                } else {
                    setState(State.IDLE)
                    notice(msg)
                }
            }

            override fun onLevel(db: Float) {
                for (l in listeners) l.onLevel(db)
            }
        })
        Imgs.cleanup(a)
        openLast()
    }

    private fun ctx(): Context = app ?: throw IllegalStateException("Dialogue.init не вызван")

    // ---------- чаты ----------

    private fun openLast() {
        val c = chats ?: return
        val l = c.list()
        if (l.isNotEmpty()) openChat(l[0].id) else newChat(false)
    }

    fun openChat(id: String) {
        val c = chats ?: return
        chatId = id
        temporary = false
        messages.clear()
        messages.addAll(c.load(id))
        for (l in listeners) l.onChanged()
    }

    fun newChat(temp: Boolean) {
        val c = chats ?: return
        Brain.cancel()
        chatId = c.newId()
        temporary = temp
        messages.clear()
        for (l in listeners) l.onChanged()
    }

    private fun persist() {
        val c = chats ?: return
        if (temporary || messages.isEmpty() || !Prefs(ctx()).saveHistory) return
        c.save(chatId, messages)
        val first = messages.firstOrNull { it.role == "u" }?.text ?: "Чат"
        c.touch(chatId, c.titleFrom(first), System.currentTimeMillis())
    }

    fun clearCurrent() {
        messages.clear()
        chats?.delete(chatId)
        for (l in listeners) l.onChanged()
    }

    // ---------- слух ----------

    private fun setState(s: State) {
        if (state == s) return
        state = s
        for (l in listeners) l.onState(s)
    }

    private fun notice(s: String) {
        for (l in listeners) l.onNotice(s)
    }

    /** Нажатие на микрофон: слушать / остановить. */
    fun toggleListen() {
        when (state) {
            State.IDLE -> listen()
            else -> stopAll()
        }
    }

    fun listen() {
        val v = voice ?: return
        Speaker.stop()
        Brain.cancel()
        v.stop()
        wakeRunning = false
        voiceTurn = true
        setState(State.LISTEN)
        v.start(false, -1)
    }

    fun stopAll() {
        Macros.stop = true
        if (Confirm.pending != null) Confirm.resolve(false)
        Speaker.stop()
        Brain.cancel()
        voice?.stop()
        wakeRunning = false
        setState(State.IDLE)
        if (wakeOn) main.postDelayed({ resumeWake() }, 700L)
    }

    private val stopWords = Regex("^(?:(?:абобус|абобыч|джарвис|jarvis|мику|miku|астра|astra|юки|yuki)[, ]+)?(?:стоп|stop|хватит|отмена|отмени|замолчи|молчи|тихо|прекрати)[.! ]*$", RegexOption.IGNORE_CASE)

    private fun onHeard(t: String) {
        val text = t.trim()
        if (text.isEmpty()) {
            setState(State.IDLE)
            return
        }
        if (Confirm.pending != null) {
            submit(text, true)
            return
        }
        if (stopWords.matches(text)) {
            stopAll()
            return
        }
        submit(text, true)
    }

    // ---------- ответ ----------

    /** Отправить фразу (с клавиатуры или голосом). */
    fun submit(text: String, byVoice: Boolean) {
        val c = ctx()
        val prefs = Prefs(c)
        if (Confirm.pending != null) {
            // идёт подтверждение отправки: «да» или «нет»
            messages.add(Msg("u", text, System.currentTimeMillis()))
            persist()
            for (l in listeners) l.onChanged()
            val yn = Confirm.parseYesNo(text)
            if (yn != null) {
                Confirm.resolve(yn)
                setState(State.THINK)
            } else {
                notice("Сначала ответьте на вопрос: «Да» или «Нет».")
            }
            return
        }
        voiceTurn = byVoice
        Speaker.stop()
        messages.add(Msg("u", text, System.currentTimeMillis()))
        persist()
        for (l in listeners) l.onChanged()
        setState(State.THINK)
        if (Macros.handle(c, prefs, text) { msg -> deliver("", msg, emptyList(), byVoice) }) return
        if (!prefs.aiOnly && Notifs.isRequest(text)) {
            digest(c, prefs, byVoice)
            return
        }
        val learned = if (prefs.memoryOn && prefs.autoMemory) Memo.learn(prefs, text) else emptyList()
        val hist = ArrayList<Msg>(messages)
        Brain.handle(c, prefs, text, hist, { s ->
            for (l in listeners) l.onNotice(s)
        }) { answer ->
            deliver(text, answer, learned, byVoice)
        }
    }

    private fun digest(c: Context, prefs: Prefs, byVoice: Boolean) {
        val list = Notifs.dump()
        if (!Notifs.enabled(c)) {
            deliver("", "Нет доступа к уведомлениям. Включите: Настройки → Сводка уведомлений.", emptyList(), byVoice)
        } else if (list.isEmpty()) {
            deliver("", "Новых уведомлений нет.", emptyList(), byVoice)
        } else {
            val item = Attach.Item("file", "Уведомления", null, null, list.takeLast(8000))
            val q = "Коротко перескажи, что мне писали и что произошло. Сначала важное от людей, рекламу пропусти."
            Brain.attach(c, prefs, q, item, "auto", ArrayList<Msg>(), { s ->
                for (l in listeners) l.onNotice(s)
            }) { answer ->
                deliver("", answer, emptyList(), byVoice)
            }
        }
    }

    /** Фото или файл + вопрос. mode: auto — спросить про вложение, edit — изменить фото. */
    fun submitAttach(text: String, item: Attach.Item, mode: String) {
        val c = ctx()
        val prefs = Prefs(c)
        voiceTurn = false
        Speaker.stop()
        val head = if (item.kind == "photo" && item.path != null) Imgs.marker(item.path) else "📎 " + item.name
        messages.add(Msg("u", if (text.isNotEmpty()) head + "\n" + text else head, System.currentTimeMillis()))
        persist()
        for (l in listeners) l.onChanged()
        setState(State.THINK)
        val hist = ArrayList<Msg>(messages)
        Brain.attach(c, prefs, text, item, mode, hist, { s ->
            for (l in listeners) l.onNotice(s)
        }) { answer ->
            deliver(text, answer, emptyList(), false)
        }
    }

    private fun deliver(userText: String, answer0: String, learned: List<String>, byVoice: Boolean) {
        val mem = if (learned.isEmpty()) "" else "🧠 Запомнил: " + learned.joinToString("; ")
        val answer = if (mem.isEmpty()) answer0.ifBlank { "Команда не дала ответа. Попробуйте сказать иначе." } else if (answer0.isBlank()) mem else answer0 + "\n" + mem
        messages.add(Msg("a", answer, System.currentTimeMillis()))
        persist()
        // в «островке» не должно быть служебных меток картинок
        val shown = if (Imgs.hasImage(answer)) {
            val t = Imgs.strip(answer).replace("[картинка]", "").trim()
            if (t.isEmpty()) "🖼 Картинка готова — она в чате ABOBYC" else "🖼 " + t
        } else answer
        for (l in listeners) {
            l.onChanged()
            l.onAnswer(userText, shown)
        }
        finishTurn(answer, byVoice)
    }

    /** Ассистент спрашивает подтверждение отправки (или снимает вопрос). Вызывать из главного потока. */
    fun onConfirm(active: Boolean) {
        val r = Confirm.pending
        if (active && r != null) {
            val q = if (r.action) r.text + ". Выполнить? Скажите «да» или «нет»."
            else "Отправить «" + r.text.take(120) + "»" + (if (r.where.isNotEmpty()) " → " + r.where else "") + "? Скажите «да» или «нет»."
            for (l in listeners) {
                l.onChanged()
                l.onNotice(q)
            }
            if (voiceTurn) {
                Speaker.say(if (r.action) "Выполнить это действие? Скажите да или нет." else "Отправить сообщение? Скажите да или нет.") { listenKeep() }
            }
        } else {
            for (l in listeners) l.onChanged()
        }
    }

    /** Слушать ответ, не обрывая выполняемую команду. */
    fun listenKeep() {
        val v = voice ?: return
        if (Confirm.pending == null) return
        Speaker.stop()
        v.stop()
        wakeRunning = false
        voiceTurn = true
        setState(State.LISTEN)
        v.start(false, -1)
    }

    /** Убирает сообщение и всё после него, возвращает текст, чтобы его поправить. */
    fun editFrom(m: Msg): String? {
        val i = messages.indexOfFirst { it === m }
        if (i < 0) return null
        val t = m.text
        if (Imgs.hasImage(t) || t.startsWith("📎")) return null
        while (messages.size > i) messages.removeAt(messages.size - 1)
        if (messages.isEmpty()) clearCurrent() else {
            persist()
            for (l in listeners) l.onChanged()
        }
        return t
    }

    /** Ответить ещё раз на последний текстовый вопрос. */
    fun regenerate() {
        if (state != State.IDLE) return
        var i = messages.size - 1
        while (i >= 0 && messages[i].role != "u") i--
        if (i < 0) return
        val t = messages[i].text
        if (Imgs.hasImage(t) || t.startsWith("📎")) {
            notice("Повторить можно только текстовый запрос")
            return
        }
        while (messages.size > i) messages.removeAt(messages.size - 1)
        submit(t, false)
    }

    fun deleteMessage(m: Msg) {
        messages.remove(m)
        if (messages.isEmpty()) {
            clearCurrent()
        } else {
            persist()
            for (l in listeners) l.onChanged()
        }
    }

    /** Что произнести вслух: без галочек и без длинных списков. */
    fun speakable(answer: String): String {
        if (Imgs.hasImage(answer)) return "Готово"
        val lines = answer.split("\n").map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("🧠") }
        if (lines.isEmpty()) return ""
        val sb = StringBuilder()
        for (ln in lines) {
            val bad = ln.startsWith("✗") || ln.startsWith("⚠")
            val clean = ln.removePrefix("✓").removePrefix("✗").removePrefix("⚠").trim()
            if (clean.isEmpty()) continue
            sb.append(clean)
            if (!clean.endsWith(".") && !clean.endsWith("!") && !clean.endsWith("?")) sb.append('.')
            sb.append(' ')
            if (bad) break
        }
        val s = sb.toString().trim()
        return if (s.length > 420) s.take(420).substringBeforeLast(' ') + "." else s
    }

    private fun finishTurn(answer: String, byVoice: Boolean) {
        val prefs = Prefs(ctx())
        val say = prefs.speak && (byVoice || prefs.speakAlways)
        val sp = if (say) speakable(answer) else ""
        if (sp.isNotEmpty()) {
            setState(State.SPEAK)
            Speaker.say(sp) { afterSpeech(byVoice) }
        } else {
            afterSpeech(byVoice)
        }
    }

    private fun afterSpeech(byVoice: Boolean) {
        val prefs = Prefs(ctx())
        if (state == State.IDLE && !Speaker.speaking && voice?.isActive == true) return
        if (byVoice && prefs.continueVoice) {
            // дослушиваем следующую команду
            setState(State.LISTEN)
            voiceTurn = true
            voice?.start(false, -1)
            return
        }
        setState(State.IDLE)
        if (wakeOn) main.postDelayed({ resumeWake() }, 600L)
    }

    // ---------- слово вызова ----------

    fun setWake(on: Boolean) {
        wakeOn = on
        if (on) {
            if (state == State.IDLE) resumeWake()
        } else {
            if (wakeRunning) {
                wakeRunning = false
                voice?.release()
            }
        }
    }

    private fun resumeWake() {
        if (!wakeOn || state != State.IDLE || wakeRunning) return
        val v = voice ?: return
        wakeRunning = true
        v.start(true, -1)
    }

    private fun onWakeHeard(t: String) {
        wakeRunning = false
        val prefs = Prefs(ctx())
        val own = prefs.wakeWords.split(",", ";").map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        val words = own + Persona.wakeWords()
        val low = t.lowercase().replace('ё', 'е')
        var idx = -1
        var len = 0
        for (w in words) {
            var k = low.indexOf(w)
            // имя голоса засчитываем только целым словом: «астра», но не «астрахань»
            if (w in Persona.wakeWords() && k >= 0) {
                k = Regex("(?<![а-яa-z])" + Regex.escape(w) + "(?![а-яa-z])").find(low)?.range?.first ?: -1
            }
            if (k >= 0 && (idx < 0 || k < idx)) {
                idx = k
                len = w.length
            }
        }
        if (idx < 0) {
            // нечёткое совпадение по первому слову
            val first = low.split(" ").firstOrNull() ?: ""
            if (first.isNotEmpty() && words.any { Fuzzy.score(first, it) >= 80 }) {
                idx = 0
                len = first.length
            }
        }
        if (idx < 0) {
            resumeWake()
            return
        }
        val rest = t.substring(minOf(t.length, idx + len)).trim().trimStart(',', '.', '!', ' ')
        if (rest.length >= 2) {
            voiceTurn = true
            setState(State.LISTEN)
            submit(rest, true)
        } else if (prefs.speak) {
            // позвали только по имени: отвечаем и слушаем команду
            setState(State.SPEAK)
            Speaker.say(Persona.ack()) { listen() }
        } else {
            listen()
        }
    }
}
