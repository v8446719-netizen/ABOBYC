package com.abobyc.assistant

import java.net.URLEncoder

/**
 * Поиск в интернете открываем сразу ссылкой, без нажатий по экрану:
 * так он работает на любом телефоне и в любом браузере.
 */
object WebFind {
    class Query(val text: String, val engine: String) {
        fun url(): String {
            val q = URLEncoder.encode(text, "UTF-8")
            return if (engine == "google") "https://www.google.com/search?q=$q" else "https://yandex.ru/search/?text=$q"
        }
    }

    private const val VERB = "(?:найди|найти|поищи|поискать|ищи|загугли|погугли|гугли)"
    private const val ENGINE = "(?:в|во|на)\\s+(яндексе|яндекс|гугле|гугл|google|yandex|интернете|интернет|инете|браузере|сети)"

    /** Слова-паразиты: «гляди, мне надо открыть наверное…». */
    private const val FILL = "гляди|смотри|слушай|короче|ну|так|вот|а|эм+|пожалуйста|давай|мне|надо|нужно|хочу|бы|наверное|наверно|можешь|можно"
    private val lead = Regex("^(?:(?:$FILL)[,\\s]+)+", RegexOption.IGNORE_CASE)

    private val opened = Regex("^(?:открой|открыть|запусти|запустить|зайди в|зайти в)\\s*[,\\s]\\s*(?:(?:$FILL)[,\\s]+)*(яндекс|гугл|google|yandex|браузер)(?:\\s+браузер)?[,\\s]+(?:и\\s+)?(?:$VERB|напиши|введи|набери)[,\\s]+(?:(?:там|мне|пожалуйста)[,\\s]+)*(.+)$", RegexOption.IGNORE_CASE)
    private val before = Regex("^$VERB\\s+(?:мне\\s+)?$ENGINE\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val after = Regex("^$VERB\\s+(?:мне\\s+)?(.+?)\\s+$ENGINE$", RegexOption.IGNORE_CASE)
    private val named = Regex("^$ENGINE\\s+$VERB\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val plain = Regex("^$VERB\\s+(?:мне\\s+)?(.+)$", RegexOption.IGNORE_CASE)

    /** Это поиск внутри приложения, по карте или по телефону, а не в интернете. */
    private val inside = Regex(
        "(^|\\s)(чат\\S*|диалог\\S*|переписк\\S*|контакт\\S*|сообщени\\S*|канал\\S*|карт[еуы]|рядом|ближайш\\S*|ютуб\\S*|youtube|вк|вконтакте|" +
            "телеграм\\S*|ватсап\\S*|whatsapp|настройк\\S*|приложени\\S*|экран\\S*|кнопк\\S*|галере\\S*|файл\\S*|ошибк\\S*|уравнени\\S*|корен\\S*|корн\\S*|производн\\S*|интеграл\\S*|площад[ьи]|решени\\S*|тексте|фото|заметк\\S*|музык\\S*|песн\\S*|трек\\S*|телефоне)($|\\s)",
        RegexOption.IGNORE_CASE
    )
    private val chain = Regex("\\s+(?:и|а потом|затем)\\s+(?:напиши|отправь|открой|нажми|скинь|позвони|выбери|включи)(\\s|$)", RegexOption.IGNORE_CASE)

    fun match(raw: String, english: Boolean = false): Query? {
        val t = raw.trim().trimEnd('.', '!', '?').replace(Regex("\\s+"), " ")
        fun make(q: String, engine: String): Query? {
            val clean = q.trim().trim(',', ' ')
            if (clean.length < 2 || chain.containsMatchIn(clean)) return null
            val e = engine.lowercase()
            val google = e.startsWith("гугл") || e == "google" || (english && !e.startsWith("яндекс") && e != "yandex")
            return Query(clean, if (google) "google" else "yandex")
        }
        val c = t.replace(lead, "")
        opened.find(c)?.let { return make(it.groupValues[2], it.groupValues[1]) }
        before.find(c)?.let { return make(it.groupValues[2], it.groupValues[1]) }
        named.find(c)?.let { return make(it.groupValues[2], it.groupValues[1]) }
        after.find(c)?.let { return make(it.groupValues[1], it.groupValues[2]) }
        val p = plain.find(t) ?: return null
        val q = p.groupValues[1]
        if (inside.containsMatchIn(q) || q.startsWith("в ") || q.startsWith("на ") || q.contains('=')) return null
        return make(q, if (english) "google" else "yandex")
    }
}
