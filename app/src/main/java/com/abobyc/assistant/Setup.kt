package com.abobyc.assistant

import android.content.Intent
import android.provider.Settings
import android.view.View

/** Всё нужное для нового человека на одном экране. */
fun Pages.setupPage(): View {
    val col = vbox()
    col.addView(hintText("Нажмите по очереди на пункты. Где стоит «Готово», уже всё сделано."))
    fun state(ok: Boolean) = if (ok) "Готово ✓" else "Включить"
    fun open(action: String) {
        try {
            a.startActivity(Intent(action))
        } catch (e: Exception) {
            a.toast("Не получилось открыть настройки")
        }
    }

    col.addView(sectionLabel("Основное"))
    col.addView(group(
        valueRow("mic", "1. Микрофон и контакты", state(a.hasPerm(android.Manifest.permission.RECORD_AUDIO))) { a.requestPerms() },
        valueRow("island", "2. Островок поверх приложений", state(IslandService.running)) {
            a.startIsland()
            a.window.decorView.postDelayed({ a.refreshTop() }, 700L)
        },
        valueRow("shield", "3. Нажатия на экране (спец. возможности)", state(AbobycAccess.inst != null)) {
            open(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        },
        menuRow("headset", "4. Цифровой помощник", "Вызов долгим нажатием кнопки «Домой»") { openAssistSettings() }
    ))

    col.addView(sectionLabel("Искусственный интеллект"))
    col.addView(hintText("Уже работает без ключа, но отвечает медленнее. С бесплатным ключом быстрее и умнее."))
    col.addView(group(
        menuRow("key", "Добавить бесплатный ключ", "Займёт пару минут") {
            val ids = listOf("gemini", "groq", "openrouter")
            choiceDialog("Где взять ключ", ids.map { Ai.byId(it).name }, -1) { keyDialog(Ai.byId(ids[it])) }
        },
        menuRow("download", "Скачать ИИ на телефон", "Работает без интернета") { a.push("ИИ") { aiPage() } }
    ))

    col.addView(sectionLabel("Ссылки и поиск"))
    col.addView(group(browserRow(), searchRow()))
    return col
}

fun Pages.browserRow(prefix: String = ""): View = menuRow("globe", prefix + "Браузер", Web.chosenName(a)) {
    val list = Web.browsers(a)
    val now = list.indexOfFirst { it.first == prefs.browser } + 1
    choiceDialog("Где открывать ссылки", listOf("Как в телефоне") + list.map { it.second }, now) { i ->
        prefs.browser = if (i == 0) "" else list[i - 1].first
        a.refreshTop()
    }
}

fun Pages.searchRow(prefix: String = ""): View = menuRow("search", prefix + "Поисковик", if (prefs.searchGoogle) "Google" else "Яндекс") {
    choiceDialog("Поисковик", listOf("Яндекс", "Google"), if (prefs.searchGoogle) 1 else 0) { i ->
        prefs.searchGoogle = i == 1
        a.refreshTop()
    }
}
