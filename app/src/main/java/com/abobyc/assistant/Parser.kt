package com.abobyc.assistant

import java.util.Calendar
import java.util.Locale

/** Одно действие. kind — тип, arg/arg2 — текстовые параметры, n/n2 — числа. */
data class Act(
    val kind: String,
    val arg: String = "",
    val arg2: String = "",
    val n: Int = -1,
    val n2: Int = -1,
    val app: String = ""
)

/** Разбор русской фразы на список действий (без интернета и без ИИ). */
object Parser {
    private val RU = Locale("ru", "RU")
    private val I = RegexOption.IGNORE_CASE

    private const val VERBS =
        "включи|выключи|отключи|убавь|прибавь|увеличь|уменьши|поставь|установи|открой|запусти|позвони|набери|" +
            "напиши|отправь|найди|загугли|поищи|покажи|напомни|нажми|кликни|тапни|прокрути|пролистай|вернись|" +
            "сделай|заблокируй|введи|напечатай|скажи|верни|вруби|выруби|подключи|сними|сфотографируй|листай|" +
            "останови|продолжи|сделай|запомни|запиши|скопируй|посчитай|вычисли|проложи|построй|сыграй|расскажи"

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

    private val YT = "(?:ютубе|ютуб|youtube|ютьюбе|ютьюб|ютюбе|ютюб)"
    private val ytRes = listOf(
        Regex("^(?:открой\\s+)?(?:поиск\\s+)?(?:в|на)\\s+" + YT + "[,\\s]+(?:и\\s+)?(?:найди|найти|поищи|ищи|напиши|набери|введи)\\s+(?:там\\s+)?(.+)$", I),
        Regex("^(?:найди|найти|поищи|ищи|покажи)\\s+(?:мне\\s+)?(?:в|на)\\s+" + YT + "\\s+(.+)$", I),
        Regex("^(?:открой|запусти|зайди в)\\s+" + YT + "[,\\s]+(?:и\\s+)?(?:найди|найти|поищи|ищи|напиши|набери|введи)\\s+(?:там\\s+)?(.+)$", I),
        Regex("^" + YT + "[,\\s]+(?:найди|найти|поищи|ищи)\\s+(.+)$", I)
    )
    private val APPTOK = "([a-zа-я0-9.+-]+)"
    private val NAMEC = "(?:чат|диалог|переписку|беседу)\\s+(?:с\\s+(?!(?:кем|чем|кого)(?![а-я])))?"
    private val chatMsgRes = listOf(
        Regex("^(?:в|во|на)\\s+" + APPTOK + "[,\\s]+(?:открой|найди|зайди в|перейди в)\\s+" + NAMEC + "(.+?)\\s+и\\s+(?:напиши|отправь|скажи|пошли|набери)\\s+(?:ему\\s+|ей\\s+|им\\s+)?(.+)$", I),
        Regex("^(?:открой|запусти|зайди в)\\s+" + APPTOK + "[,\\s]+(?:и\\s+)?(?:открой\\s+|найди\\s+|зайди в\\s+|перейди в\\s+)?" + NAMEC + "(.+?)\\s+и\\s+(?:напиши|отправь|скажи|пошли|набери)\\s+(?:ему\\s+|ей\\s+|им\\s+)?(.+)$", I)
    )
    private val chatOpenRes = listOf(
        Regex("^(?:в|во|на)\\s+" + APPTOK + "[,\\s]+(?:открой|найди|зайди в|перейди в)\\s+" + NAMEC + "(.+)$", I),
        Regex("^(?:открой|запусти|зайди в)\\s+" + APPTOK + "[,\\s]+(?:и\\s+)?(?:открой\\s+|найди\\s+|зайди в\\s+|перейди в\\s+)?" + NAMEC + "(.+)$", I)
    )
    private val wikiRe = Regex("^(?:(?:найди|найти|поищи|открой)\\s+(?:мне\\s+)?(?:в|на)\\s+(?:википедии|вики)|вики|википедия)\\s+(.+)$", I)
    private val fillerRe = Regex("^(?:человеку|человек|пользователю|пользователь|юзеру|контакту|собеседнику)\\s+", I)

    private fun noFiller(s: String): String = s.replace(fillerRe, "").trim()

