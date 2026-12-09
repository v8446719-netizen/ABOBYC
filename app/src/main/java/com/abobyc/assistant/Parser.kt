package com.abobyc.assistant

import java.util.Calendar
import java.util.Locale

/** Одно действие. kind — тип, arg/arg2 — текстовые параметры, n/n2 — числа. */
data class Act(
    val kind: String,
    val arg: String = "",
    val arg2: String = "",
    val n: Int = -1,
    val n2: Int = -1
)

/** Разбор русской фразы на список действий (без интернета и без ИИ). */
object Parser {
    private val RU = Locale("ru", "RU")
    private val I = RegexOption.IGNORE_CASE

    private const val VERBS =
        "включи|выключи|отключи|убавь|прибавь|увеличь|уменьши|поставь|установи|открой|запусти|позвони|набери|" +
            "напиши|отправь|найди|загугли|поищи|покажи|напомни|нажми|кликни|тапни|прокрути|пролистай|вернись|" +
            "сделай|заблокируй|введи|напечатай|скажи|верни|вруби|выруби|подключи|сними|сфотографируй|листай|" +
            "останови|продолжи|сделай"

    private val splitRe = Regex(
        "\\s*(?:[,;]|\\sи\\s+(?=(?:" + VERBS + ")(?:\\s|$))|\\sа потом\\s|\\sпотом\\s|\\sзатем\\s|\\sпосле этого\\s)\\s*",
        I
    )

    private val NUM = mapOf(
        "ноль" to 0, "один" to 1, "одна" to 1, "два" to 2, "две" to 2, "три" to 3, "четыре" to 4,
        "пять" to 5, "шесть" to 6, "семь" to 7, "восемь" to 8, "девять" to 9, "десять" to 10,
        "одиннадцать" to 11, "двенадцать" to 12, "тринадцать" to 13, "четырнадцать" to 14,
        "пятнадцать" to 15, "шестнадцать" to 16, "семнадцать" to 17, "восемнадцать" to 18,
        "девятнадцать" to 19, "двадцать" to 20, "тридцать" to 30, "сорок" to 40,
        "пятьдесят" to 50, "шестьдесят" to 60
    )

    fun parse(text: String): List<Act> {
        val clean = text.replace('ё', 'е').replace('Ё', 'Е').replace('\n', ',').trim()
        val stripped = stripWake(clean)
        val parts = stripped.split(splitRe).map { it.trim() }.filter { it.isNotEmpty() }
        val list = ArrayList<Act>()
        for (p in parts) list.add(one(p))
        if (list.isEmpty()) list.add(Act("UNKNOWN", text))
        return list
    }

    private fun stripWake(s: String): String {
        var t = s.replace(
            Regex("^(?:эй\\s+|привет\\s+|слушай\\s+|ну\\s+)?(?:кортекс|абобыч|абобич|абобик)[,.!\\s]*", I), ""
        )
        t = t.replace(Regex("\\s*пожалуйста\\s*", I), " ")
        return t.trim()
    }

    fun wordsToDigits(s: String): String {
        val toks = s.split(" ")
        val out = ArrayList<String>()
        var i = 0
        while (i < toks.size) {
            val v = NUM[toks[i]]
            if (v != null) {
                var total: Int = v
                if (v >= 20 && v % 10 == 0 && i + 1 < toks.size) {
                    val nx = NUM[toks[i + 1]]
                    if (nx != null && nx in 1..9) {
                        total = v + nx
                        i++
                    }
                }
                out.add(total.toString())
            } else {
                out.add(toks[i])
            }
            i++
        }
        return out.joinToString(" ")
    }

    /** Возвращает (часы, минуты) или null. */
    fun parseTime(l0: String): Pair<Int, Int>? {
        val s = wordsToDigits(l0)
        var h: Int
        var mi: Int
        val m1 = Regex("(\\d{1,2})[:.](\\d{2})").find(s)
        if (m1 != null) {
            h = m1.groupValues[1].toInt()
            mi = m1.groupValues[2].toInt()
        } else {
            val m2 = Regex(
                "(?:на|в|к)\\s+(\\d{1,2})(?:\\s*час[а-я]*)?(?:\\s+(\\d{1,2})(?:\\s*мин[а-я]*)?)?"
            ).find(s) ?: return null
            h = m2.groupValues[1].toInt()
            val g2 = m2.groupValues[2]
            mi = if (g2.isEmpty()) 0 else g2.toInt()
        }
        if (s.contains("вечера") || s.contains("дня")) {
            if (h < 12) h += 12
        } else if (s.contains("ночи")) {
            if (h == 12) h = 0
        }
        if (h !in 0..23 || mi !in 0..59) return null
        return Pair(h, mi)
    }

