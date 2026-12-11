package com.abobyc.assistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Msg(val role: String, val text: String, val ts: Long)
data class Scenario(val name: String, val cmds: String)
data class Reminder(val id: Int, val at: Long, val text: String)

class Prefs(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("abobyc", Context.MODE_PRIVATE)

    var name: String
        get() = sp.getString("name", "") ?: ""
        set(v) { sp.edit().putString("name", v).apply() }

    var onboarded: Boolean
        get() = sp.getBoolean("onboarded", false)
        set(v) { sp.edit().putBoolean("onboarded", v).apply() }

    var ai: Boolean
        get() = sp.getBoolean("ai", true)
        set(v) { sp.edit().putBoolean("ai", v).apply() }

    var speak: Boolean
        get() = sp.getBoolean("speak", true)
        set(v) { sp.edit().putBoolean("speak", v).apply() }

    var aiProvider: Int
        get() = sp.getInt("aiProvider", 0)
        set(v) { sp.edit().putInt("aiProvider", v).apply() }

    var aiKey: String
        get() = sp.getString("aiKey", "") ?: ""
        set(v) { sp.edit().putString("aiKey", v).apply() }

    var aiModel: String
        get() = sp.getString("aiModel", "") ?: ""
        set(v) { sp.edit().putString("aiModel", v).apply() }

    var aiUrl: String
        get() = sp.getString("aiUrl", "") ?: ""
        set(v) { sp.edit().putString("aiUrl", v).apply() }

    /** Идентификатор выбранного ИИ-сервиса (со старых версий переносится из номера). */
    var aiProv: String
        get() = sp.getString("aiProv", null) ?: when (sp.getInt("aiProvider", 0)) {
            1 -> "gemini"
            2 -> "groq"
            3 -> "custom"
            else -> "poll"
        }
        set(v) { sp.edit().putString("aiProv", v).apply() }

    private fun legacyId(): String = when (sp.getInt("aiProvider", 0)) {
        1 -> "gemini"
        2 -> "groq"
        3 -> "custom"
        else -> "poll"
    }

    /** Ключ для каждого сервиса хранится отдельно. */
    fun keyFor(id: String): String {
        val v = sp.getString("key_" + id, null)
        if (v != null) return v
        if (id == legacyId()) return sp.getString("aiKey", "") ?: ""
        return ""
    }

    fun setKey(id: String, v: String) {
        sp.edit().putString("key_" + id, v.trim()).apply()
    }

    /** Если выбранный сервис занят или упал, пробовать остальные, где есть ключ. */
    var autoFallback: Boolean
        get() = sp.getBoolean("autoFallback", true)
        set(v) { sp.edit().putBoolean("autoFallback", v).apply() }

    /** Шумоподавление: 0 выкл, 1 обычное, 2 сильное. */
    var noise: Int
        get() = sp.getInt("noise", 1)
        set(v) { sp.edit().putInt("noise", v).apply() }

    var islandLock: Boolean
        get() = sp.getBoolean("island_lock", true)
        set(v) { sp.edit().putBoolean("island_lock", v).apply() }

    var voice: Int
        get() = sp.getInt("voice", 0)
        set(v) { sp.edit().putInt("voice", v).apply() }

    var wakeWords: String
        get() = sp.getString("wake_words", null) ?: "абобус"
        set(v) { sp.edit().putString("wake_words", v).apply() }

    var theme: Int
        get() = sp.getInt("theme", 0)
        set(v) { sp.edit().putInt("theme", v).apply() }

    var islandScale: Float
        get() = sp.getFloat("isl_s", 1f)
        set(v) { sp.edit().putFloat("isl_s", v).apply() }

    var islandX: Int
        get() = sp.getInt("isl_x", 0)
        set(v) { sp.edit().putInt("isl_x", v).apply() }

    var islandY: Int
        get() = sp.getInt("isl_y", -1)
        set(v) { sp.edit().putInt("isl_y", v).apply() }

    var lastUpdateCheck: Long
        get() = sp.getLong("upd_check", 0L)
        set(v) { sp.edit().putLong("upd_check", v).apply() }

    var city: String
        get() = sp.getString("city", "") ?: ""
        set(v) { sp.edit().putString("city", v).apply() }

    var wake: Boolean
        get() = sp.getBoolean("wake", false)
        set(v) { sp.edit().putBoolean("wake", v).apply() }

    fun notes(): MutableList<String> {
        val out = ArrayList<String>()
        try {
            val a = JSONArray(sp.getString("notes", "[]"))
            for (i in 0 until a.length()) out.add(a.getString(i))
        } catch (e: Exception) {
        }
        return out
    }

    fun saveNotes(l: List<String>) {
        val a = JSONArray()
        for (s in l) a.put(s)
        sp.edit().putString("notes", a.toString()).apply()
    }

    fun chat(): MutableList<Msg> {
        val out = ArrayList<Msg>()
        try {
            val a = JSONArray(sp.getString("chat", "[]"))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                out.add(Msg(o.getString("r"), o.getString("t"), o.optLong("ts")))
            }
        } catch (e: Exception) {
        }
        return out
    }

    fun saveChat(l: List<Msg>) {
        val a = JSONArray()
        for (m in l) {
            val o = JSONObject()
            o.put("r", m.role)
            o.put("t", m.text)
            o.put("ts", m.ts)
            a.put(o)
        }
        sp.edit().putString("chat", a.toString()).apply()
    }

    fun scenarios(): MutableList<Scenario> {
        val out = ArrayList<Scenario>()
        try {
            val a = JSONArray(sp.getString("scenarios", "[]"))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                out.add(Scenario(o.getString("n"), o.getString("c")))
            }
        } catch (e: Exception) {
        }
        return out
    }

    fun saveScenarios(l: List<Scenario>) {
        val a = JSONArray()
        for (s in l) {
            val o = JSONObject()
            o.put("n", s.name)
            o.put("c", s.cmds)
            a.put(o)
        }
        sp.edit().putString("scenarios", a.toString()).apply()
    }

    fun reminders(): MutableList<Reminder> {
        val out = ArrayList<Reminder>()
        try {
            val a = JSONArray(sp.getString("reminders", "[]"))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                out.add(Reminder(o.getInt("i"), o.getLong("a"), o.getString("t")))
            }
        } catch (e: Exception) {
        }
        return out
    }

    fun saveReminders(l: List<Reminder>) {
        val a = JSONArray()
        for (r in l) {
            val o = JSONObject()
            o.put("i", r.id)
            o.put("a", r.at)
            o.put("t", r.text)
            a.put(o)
        }
        sp.edit().putString("reminders", a.toString()).apply()
    }

    fun runs(): MutableList<String> {
        val out = ArrayList<String>()
        try {
            val a = JSONArray(sp.getString("runs", "[]"))
            for (i in 0 until a.length()) out.add(a.getString(i))
        } catch (e: Exception) {
        }
        return out
    }

    fun addRun(name: String) {
        val l = runs()
        l.add(0, name)
        while (l.size > 8) l.removeAt(l.size - 1)
        val a = JSONArray()
        for (s in l) a.put(s)
        sp.edit().putString("runs", a.toString()).apply()
    }
}
