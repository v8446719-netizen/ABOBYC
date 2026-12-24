package com.abobyc.assistant

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

/** «Обучение показом»: записывает нажатия пользователя и потом повторяет их по названию. */
object Macros {
    /** Нажатия на такие кнопки меняют что-то безвозвратно или тратят деньги. */
    val danger = Regex(
        "удал|очист|сброс|оплат|заплат|купить|покупк|перевести (деньг|\\d)|перевод денег|delete|erase|\\bpay\\b|\\bbuy\\b",
        RegexOption.IGNORE_CASE
    )

    private val startRe = Regex("^(?:запиши|запомни)\\s+(?:мои\\s+)?(?:действия|это)\\s+как\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val saveRe = Regex("^(?:(?:сохрани|сохранить|закончи|заверши)\\s+запись|готово)$", RegexOption.IGNORE_CASE)
    private val deleteRe = Regex("^удали\\s+запись\\s+(.+)$", RegexOption.IGNORE_CASE)

    private val ui = Handler(Looper.getMainLooper())

    @Volatile
    private var recording: String? = null
    private var steps = JSONArray()

    @Volatile
    var stop = false

    private fun norm(s: String): String = s.lowercase().replace('ё', 'е').trim().trim('.', '!', '?', '«', '»', '"', ' ')

    fun all(prefs: Prefs): JSONObject = try {
        JSONObject(prefs.macrosJson)
    } catch (e: Exception) {
        JSONObject()
    }

    fun delete(prefs: Prefs, name: String) {
        val o = all(prefs)
        o.remove(name)
        prefs.macrosJson = o.toString()
    }

    /** true, если фраза относится к записанным действиям. done вызывается в главном потоке. */
    fun handle(ctx: Context, prefs: Prefs, text: String, done: (String) -> Unit): Boolean {
        val t = text.trim().trimEnd('.', '!')
        val begin = startRe.find(t)
        if (begin != null) {
            val name = norm(begin.groupValues[1])
            if (AbobycAccess.inst == null) done("Сначала включите службу доступности ABOBYC.")
            else if (name.isEmpty()) done("Назовите запись: «запиши действия как открой музыку».")
            else {
                steps = JSONArray()
                recording = name
                done("Записываю «$name». Нажимайте всё по порядку, потом вернитесь и скажите «сохрани запись». Набранный текст и цифры PIN не записываются.")
            }
            return true
        }
        val rec = recording
        if (rec != null && saveRe.matches(t)) {
            recording = null
            if (steps.length() == 0) done("Ни одного нажатия не записано. Если только что обновили приложение, выключите и включите службу доступности.")
            else {
                prefs.macrosJson = all(prefs).put(rec, steps).toString()
                done("Сохранил «" + rec + "», шагов: " + steps.length() + ". Скажите «" + rec + "», и я повторю.")
            }
            return true
        }
        val del = deleteRe.find(t)
        if (del != null) {
            val name = norm(del.groupValues[1])
            if (!all(prefs).has(name)) return false
            delete(prefs, name)
            done("Запись «$name» удалена.")
            return true
        }
        val name = norm(t)
        val list = all(prefs).optJSONArray(name) ?: return false
        play(ctx.applicationContext, prefs, name, list, done)
        return true
    }

    fun onEvent(service: AbobycAccess, e: AccessibilityEvent) {
        if (recording == null || e.eventType != AccessibilityEvent.TYPE_VIEW_CLICKED || e.isPassword) return
        val pkg = e.packageName?.toString() ?: return
        if (pkg == service.packageName || pkg.contains("systemui") || pkg.contains("inputmethod")) return
        if ((service.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked) return
        // значок на рабочем столе не пишем: при повторе приложение откроется само
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        if (pkg == service.packageManager.resolveActivity(home, 0)?.activityInfo?.packageName) return
        val src = e.source
        val label = e.text.joinToString(" ").trim()
            .ifEmpty { e.contentDescription?.toString() ?: "" }
            .ifEmpty { src?.text?.toString() ?: src?.contentDescription?.toString() ?: "" }
            .take(60)
        if (label.length == 1 && label[0].isDigit()) return
        val box = Rect()
        src?.getBoundsInScreen(box)
        if ((label.isEmpty() && box.isEmpty) || steps.length() >= 30) return
        steps.put(JSONObject().put("app", pkg).put("text", label).put("x", box.centerX()).put("y", box.centerY()))
        Toast.makeText(service, "Записал: " + label.ifEmpty { "нажатие " + steps.length() }, Toast.LENGTH_SHORT).show()
    }

    private fun play(ctx: Context, prefs: Prefs, name: String, list: JSONArray, done: (String) -> Unit) {
        val acc = AbobycAccess.inst
        if (acc == null) {
            done("Сначала включите службу доступности ABOBYC.")
            return
        }
        stop = false
        Thread {
            val result = try {
                run(ctx, prefs, acc, name, list)
            } catch (e: Exception) {
                "✗ Не получилось повторить «$name»"
            }
            ui.post { done(result) }
        }.start()
    }

    private fun run(ctx: Context, prefs: Prefs, acc: AbobycAccess, name: String, list: JSONArray): String {
        val risky = (0 until list.length()).map { list.getJSONObject(it).optString("text") }.filter { danger.containsMatchIn(it) }
        if (risky.isNotEmpty() && !Confirm.ask(prefs, "В записи «$name» есть нажатия: " + risky.joinToString(", "))) {
            return "✗ Не выполнял «$name»"
        }
        acc.leaveOwn()
        for (i in 0 until list.length()) {
            if (stop) return "✗ Остановлено"
            val s = list.getJSONObject(i)
            val pkg = s.getString("app")
            if (i == 0 && acc.foreground() != pkg) {
                val open = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return "✗ Приложение из записи не найдено"
                open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                acc.startActivity(open)
                Thread.sleep(1500)
            }
            val end = System.currentTimeMillis() + 5000L
            while (acc.foreground() != pkg && System.currentTimeMillis() < end) Thread.sleep(150)
            // не в том приложении вслепую не нажимаем
            if (acc.foreground() != pkg) return "✗ Остановился на шаге " + (i + 1) + ": открылось другое приложение"
            val label = s.optString("text")
            if (label.isEmpty()) {
                acc.tap(s.getInt("x").toFloat(), s.getInt("y").toFloat())
            } else {
                var ok = acc.clickText(label)
                var left = 8
                while (!ok && left-- > 0 && !stop) {
                    Thread.sleep(500)
                    ok = acc.clickText(label)
                }
                if (!ok) return "✗ Не нашёл «" + label + "» на шаге " + (i + 1)
            }
            Thread.sleep(900)
        }
        return "✓ Повторил «$name»"
    }
}

fun Pages.macrosPage(): View {
    val col = vbox()
    col.addView(hintText("Скажите «запиши действия как открой музыку», пройдите шаги руками и скажите «сохрани запись». Потом достаточно сказать название."))
    val all = Macros.all(prefs)
    for (name in all.keys()) {
        val count = all.optJSONArray(name)?.length() ?: 0
        col.addView(group(menuRow("trash", name, "Шагов: $count · нажмите, чтобы удалить") {
            confirmDialog("Удалить запись?", name, "Удалить") {
                Macros.delete(prefs, name)
                a.popAll()
            }
        }))
    }
    return col
}
