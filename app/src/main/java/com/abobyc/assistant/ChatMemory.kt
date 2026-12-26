package com.abobyc.assistant

import android.content.Context

/**
 * Долгая память. В каждом чате её можно включить или выключить.
 * Включена: ИИ видит переписку, а старую часть длинного чата помнит кратким пересказом,
 * и сам выписывает из ваших слов новые факты о вас.
 */
object ChatMemory {
    /** Столько последних сообщений уходит ИИ дословно (если помещаются). */
    private const val FRESH = 40
    private const val STEP = 12

    @Volatile private var busy = false

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("abobyc_chats", Context.MODE_PRIVATE)

    fun enabled(ctx: Context, id: String): Boolean = sp(ctx).getBoolean("mem_$id", Prefs(ctx).newChatMemory)

    fun setEnabled(ctx: Context, id: String, on: Boolean) {
        sp(ctx).edit().putBoolean("mem_$id", on).apply()
    }

    fun summary(ctx: Context, id: String): String =
        if (enabled(ctx, id)) sp(ctx).getString("sum_$id", "").orEmpty() else ""

    fun forget(ctx: Context, id: String) {
        sp(ctx).edit().remove("mem_$id").remove("sum_$id").remove("sumTs_$id").remove("factTs_$id").apply()
    }

    /** Что отправить ИИ: вся переписка или только новая фраза, если память чата выключена. */
    fun history(ctx: Context, id: String, all: List<Msg>): ArrayList<Msg> =
        if (enabled(ctx, id)) ArrayList(all) else ArrayList(all.takeLast(1))

    /** Вызывается после ответа: в фоне пересказывает старое и выписывает факты. */
    fun update(ctx: Context, id: String, messages: List<Msg>) {
        val app = ctx.applicationContext
        val prefs = Prefs(app)
        if (busy || !prefs.ai || !prefs.memoryOn || !enabled(app, id)) return
        val store = sp(app)
        val sumTs = store.getLong("sumTs_$id", 0L)
        val old = messages.dropLast(FRESH).filter { it.ts > sumTs }
        val factTs = store.getLong("factTs_$id", 0L)
        val said = messages.filter { it.role == "u" && it.ts > factTs }
        val needSum = old.size >= STEP
        val needFacts = prefs.autoMemory && said.size >= 4
        if (!needSum && !needFacts) return
        busy = true
        Thread {
            try {
                if (needSum) {
                    val part = old.take(40)
                    val text = part.joinToString("\n") { (if (it.role == "u") "Человек: " else "Ассистент: ") + Imgs.strip(it.text).take(500) }
                    val sys = "Ты ведёшь краткий конспект переписки. Объедини прежний конспект и новые сообщения: " +
                        "имена, договорённости, темы, важные детали. До 1500 знаков, только текст конспекта."
                    val r = Ai.complete(prefs, sys, emptyList(), "Прежний конспект:\n" + store.getString("sum_$id", "") + "\n\nНовые сообщения:\n" + text)
                    val out = r.first?.trim().orEmpty()
                    if (out.isNotEmpty()) store.edit().putString("sum_$id", out.take(2000)).putLong("sumTs_$id", part.last().ts).apply()
                }
                if (needFacts) {
                    val text = said.takeLast(20).joinToString("\n") { it.text.take(300) }
                    val sys = "Из слов человека выпиши устойчивые факты о нём (вкусы, семья, учёба, работа, увлечения, планы), " +
                        "каждый с новой строки, коротко. Не выписывай пароли, номера, коды, здоровье чужих людей и разовые просьбы. " +
                        "Если нового нет, ответь одним словом: НЕТ."
                    val r = Ai.complete(prefs, sys, emptyList(), "Уже известно: " + prefs.memory().joinToString("; ") + "\n\nСлова человека:\n" + text)
                    val out = r.first?.trim()
                    if (out != null) {
                        val secret = Regex("парол|cvv|паспорт|снилс|карт[аы] |код из|\\d{6,}", RegexOption.IGNORE_CASE)
                        val facts = out.lines().map { it.trim().trimStart('-', '•', '*', ' ') }
                            .filter { it.length in 5..90 && !it.equals("нет", true) && !it.startsWith("{") && !secret.containsMatchIn(it) }
                            .take(5)
                        if (facts.isNotEmpty()) {
                            val mem = prefs.memory()
                            for (f in facts) if (mem.none { it.equals(f, true) }) mem.add(f)
                            prefs.saveMemory(mem.takeLast(150))
                        }
                        store.edit().putLong("factTs_$id", said.last().ts).apply()
                    }
                }
            } catch (e: Throwable) {
                Log.add("память: " + (e.message ?: ""))
            }
            busy = false
        }.start()
    }
}
