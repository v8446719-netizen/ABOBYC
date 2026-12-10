package com.abobyc.assistant

import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityNodeInfo

/** Помощник по экрану: читает текст только по команде, объясняет и подсказывает, ничего не нажимает. */
object ScreenHelp {
    private val cmd = Regex(
        "что (?:у меня )?на экране|объясни (?:мне )?(?:это )?(?:задани|задач|экран)|подсказк|проверь (?:мой )?ответ|помоги (?:мне )?(?:с )?(?:задани|задач|решить)",
        RegexOption.IGNORE_CASE
    )
    private val main = Handler(Looper.getMainLooper())

    fun handle(prefs: Prefs, text: String, done: (String) -> Unit): Boolean {
        if (!cmd.containsMatchIn(text)) return false
        val s = AbobycAccess.inst
        if (s == null) {
            done("Включите ABOBYC в «Специальных возможностях» телефона.")
            return true
        }
        if (!prefs.ai) {
            done("Включите ИИ в настройках.")
            return true
        }
        val own = s.rootInActiveWindow?.packageName?.toString() == s.packageName
        if (own) Speaker.say("Откройте задание, прочитаю через 6 секунд")
        main.postDelayed({ read(s, prefs, text, done) }, if (own) 6000L else 300L)
        return true
    }

    private fun read(s: AbobycAccess, prefs: Prefs, text: String, done: (String) -> Unit) {
        val root = s.rootInActiveWindow
        val out = StringBuilder()
        if (root != null && root.packageName?.toString() != s.packageName) collect(root, out, 0)
        if (out.isBlank()) {
            done("Не вижу текста. Откройте задание и повторите. Картинки я прочитать не могу.")
            return
        }
        Ai.explain(prefs, out.toString().take(4000), text, done)
    }

    private fun collect(n: AccessibilityNodeInfo, out: StringBuilder, depth: Int) {
        if (depth > 40 || out.length > 4000 || n.isPassword) return
        val t = n.text ?: n.contentDescription
        if (n.isVisibleToUser && !t.isNullOrBlank()) out.append(t).append('\n')
        for (i in 0 until n.childCount) collect(n.getChild(i) ?: continue, out, depth + 1)
    }
}
