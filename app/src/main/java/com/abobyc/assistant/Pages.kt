package com.abobyc.assistant

import android.Manifest
import android.app.NotificationManager
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import java.util.concurrent.atomic.AtomicBoolean
import android.widget.ProgressBar
import android.content.res.ColorStateList
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Вкладки «Вызов», «Сценарии», «Профиль» и простые подстраницы. Настройки — в PagesSettings.kt. */
class Pages(val a: MainActivity) : ContextWrapper(a) {
    val prefs: Prefs get() = a.prefs

    fun vbox(): LinearLayout {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        return c
    }

    fun spacer(h: Int): View {
        val v = View(this)
        v.layoutParams = LinearLayout.LayoutParams(MATCH, dp(h))
        return v
    }

    private fun restartIsland() {
        val s = IslandService.inst
        if (s != null) s.reloadLayout()
    }

    // ---------- вкладка «Вызов» ----------

    fun callTab(): View {
        val col = vbox()
        col.addView(screenTitle("Вызов ABOBYC"))

        // карточка островка
        val box = vbox()
        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        top.addView(iconTile("island"))
        val tc = vbox()
        tc.addView(tv("Островок", 18f, C.TEXT, true))
        tc.addView(tv(if (IslandService.running) "Включён" else "Выключен", 13f, if (IslandService.running) C.OK else C.SUB))
        val tcl = LinearLayout.LayoutParams(0, WRAP, 1f)
        tcl.leftMargin = dp(14)
        top.addView(tc, tcl)
        box.addView(top)
        val sc = prefs.islandScale.coerceIn(0.6f, 1.8f)
        fun d(v: Float): Int = dp((v * sc).toInt())
        val look = IslandLook(prefs)
        val pv = LinearLayout(this)
        pv.orientation = LinearLayout.HORIZONTAL
        pv.gravity = Gravity.CENTER
        pv.setPadding(d(14f), d(8f), d(16f), d(8f))
        val radius = (d(40f) / 2f * prefs.islandRadius.coerceIn(0, 100) / 100f).toInt()
        pv.background = bg(look.fill, radius, maxOf(1, d(1f)), look.stroke)
        if (prefs.islandGlow) pv.elevation = d(6f).toFloat()
        val w = WaveView(this)
        w.style = prefs.islandIndicator.coerceIn(0, 2)
        w.color = look.wave
        w.start()
        pv.addView(w, LinearLayout.LayoutParams(d(30f), d(22f)))
        if (!prefs.islandCompact) {
            val pt = tv("ABOBYC", 13f * sc, look.text, true)
            pt.setPadding(d(8f), 0, 0, 0)
            pv.addView(pt)
        }
        val pl = LinearLayout.LayoutParams(WRAP, WRAP)
        pl.topMargin = dp(14)
        pl.gravity = Gravity.CENTER_HORIZONTAL
        box.addView(pv, pl)
        col.addView(card(box))

        col.addView(group(
            toggleRow("layers", "Показ поверх приложений", "Нужно разрешение «Поверх других окон»", IslandService.running) { on ->
                if (on) a.startIsland() else a.stopIsland()
                a.window.decorView.postDelayed({ a.refreshTab() }, 700L)
            },
            menuRow("palette", "Оформление островка", "Размер, цвет, форма, индикатор") { a.push("Оформление островка") { islandStylePage() } },
            menuRow("eye", "Где показывать", "Правила для каждого приложения") { a.push("Где показывать") { islandAppsPage() } }
        ))

        col.addView(sectionLabel("Когда показывать"))
        val modes = listOf(
            Triple("Постоянный островок", "Всегда на экране, пока не скрыт правилами", 0),
            Triple("Появляется по вызову", "Только когда вы зовёте ассистента или он отвечает", 1),
            Triple("Без островка", "Вызов только из приложения или словом «" + Persona.name + "»", 2)
        )
        val cards = vbox()
        for (m in modes) {
            val r = LinearLayout(this)
            r.orientation = LinearLayout.HORIZONTAL
            r.gravity = Gravity.CENTER_VERTICAL
            r.setPadding(dp(18), dp(16), dp(18), dp(16))
            val on = prefs.islandMode == m.third
            r.background = CardBg(false, dp(26), if (on) 2 else 0, if (on) C.ACC1 else 0)
            val tc2 = vbox()
            tc2.addView(tv(m.first, 17f, C.TEXT, true))
            tc2.addView(tv(m.second, 13f, C.SUB))
            r.addView(tc2, LinearLayout.LayoutParams(0, WRAP, 1f))
            r.addView(RadioView(this, on))
            r.setOnClickListener {
                prefs.islandMode = m.third
                IslandService.inst?.evaluate()
                a.refreshTab()
            }
            r.press()
            val rl = LinearLayout.LayoutParams(MATCH, WRAP)
            rl.topMargin = dp(8)
            cards.addView(r, rl)
        }
        col.addView(cards)
        col.addView(group(
            toggleRow("screen", "Скрывать в альбомном режиме", "Чтобы не мешал в играх и видео", prefs.hideLandscape) {
                prefs.hideLandscape = it
                IslandService.inst?.evaluate()
            },
            toggleRow("bolt", "Скрывать в играх", "Определяется автоматически по категории приложения", prefs.autoHideGames) {
                prefs.autoHideGames = it
                IslandService.inst?.evaluate()
            },
            toggleRow("play", "Скрывать в видеоприложениях", "YouTube, плееры и подобные", prefs.autoHideVideo) {
                prefs.autoHideVideo = it
                IslandService.inst?.evaluate()
            },
            toggleRow("shield", "Показывать на экране блокировки", "Островок поверх заблокированного экрана (нужна служба доступности)", prefs.islandOnLock) {
                prefs.islandOnLock = it
                if (it && AbobycAccess.inst == null) a.toast("Включите службу доступности ABOBYC: Профиль → Разрешения Android")
                IslandService.inst?.reloadLayout()
            }
        ))
        col.addView(hintText("Для отдельных приложений есть правила «Где показывать». Нужна включённая служба доступности — по ней островок узнаёт, какое приложение открыто."))

        col.addView(sectionLabel("Способы вызова"))
        val micOk = a.hasPerm(Manifest.permission.RECORD_AUDIO)
        col.addView(group(
            menuRow("headset", "Цифровой помощник Android", "Вызов долгим нажатием кнопки «Домой»") { openAssistSettings() },
            toggleRow("mic", "Обращение «" + Persona.name + "»", "Слушает слово вызова, пока работает островок", prefs.wake) { on ->
                prefs.wake = on
                if (on && !IslandService.running) a.toast("Включите островок, чтобы слово вызова работало")
                Dialogue.setWake(on && IslandService.running)
                restartIsland()
            },
            valueRow("shield", "Доступ к микрофону", if (micOk) "Выдан" else "Не выдан") { a.requestPerms() },
            toggleRow("wave", "Продолжать голосовой ввод", "После ответа снова слушает команду", prefs.continueVoice) { prefs.continueVoice = it },
            toggleRow("volume", "Озвучивать ответы", "Голос выбирается в Профиль → Настройки", prefs.speak) { prefs.speak = it },
            menuRow("play", "Проверить голос", "Произнесёт короткую фразу") {
                Speaker.preview(a, Persona.greet(prefs.name))
            }
        ))

        col.addView(sectionLabel("Управление телефоном"))
        col.addView(group(
            toggleRow("phone", "Команды телефона", "Звонки, будильники, яркость, приложения", prefs.phoneCommands) { prefs.phoneCommands = it },
            checkRow("cursor", "Визуальное управление", "Нажимает и вводит текст в других приложениях", prefs.visualControl, { prefs.visualControl = it }, "БЕТА"),
            toggleRow("sparkle", "Показывать, как открываются приложения", "Подсвечивает места нажатий", prefs.showOpening) { prefs.showOpening = it },
            toggleRow("eye", "Показывать экран ИИ", "Для «что на экране» отправляет снимок экрана (Android 11+)", prefs.shareScreen) { prefs.shareScreen = it },
            toggleRow("send", "Подтверждать отправку сообщений", "Покажу текст и спрошу «да» или «нет»", prefs.confirmSend) { prefs.confirmSend = it }
        ))

        col.addView(sectionLabel("Инструменты"))
        col.addView(group(
            menuRow("layers", "Сценарии", "Наборы команд в один клик") { a.showTab(3) },
            menuRow("shield", "Разрешения Android", null) { a.push("Разрешения Android") { permsPage() } },
            menuRow("book", "Как управлять экраном", "Примеры команд") { a.push("Как управлять экраном") { screenHelpPage() } }
        ))
        return col
    }

