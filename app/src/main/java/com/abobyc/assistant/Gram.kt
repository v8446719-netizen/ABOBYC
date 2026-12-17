package com.abobyc.assistant

import android.content.Context

/** Грамматика и перевод: исправляет и переводит текст в поле ввода другого приложения. */
object Gram {
    class Cmd(val mode: String, val arg: String)

    private val langs = listOf(
        "англ" to "английский", "нем" to "немецкий", "франц" to "французский", "испан" to "испанский",
        "итал" to "итальянский", "китай" to "китайский", "япон" to "японский", "турец" to "турецкий",
        "украин" to "украинский", "польск" to "польский", "португал" to "португальский", "русск" to "русский",
        "корей" to "корейский", "араб" to "арабский", "казах" to "казахский"
    )

    private val fixFirst = setOf("исправь", "поправь", "проверь", "вычитай", "отредактируй", "исправить", "проверить", "исправьте")
    private val fixRest = setOf(
        "мне", "тут", "здесь", "это", "весь", "мой", "все", "всё", "текст", "ошибки", "орфографию", "грамматику",
        "пунктуацию", "написанное", "сообщение", "опечатки", "в", "поле", "сообщении", "тексте", "строке",
        "пожалуйста", "его", "и"
    )
    private val trRe = Regex(
        "^(?:переведи|перевести|переведите|напиши|набери|перепиши|сделай перевод)\\s+(?:мне\\s+)?" +
            "(?:(?:весь|мой|этот|это|его|всё|все|то же|тот же)\\s+)*(?:(?:текст|написанное|сообщение|поле)\\s+)?" +
            "(?:из поля\\s+)?(?:на|в)\\s+([а-я]+)(?:\\s+язык[а-я]*)?$"
    )
    private val styleRe = Regex(
        "^(?:сделай|перепиши|напиши|переформулируй)\\s+(?:(?:это|его|текст|сообщение|мне)\\s+)*" +
            "(короче|длиннее|вежливее|вежливо|дружелюбнее|дружелюбно|формальнее|официально|проще|мягче|веселее|с юмором|красивее|лучше|грубее|убедительнее|подробнее)$"
    )

