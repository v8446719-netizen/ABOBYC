package com.abobyc.assistant

/** Подготовка текста и звука для озвучки (без Android, чтобы можно было проверить). */
object SpeechText {
    /** true, если в тексте латинских букв больше, чем русских. */
    fun isEnglish(t: String): Boolean {
        var latin = 0
        var cyrillic = 0
        for (ch in t) {
            if (ch in 'a'..'z' || ch in 'A'..'Z') latin++
            else if (ch in 'а'..'я' || ch in 'А'..'Я' || ch == 'ё' || ch == 'Ё') cyrillic++
        }
        return latin > cyrillic
    }

    /** Оставляет только то, что голос читает без запинок: слова, цифры и простые знаки. */
    fun clean(text: String): String {
        val en = isEnglish(text.replace(Regex("https?://\\S+"), " "))
        fun w(ru: String, eng: String) = if (en) " $eng " else " $ru "
        var t = text.replace(Regex("https?://\\S+"), w("ссылка", "link"))
        t = t.replace(Regex("\\.{2,}|…"), ".")
        if (!en) {
            for ((re, full) in listOf("[Тт]\\.\\s?е" to "то есть", "[Тт]\\.\\s?к" to "так как", "[Тт]\\.\\s?д" to "так далее", "[Тт]\\.\\s?п" to "тому подобное"))
                t = t.replace(Regex("(?<!\\p{L})$re\\."), full)
        }
        // числа: «3,5», «1 000», «10–15», «5 - 2»
        t = t.replace(Regex("(\\d)\\s*[–—]\\s*(\\d)"), "$1-$2")
        t = t.replace(Regex("(\\d)\\s+-\\s+(\\d)"), "$1" + w("минус", "minus") + "$2")
        t = t.replace(Regex("(?<![\\d])\\+(\\d)"), w("плюс", "plus") + "$1")
        t = t.replace(Regex("(?<![\\p{L}\\d])[-−](\\d)"), w("минус", "minus") + "$1")
        t = t.replace("+", w("плюс", "plus")).replace("=", w("равно", "equals"))
            .replace("×", w("умножить на", "times")).replace("÷", w("разделить на", "divided by"))
            .replace(Regex("(?<=\\d)\\s*\\*\\s*(?=\\d)"), w("умножить на", "times"))
            .replace("°C", w("градусов", "degrees")).replace("°", w("градусов", "degrees"))
            .replace("%", w("процентов", "percent")).replace("№", w("номер", "number"))
            .replace("₽", w("рублей", "rubles")).replace("$", w("долларов", "dollars")).replace("€", w("евро", "euros"))
            .replace("&", w("и", "and")).replace("м/с", w("метров в секунду", "meters per second"))
            .replace("км/ч", w("километров в час", "kilometers per hour"))
        // пункты списков и строки — отдельные предложения
        t = t.replace(Regex("(?m)^\\s*[-*•–—]\\s+"), "")
        t = t.replace(Regex("(?<=[.!?…,:;])[ \\t]*\\n+\\s*"), " ").replace(Regex("\\s*\\n+\\s*"), ". ")
        // тире и двоеточие (кроме времени) — короткая пауза, как запятая
        t = t.replace(Regex("\\s+[-–—]+(?=\\s)|[–—]"), ",")
        t = t.replace(Regex(":(?!\\d)|;"), ",")
        t = t.replace("…", ".")
        // всё остальное (скобки, кавычки, слеши, решётки, эмодзи) не читается
        t = t.replace(Regex("[^\\p{L}\\p{M}\\d .,!?:'-]"), " ")
        t = t.replace(Regex("\\s+"), " ")
        t = t.replace(Regex(" (?=[.,!?])"), "")
        t = t.replace(Regex("([.!?])[.,!? ]*(?=[.!?,])"), "$1")
        t = t.replace(Regex(",[, ]*(?=[,.!?])"), "")
        t = t.replace(Regex("([.,!?])(?=\\p{L})"), "$1 ")
        t = t.trim().trimStart('.', ',', '!', '?', ' ')
        if (t.none { it.isLetterOrDigit() }) return ""
        return t.take(900)
    }

    /**
     * Куски для синтеза: первый короткий (голос начинает раньше), дальше по предложениям,
     * причём мелкие склеены — каждый стык может дать паузу.
     */
    fun chunks(t: String): List<String> {
        val pieces = ArrayList<String>()
        for (r in t.split(Regex("(?<=[.!?])\\s+")).map { it.trim() }.filter { it.isNotEmpty() }) {
            if (r.length <= 180) {
                pieces.add(r)
                continue
            }
            var cur = ""
            for (word in r.split(' ')) {
                if (cur.length + word.length > 160 || (cur.length > 90 && cur.endsWith(","))) {
                    if (cur.isNotEmpty()) pieces.add(cur)
                    cur = word
                } else {
                    cur = if (cur.isEmpty()) word else "$cur $word"
                }
            }
            if (cur.isNotEmpty()) pieces.add(cur)
        }
        val first = pieces.firstOrNull() ?: return pieces
        val cut = first.indexOf(", ", 25)
        if (first.length > 70 && cut in 25..first.length - 20) {
            pieces[0] = first.substring(0, cut + 1)
            pieces.add(1, first.substring(cut + 2))
        }
        val out = arrayListOf(pieces[0])
        for (p in pieces.drop(1)) {
            val last = out.last()
            if (out.size > 1 && last.length < 45 && last.length + p.length < 170) out[out.size - 1] = "$last $p"
            else out.add(p)
        }
        return out
    }

    /**
     * Можно ли уже начинать говорить: хватит ли готового звука, чтобы каждый следующий кусок
     * успел приготовиться. msPerChar — сколько телефон тратит на один знак.
     */
    fun canStart(rest: List<Int>, readyMs: Long, msPerChar: Double, audioPerChar: Double): Boolean {
        var have = readyMs.toDouble()
        var need = 0.0
        for (len in rest) {
            need += len * msPerChar
            if (need > have) return false
            have += len * audioPerChar
        }
        return true
    }

    /** Обрезает тишину по краям, а паузы внутри делает не длиннее 0,18 секунды. */
    fun squeeze(s: FloatArray, rate: Int): FloatArray {
        if (s.isEmpty()) return s
        val win = maxOf(rate / 100, 1)
        val count = (s.size + win - 1) / win
        val level = FloatArray(count) { w ->
            var m = 0f
            for (i in w * win until minOf(s.size, (w + 1) * win)) m = maxOf(m, Math.abs(s[i]))
            m
        }
        val top = level.maxOrNull() ?: 0f
        val limit = maxOf(0.006f, top * 0.035f)
        var from = level.indexOfFirst { it > limit }
        if (from < 0) return FloatArray(0)
        val to = level.indexOfLast { it > limit }
        from = maxOf(0, from - 2)
        val out = FloatArray(s.size)
        var n = 0
        var quiet = 0
        for (w in from..minOf(count - 1, to + 3)) {
            quiet = if (level[w] > limit) 0 else quiet + 1
            if (quiet > 18) continue
            val a = w * win
            val len = minOf(s.size, a + win) - a
            System.arraycopy(s, a, out, n, len)
            n += len
        }
        return out.copyOf(n)
    }
}
