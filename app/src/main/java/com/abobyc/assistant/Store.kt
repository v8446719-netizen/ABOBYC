package com.abobyc.assistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class ChatMeta(val id: String, val title: String, val ts: Long, val pinned: Boolean = false)

/** Несколько чатов. Каждый чат хранится отдельно, список — в индексе. */
class Chats(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("abobyc_chats", Context.MODE_PRIVATE)
    private val prefs = Prefs(ctx)

    init {
        migrate()
    }

    /** Старая версия хранила один чат — переносим его. */
    private fun migrate() {
        if (sp.getBoolean("migrated", false)) return
        val old = prefs.chat()
        if (old.isNotEmpty()) {
            val id = newId()
            save(id, old)
            touch(id, "Прошлый чат", old.last().ts)
            prefs.clearOldChat()
        }
        sp.edit().putBoolean("migrated", true).apply()
    }

    fun newId(): String = System.currentTimeMillis().toString(36) + (Math.random() * 1000).toInt().toString(36)

    fun list(): List<ChatMeta> {
        val out = ArrayList<ChatMeta>()
        try {
            val a = JSONArray(sp.getString("index", "[]"))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                out.add(ChatMeta(o.getString("id"), o.getString("t"), o.optLong("ts"), o.optBoolean("p", false)))
            }
        } catch (e: Exception) {
        }
        return out.sortedWith(compareByDescending<ChatMeta> { it.pinned }.thenByDescending { it.ts })
    }

    private fun writeIndex(l: List<ChatMeta>) {
        val a = JSONArray()
        for (c in l) {
            val o = JSONObject()
            o.put("id", c.id)
            o.put("t", c.title)
            o.put("ts", c.ts)
            o.put("p", c.pinned)
            a.put(o)
        }
        sp.edit().putString("index", a.toString()).apply()
    }

    fun touch(id: String, title: String, ts: Long) {
        val l = list().filter { it.id != id }.toMutableList()
        val old = list().firstOrNull { it.id == id }
        l.add(ChatMeta(id, if (old != null && old.title.isNotEmpty() && old.title != "Новый чат") old.title else title.ifEmpty { "Новый чат" }, ts, old?.pinned ?: false))
        writeIndex(l)
    }

    fun rename(id: String, title: String) {
        val l = list().map { if (it.id == id) ChatMeta(it.id, title, it.ts, it.pinned) else it }
        writeIndex(l)
    }

    fun pin(id: String, on: Boolean) {
        val l = list().map { if (it.id == id) ChatMeta(it.id, it.title, it.ts, on) else it }
        writeIndex(l)
    }

    fun load(id: String): MutableList<Msg> {
        val out = ArrayList<Msg>()
        try {
            val a = JSONArray(sp.getString("c_$id", "[]"))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                out.add(Msg(o.getString("r"), o.getString("t"), o.optLong("ts")))
            }
        } catch (e: Exception) {
        }
        return out
    }

    fun save(id: String, l: List<Msg>) {
        val a = JSONArray()
        for (m in l.takeLast(1000)) {
            val o = JSONObject()
            o.put("r", m.role)
            o.put("t", m.text)
            o.put("ts", m.ts)
            a.put(o)
        }
        sp.edit().putString("c_$id", a.toString()).apply()
    }

    fun delete(id: String) {
        writeIndex(list().filter { it.id != id })
        sp.edit().remove("c_$id").apply()
    }

    fun deleteAll() {
        for (c in list()) sp.edit().remove("c_" + c.id).apply()
        writeIndex(emptyList())
    }

    fun preview(id: String): String {
        val l = load(id)
        val m = l.lastOrNull() ?: return ""
        return Imgs.strip(m.text).replace("\n", " ").take(80)
    }

    fun export(id: String): String {
        val sb = StringBuilder()
        for (m in load(id)) sb.append(if (m.role == "u") "Вы: " else "ABOBYC: ").append(Imgs.strip(m.text)).append("\n\n")
        return sb.toString().trim()
    }

    fun titleFrom(text: String): String {
        val t = text.replace("\n", " ").trim()
        return if (t.length <= 32) t else t.take(32).trimEnd() + "…"
    }
}

/** Короткий журнал событий — для раздела «Поддержка». */
object Log {
    private val lines = ArrayList<String>()
    private val fmt = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)

    @Synchronized
    fun add(s: String) {
        lines.add(fmt.format(java.util.Date()) + "  " + s)
        while (lines.size > 120) lines.removeAt(0)
        android.util.Log.d("ABOBYC", s)
    }

    @Synchronized
    fun dump(): String = lines.joinToString("\n")
}