    /** Открывает настройки цифрового помощника. Окно выбора роли не годится: Android не даёт запрашивать роль помощника. */
    fun openAssistSettings() {
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                val rm = a.getSystemService(android.app.role.RoleManager::class.java)
                if (rm != null && rm.isRoleHeld("android.app.role.ASSISTANT")) {
                    a.toast("ABOBYC уже выбран цифровым помощником. Удерживайте «Домой» или кнопку питания")
                    return
                }
            } catch (e: Exception) {
            }
        }
        val tries = listOf(Settings.ACTION_VOICE_INPUT_SETTINGS, Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS, Settings.ACTION_SETTINGS)
        for (t in tries) {
            try {
                a.startActivity(Intent(t))
                a.toast("Выберите «Цифровой помощник» → ABOBYC. Если его нет в списке, на вашем телефоне это скрыто: используйте островок и слово «" + Persona.name + "»")
                return
            } catch (e: Exception) {
            }
        }
    }

    // ---------- вкладка «Сценарии» ----------

    private val templates = listOf(
        Scenario("Доброе утро", "яркость на 60, выключи не беспокоить, какая погода, который час"),
        Scenario("Ночной режим", "включи не беспокоить, яркость на 10, громкость на 0"),
        Scenario("Работа", "включи не беспокоить, громкость на 20, открой календарь"),
        Scenario("Фокус 25 минут", "включи не беспокоить, поставь таймер на 25 минут"),
        Scenario("В дорогу", "громкость на 80, открой карты, включи музыку"),
        Scenario("Кино", "яркость на 30, громкость на 70, открой YouTube")
    )

    fun runScenario(s: Scenario) {
        prefs.addRun(s.name)
        a.openChat()
        Dialogue.submit(s.cmds, false)
    }

    fun scenariosTab(): View {
        val col = vbox()
        val mine = prefs.scenarios()
        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        val tcol = vbox()
        tcol.addView(tv("Сценарии", 32f, C.TEXT, true))
        tcol.addView(tv(mine.size.toString() + " сохранено · на устройстве", 13f, C.SUB))
        head.addView(tcol, LinearLayout.LayoutParams(0, WRAP, 1f))
        head.addView(circleBtn("plus", 48, true) { scenarioDialog(null) })
        col.addView(head)

        col.addView(spacer(10))
        col.addView(group(
            menuRow("sparkle", "Создать с ИИ", "Опишите словами, что должно происходить") { aiScenarioDialog() }
        ))

        val tabs = LinearLayout(this)
        tabs.orientation = LinearLayout.HORIZONTAL
        tabs.setPadding(0, dp(16), 0, dp(4))
        val t1 = tv("Мои сценарии", 15f, C.TEXT, true)
        t1.setPadding(dp(18), dp(10), dp(18), dp(10))
        t1.background = CardBg(true, dp(22))
        val t2 = tv("Импорт", 15f, C.SUB, true)
        t2.setPadding(dp(18), dp(10), dp(18), dp(10))
        t2.setOnClickListener { importScenario() }
        tabs.addView(t1)
        tabs.addView(t2)
        col.addView(tabs)

        if (mine.isEmpty()) {
            val e = LinearLayout(this)
            e.orientation = LinearLayout.VERTICAL
            e.gravity = Gravity.CENTER
            e.setPadding(dp(20), dp(30), dp(20), dp(30))
            e.background = bg(0, dp(26), 2, C.LINE)
            e.addView(tv("Пока пусто", 17f, C.TEXT, true))
            e.addView(tv("Создайте свой сценарий или возьмите шаблон ниже", 13f, C.SUB))
            col.addView(e, LinearLayout.LayoutParams(MATCH, WRAP))
        } else {
            val rows = ArrayList<View>()
            for (s in mine) {
                val r = menuRow("play", s.name, s.cmds) { runScenario(s) }
                r.setOnLongClickListener {
                    scenarioMenu(s)
                    true
                }
                rows.add(r)
            }
            col.addView(group(rows))
            col.addView(hintText("Нажмите — запустить. Удерживайте — изменить, скопировать или удалить."))
        }

        col.addView(sectionLabel("Шаблоны"))
        val grid = GridLayout(this)
        grid.columnCount = 2
        for (t in templates) {
            val c = vbox()
            c.setPadding(dp(16), dp(16), dp(16), dp(16))
            c.background = CardBg(false, dp(24))
            c.addView(tv(t.name, 16f, C.TEXT, true))
            val d = tv(t.cmds, 12f, C.SUB)
            d.maxLines = 3
            d.setPadding(0, dp(6), 0, 0)
            c.addView(d)
            c.setOnClickListener { templateDialog(t) }
            c.press()
            val gl = GridLayout.LayoutParams()
            gl.width = (resources.displayMetrics.widthPixels - dp(32) - dp(12)) / 2
            gl.height = WRAP
            gl.setMargins(dp(3), dp(3), dp(3), dp(3))
            grid.addView(c, gl)
        }
        col.addView(grid)

        val runs = prefs.runs()
        if (runs.isNotEmpty()) {
            col.addView(sectionLabel("Последние запуски"))
            val rows = ArrayList<View>()
            for (r in runs.take(5)) rows.add(row("clock", r, null, null, null))
            col.addView(group(rows))
        }
        return col
    }

    private fun templateDialog(t: Scenario) {
        sheet(t.name) { box, dismiss ->
            box.addView(tv(t.cmds, 15f, C.MID))
            dialogButtons(box, "Запустить", "Закрыть", dismiss, { runScenario(t) }, "Сохранить себе", {
                val l = prefs.scenarios()
                l.add(t)
                prefs.saveScenarios(l)
                dismiss()
                a.refreshTab()
            })
        }
    }

    private fun scenarioMenu(s: Scenario) {
        choiceDialog(s.name, listOf("Запустить", "Изменить", "Скопировать (для импорта)", "Удалить"), -1) { i ->
            when (i) {
                0 -> runScenario(s)
                1 -> scenarioDialog(s)
                2 -> a.copyText("ABOBYC-SCENARIO\n" + s.name + "\n" + s.cmds)
                else -> confirmDialog("Удалить сценарий?", "«" + s.name + "»", "Удалить") {
                    val l = prefs.scenarios()
                    l.removeAll { it.name == s.name && it.cmds == s.cmds }
                    prefs.saveScenarios(l)
                    a.refreshTab()
                }
            }
        }
    }

    private fun scenarioDialog(old: Scenario?, name0: String = "", cmds0: String = "") {
        sheet(if (old == null) "Новый сценарий" else "Изменить сценарий") { box, dismiss ->
            val n = field("Название", old?.name ?: name0)
            val c = field("Команды через запятую", old?.cmds ?: cmds0, true)
            box.addView(n, LinearLayout.LayoutParams(MATCH, WRAP))
            val cl = LinearLayout.LayoutParams(MATCH, WRAP)
            cl.topMargin = dp(10)
            box.addView(c, cl)
            box.addView(hintText("Например: включи не беспокоить, яркость на 20, поставь таймер на 10 минут"))
            dialogButtons(box, "Сохранить", "Отмена", dismiss, {
                val nm = n.text.toString().trim()
                val cm = c.text.toString().trim()
                if (nm.isNotEmpty() && cm.isNotEmpty()) {
                    val l = prefs.scenarios()
                    if (old != null) l.removeAll { it.name == old.name && it.cmds == old.cmds }
                    l.add(Scenario(nm, cm))
                    prefs.saveScenarios(l)
                    dismiss()
                    a.refreshTab()
                } else a.toast("Заполните название и команды")
            })
        }
    }

    private fun aiScenarioDialog() {
        if (!prefs.ai) {
            a.toast("Включите ИИ: Профиль → Настройки → ИИ")
            return
        }
        inputDialog("Что должен делать сценарий?", "Например: вечерний режим для чтения", "", true, "Создать") { d ->
            if (d.isEmpty()) return@inputDialog
            a.toast("Составляю…")
            Ai.scenario(prefs, d) { cmds, err ->
                if (cmds == null) a.toast(err ?: "ИИ не ответил")
                else scenarioDialog(null, d.take(28), cmds)
            }
        }
    }

    private fun importScenario() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val t = cm.primaryClip?.getItemAt(0)?.text?.toString() ?: ""
        val lines = t.split("\n")
        if (lines.size >= 3 && lines[0].trim() == "ABOBYC-SCENARIO") {
            val l = prefs.scenarios()
            l.add(Scenario(lines[1].trim(), lines.drop(2).joinToString(", ").trim()))
            prefs.saveScenarios(l)
            a.toast("Сценарий импортирован")
            a.refreshTab()
        } else {
            a.toast("В буфере нет сценария. Скопируйте его через меню сценария (удерживайте)")
        }
    }

    // ---------- вкладка «Профиль» ----------

    fun profileTab(): View {
        val col = vbox()
        col.addView(screenTitle("Профиль"))
        val u = LinearLayout(this)
        u.orientation = LinearLayout.HORIZONTAL
        u.gravity = Gravity.CENTER_VERTICAL
        val av = Avatar.view(a, 64)
        av.setOnClickListener { pickAvatar() }
        av.press()
        u.addView(av, LinearLayout.LayoutParams(dp(64), dp(64)))
        val tc = vbox()
        val shown = prefs.nick.ifEmpty { prefs.name.ifEmpty { "Пользователь" } }
        tc.addView(tv(shown, 22f, C.TEXT, true))
        tc.addView(tv(if (prefs.nick.isNotEmpty() && prefs.name.isNotEmpty()) prefs.name else "ABOBYC · данные на устройстве", 13f, C.SUB))
        val tl = LinearLayout.LayoutParams(0, WRAP, 1f)
        tl.leftMargin = dp(16)
        u.addView(tc, tl)
        u.addView(circleBtn("pencil", 42, false) { editProfile() })
        col.addView(card(u, 18))
        col.addView(group(
            menuRow("globe", "Город", if (prefs.city.isNotEmpty()) prefs.city else "Не задан") {
                inputDialog("Ваш город", "Ваш город", prefs.city) {
                    prefs.city = it
                    a.refreshTab()
                }
            }
        ))

        col.addView(group(
            menuRow("bell", "Напоминания", "Созданные голосом") { a.push("Напоминания") { remindersPage() } },
            menuRow("sliders", "Настройки", "Все настройки по разделам и поиск") { a.push("Настройки") { settingsPage() } }
        ))
        col.addView(group(
            menuRow("db", "Данные и чаты", "История, заметки, очистка") { a.push("Данные и чаты") { dataPage() } },
            menuRow("brain", "Память", "Что ассистент помнит · псевдонимы контактов") { a.push("Память") { memoryPage() } }
        ))
        col.addView(group(
            menuRow("shield", "Разрешения Android", null) { a.push("Разрешения Android") { permsPage() } },
            menuRow("headset", "Поддержка", "Журнал и диагностика") { a.push("Поддержка") { supportPage() } },
            menuRow("info", "О приложении", "Версия и обновления") { a.push("О приложении") { aboutPage() } }
        ))
        return col
    }

    private fun editProfile() {
        choiceDialog("Изменить профиль", listOf("Ник", "Аватарка", "Имя"), -1) { i ->
            when (i) {
                0 -> inputDialog("Ваш ник", "Например: abobus", prefs.nick) { wanted ->
                    if (wanted.isNotEmpty()) Nick.claim(a, wanted) { r ->
                        a.toast(Nick.message(r))
                        a.refreshTab()
                    }
                }
                1 -> pickAvatar()
                else -> inputDialog("Как к вам обращаться?", "Ваше имя", prefs.name) {
                    prefs.name = it
                    a.refreshTab()
                }
            }
        }
    }

    private fun pickAvatar() {
        a.pickContent("image/*") { uri ->
            // большие картинки копируются не на главном потоке, чтобы экран не замирал
            if (uri != null) Thread {
                val ok = Avatar.save(a, uri)
                a.runOnUiThread {
                    if (ok) a.refreshTab() else a.toast("Не удалось открыть картинку")
                }
            }.start()
        }
    }

    // ---------- простые страницы ----------

    fun remindersPage(): View {
        val col = vbox()
        val l = prefs.reminders().sortedBy { it.at }
        if (l.isEmpty()) {
            col.addView(hintText("Пока нет напоминаний. Скажите: «напомни через 10 минут позвонить маме»."))
            return col
        }
        val fmt = SimpleDateFormat("d MMM, HH:mm", L.locale())
        val rows = ArrayList<View>()
        for (r in l) {
            rows.add(menuRow("bell", r.text, fmt.format(Date(r.at))) {
                confirmDialog("Удалить напоминание?", r.text, "Удалить") {
                    Reminders.cancel(this, r)
                    val rest = prefs.reminders()
                    rest.removeAll { it.id == r.id }
                    prefs.saveReminders(rest)
                    a.refreshTop()
                }
            })
        }
        col.addView(group(rows))
        return col
    }

    fun permsPage(): View {
        val col = vbox()
        fun row(icon: String, title: String, ok: Boolean, action: () -> Unit) {
            col.addView(group(valueRow(icon, title, if (ok) "Выдано" else "Выдать", action)))
        }
        col.addView(hintText("Если после перезагрузки помощник или островок пропадают, разрешите автозапуск и работу без ограничений батареи."))
        col.addView(group(
            menuRow("bolt", "Работа без ограничений батареи", "Выберите «Все приложения» → ABOBYC → Не оптимизировать") {
                try {
                    a.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                } catch (e: Exception) {
                    a.toast("Не получилось открыть настройки")
                }
            },
            menuRow("refresh", "Автозапуск", "Откроются свойства приложения: включите автозапуск") {
                a.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName")))
            }
        ))
        row("mic", "Микрофон", a.hasPerm(Manifest.permission.RECORD_AUDIO)) { a.requestPerms() }
        row("user", "Контакты (позвонить и написать по имени)", a.hasPerm(Manifest.permission.READ_CONTACTS)) { a.requestPerms() }
        row("phone", "Звонки без кнопки вызова", a.hasPerm(Manifest.permission.CALL_PHONE)) { a.requestPerms() }
        row("message", "СМС (отправлять самому)", a.hasPerm(Manifest.permission.SEND_SMS)) { a.requestPerms() }
        if (Build.VERSION.SDK_INT >= 33) {
            row("bell", "Уведомления (напоминания)", a.hasPerm(Manifest.permission.POST_NOTIFICATIONS)) { a.requestPerms() }
        }
        row("layers", "Поверх других окон (островок)", Settings.canDrawOverlays(this)) {
            a.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + packageName)))
        }
        row("sun", "Изменение системных настроек (яркость)", Settings.System.canWrite(this)) {
            a.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + packageName)))
        }
        row("cursor", "Служба доступности (экран, нажатия, ввод)", AbobycAccess.inst != null) {
            a.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        val nmg = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        row("moon", "Режим «Не беспокоить»", nmg.isNotificationPolicyAccessGranted) {
            a.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        }
        col.addView(hintText(
            "Если Android не даёт включить службу доступности (серая кнопка): Настройки → Приложения → ABOBYC → ⋮ (три точки) → " +
                "«Разрешить ограниченные настройки», затем включите службу снова.\n\n" +
                "Служба доступности нужна, чтобы видеть экран, нажимать кнопки и вводить текст в других приложениях. " +
                "Она работает только по вашей команде и ничего не отправляет без запроса к ИИ."
        ))
        return col
    }

    fun screenHelpPage(): View {
        val col = vbox()
        col.addView(hintText("Включите службу доступности (Разрешения Android) и скажите:"))
        col.addView(group(
            row("eye", "«Что на экране?»", "Опишет, что видит", null, null),
            row("brain", "«Реши задачу на экране»", "Решит и даст ответ", null, null),
            row("check", "«Дай ответ»", "Ответит на вопрос, который открыт", null, null),
            row("message", "«Открой ВК, отправь сообщение подруге привет»", "Найдёт контакт, откроет чат, отправит", null, null),
            row("cursor", "«Открой ВК, открой чат, выбери первый чат и напиши привет»", "Цепочка команд по шагам", null, null),
            row("search", "«Нажми на Войти», «прокрути вниз»", "Управление текущим экраном", null, null)
        ))
        col.addView(hintText(
            "Для разбора картинок (задачи на фото, схемы) нужен ИИ, который видит изображения: Gemini, Groq, OpenRouter или Mistral с ключом, " +
                "и Android 11+. Без этого читается только текст экрана.\n\n" +
                "Если контакт называется длинно, задайте псевдоним: Профиль → Память → Псевдонимы (например «подруга»)."
        ))
        return col
    }

    fun dataPage(): View {
        val col = vbox()
        col.addView(group(
            toggleRow("db", "Сохранять историю чатов", "Временный чат не сохраняется никогда", prefs.saveHistory) { prefs.saveHistory = it }
        ))
        col.addView(group(
            menuRow("download", "Сохранить резервную копию", "Чаты, память, настройки, картинки. Без ключей ИИ") {
                a.createFile("abobyc-backup.zip", "application/zip") { uri ->
                    if (uri != null) {
                        val app = a.applicationContext
                        a.toast("Сохраняю…")
                        Thread {
                            val ok = Backup.export(app, uri)
                            a.runOnUiThread { a.toast(if (ok) "Копия сохранена" else "Не получилось сохранить копию") }
                        }.start()
                    }
                }
            },
            menuRow("refresh", "Восстановить из копии", "Заменит текущие чаты и настройки") {
                confirmDialog("Восстановить из копии?", "Текущие чаты и настройки будут заменены. Открывайте только свои копии.", "Выбрать файл") {
                    a.pickContent("*/*") { uri ->
                        if (uri != null) {
                            val app = a.applicationContext
                            a.toast("Восстанавливаю…")
                            Dialogue.newChat(false)
                            Thread {
                                val ok = Backup.restore(app, uri)
                                a.runOnUiThread {
                                    if (ok) {
                                        Fx.load(prefs)
                                        L.en = prefs.appLang == 1
                                        Dialogue.newChat(false)
                                        a.recreateTheme()
                                    }
                                    a.toast(if (ok) "Восстановлено" else "Это не копия ABOBYC или файл повреждён")
                                }
                            }.start()
                        }
                    }
                }
            }
        ))
        col.addView(group(
            menuRow("book", "Заметки", "Созданные командой «запомни …»") { a.push("Заметки") { notesPage() } },
            menuRow("trash", "Удалить все чаты", null) {
                confirmDialog("Удалить все чаты?", "Это нельзя отменить.", "Удалить") {
                    Chats(this).deleteAll()
                    Dialogue.newChat(false)
                    a.toast("Готово")
                }
            },
            menuRow("trash", "Стереть журнал и временные данные", null) {
                prefs.saveRuns(emptyList())
                a.toast("Готово")
            }
        ))
        return col
    }

    private fun notesPage(): View {
        val col = vbox()
        val l = prefs.notes()
        if (l.isEmpty()) {
            col.addView(hintText("Заметок нет. Скажите «запомни купить хлеб»."))
            return col
        }
        val rows = ArrayList<View>()
        for ((i, n) in l.withIndex()) {
            rows.add(menuRow("book", n, "Нажмите, чтобы удалить") {
                val cur = prefs.notes()
                if (i < cur.size) cur.removeAt(i)
                prefs.saveNotes(cur)
                a.refreshTop()
            })
        }
        col.addView(group(rows))
        return col
    }

    fun memoryPage(): View {
        val col = vbox()
        col.addView(group(
            toggleRow("brain", "Память включена", "ИИ учитывает факты о вас в ответах", prefs.memoryOn) { prefs.memoryOn = it },
            toggleRow("sparkle", "Запоминать самому", "Имя, город, близкие, вкусы и привычки — из ваших слов в чате", prefs.autoMemory) { prefs.autoMemory = it },
            toggleRow("message", "Память в новых чатах", "В каждом чате можно поменять через ⋮", prefs.newChatMemory) { prefs.newChatMemory = it },
            toggleRow("user", "Знакомиться ближе", "Иногда спрашивать о вас, чтобы лучше помогать", prefs.getToKnow) { prefs.getToKnow = it }
        ))
        col.addView(sectionLabel("Что я помню"))
        val mem = prefs.memory()
        if (mem.isEmpty()) {
            col.addView(hintText("Пока ничего. Скажите: «запомни, что я живу в Самаре» или добавьте вручную."))
        } else {
            val rows = ArrayList<View>()
            for ((i, m) in mem.withIndex()) {
                rows.add(menuRow("bulb", m, "Нажмите, чтобы удалить") {
                    val cur = prefs.memory()
                    if (i < cur.size) cur.removeAt(i)
                    prefs.saveMemory(cur)
                    a.refreshTop()
                })
            }
            col.addView(group(rows))
        }
        col.addView(group(menuRow("plus", "Добавить факт", null) {
            inputDialog("Что запомнить?", "Например: у меня аллергия на орехи", "", true, "Запомнить") { t ->
                if (t.isNotEmpty()) {
                    val cur = prefs.memory()
                    cur.add(t)
                    prefs.saveMemory(cur)
                    a.refreshTop()
                }
            }
        }))

        col.addView(sectionLabel("Псевдонимы контактов"))
        col.addView(hintText("Скажите «подруга» — найду контакт с нужным именем. Так не нужно произносить длинные названия."))
        val al = prefs.aliases()
        if (al.isNotEmpty()) {
            val rows = ArrayList<View>()
            for ((k, v) in al) {
                rows.add(menuRow("user", "«" + k + "»", v) {
                    choiceDialog(k, listOf("Изменить", "Удалить"), -1) { i ->
                        if (i == 0) aliasDialog(k, v) else {
                            val cur = prefs.aliases()
                            cur.remove(k)
                            prefs.saveAliases(cur)
                            a.refreshTop()
                        }
                    }
                })
            }
            col.addView(group(rows))
        }
        col.addView(group(menuRow("user", "Добавить псевдоним", null) { aliasDialog("", "") }))
        return col
    }

    private fun aliasDialog(k0: String, v0: String) {
        sheet("Псевдоним контакта") { box, dismiss ->
            val k = field("Как вы говорите (например: подруга)", k0)
            val v = field("Имя контакта в телефоне", v0)
            box.addView(k, LinearLayout.LayoutParams(MATCH, WRAP))
            val vl = LinearLayout.LayoutParams(MATCH, WRAP)
            vl.topMargin = dp(10)
            box.addView(v, vl)
            val pick = tv("Выбрать из контактов", 15f, C.ACC1, true)
            pick.setPadding(0, dp(12), 0, dp(4))
            pick.setOnClickListener {
                if (!a.hasPerm(Manifest.permission.READ_CONTACTS)) {
                    a.requestPerms()
                } else {
                    val names = Contacts.all(this).map { it.name }.distinct().sorted()
                    if (names.isEmpty()) a.toast("Контакты не найдены")
                    else choiceDialog("Контакт", names, -1) { i -> v.setText(names[i]) }
                }
            }
            box.addView(pick)
            dialogButtons(box, "Сохранить", "Отмена", dismiss, {
                val kk = k.text.toString().trim().lowercase()
                val vv = v.text.toString().trim()
                if (kk.isNotEmpty() && vv.isNotEmpty()) {
                    val cur = prefs.aliases()
                    if (k0.isNotEmpty()) cur.remove(k0)
                    cur[kk] = vv
                    prefs.saveAliases(cur)
                    dismiss()
                    a.refreshTop()
                } else a.toast("Заполните оба поля")
            })
        }
    }

    fun supportPage(): View {
        val col = vbox()
        val info = "ABOBYC " + version() + " · Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ") · " + Build.MANUFACTURER + " " + Build.MODEL +
            "\nДоступность: " + (if (AbobycAccess.inst != null) "включена" else "выключена") +
            " · островок: " + (if (IslandService.running) "работает" else "выключен") +
            "\nИИ: " + Ai.byId(prefs.aiProv).name + (if (Ai.lastUsed.isNotEmpty()) " · последний ответ: " + Ai.lastUsed else "")
        col.addView(card(tv(info, 13f, C.MID)))
        col.addView(group(
            menuRow("copy", "Скопировать журнал", "Отправьте разработчику при ошибке") { a.copyText(info + "\n\n" + Log.dump()) },
            menuRow("refresh", "Проверить связь с ИИ", null) { aiTest() }
        ))
        col.addView(sectionLabel("Журнал"))
        val log = Log.dump()
        col.addView(card(tv(if (log.isEmpty()) "Журнал пуст" else log, 11f, C.SUB)))
        return col
    }

    /** Проверяет все ИИ-сервисы сразу и показывает результат. */
    fun checkServices() {
        a.toast("Проверяю связь и сервисы…")
        Thread {
            val lines = Ai.netCheck() + listOf("—") + Ai.testAll(prefs)
            a.runOnUiThread {
                sheet("Состояние сервисов ИИ") { box, dismiss ->
                    for (ln in lines) {
                        val t = tv(ln, 13.5f, if (ln.startsWith("✓")) C.OK else C.SUB)
                        t.setPadding(dp(2), dp(5), dp(2), dp(5))
                        box.addView(t)
                    }
                    box.addView(hintText("В режиме «Авто» приложение само использует самый быстрый из рабочих."))
                    a.refreshTop()
                }
            }
        }.start()
    }

    fun aiTest() {
        a.toast("Проверяю…")
        val t0 = System.currentTimeMillis()
        Ai.ask(prefs, emptyList(), "Ответь одним словом: работаю") { r ->
            val sec = (System.currentTimeMillis() - t0) / 1000.0
            val e = r.error
            if (e != null) a.toast("Ошибка: " + e)
            else a.toast("Ответ за " + String.format(Locale.US, "%.1f", sec) + " с · " + Ai.lastUsed)
        }
    }

    fun version(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: ""
    } catch (e: Exception) {
        ""
    }

    fun aboutPage(): View {
        val col = vbox()
        val h = vbox()
        h.gravity = Gravity.CENTER_HORIZONTAL
        h.addView(LogoView(this, C.TEXT), LinearLayout.LayoutParams(dp(72), dp(72)))
        val t = tv("ABOBYC", 26f, C.TEXT, true)
        t.setPadding(0, dp(12), 0, dp(2))
        h.addView(t)
        h.addView(tv("Версия " + version(), 14f, C.SUB))
        col.addView(card(h, 24))
        col.addView(group(
            menuRow("download", "Проверить обновление", "Из GitHub-релиза") { checkUpdate(true) }
        ))
        col.addView(hintText("Обновить через Termux:\ncurl -L " + Updater.APK_URL + " -o ~/ABOBYC.apk && termux-open ~/ABOBYC.apk"))
        col.addView(group(
            menuRow("copy", "Скопировать команду Termux", null) {
                a.copyText("curl -L " + Updater.APK_URL + " -o ~/ABOBYC.apk && termux-open ~/ABOBYC.apk")
            }
        ))
        return col
    }

    fun checkUpdate(manual: Boolean) {
        if (manual) a.toast("Проверяю обновления…")
        Updater.check(this) { info ->
            if (a.isFinishing || a.isDestroyed) return@check
            val err = info.error
            if (err != null) {
                if (manual) a.toast(err)
            } else if (info.available) {
                a.confirmDialog("Доступна новая версия", "Скачать и установить обновление? Оно ставится поверх текущей версии, данные сохранятся.", "Обновить") {
                    startUpdate()
                }
            } else if (manual) {
                a.toast("У вас последняя версия")
            }
        }
    }

    private fun startUpdate() {
        // без этого разрешения Android не даст приложению установить обновление
        if (!packageManager.canRequestPackageInstalls()) {
            a.toast("Разрешите установку из ABOBYC и нажмите кнопку ещё раз")
            try {
                a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            } catch (e: Exception) {
                a.toast("Откройте настройки Android: установка неизвестных приложений")
            }
            return
        }
        val cancel = AtomicBoolean(false)
        var status: TextView? = null
        var bar: ProgressBar? = null
        val dialog = a.sheet("Обновление") { box, _ ->
            val t = a.tv("Скачиваю…", 15f, C.MID)
            val p = ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal)
            p.max = 100
            p.progressTintList = ColorStateList.valueOf(C.ACC1)
            box.addView(t)
            box.addView(p, LinearLayout.LayoutParams(MATCH, WRAP))
            status = t
            bar = p
        }
        dialog.setCanceledOnTouchOutside(false)
        dialog.setOnDismissListener { cancel.set(true) }
        Updater.fetch(this, cancel, { pct ->
            bar?.progress = pct
            status?.text = L.tr("Скачиваю… $pct%")
        }) { file, error ->
            if (!a.isFinishing && !a.isDestroyed) {
                dialog.dismiss()
                if (file != null) Updater.install(this, file) { a.toast(it) }
                else a.toast(error ?: "Не удалось скачать обновление")
            }
        }
    }
}
