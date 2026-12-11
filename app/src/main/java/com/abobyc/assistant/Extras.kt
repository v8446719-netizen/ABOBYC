package com.abobyc.assistant

import android.content.Context

/** Любой порядок слов, удаление приложений, монетка и кубик. */
object Extras {
    private const val VERB = "найди|поищи|загугли|открой|закрой|включи|выключи|поставь|установи|удали|удалить|снеси|позвони|покажи|нажми|прокрути|посчитай"

    private val forms = mapOf(
        "найди" to "найти|найду|ищи", "открой" to "открыть|открою|открывай|запусти|запустить",
        "включи" to "включить|включу|включай", "выключи" to "выключить|выключу",
        "поставь" to "поставить|поставлю", "удали" to "удалить|удалю|удаляй|снести|снеси",
        "позвони" to "позвонить|позвоню", "покажи" to "показать"
    )

    /** «удалю ютуб», «ютуб открыть» -> основная форма глагола в начале или в конце */
    private fun normalize(text: String): String {
        val w = text.trim().trimEnd('.', '!', '?').split(" ").toMutableList()
        for (i in listOf(0, w.lastIndex).distinct()) {
            val low = w[i].lowercase()
            val main = forms.entries.firstOrNull { low in it.value.split("|") }?.key
            if (main != null) w[i] = main
        }
        return w.joinToString(" ")
    }

    /** «что такое собака найди» -> «найди что такое собака» */
    fun reorder(raw: String): String {
        val text = normalize(raw)
        val t = text
        if (Regex("^(?:$VERB|напиши|отправь|скинь|напомни|введи)(?![а-я])", RegexOption.IGNORE_CASE).containsMatchIn(t)) return text
        val m = Regex("^(.+?)[, ]+($VERB)(?:[ ]+пожалуйста)?$", RegexOption.IGNORE_CASE).find(t) ?: return text
        return m.groupValues[2] + " " + m.groupValues[1]
    }

    /** Нажимает «ОК» только в системном окне удаления и только для названного приложения. */
    private fun confirm(label: String) {
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            val s = AbobycAccess.inst ?: return@postDelayed
            val root = s.rootInActiveWindow ?: return@postDelayed
            if (root.packageName?.toString()?.contains("packageinstaller") != true) return@postDelayed
            if (root.findAccessibilityNodeInfosByText(label).isEmpty()) return@postDelayed
            if (!s.clickText("ОК") && !s.clickText("OK")) s.clickText("Удалить")
        }, 1500L)
    }

    fun handle(ctx: Context, text: String, done: (String) -> Unit): Boolean {
        val t = text.trim().trimEnd('.', '!', '?').lowercase()
        val sure = Regex("[, ]+(?:я )?подтверждаю$")
        val del = Regex("^(?:удали|удалить|снеси)\\s+(?:приложение|игру)\\s+(.+)$").find(t.replace(sure, ""))
        when {
            del != null -> {
                val reply = Exec.uninstall(ctx, del.groupValues[1])
                done(reply)
                if (sure.containsMatchIn(t) && reply.startsWith("🗑")) confirm(reply.substringAfter('«').substringBefore('»'))
            }
            // «удали ютуб» без слова «приложение»: только если такое приложение есть
            t.startsWith("удали ") && !Regex("будильник|заметк|напомин|таймер|сценари|контакт|сообщени|чат|истори|фото").containsMatchIn(t) -> {
                val name = t.replace(sure, "").removePrefix("удали ").trim()
                val reply = Exec.uninstall(ctx, name)
                if (!reply.startsWith("🗑")) return false
                done(reply)
                if (sure.containsMatchIn(t)) confirm(reply.substringAfter('«').substringBefore('»'))
            }
            t.matches(Regex("(?:подбрось|брось|кинь) монет(?:ку|у)")) -> done("🪙 " + listOf("Орёл!", "Решка!").random())
            t.matches(Regex("(?:брось|кинь) кубик")) -> done("🎲 Выпало " + (1..6).random())
            else -> return false
        }
        return true
    }
}