    /** Длительность в секундах: «5 минут», «полчаса», «на час». */
    fun parseDurationSec(l0: String): Int? {
        val l = wordsToDigits(l0)
        if (l.contains("полчаса")) return 1800
        val m = Regex("(\\d+)\\s*(секунд|сек|минут|мин|час|ч)").find(l)
        if (m != null) {
            val v = m.groupValues[1].toInt()
            val u = m.groupValues[2]
            return when {
                u.startsWith("с") -> v
                u.startsWith("м") -> v * 60
                else -> v * 3600
            }
        }
        if (Regex("(на|через) час").containsMatchIn(l)) return 3600
        if (Regex("(на|через) минуту").containsMatchIn(l)) return 60
        return null
    }

    fun delayUntil(h: Int, m: Int, tomorrow: Boolean): Int {
        val now = Calendar.getInstance()
        val t = Calendar.getInstance()
        t.set(Calendar.HOUR_OF_DAY, h)
        t.set(Calendar.MINUTE, m)
        t.set(Calendar.SECOND, 0)
        t.set(Calendar.MILLISECOND, 0)
        if (tomorrow) t.add(Calendar.DAY_OF_YEAR, 1)
        if (!t.after(now)) t.add(Calendar.DAY_OF_YEAR, 1)
        return ((t.timeInMillis - now.timeInMillis) / 1000L).toInt()
    }

    private fun firstNumber(l: String): Int? {
        val m = Regex("(\\d{1,3})").find(wordsToDigits(l))
        return m?.groupValues?.get(1)?.toInt()
    }

