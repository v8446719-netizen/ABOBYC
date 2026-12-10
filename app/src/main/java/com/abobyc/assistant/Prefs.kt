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