    fun match(raw: String): Cmd? {
        val t = raw.trim().trimEnd('.', '!', '?').lowercase().replace('ё', 'е')
        if (t.isEmpty()) return null
        val words = t.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words[0] in fixFirst && words.drop(1).all { it in fixRest }) return Cmd("fix", "")
        val m = trRe.find(t)
        if (m != null) {
            val tok = m.groupValues[1]
            val lang = langs.firstOrNull { tok.startsWith(it.first) }
            if (lang != null) return Cmd("translate", lang.second)
        }
        val s = styleRe.find(t)
        if (s != null) return Cmd("style", s.groupValues[1])
        return null
    }

    private const val SYS_FIX = "Ты корректор. Исправь орфографию, пунктуацию и грамматику в тексте. Сохрани смысл, стиль, язык, " +
        "эмодзи, имена и переносы строк. Не добавляй ничего от себя. Верни ТОЛЬКО исправленный текст, без кавычек и пояснений."

    private fun clean(s0: String): String {
        var s = s0.trim()
        if (s.startsWith("```")) s = s.removePrefix("```").substringAfter('\n', s).removeSuffix("```").trim()
        val first = s.lines().firstOrNull()?.trim() ?: ""
        if (Regex("^(?:исправленный текст|перевод|результат|текст)\\s*:\\s*$", RegexOption.IGNORE_CASE).matches(first)) {
            s = s.lines().drop(1).joinToString("\n").trim()
        }
        if (s.length > 1 && ((s.startsWith("«") && s.endsWith("»")) || (s.startsWith("\"") && s.endsWith("\"")))) {
            s = s.substring(1, s.length - 1).trim()
        }
        return s
    }

    /** Простая очистка без ИИ: пробелы, пробел после запятой, заглавная в начале. */
    fun localFix(s0: String): String {
        var s = s0.replace(Regex("[ \\t]+"), " ").trim()
        s = s.replace(Regex(" +([,.!?;:])"), "$1")
        s = s.replace(Regex("([,;])(?=[^\\s\\d])"), "$1 ")
        if (s.isNotEmpty()) s = s.substring(0, 1).uppercase() + s.substring(1)
        return s
    }

    private fun similar(a: String, b: String): Boolean {
        val wa = a.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 1 }
        if (wa.isEmpty()) return true
        val wb = b.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 1 }.toSet()
        val hit = wa.count { wb.contains(it) }
        return hit.toFloat() / wa.size.toFloat() >= 0.5f
    }

    /** Автоисправление диктовки перед отправкой. Если ИИ недоступен — только простая очистка. */
    fun dictation(prefs: Prefs, text: String): String {
        if (!prefs.autoFix || !prefs.gramOn) return text
        val t = text.trim()
        if (t.length < 3) return t
        var out = localFix(t)
        if (prefs.ai && t.split(" ").size >= 3) {
            try {
                val r = Ai.complete(prefs, SYS_FIX, emptyList(), out, null, 9000L)
                val a = r.first?.trim()
                if (!a.isNullOrBlank()) {
                    val c = clean(a)
                    if (c.isNotBlank() && c.length < out.length * 2 + 20 && similar(out, c)) out = c
                }
            } catch (e: Exception) {
            }
        }
        return out
    }

    /** Для поля ввода в самом ABOBYC: (результат, ошибка). */
    fun process(prefs: Prefs, mode: String, arg: String, src: String): Pair<String?, String?> {
        val sys = when (mode) {
            "translate" -> "Переведи текст на $arg язык. Сохрани тон, эмодзи, имена и переносы строк. Верни ТОЛЬКО перевод, без кавычек и пояснений."
            "style" -> "Перепиши текст так: $arg. Сохрани смысл и язык. Верни ТОЛЬКО новый текст, без кавычек и пояснений."
            else -> SYS_FIX
        }
        if (!prefs.ai) {
            return if (mode == "fix") Pair(localFix(src), null) else Pair(null, "ИИ выключен: Настройки → ИИ")
        }
        val r = Ai.complete(prefs, sys, emptyList(), src.take(4000), null, 30000L)
        val t = r.first?.trim()
        if (t.isNullOrEmpty()) {
            return if (mode == "fix") Pair(localFix(src), null) else Pair(null, r.second ?: "ИИ не ответил")
        }
        return Pair(clean(t), null)
    }

    private fun fieldText(n: ANode): String {
        val i = n.info
        if (i.isShowingHintText) return ""
        return i.text?.toString() ?: ""
    }

    /** Ждёт, пока на экране окажется другое приложение (если команда пришла из чата ABOBYC). */
    fun waitOtherApp(ctx: Context, acc: AbobycAccess, say: (String) -> Unit): Boolean {
        var fg = acc.foreground()
        if (fg.isNotEmpty() && fg != ctx.packageName) return true
        say("Откройте нужный чат или поле — работаю через несколько секунд")
        for (k in 0 until 8) {
            Thread.sleep(1000L)
            fg = acc.foreground()
            if (fg.isNotEmpty() && fg != ctx.packageName) {
                acc.settle(700L)
                return true
            }
        }
        return false
    }

    fun run(ctx: Context, prefs: Prefs, cmd: Cmd, say: (String) -> Unit): String {
        if (!prefs.gramOn) return "Грамматика и перевод выключены: Настройки → Память и текст."
        val acc = AbobycAccess.inst ?: return "Включите службу доступности ABOBYC: Профиль → Разрешения Android."
        if (!prefs.visualControl) return "Визуальное управление выключено: Настройки → Управление телефоном."
        if (!waitOtherApp(ctx, acc, say)) return "Не увидел другого приложения. Откройте чат с текстом и повторите команду."
        val field = acc.firstEditable(acc.nodes()) ?: return "Не вижу поля ввода на экране."
        val src = fieldText(field)
        if (src.isBlank()) return "В поле пока ничего не написано."
        say(if (cmd.mode == "fix") "Проверяю текст…" else if (cmd.mode == "translate") "Перевожу на " + cmd.arg + "…" else "Переписываю…")
        val r = process(prefs, cmd.mode, cmd.arg, src)
        val res = r.first ?: return "⚠ " + (r.second ?: "Не получилось")
        if (cmd.mode == "fix" && res == src) return "✓ Ошибок не нашёл"
        if (!acc.setText(field.info, res)) return "✗ Не смог заменить текст в поле"
        val label = if (cmd.mode == "fix") "Исправил" else if (cmd.mode == "translate") "Перевёл на " + cmd.arg else "Переписал"
        return "Было: «" + src.take(140) + "»\nСтало: «" + res.take(140) + "»\n✓ " + label + ". Не отправлял."
    }
}
