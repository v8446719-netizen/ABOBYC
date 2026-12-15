package com.abobyc.assistant

import java.util.Locale

/** Нечёткое сравнение: «аюграм» = AyuGram, «Васе» = Вася, «ватсап» = WhatsApp. */
object Fuzzy {
    private val tr: Map<Char, String> = mapOf(
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'е' to "e", 'ё' to "e",
        'ж' to "zh", 'з' to "z", 'и' to "i", 'й' to "i", 'к' to "k", 'л' to "l", 'м' to "m",
        'н' to "n", 'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t", 'у' to "u",
        'ф' to "f", 'х' to "kh", 'ц' to "ts", 'ч' to "ch", 'ш' to "sh", 'щ' to "sch",
        'ъ' to "", 'ы' to "i", 'ь' to "", 'э' to "e", 'ю' to "yu", 'я' to "ya"
    )

    /** Приводит слово к «звуковому скелету» на латинице. */
    fun skel(s0: String): String {
        val low = s0.lowercase(Locale("ru", "RU"))
        val sb = StringBuilder()
        for (ch in low) {
            val m = tr[ch]
            if (m != null) sb.append(m)
            else if (ch in 'a'..'z' || ch in '0'..'9') sb.append(ch)
        }
        var s = sb.toString()
        s = s.replace("sch", "S").replace("sh", "S").replace("zh", "Z").replace("ch", "C")
            .replace("kh", "H").replace("ts", "C").replace("ph", "f")
            .replace("yu", "u").replace("ya", "a").replace("yo", "o").replace("ye", "e")
            .replace("ju", "u").replace("ja", "a")
        s = s.replace('c', 'k').replace('q', 'k').replace('w', 'v').replace('y', 'i').replace('j', 'i')
        val out = StringBuilder()
        for (ch in s) {
            if (out.isEmpty() || out[out.length - 1] != ch) out.append(ch)
        }
        return out.toString()
    }

    fun lev(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val c = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + c)
            }
            val t = prev
            prev = cur
            cur = t
        }
        return prev[b.length]
    }

    private fun one(qs: String, ls: String): Int {
        if (qs.isEmpty() || ls.isEmpty()) return 0
        if (qs == ls) return 100
        if (ls.startsWith(qs) && qs.length >= 2) return 85
        if (qs.startsWith(ls) && ls.length >= 3) return 78
        if (qs.length >= 3 && ls.contains(qs)) return 70
        if (ls.length >= 3 && qs.contains(ls)) return 55
        if (qs.length >= 3 && ls.length >= 3) {
            val d = lev(qs, ls)
            val allow = maxOf(1, minOf(qs.length, ls.length) / 4)
            if (d <= allow) return 66 - d * 6
        }
        return 0
    }

    /** Оценка 0..100: насколько запрос похож на название. */
    fun score(query: String, label: String): Int {
        val qs = skel(query)
        var best = one(qs, skel(label))
        val words = label.split(Regex("[^\\p{L}\\p{N}]+"))
        if (words.size > 1) {
            for (w in words) {
                if (w.length < 2) continue
                val sc = one(qs, skel(w)) * 9 / 10
                if (sc > best) best = sc
            }
        }
        return best
    }

    /** То же, но с попыткой убрать падежное окончание: «Васе» → «Вас». */
    fun scoreStem(query: String, label: String): Int {
        var best = score(query, label)
        val q = query.trim()
        if (q.length >= 4) best = maxOf(best, score(q.dropLast(1), label) - 3)
        if (q.length >= 6) best = maxOf(best, score(q.dropLast(2), label) - 5)
        return best
    }
}
