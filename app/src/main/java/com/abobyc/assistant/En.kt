package com.abobyc.assistant

/**
 * Английские команды. Разбор команд написан для русского, поэтому простые английские фразы
 * переводятся в русские. Текст сообщений и названия не меняются. Всё незнакомое уходит дальше как есть (к ИИ).
 */
object En {
    private val I = RegexOption.IGNORE_CASE

    private class R(pattern: String, val make: (List<String>) -> String) {
        val re = Regex("^(?:$pattern)$", RegexOption.IGNORE_CASE)
    }

    private val family = mapOf("mom" to "маме", "mum" to "маме", "dad" to "папе")
    private fun who(s: String): String = family[s.lowercase().removePrefix("my ")] ?: s

    private val rules = listOf(
        R("(?:turn|switch) on (?:the )?(?:flashlight|torch)|(?:flashlight|torch) on") { "включи фонарик" },
        R("(?:turn|switch) off (?:the )?(?:flashlight|torch)|(?:flashlight|torch) off") { "выключи фонарик" },
        R("set (?:an |the )?alarm (?:for |at )?(\\d{1,2})(?:[:.](\\d{2}))?") { "поставь будильник на " + it[1] + ":" + it[2].ifEmpty { "00" } },
        R("(?:set (?:the )?)?brightness (?:to |at )?(\\d{1,3})%?") { "яркость на " + it[1] },
        R("(?:set (?:the )?)?volume (?:to |at )?(\\d{1,3})%?") { "громкость на " + it[1] },
        R("(?:lower|decrease) (?:the )?brightness|brightness down") { "убавь яркость" },
        R("(?:raise|increase) (?:the )?brightness|brightness up") { "прибавь яркость" },
        R("(?:lower|decrease) (?:the )?volume|volume down") { "убавь громкость" },
        R("(?:raise|increase) (?:the )?volume|volume up") { "прибавь громкость" },
        R("set (?:a )?timer (?:for )?(\\d+) min(?:ute)?s?") { "поставь таймер на " + it[1] + " минут" },
        R("remind me in (\\d+) min(?:ute)?s? to (.+)") { "напомни через " + it[1] + " минут " + it[2] },
        R("open (?:the )?camera") { "открой камеру" },
        R("open wi-?fi(?: settings)?") { "открой wifi" },
        R("(?:open|launch) (.+)") { "открой " + it[1] },
        R("call (.+)") { "позвони " + who(it[1]) },
        R("(?:write|text|message) (\\S+) (.+)") { "напиши " + who(it[1]) + " " + it[2] },
        R("what(?:'s| is) on (?:the |my )?screen") { "что на экране" },
        R("remember (?:to )?(.+)") { "запомни " + it[1] },
        R("show (?:my )?notes") { "покажи заметки" },
        R("(?:google|search(?: for)?) (.+)") { "найди в гугле " + it[1] },
        R("next (?:track|song)") { "следующий трек" },
        R("pause(?: the music)?") { "пауза" },
        R("(?:go )?home") { "домой" },
        R("(?:go )?back") { "назад" },
        R("recent apps|recents") { "недавние" },
        R("(?:take a )?screenshot") { "скриншот" },
        R("scroll down") { "прокрути вниз" },
        R("scroll up") { "прокрути вверх" },
        R("(?:tap|click|press)(?: on)? (.+)") { "нажми на " + it[1] },
        R("type (.+)") { "введи текст " + it[1] },
        R("(?:turn on )?do not disturb(?: on)?") { "включи не беспокоить" },
        R("what time is it|what(?:'s| is) the time") { "который час" },
        R("(?:what(?:'s| is) )?(?:the )?battery(?: level)?|how much battery(?: do i have)?") { "сколько заряда" },
        R("what(?:'s| is) the weather(?: like)? in (.+)") { "какая погода в " + it[1] },
        R("what(?:'s| is) the weather(?: like)?(?: today)?") { "какая погода" },
        R("(?:navigate|directions|route) to (.+)") { "проложи маршрут до " + it[1] },
        R("find (?:a |an )?(.+?) nearby") { "найди рядом " + it[1] },
        R("play (.+)") { "включи песню " + it[1] },
        R("what can you do|help") { "что ты умеешь" },
        R("turn (?:it )?off") { "выключи" }
    )

    private val verbs = "turn|switch|set|open|launch|call|write|text|message|remind|play|take|scroll|tap|click|type|search|google|next|pause"
    private val split = Regex("\\s*(?:[,;]\\s*(?:and )?|\\s+and then\\s+|\\s+then\\s+|\\s+and\\s+(?=(?:$verbs)\\b))", I)
    private val cyr = Regex("[а-яё]", I)

    private fun one(part: String): String? {
        val p = part.trim().trimEnd('.', '!', '?').replace('’', '\'').replace(Regex("^(?:please|hey)[, ]+", I), "")
        for (r in rules) {
            val m = r.re.find(p) ?: continue
            return r.make(m.groupValues)
        }
        return null
    }

    fun command(text: String): String {
        val t = text.trim()
        // только чисто английские фразы: русские проходят без изменений
        if (t.isEmpty() || cyr.containsMatchIn(t)) return text
        // сообщение диктуется целиком, его по запятым не режем
        if (Regex("^(?:write|text|message|type|remind|remember)\\b.*", I).matches(t)) return one(t) ?: text
        val parts = split.split(t).filter { it.isNotBlank() }
        val out = parts.map { one(it) ?: return text }
        return if (out.isEmpty()) text else out.joinToString(", ")
    }
}