    private val noSendRe = Regex("[,\\s]*(?:(?<![а-яa-z0-9])и\\s+)?(?:(?<![а-яa-z0-9])но\\s+)?(?:пока\\s+)?не\\s+(?:отправляй|отправлять|посылай|шли)(?:\\s+(?:его|это|пока|сообщение))*\\s*$", I)
    private val bracketRe = Regex("[,\\s]*(?:(?<![а-яa-z0-9])и\\s+)?(?:скобк[ауи]|скобочк[ауи])(?:\\s+(?:поставь|добавь|в конце|в конец))*\\s*$", I)
    private val smileRe = Regex("[,\\s]*(?:(?<![а-яa-z0-9])и\\s+)?(?:смайлик|смайл|улыбк[ауи])(?:\\s+(?:поставь|добавь|в конце|в конец))*\\s*$", I)
    private val heartRe = Regex("[,\\s]*(?:(?<![а-яa-z0-9])и\\s+)?(?:сердечко|сердце)(?:\\s+(?:поставь|добавь|в конце|в конец))*\\s*$", I)
    private val bangRe = Regex("[,\\s]*(?:(?<![а-яa-z0-9])и\\s+)?восклицательн[а-я]+\\s+знак(?:\\s+(?:поставь|добавь|в конце|в конец))*\\s*$", I)

    /** Текст сообщения без служебных слов: («ночи скобку поставь и не отправляй») -> («ночи)», не отправлять). */
    private fun dictation(s0: String): Pair<String, Boolean> {
        var s = s0.trim()
        var noSend = false
        for (k in 0 until 4) {
            val before = s
            if (noSendRe.containsMatchIn(s)) {
                s = noSendRe.replace(s, "")
                noSend = true
            }
            if (bracketRe.containsMatchIn(s)) s = bracketRe.replace(s, "") + ")"
            else if (smileRe.containsMatchIn(s)) s = smileRe.replace(s, "") + " :)"
            else if (heartRe.containsMatchIn(s)) s = heartRe.replace(s, "") + " ❤️"
            else if (bangRe.containsMatchIn(s)) s = bangRe.replace(s, "") + "!"
            if (s == before) break
        }
        return Pair(s.trim(), noSend)
    }

    private val leadFill = Regex("^(?:(?:ну|эм+|э+|ээ+|короче|значит|типа|вот|слушай|давай|давайте|плиз|пожалуйста|так|а|и|ладно|окей|хорошо)[,\\s]+)+", I)
    private val verbFill = Regex(
        "^(открой|запусти|включи|выключи|найди|покажи|поставь|позвони|зайди|нажми|выбери|перейди|открыть|запустить)\\s+" +
            "(?:(?:наверное|пожалуйста|мне|там|вот|ка|плиз|быстро|сейчас|тогда|давай|ну|эм+|может|типа)[,\\s]+)+", I
    )

    fun stripFillers(s: String): String = verbFill.replace(leadFill.replace(s.trim(), ""), "$1 ")

    fun parse(text: String): List<Act> {
        val clean = stripFillers(text.replace('ё', 'е').replace('Ё', 'Е').replace('\n', ',').trim())
        val stripped = presplit(stripWake(clean))
        screenTime(stripped.lowercase())?.let { return listOf(it) }
        for (r in ytRes) {
            val m = r.find(stripped)
            if (m != null) {
                val q = m.groupValues[1].trim().trimEnd('.', '!')
                if (q.isNotEmpty() && q.lowercase() != "там") return listOf(Act("PLAY", q))
            }
        }
        val base = stripWake(clean)
        for (r in chatMsgRes) {
            val m = r.find(base)
            if (m != null) {
                val who = noFiller(m.groupValues[2]).trim()
                val d = dictation(m.groupValues[3])
                if (who.isNotEmpty() && d.first.isNotEmpty()) {
                    return listOf(Act(if (d.second) "MSG_DRAFT" else "MSG", who, d.first, -1, -1, m.groupValues[1].trim()))
                }
            }
        }
        for (r in chatOpenRes) {
            val m = r.find(base)
            if (m != null) {
                val who = noFiller(m.groupValues[2]).trim()
                if (who.isNotEmpty() && !who.contains(" и ")) return listOf(Act("OPEN", m.groupValues[1].trim()), Act("CLICK", who))
            }
        }
        val w = wikiRe.find(stripped)
        if (w != null) {
            val q = java.net.URLEncoder.encode(w.groupValues[1].trim(), "UTF-8")
            return listOf(Act("URL", "https://ru.wikipedia.org/w/index.php?search=" + q))
        }
        val rem = Regex("^запомни[,:]?\\s+что\\s+(.+)$", I).find(stripped)
        if (rem != null) return listOf(Act("REMEMBER", rem.groupValues[1].trim()))
        val parts = stripped.split(splitRe).map { it.trim() }.filter { it.isNotEmpty() }
        val list = ArrayList<Act>()
        for (p in parts) list.add(one(p))
        if (list.isEmpty()) list.add(Act("UNKNOWN", text))
        return list
    }

