package com.abobyc.assistant

import android.content.Context

/**
 * Помощник в чатах других приложений: читает последнее входящее сообщение с экрана,
 * пишет на него ответ (решает задачу, отвечает по смыслу), вводит в поле и, если нужно, отправляет.
 */
object ChatAssist {
    class Cmd(val kind: String, val instr: String, val send: Boolean, val lang: String)

    private class Bub(val text: String, val incoming: Boolean, val top: Int, val bottom: Int)

    private val timeRe = Regex("^\\d{1,2}[:.]\\d{2}(?:\\s?[AaPp][Mm])?$")
    private val skipRe = Regex("^(?:сегодня|вчера|онлайн|в сети|печатает.*|был\\(а\\).*|ответить|сообщение|message|изменено|прочитано)$", RegexOption.IGNORE_CASE)
    private val replyVerb = Regex("^(?:ответь|ответить|реши|решить|ответ|напиши ответ|набери ответ|сделай ответ|составь ответ)(?![а-я])")
    private val replyAbout = Regex("сообщени|вопрос|письм|смс|последн|на это|на него|на нее|ему|ей|им |собеседник")
    private val readRe = Regex("^(?:прочитай|прочти|озвучь|что (?:мне )?написал[аи]?|что (?:мне )?пишут|что в последнем сообщении|покажи последнее сообщение)")
    private val trRe = Regex("^(?:переведи|перевод)\\s+(?:мне\\s+)?(?:последнее\\s+)?(?:входящее\\s+)?сообщение(?:\\s+на\\s+([а-я]+))?$")

    fun match(raw: String): Cmd? {
        val t = raw.trim().trimEnd('.', '!', '?').lowercase().replace('ё', 'е')
        if (t.isEmpty()) return null
        val send = Regex("(?:^|\\s)(?:и\\s+)?(?:отправь|отправить|отправляй|пошли|скинь)(?:\\s|$)").containsMatchIn(t) &&
            !Regex("не\\s+отправ").containsMatchIn(t)
        if (replyVerb.containsMatchIn(t) && replyAbout.containsMatchIn(t)) return Cmd("reply", raw.trim(), send, "")
        val tr = trRe.find(t)
        if (tr != null) return Cmd("translate", raw.trim(), false, tr.groupValues[1].ifEmpty { "русский" })
        if (readRe.containsMatchIn(t) && (t.contains("сообщени") || t.contains("написал") || t.contains("пишут"))) return Cmd("read", raw.trim(), false, "")
        return null
    }

    /** Все сообщения чата на экране сверху вниз. */
    private fun screenMessages(ctx: Context, acc: AbobycAccess, field: ANode?, nodes: List<ANode>): List<Bub> {
        val w = ctx.resources.displayMetrics.widthPixels
        val h = ctx.resources.displayMetrics.heightPixels
        val limit = if (field != null) field.b.top else (h * 0.9f).toInt()
        val out = ArrayList<Bub>()
        for (n in nodes) {
            if (n.editable) continue
            val t = n.text.trim()
            if (t.length < 2) continue
            if (n.b.top < h * 0.09f) continue
            if (n.b.bottom > limit + 6) continue
            if (timeRe.matches(t) || skipRe.matches(t)) continue
            val cx = (n.b.left + n.b.right) / 2
            out.add(Bub(t, cx < w * 0.5f, n.b.top, n.b.bottom))
        }
        return out.sortedBy { it.top }
    }

    /** Последнее входящее сообщение (несколько подряд идущих кусков склеиваются). */
    private fun lastIncoming(l: List<Bub>): String {
        var i = l.size - 1
        while (i >= 0 && !l[i].incoming) i--
        if (i < 0) return ""
        val parts = ArrayList<String>()
        var top = l[i].top
        parts.add(l[i].text)
        var j = i - 1
        while (j >= 0 && l[j].incoming && l[j].bottom >= top - 36) {
            parts.add(0, l[j].text)
            top = l[j].top
            j--
        }
        return parts.joinToString("\n")
    }

