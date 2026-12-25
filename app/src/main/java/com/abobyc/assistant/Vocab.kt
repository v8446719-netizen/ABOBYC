package com.abobyc.assistant

import android.content.Context

/** Слух с опорой на то, что видно на экране: подписи чатов, кнопок и названия приложений. */
object Vocab {
    private val stop = setOf(
        "открой", "открыть", "чат", "диалог", "в", "на", "и", "напиши", "отправь", "вк", "телеграм", "с", "со", "мне",
        "ему", "ей", "пожалуйста", "абобус", "хана", "рин", "кай", "найди", "нажми", "зайди", "перейди"
    )

    @Volatile
    private var apps: List<String> = emptyList()
    private var appsAt = 0L

    private fun appNamesCached(ctx: Context): List<String> {
        val now = System.currentTimeMillis()
        if (now - appsAt > 600000L) {
            appsAt = now
            val a = ctx.applicationContext
            Thread {
                try {
                    apps = Exec.appNames(a).toList()
                } catch (e: Exception) {
                }
            }.start()
        }
        return apps
    }

    /** Слова и фразы, которые пользователь вероятно произнесёт сейчас. */
    fun vocabulary(ctx: Context): List<String> {
        val out = LinkedHashSet<String>()
        val lv = AbobycAccess.live
        if (lv != null && System.currentTimeMillis() - lv.at < 180000L) out.addAll(lv.labels)
        out.addAll(appNamesCached(ctx))
        return out.filter { it.length in 2..70 }.take(150)
    }

    /** Выбирает из вариантов распознавания тот, что лучше всего совпадает с вокабуляром экрана. */
    fun pick(alts: List<String>, conf: FloatArray?, vocab: List<String>): Int {
        if (alts.size <= 1) return 0
        var best = 0
        var bestS = -1f
        for ((i, t) in alts.withIndex()) {
            var s = if (conf != null && i < conf.size && conf[i] >= 0f) conf[i] else 1f - 0.08f * i
            var bonus = 0f
            for (v in vocab) {
                val tk = AbobycAccess.tokens(v).size
                if (tk == 0) continue
                val cov = AbobycAccess.coverage(v, t)
                if (cov >= 0.6f) {
                    val b = cov * (0.05f + 0.07f * minOf(tk, 4))
                    if (b > bonus) bonus = b
                }
            }
            s += bonus
            if (s > bestS) {
                bestS = s
                best = i
            }
        }
        return best
    }

    /** Если фраза почти совпала с подписью на экране («чацкий можно поговорить 50 на 50»), подставляет подпись целиком. */
    fun snap(text: String, vocab: List<String>): String {
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.size < 3) return text
        var bestLabel: String? = null
        var bestFrom = 0
        var bestTo = 0
        var bestScore = 0f
        for (v in vocab) {
            val lt = AbobycAccess.tokens(v)
            if (lt.size < 3) continue
            val used = BooleanArray(lt.size)
            val pos = ArrayList<Int>()
            for ((wi, w) in words.withIndex()) {
                val wt = AbobycAccess.tokens(w).firstOrNull() ?: continue
                var k = -1
                for (j in lt.indices) {
                    if (!used[j] && AbobycAccess.sameWord(wt, lt[j])) {
                        k = j
                        break
                    }
                }
                if (k >= 0) {
                    used[k] = true
                    pos.add(wi)
                }
            }
            if (pos.size < 3) continue
            val sc = pos.size.toFloat() / lt.size.toFloat()
            if (sc < 0.6f || sc <= bestScore) continue
            var from = pos.first()
            val lead = used.indexOfFirst { it }.coerceAtLeast(0)
            var k = 0
            while (k < lead && from > 0 && !stop.contains(AbobycAccess.tokens(words[from - 1]).firstOrNull() ?: "")) {
                from--
                k++
            }
            bestScore = sc
            bestLabel = v
            bestFrom = from
            bestTo = pos.last()
        }
        val lab = bestLabel ?: return text
        val out = ArrayList<String>()
        for (i in 0 until bestFrom) out.add(words[i])
        out.add(lab)
        for (i in bestTo + 1 until words.size) out.add(words[i])
        return out.joinToString(" ")
    }
}
