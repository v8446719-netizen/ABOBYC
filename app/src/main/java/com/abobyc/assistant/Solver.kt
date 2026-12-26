package com.abobyc.assistant

import android.content.Context

/** «Реши сам»: читает задание на экране (текст и снимок), решает и нажимает или вводит ответы. */
object Solver {
    private val verb = Regex("(?:^|\\s)(?:реши|решай|решить|пройди|пройти|ответь|отвечай|ответить)(?![а-я])")
    private val act = Regex(
        "нажми|выбери|отметь|введи|заполни|(?:сам|сама)(?![а-я])|все вопросы|всё|все задани|тест|викторин|опрос|кроссворд|пройди"
    )

    fun match(raw: String): Boolean {
        val t = raw.lowercase().replace('ё', 'е')
        return verb.containsMatchIn(t) && act.containsMatchIn(t) && !t.contains("сообщени")
    }

    fun run(ctx: Context, prefs: Prefs, text: String, say: (String) -> Unit): String {
        if (!prefs.visualControl) return "Визуальное управление выключено: Настройки → Управление телефоном."
        if (AbobycAccess.inst == null) return "Включите службу доступности ABOBYC: Настройки → Управление телефоном → Разрешения."
        say("Смотрю задание и решаю…")
        val goal = "Реши задание или вопросы на экране самостоятельно и дай ответы так, как просил пользователь: «" + text + "»."
        val r = Agent.run(ctx, prefs, goal, 40, true, say, true)
        return (if (r.ok) "✓ " else "✗ ") + r.msg
    }
}
