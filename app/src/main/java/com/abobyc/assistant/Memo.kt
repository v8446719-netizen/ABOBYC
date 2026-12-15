package com.abobyc.assistant

import java.util.Calendar

/** Сам запоминает факты из слов пользователя: имя, город, близких, вкусы, привычки. Всё хранится на телефоне. */
object Memo {
    private class Rule(val re: Regex, val key: String, val make: (MatchResult) -> String?)

    private val secret = Regex("парол|cvv|cvc|паспорт|снилс|номер карт|код из смс|\\bpin\\b|\\d{6,}", RegexOption.IGNORE_CASE)

    private fun cap(s: String): String = if (s.isEmpty()) s else s.substring(0, 1).uppercase() + s.substring(1)
    private fun tail(s: String): String = s.trim().trimEnd('.', '!', ',', ' ')

    private val rel = mapOf(
        "жену" to "Жена", "мужа" to "Муж", "маму" to "Мама", "папу" to "Папа", "сестру" to "Сестра",
        "брата" to "Брат", "дочь" to "Дочь", "сына" to "Сын", "подругу" to "Подруга", "друга" to "Друг",
        "девушку" to "Девушка", "парня" to "Парень", "бабушку" to "Бабушка", "дедушку" to "Дедушка"
    )

    private val ic = RegexOption.IGNORE_CASE
    private val rules = listOf(
        Rule(Regex("(?:меня зовут|мое имя|моё имя|зови меня)\\s+([А-ЯЁA-Zа-яёa-z-]{2,20})", ic), "Имя:") { "Имя: " + cap(it.groupValues[1]) },
        Rule(Regex("(?:я )?живу (в|во|на)\\s+([^.,!?\\n]{2,40})", ic), "Живёт") { "Живёт " + it.groupValues[1].lowercase() + " " + tail(it.groupValues[2]) },
        Rule(Regex("мой день рождения\\s+(?:—|-|это|в|:)?\\s*([^.,!?\\n]{3,30})", ic), "День рождения:") { "День рождения: " + tail(it.groupValues[1]) },
        Rule(Regex("(?:я )?(?:родился|родилась)\\s+([^.,!?\\n]{3,40})", ic), "Родился") { "Родился(ась) " + tail(it.groupValues[1]) },
        Rule(Regex("мне\\s+(\\d{1,2})\\s+(?:лет|год|года)(?![а-я])", ic), "Возраст:") {
            "Возраст: " + it.groupValues[1] + " (в " + Calendar.getInstance().get(Calendar.YEAR) + " г.)"
        },
        Rule(Regex("(?:я )?работаю\\s+([^.,!?\\n]{3,50})", ic), "Работает") { "Работает " + tail(it.groupValues[1]) },
        Rule(Regex("(?:я )?учусь\\s+([^.,!?\\n]{3,50})", ic), "Учится") { "Учится " + tail(it.groupValues[1]) },
        Rule(Regex("(?i:у меня (?:есть )?(собак[а-яё]*|кошк[а-яё]*|кот|пес|пёс|попугай[а-яё]*|хомяк[а-яё]*)(?:\\s+(?:по кличке|по имени|зовут))?)\\s*([А-ЯЁ][а-яё]{1,15})?"), "Питомец") {
            val n = it.groupValues[2]
            "Питомец: " + it.groupValues[1].lowercase() + (if (n.isNotEmpty()) " " + n else "")
        },
        Rule(Regex("(?:мою|моего|моих)?\\s*(жену|мужа|маму|папу|сестру|брата|дочь|сына|подругу|друга|девушку|парня|бабушку|дедушку)\\s+зовут\\s+([А-ЯЁ][а-яё]{1,20})"), "REL") {
            (rel[it.groupValues[1].lowercase()] ?: "Близкий") + ": " + it.groupValues[2]
        },
        Rule(Regex("(?:я )?(?:очень )?(?:люблю|обожаю)\\s+([^.,!?\\n]{3,50})", ic), "Любит") { m ->
            val v = tail(m.groupValues[1])
            if (Regex("тебя|вас|тебе").containsMatchIn(v)) null else "Любит " + v
        },
        Rule(Regex("(?:я )?не люблю\\s+([^.,!?\\n]{3,50})", ic), "Не любит") { "Не любит " + tail(it.groupValues[1]) },
        Rule(Regex("мне (?:очень )?нравится\\s+([^.,!?\\n]{3,50})", ic), "Нравится") { "Нравится " + tail(it.groupValues[1]) },
        Rule(Regex("мо[йяеё] любим[а-яё]+\\s+([а-яё]+)\\s*(?:—|-|это|:)?\\s+([^.,!?\\n]{2,40})", ic), "Любимое") {
            "Любимое (" + it.groupValues[1].lowercase() + "): " + tail(it.groupValues[2])
        },
        Rule(Regex("у меня аллергия на\\s+([^.,!?\\n]{3,40})", ic), "Аллергия") { "Аллергия на " + tail(it.groupValues[1]) },
        Rule(Regex("(?:я )?(встаю|ложусь)\\s+(?:обычно\\s+)?в\\s+(\\d{1,2}(?:[:.]\\d{2})?)", ic), "Режим") {
            (if (it.groupValues[1].lowercase().startsWith("вст")) "Встаёт" else "Ложится") + " в " + it.groupValues[2]
        }
    )

    /** Разбирает фразу и сохраняет новые факты. Возвращает то, что запомнено сейчас. */
    fun learn(prefs: Prefs, text: String): List<String> {
        val t = text.trim()
        if (t.isEmpty() || t.length > 240 || t.endsWith("?") || secret.containsMatchIn(t)) return emptyList()
        val found = ArrayList<Pair<String, String>>()
        for (r in rules) {
            val m = r.re.find(t) ?: continue
            val f = r.make(m) ?: continue
            if (f.length in 4..90) found.add(Pair(r.key, f))
        }
        if (found.isEmpty()) return emptyList()
        val mem = prefs.memory()
        val added = ArrayList<String>()
        for ((key, f) in found) {
            if (mem.any { it.equals(f, ignoreCase = true) }) continue
            // обновляем устаревшее: новый город, имя, возраст вместо прежних
            if (key != "REL" && key != "Любит" && key != "Не любит" && key != "Нравится" && key != "Питомец" && key != "Любимое") {
                mem.removeAll { it.startsWith(key) }
            }
            if (key == "REL") {
                val head = f.substringBefore(":") + ":"
                mem.removeAll { it.startsWith(head) }
            }
            mem.add(f)
            added.add(f)
        }
        if (added.isEmpty()) return emptyList()
        while (mem.size > 60) mem.removeAt(0)
        prefs.saveMemory(mem)
        return added
    }
}