    private fun contextText(l: List<Bub>): String {
        val sb = StringBuilder()
        for (b in l.takeLast(7)) {
            sb.append(if (b.incoming) "Собеседник: " else "Я: ").append(b.text.take(300)).append('\n')
        }
        return sb.toString().trim()
    }

    private fun cleanAnswer(s0: String): String {
        var s = s0.trim()
        s = s.replace(Regex("^(?:ответ|мой ответ|ответ от моего имени)\\s*:\\s*", RegexOption.IGNORE_CASE), "")
        if (s.length > 1 && ((s.startsWith("«") && s.endsWith("»")) || (s.startsWith("\"") && s.endsWith("\"")))) {
            s = s.substring(1, s.length - 1).trim()
        }
        return s
    }

    fun run(ctx: Context, prefs: Prefs, c: Cmd, say: (String) -> Unit): String {
        if (!prefs.visualControl) return "Визуальное управление выключено: Настройки → Управление телефоном."
        val acc = AbobycAccess.inst ?: return "Включите службу доступности ABOBYC: Настройки → Управление телефоном → Разрешения."
        if (!Gram.waitOtherApp(ctx, acc, say)) return "Не увидел другого приложения. Откройте чат, где нужно ответить, и повторите команду."
        val nodes = acc.nodes()
        val field = acc.firstEditable(nodes)
        val list = screenMessages(ctx, acc, field, nodes)
        val last = lastIncoming(list)
        if (last.isEmpty()) return "Не вижу входящих сообщений на экране. Откройте чат и прокрутите вниз."

        if (c.kind == "read") return "💬 " + last
        if (c.kind == "translate") {
            say("Перевожу сообщение…")
            val r = Ai.complete(prefs, "Переведи сообщение на " + c.lang + " язык. Верни ТОЛЬКО перевод, без пояснений.", emptyList(), last, null, 30000L)
            val t = r.first?.trim() ?: return "⚠ " + (r.second ?: "Не получилось перевести")
            return "💬 " + last + "\n🌐 " + cleanAnswer(t)
        }

        if (field == null) return "Не вижу поля ввода: откройте чат с перепиской."
        say("Читаю: «" + last.take(60) + "»")
        val sys = "Ты помогаешь пользователю отвечать в мессенджере от его имени. Пиши коротко и естественно, как человек в чате: " +
            "на языке собеседника (по умолчанию по-русски), без кавычек, без подписи и пояснений. " +
            "Если во входящем сообщении вопрос или задача (вычисление, факт) — реши и дай ответ. Если там просьба — ответь по смыслу. " +
            "Выполняй указание пользователя о тоне и содержании. Верни ТОЛЬКО текст ответа."
        val user = "Переписка (сверху старые):\n" + contextText(list) + "\n\nПоследнее входящее сообщение:\n" + last +
            "\n\nУказание пользователя: " + c.instr
        val r = Ai.complete(prefs, sys, emptyList(), user, null, 35000L)
        val raw = r.first?.trim()
        if (raw.isNullOrEmpty()) return "💬 " + last + "\n⚠ " + (r.second ?: "ИИ не ответил")
        val answer = cleanAnswer(raw)
        if (answer.isEmpty()) return "💬 " + last + "\n⚠ ИИ вернул пустой ответ"
        if (!acc.setText(field.info, answer)) return "💬 " + last + "\n✍️ " + answer + "\n✗ Не смог ввести текст в поле"
        val head = "💬 " + last + "\n✍️ " + answer
        if (!c.send) return head + "\n✓ Набрал ответ в поле, не отправляю. Скажите «отправь», когда нужно."
        if (!Confirm.gate(prefs, answer, Exec.labelOf(ctx, acc.foreground()))) {
            return head + "\n✗ Не отправил. Текст остался в поле."
        }
        acc.settle(400L)
        return head + "\n" + (if (acc.pressSend()) "✓ Отправил" else "✗ Не нашёл кнопку отправки")
    }
}