    private fun one(seg: String): Act {
        val l = seg.lowercase(RU)
        val off = Regex("^(выключи|отключи|выруби|убери|погаси|останови|отсоедини)").containsMatchIn(l)
        val onOff = if (off) 0 else 1
        val toggle = Regex("^(включи|выключи|отключи|вруби|выруби|подключи|отсоедини)").containsMatchIn(l)

        // Фонарик
        if (l.contains("фонар") || l.contains("вспышк")) return Act("TORCH", n = onOff)

        // Будильник
        if (l.contains("будильник")) {
            if (Regex("(отмени|удали|выключи|отключи|убери|покажи|открой)").containsMatchIn(l)) {
                return Act("ALARMS_UI")
            }
            val dl = wordsToDigits(l)
            if (Regex("через\\s+\\d+\\s*(час|мин|сек)|на\\s+\\d+\\s*(мин|сек)").containsMatchIn(dl)) {
                val d = parseDurationSec(dl)
                if (d != null) {
                    val c = Calendar.getInstance()
                    c.add(Calendar.SECOND, d)
                    return Act("ALARM", n = c.get(Calendar.HOUR_OF_DAY), n2 = c.get(Calendar.MINUTE))
                }
            }
            val t = parseTime(l) ?: return Act("ALARMS_UI")
            return Act("ALARM", n = t.first, n2 = t.second)
        }

        // Таймер
        if (l.contains("таймер")) {
            val d = parseDurationSec(l)
            return if (d != null) Act("TIMER", n = d) else Act("TIMER_UI")
        }

        // Напоминание
        if (l.contains("напомни")) {
            val l2 = wordsToDigits(l)
            var delay: Int? = null
            if (l2.contains("через")) delay = parseDurationSec(l2)
            if (delay == null) {
                val t = parseTime(l2)
                if (t != null) delay = delayUntil(t.first, t.second, l2.contains("завтра"))
            }
            var what = l2
            what = what.replace(Regex("напомни(\\s+мне)?"), " ")
            what = what.replace(
                Regex("через\\s+(?:\\d+\\s*)?(?:полчаса|секунд[а-я]*|сек|минут[а-я]*|мин|час[а-я]*|ч)"), " "
            )
            what = what.replace(
                Regex("(?:^|\\s)(?:в|на|к)\\s+\\d{1,2}(?:[:.]\\d{2})?(?:\\s*(?:утра|вечера|дня|ночи|час[а-я]*))?"), " "
            )
            what = what.replace(Regex("завтра|сегодня"), " ")
            what = what.replace(Regex("\\s+"), " ").trim()
            what = what.replace(Regex("^(?:(?:о том )?что|чтобы|о|об|про|мне|то)\\s+"), "").trim()
            if (what.isEmpty()) what = "Напоминание"
            return Act("REMIND", arg = what, n = delay ?: -1)
        }

        // Яркость
        if (l.contains("яркост")) {
            val num = firstNumber(l)
            if (num != null) return Act("BRIGHT_SET", n = num)
            if (Regex("убав|уменьш|темне|ниже|меньше|снизь|приглуш").containsMatchIn(l)) return Act("BRIGHT_DELTA", n = -25)
            if (Regex("прибав|увелич|ярче|выше|больше|повысь").containsMatchIn(l)) return Act("BRIGHT_DELTA", n = 25)
            if (Regex("макс|полная|на полную").containsMatchIn(l)) return Act("BRIGHT_SET", n = 100)
            if (Regex("мин|нулев").containsMatchIn(l)) return Act("BRIGHT_SET", n = 5)
            return Act("BRIGHT_DELTA", n = -25)
        }

        // Громкость
        if (l.contains("громк") || l.contains("звук") || l.contains("тише") || l.contains("громче")) {
            if (Regex("без звука|выключи звук|отключи звук|мут|замолч|убери звук").containsMatchIn(l)) {
                return Act("VOL_SET", n = 0)
            }
            val num = firstNumber(l)
            if (num != null) return Act("VOL_SET", n = num)
            if (Regex("макс|на полную").containsMatchIn(l)) return Act("VOL_SET", n = 100)
            if (Regex("тише|убав|уменьш|ниже|меньше|снизь").containsMatchIn(l)) return Act("VOL_DELTA", n = -20)
            if (Regex("громче|прибав|увелич|выше|больше|повысь").containsMatchIn(l)) return Act("VOL_DELTA", n = 20)
            if (l.contains("включи звук")) return Act("VOL_SET", n = 50)
            return Act("VOL_DELTA", n = -20)
        }

        // Системные переключатели
        if (Regex("wi-?fi|wi fi|вай\\s?-?фай|вайфай|ви\\s?-?фи|вифи").containsMatchIn(l)) {
            return Act("SETTING", "wifi", n = onOff)
        }
        if (toggle && Regex("мобильн.*(данн|интернет)|мобильный интернет|передач[а-я]* данных").containsMatchIn(l)) {
            return Act("SETTING", "data", n = onOff)
        }
        if (toggle && l.contains("интернет")) return Act("SETTING", "wifi", n = onOff)
        if (Regex("блютуз|блютус|блутуз|bluetooth|блю тус").containsMatchIn(l)) return Act("SETTING", "bt", n = onOff)
        if (Regex("авиарежим|режим полета|в самолет").containsMatchIn(l)) return Act("SETTING", "air", n = onOff)
        if (l.contains("не беспокоить")) return Act("DND", n = onOff)
        if (l.contains("экономи") && Regex("энерг|батаре|заряд").containsMatchIn(l)) {
            return Act("SETTING", "saver", n = onOff)
        }
        if (Regex("геолокац|местоположен|gps|гпс").containsMatchIn(l)) return Act("SETTING", "loc", n = onOff)
        if (l.contains("nfc") || l.contains("нфс")) return Act("SETTING", "nfc", n = onOff)

        // Музыка
        if (Regex("следующ[а-я]+ (трек|песн|композиц)|переключи (трек|песн)|^дальше$").containsMatchIn(l)) {
            return Act("MEDIA", "next")
        }
        if (Regex("предыдущ[а-я]+ (трек|песн|композиц)|прошл[а-я]+ (трек|песн)").containsMatchIn(l)) {
            return Act("MEDIA", "prev")
        }
        if (Regex("пауз|останови (музык|трек|песн|воспроизвед)|выключи музык|стоп музык").containsMatchIn(l)) {
            return Act("MEDIA", "pause")
        }
        if (Regex("включи (музык|песн|трек)|продолжи (музык|воспроизвед)|воспроизведи|играй").containsMatchIn(l)) {
            return Act("MEDIA", "play")
        }

        // Навигация (нужна служба доступности)
        if (Regex("^(?:(?:открой|покажи|вернись|перейди|иди)\\s+)?(?:домой|на главный экран|главный экран|на рабочий стол|рабочий стол)$")
                .containsMatchIn(l)
        ) return Act("NAV", "home")
        if (Regex("^(?:нажми\\s+)?(?:кнопку\\s+)?(?:назад|вернись|вернись назад)$").containsMatchIn(l)) return Act("NAV", "back")
        if (Regex("недавн|последние приложения|список приложений|переключатель приложений").containsMatchIn(l)) {
            return Act("NAV", "recents")
        }
        if (Regex("(открой|покажи|опусти|раскрой).*(шторк|уведомлен)").containsMatchIn(l)) return Act("NAV", "notif")
        if (Regex("^(заблокируй|выключи экран|погаси экран)").containsMatchIn(l)) return Act("NAV", "lock")
        if (Regex("скриншот|снимок экрана|сфотографируй экран").containsMatchIn(l)) return Act("NAV", "shot")
        if (Regex("^(прокрути|пролистай|листай|скролл)").containsMatchIn(l)) {
            return if (Regex("вверх|наверх|назад").containsMatchIn(l)) Act("SCROLL", "up") else Act("SCROLL", "down")
        }

        // Нажать на что-то по тексту
        val click = Regex("^(?:нажми|кликни|тапни|ткни|выбери)(?:\\s+(?:на|в))?\\s+(.+)$", I).find(seg)
        if (click != null) return Act("CLICK", click.groupValues[1].trim())

        // Ввести текст в поле
        val type = Regex("^(?:введи|напечатай|впиши|набери текст|напиши текст)\\s+(.+)$", I).find(seg)
        if (type != null) return Act("TYPE", type.groupValues[1].trim())

        // Позвонить
        val call = Regex("^(?:позвони|набери|вызови|звони)\\s+(?:на номер\\s+)?(?:в\\s+)?(.+)$", I).find(seg)
        if (call != null) return Act("CALL", call.groupValues[1].trim())

        // Написать сообщение
        val sms = Regex("^(?:напиши|отправь|скинь)\\s+(?:сообщение\\s+|смс\\s+)?(\\S+)\\s*(.*)$", I).find(seg)
        if (sms != null) {
            val body = sms.groupValues[2].replace(Regex("^(?:что|:)\\s*", I), "").trim()
            return Act("SMS", sms.groupValues[1].trim(), body)
        }

        // Открыть сайт
        val url = Regex(
            "^(?:открой|зайди на|перейди на)\\s+(?:сайт\\s+)?((?:https?://)?[a-z0-9-]+(?:\\.[a-z0-9-]+)+(?:/\\S*)?)$", I
        ).find(seg)
        if (url != null) return Act("URL", url.groupValues[1].trim())

        // Поиск
        val search = Regex(
            "^(?:найди|загугли|поищи|погугли)\\s+(?:мне\\s+)?(?:в\\s+(?:гугле|гугл|интернете|интернет|google|яндексе|сети)\\s+)?(.+)$", I
        ).find(seg)
        if (search != null) return Act("SEARCH", search.groupValues[1].trim())

        // Справки
        if (Regex("который час|сколько времени|сколько время|скажи время|текущее время").containsMatchIn(l)) return Act("TIME")
        if (Regex("какое (сегодня )?число|какой (сегодня )?день|какая (сегодня )?дата|сегодняшн[а-я]+ дат").containsMatchIn(l)) {
            return Act("DATE")
        }
        if (Regex("заряд|сколько процентов|уровень батареи|сколько батареи").containsMatchIn(l)) return Act("BATTERY")
        if (Regex("^(что ты умеешь|помощь|help|команды)$").containsMatchIn(l)) return Act("HELP")
        if (Regex("^(привет|здравствуй|здравствуйте|добрый день|добрый вечер|доброе утро|хай)").containsMatchIn(l)) {
            return Act("SAY", "Привет! Чем помочь?")
        }

        // Открыть приложение
        val open = Regex(
            "^(?:открой|запусти|включи|зайди в|зайди на|перейди в|покажи|открыть)\\s+(?:приложение\\s+)?(.+)$", I
        ).find(seg)
        if (open != null) return Act("OPEN", open.groupValues[1].trim())

        return Act("UNKNOWN", seg)
    }
}