    private val keepAwake = Regex(
        "экран[а-я]*\\s+(?:(?:вообще|больше|никогда|сам)\\s+)*не\\s+(?:(?:должен|будет)\\s+)?(?:выключа|отключа|гас|погас|тух|потух|засыпа|блокиров)" +
            "|не\\s+(?:выключай|отключай|гаси|туши|блокируй)\\s+экран" +
            "|(?:отключи|убери|выключи)\\s+(?:авто[- ]?)?(?:выключение|отключение|блокировку|гашение|затухание)\\s+экрана"
    )
    private val sleepAfter = Regex(
        "(?:экран[а-я]*\\s+(?:гас|погас|тух|выключа|отключа)[а-я]*|(?:выключение|отключение|гашение)\\s+экрана|(?:выключай|гаси)\\s+экран)" +
            "\\D*?через\\s+(?:(\\d+|[а-я]+)\\s+)?(секунд|минут)"
    )

    private fun screenTime(l: String): Act? {
        if (keepAwake.containsMatchIn(l)) return Act("SCREEN_AWAKE")
        val m = sleepAfter.find(l) ?: return null
        val word = m.groupValues[1]
        val num = if (word.isEmpty()) 1 else word.toIntOrNull() ?: NUM[word] ?: return null
        return Act("SCREEN_TIMEOUT", n = if (m.groupValues[2] == "минут") num * 60 else num)
    }

    private val openThen = Regex(
        "((?:^|,\\s*)(?:открой|запусти|зайди в)\\s+(?:приложение\\s+)?[a-zа-я0-9.]+)\\s+(?=(?:открой|отправь|напиши|скинь|кинь|выбери|нажми|найди|позвони|прокрути)\\s)",
        I
    )

    /** «открой вк отправь …» -> «открой вк, отправь …» */
    private fun presplit(s: String): String {
        var t = s
        for (k in 0 until 3) {
            val n = openThen.replace(t) { it.groupValues[1] + ", " }
            if (n == t) break
            t = n
        }
        return t
    }

    private val ORD = mapOf(
        "перв" to 1, "втор" to 2, "трет" to 3, "четверт" to 4, "пят" to 5, "шест" to 6, "седьм" to 7, "восьм" to 8
    )
    private val MSGAPP = "вк|вконтакте|телеграм|телеграмм|телега|телеге|ватсап|вацап|вотсап|вайбер|смс|sms|дискорд|аюграм|макс|сигнал|инстаграм"

