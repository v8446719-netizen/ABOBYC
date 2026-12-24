package com.abobyc.assistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Заметки о прошлых действиях на экране: что сработало, а что нет. Хранятся только на телефоне. */
object Lessons {
    private const val MAX = 40

    private fun sp(ctx: Context) = ctx.getSharedPreferences("lessons", Context.MODE_PRIVATE)

    private fun load(ctx: Context): MutableList<JSONObject> = try {
        val a = JSONArray(sp(ctx).getString("list", "[]"))
        MutableList(a.length()) { a.getJSONObject(it) }
    } catch (e: Exception) {
        mutableListOf()
    }

    private fun save(ctx: Context, list: List<JSONObject>) {
        sp(ctx).edit().putString("list", JSONArray(list.takeLast(MAX)).toString()).apply()
    }

    private fun stems(s: String): Set<String> =
        s.lowercase().split(Regex("[^а-яa-z0-9]+")).filter { it.length > 2 }.map { it.take(5) }.toSet()

    @Synchronized
    fun add(ctx: Context, goal: String, path: String, ok: Boolean) {
        if (path.isBlank()) return
        val list = load(ctx)
        list.removeAll { it.optString("goal") == goal && it.optBoolean("ok") == ok }
        list.add(JSONObject().put("goal", goal).put("path", path.takeLast(600)).put("ok", ok))
        save(ctx, list)
    }

    /** Пользователь сказал, что вышло не то: последнее действие помечается ошибочным. */
    @Synchronized
    fun rejectLast(ctx: Context): Boolean {
        val list = load(ctx)
        val last = list.lastOrNull() ?: return false
        last.put("ok", false)
        save(ctx, list)
        return true
    }

    /** Подсказка агенту по похожим целям. */
    @Synchronized
    fun hints(ctx: Context, goal: String): String {
        val g = stems(goal)
        if (g.isEmpty()) return ""
        return load(ctx).filter { l ->
            val o = stems(l.optString("goal"))
            o.intersect(g).size * 2 >= maxOf(o.size, g.size)
        }.takeLast(3).joinToString("\n") {
            (if (it.optBoolean("ok")) "Раньше СРАБОТАЛО:\n" else "Раньше НЕ ПОЛУЧИЛОСЬ, так не делай:\n") + it.optString("path")
        }
    }
}