    private fun stripWake(s: String): String {
        var t = s.replace(
            Regex("^(?:эй\\s+|привет\\s+|слушай\\s+|ну\\s+)?(?:кортекс|абобыч|абобич|абобик|абобус|абобас|(?:хана|hana|рин|rin|кай|kai)(?![а-яa-z]))[,.!\\s]*", I), ""
        )
        t = t.replace(Regex("\\s*пожалуйста\\s*", I), " ")
        return t.trim().ifEmpty { s.trim() }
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
        // «на 700» -> «на 7:00», «в 1930» -> «в 19:30»
        val s = wordsToDigits(l0).replace(Regex("(на|в|к)\\s+(\\d{1,2})(\\d{2})(?!\\d)"), "$1 $2:$3")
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
        // «таймер на 5» без единиц — это минуты
        if (l.contains("таймер")) {
            val bare = Regex("(\\d{1,3})(?![\\d:])").find(l)
            if (bare != null && !l.contains("полтор")) return bare.groupValues[1].toInt() * 60
        }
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

        // Просто «выключи» / «включи» — про последнее переключённое
        if (Regex("^(включи|выключи|отключи|вруби|выруби|останови)$").containsMatchIn(l)) return Act("BARE", n = onOff)

        // Фонарик
        if (l.contains("фонар") || l.contains("вспышк")) return Act("TORCH", n = onOff)

        // Погода
        if (Regex("погод|какая температура|что по погоде|нужен ли зонт|будет ли дождь").containsMatchIn(l)) {
            val stop = setOf(
                "какая", "какой", "сегодня", "сейчас", "завтра", "погода", "погоду", "погоде", "в", "во", "на", "улице",
                "скажи", "покажи", "узнай", "мне", "что", "по", "будет", "ли", "дождь", "температура", "градусов",
                "там", "у", "нас", "городе", "город", "а", "какое", "нужен", "зонт", "прогноз", "подскажи"
            )
            val words = l.replace(Regex("[?!.,]"), " ").split(" ").filter { it.isNotEmpty() && !stop.contains(it) }
            return Act("WEATHER", words.joinToString(" "))
        }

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
            val l2 = wordsToDigits(l).replace(Regex("через\\s+(часов|часа|час|минут|минуты|секунд)\\s+(\\d+)"), "через $2 $1")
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
            what = what.replace(Regex("^(?:что бы|чтобы|чтоб|(?:о том )?что|о|об|про|мне|то)\\s+"), "").trim()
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

        // Найти и включить конкретную песню / видео (поиск в YouTube)
        val play = Regex(
            "^(?:включи|поставь|запусти|врубай|сыграй)\\s+(?:мне\\s+)?(?:песню|трек|композицию|клип|видео)\\s+(.+)$", I
        ).find(seg)
        if (play != null) return Act("PLAY", play.groupValues[1].trim())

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
        if (Regex("^(?:выйди|выйти|выходи|выход|уйди)$").containsMatchIn(l)) return Act("NAV", "back")
        if (Regex("^(?:выйди|выйти|выходи|вернись|уйди)\\s+(?:из|с)\\s+(?:этого\\s+|этой\\s+|текущего\\s+|текущей\\s+)?(?:чата|диалога|переписки|беседы|окна|раздела|экрана|страницы|видео|профиля|канала)$").containsMatchIn(l)) {
            return Act("NAV", "back")
        }
        if (Regex("^(?:закрой|закрыть)\\s+(?:этот\\s+|это\\s+|текущий\\s+|текущее\\s+)?(?:чат|диалог|окно|переписку|страницу|вкладку|видео)$").containsMatchIn(l)) {
            return Act("NAV", "back")
        }
        if (Regex("^(?:выйди|выйти|закрой|закрыть)\\s+(?:из\\s+)?(?:этого\\s+)?(?:приложения|программы|приложение)$").containsMatchIn(l)) {
            return Act("NAV", "home")
        }
        if (Regex("недавн|последние приложения|список приложений|переключатель приложений").containsMatchIn(l)) {
            return Act("NAV", "recents")
        }
        if (Regex("(открой|покажи|опусти|раскрой).*(шторк|уведомлен)").containsMatchIn(l)) return Act("NAV", "notif")
        if (Regex("^(заблокируй|выключи экран|погаси экран)").containsMatchIn(l)) return Act("NAV", "lock")
        if (Regex("скриншот|снимок экрана|сфотографируй экран").containsMatchIn(l)) return Act("NAV", "shot")
        if (Regex("^(прокрути|пролистай|листай|скролл)").containsMatchIn(l)) {
            return if (Regex("вверх|наверх|назад").containsMatchIn(l)) Act("SCROLL", "up") else Act("SCROLL", "down")
        }

        if (Regex("^(?:сделай фото|сфотографируй|сделай снимок|сними фото)").containsMatchIn(l)) return Act("OPEN", "камера")

        // Чаты и отправка: работает вместе с «открой вк, открой чат, выбери первый чат, напиши привет»
        val pick = Regex(
            "^(?:выбери|открой|нажми на|нажми|зайди в|перейди в|тапни на|включи|запусти|воспроизведи|смотри|поставь|покажи)\\s+(?:самый\\s+)?(перв[а-я]*|втор[а-я]*|трет[а-я]*|четверт[а-я]*|пят[а-я]*|шест[а-я]*|седьм[а-я]*|восьм[а-я]*|\\d+)(?:-?[а-я]{1,2})?\\s+(?:чат|диалог|контакт|результат|переписк|сообщени|человек|строк|вариант|видео|ролик|клип|трек|песн|публикац|пост|фото|канал|товар|объявлен|статью|новост|урок|стрим|рилс|истори)[а-я]*(?:\\s+(?:из поиска|в списке|сверху|в поиске))?$", I
        ).find(seg)
        if (pick != null) {
            val w = pick.groupValues[1].lowercase()
            val num = w.toIntOrNull() ?: ORD.entries.firstOrNull { w.startsWith(it.key) }?.value ?: 1
            return Act("OPEN_CHAT", "", "", num)
        }
        if (Regex("^(?:открой|зайди в|перейди в|покажи)\\s+(?:список\\s+)?(?:чат|чаты|диалоги|сообщения|переписки)$", I).containsMatchIn(seg)) {
            return Act("WAIT")
        }
        val chatNamed = Regex("^(?:открой|зайди в|перейди в|найди|выбери)\\s+(?:чат|диалог|переписку|беседу)\\s+(?:под названием\\s+|называется\\s+)?(.+)$", I).find(seg)
        if (chatNamed != null) {
            val nm = noFiller(chatNamed.groupValues[1]).trim()
            if (nm.startsWith("@")) return Act("AGENT", "Открой чат с пользователем «" + nm + "»: найди его через поиск в приложении и открой переписку")
            return Act("CLICK", nm)
        }
        if (Regex("^(?:нажми\\s+)?(?:кнопку\\s+)?(?:отправь|отправить|отправляй)(?:\\s+(?:это|его|сообщение|уже))?$", I).containsMatchIn(seg) ||
            Regex("^(?:нажми\\s+)?(?:на\\s+)?(?:кнопку\\s+)?отправить$", I).containsMatchIn(seg)
        ) return Act("SEND")

        val inApp = Regex("^(?:напиши|отправь|скинь|кинь|пошли)\\s+(?:сообщение\\s+)?(?:в|во|через|по)\\s+(" + MSGAPP + ")\\s+(.+)$", I).find(seg)
        if (inApp != null) {
            val d = dictation(noFiller(inApp.groupValues[2]))
            return Act(if (d.second) "MSG_DRAFT" else "MSG", d.first, "", -1, -1, inApp.groupValues[1].trim())
        }
        val inApp2 = Regex("^(?:напиши|отправь|скинь|кинь|пошли)\\s+(?:сообщение\\s+)?(.+?)\\s+(?:в|во|через|по)\\s+(" + MSGAPP + ")\\s+(.+)$", I).find(seg)
        if (inApp2 != null) {
            val d2 = dictation(noFiller(inApp2.groupValues[1].trim() + " " + inApp2.groupValues[3].trim()))
            return Act(if (d2.second) "MSG_DRAFT" else "MSG", d2.first, "", -1, -1, inApp2.groupValues[2].trim())
        }

        if (Regex("^(?:запомни|запомни,)\\s+(?:что\\s+|:\\s*)?(?:я |мо[йяеё][а-я]* |меня |мой |моя |моё |у меня )").containsMatchIn(l)) {
            return Act("REMEMBER", seg.replace(Regex("^запомни[,:]?\\s*(?:что\\s+)?", I), "").trim())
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
        val sms = Regex("^(?:напиши|отправь|скинь|кинь|пошли)\\s+(?:сообщение\\s+|смс\\s+)?(.+)$", I).find(seg)
        if (sms != null) {
            val isSms = Regex("^(?:напиши|отправь|скинь|кинь|пошли)\\s+(?:смс|sms)\\s", I).containsMatchIn(seg)
            val rest = noFiller(sms.groupValues[1].replace(Regex("^(?:смс|sms)\\s+", I), "").trim())
            val d3 = dictation(rest)
            return Act(if (isSms) "SMS" else if (d3.second) "MSG_DRAFT" else "MSG", d3.first)
        }

        // Открыть сайт
        val url = Regex(
            "^(?:открой|зайди на|перейди на)\\s+(?:сайт\\s+)?((?:https?://)?[a-z0-9-]+(?:\\.[a-z0-9-]+)+(?:/\\S*)?)$", I
        ).find(seg)
        if (url != null) return Act("URL", url.groupValues[1].trim())

        // Маршрут и карты
        val route = Regex(
            "^(?:(?:проложи|построй|построить|покажи)\\s+)?маршрут\\s+(?:до|к|в|на)\\s+(.+)$|^как\\s+(?:доехать|добраться|пройти)\\s+(?:до|в|к|на)\\s+(.+)$|^(?:навигация|навигатор|поехали)\\s+(?:до|в|к|на)?\\s*(.+)$", I
        ).find(seg)
        if (route != null) {
            val to = route.groupValues[1] + route.groupValues[2] + route.groupValues[3]
            return Act("MAPS", to.trim())
        }
        val onMap = Regex("^(?:найди|покажи)\\s+на карте\\s+(.+)$|^(?:найди|покажи|где)\\s+(?:ближайш[а-я]+|рядом)\\s+(.+)$", I).find(seg)
        if (onMap != null) return Act("MAPSEARCH", (onMap.groupValues[1] + onMap.groupValues[2]).trim())

        // Заметки и буфер обмена
        if (Regex("^(?:покажи|прочитай|открой|мои)?\\s*заметки$").containsMatchIn(l)) return Act("NOTES_SHOW")
        if (Regex("^(?:удали|очисти)\\s+(?:все\\s+)?заметки$").containsMatchIn(l)) return Act("NOTES_CLEAR")
        val note = Regex("^(?:запомни|запиши|заметка|сделай заметку|добавь заметку)\\s*:?\\s*(.+)$", I).find(seg)
        if (note != null) return Act("NOTE", note.groupValues[1].trim())
        val copy = Regex("^(?:скопируй|копируй)\\s+(.+)$", I).find(seg)
        if (copy != null) return Act("COPY", copy.groupValues[1].trim())

        // Калькулятор
        val calc = Regex("^(?:сколько будет|посчитай|вычисли|реши|сколько)\\s+(.+)$", I).find(seg)
        if (calc != null) {
            val e = Calc.fromWords(calc.groupValues[1])
            if (Calc.eval(e) != null) return Act("CALC", e)
        }

        // Поиск
        val search = Regex(
            "^(?:найди|найти|загугли|поищи|погугли)\\s+(?:мне\\s+)?(?:в\\s+(?:гугле|гугл|интернете|интернет|google|яндексе|сети)\\s+)?(.+)$", I
        ).find(seg)
        if (search != null) return Act("SEARCH", search.groupValues[1].trim())

        // Справки
        if (Regex("который час|сколько времени|сколько время|скажи время|текущее время").containsMatchIn(l)) return Act("TIME")
        if (Regex("какое (сегодня )?число|какой (сегодня )?день|какая (сегодня )?дата|сегодняшн[а-я]+ дат").containsMatchIn(l)) {
            return Act("DATE")
        }
        if (Regex("заряд|сколько процентов|уровень батареи|сколько батареи").containsMatchIn(l)) return Act("BATTERY")
        if (Regex("^(что ты умеешь|что умеешь|помощь|help|команды)$").containsMatchIn(l)) return Act("HELP")
        if (Regex("как (твои )?дела|как ты там|как жизнь|как настроение").containsMatchIn(l)) {
            return Act("SAY", Persona.howAreYou())
        }
        if (Regex("ты тут|ты здесь|ты слышишь|ты работаешь|^алло").containsMatchIn(l)) return Act("SAY", "Да, я тут! Чем помочь?")
        if (Regex("кто ты|как тебя зовут|ты кто").containsMatchIn(l)) {
            return Act("SAY", Persona.whoAmI())
        }
        if (Regex("^(спасибо|благодарю|спс)").containsMatchIn(l)) return Act("SAY", Persona.thanks())
        if (Regex("^(пока|до свидания|до встречи)").containsMatchIn(l)) return Act("SAY", Persona.bye())
        if (Regex("^(привет|здравствуй|здравствуйте|добрый день|добрый вечер|доброе утро|хай|хелло|здарова|здорово$|(?:${Persona.NAMES})[.!? ]*$)").containsMatchIn(l)) {
            return Act("SAY", Persona.greeting())
        }

        // Открыть приложение
        val open = Regex(
            "^(?:открой|запусти|включи|зайди в|зайди на|перейди в|покажи|открыть)\\s+(?:приложение\\s+)?(.+)$", I
        ).find(seg)
        if (open != null) {
            val what = open.groupValues[1].trim()
            if (what.split(Regex("\\s+")).size > 3) return Act("UNKNOWN", seg)
            return Act("OPEN", what)
        }

        return Act("UNKNOWN", seg)
    }
}
