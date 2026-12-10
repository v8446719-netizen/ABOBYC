package com.abobyc.assistant

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.animation.ObjectAnimator
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.HapticFeedbackConstants
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.HorizontalScrollView
import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class MainActivity : Activity(), Voice.Callback {

    private lateinit var prefs: Prefs
    private lateinit var voice: Voice
    private lateinit var content: FrameLayout
    private lateinit var pageHolder: FrameLayout
    private lateinit var statusView: TextView
    private lateinit var navViews: Array<TextView>
    private lateinit var micBtn: TextView
    private lateinit var wave: WaveView
    private var micAnim: ObjectAnimator? = null
    private var typing: View? = null
    private var inputField: EditText? = null

    private var chatView: View? = null
    private var chatBox: LinearLayout? = null
    private var chatScroll: ScrollView? = null
    private var hero: View? = null
    private var tab = 0
    private var pageTitle: String? = null
    private var pageBuilder: (() -> View)? = null
    private var listening = false
    private val ui = Handler(Looper.getMainLooper())

    private val templates = arrayOf(
        arrayOf("🌙 Вечерний режим", "яркость на 20, громкость на 30, включи не беспокоить"),
        arrayOf("📖 Чтение", "яркость на 40, громкость на 20"),
        arrayOf("🔦 Фонарик", "включи фонарик"),
        arrayOf("☀️ Утро", "яркость на 70, громкость на 60, отключи не беспокоить"),
        arrayOf("🤫 Тишина", "без звука, включи не беспокоить"),
        arrayOf("🚗 В дорогу", "громкость на 80, включи bluetooth, какая погода, открой карты"),
        arrayOf("😴 Спать", "яркость на 10, громкость на 0, включи не беспокоить, поставь будильник на 7:00")
    )

    // ---------- жизненный цикл ----------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        voice = Voice(this, this)
        Speaker.init(this)
        buildRoot()
        showTab(0)
        if (!prefs.onboarded) askName()
    }

    override fun onResume() {
        super.onResume()
        val b = pageBuilder
        val t = pageTitle
        if (b != null && t != null) {
            openPage(t, b)
        } else if (tab == 1) {
            showTab(1)
        }
    }

    override fun onDestroy() {
        voice.release()
        super.onDestroy()
    }

    override fun onBackPressed() {
        if (pageBuilder != null) closePage() else super.onBackPressed()
    }

    // ---------- каркас ----------

    private fun buildRoot() {
        val root = FrameLayout(this)
        val gd = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(C.BG2, C.BG))
        root.background = gd
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL

        val top = FrameLayout(this)
        val pillRow = LinearLayout(this)
        pillRow.orientation = LinearLayout.HORIZONTAL
        pillRow.gravity = Gravity.CENTER_VERTICAL
        pillRow.setPadding(dp(14), dp(6), dp(14), dp(6))
        pillRow.background = bg(C.CARD, dp(20), 1, C.LINE)
        wave = WaveView(this)
        wave.visibility = View.GONE
        val wlp = LinearLayout.LayoutParams(dp(24), dp(14))
        wlp.rightMargin = dp(8)
        pillRow.addView(wave, wlp)
        statusView = tv("ABOBYC · Готов", 12f, C.SUB)
        pillRow.addView(statusView)
        val sl = FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER_HORIZONTAL)
        sl.topMargin = dp(8)
        sl.bottomMargin = dp(6)
        top.addView(pillRow, sl)
        col.addView(top, LinearLayout.LayoutParams(MATCH, WRAP))

        content = FrameLayout(this)
        col.addView(content, LinearLayout.LayoutParams(MATCH, 0, 1f))
        col.addView(buildNav(), LinearLayout.LayoutParams(MATCH, WRAP))
        root.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))

        pageHolder = FrameLayout(this)
        pageHolder.setBackgroundColor(C.BG)
        pageHolder.visibility = View.GONE
        pageHolder.isClickable = true
        root.addView(pageHolder, FrameLayout.LayoutParams(MATCH, MATCH))
        setContentView(root)
    }

    private fun buildNav(): View {
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setBackgroundColor(Color.TRANSPARENT)
        bar.setPadding(dp(4), dp(6), dp(4), dp(10))
        val names = arrayOf("Чаты", "Вызов", "", "Сценарии", "Профиль")
        val icons = arrayOf("💬", "📞", "🎤", "⚡", "👤")
        val list = ArrayList<TextView>()
        for (i in 0 until 5) {
            val t = TextView(this)
            t.gravity = Gravity.CENTER
            if (i == 2) {
                t.text = "🎤"
                t.textSize = 22f
                t.setTextColor(C.BG)
                t.background = bg(C.TEXT, dp(28))
                val lp = LinearLayout.LayoutParams(dp(56), dp(56))
                lp.leftMargin = dp(8)
                lp.rightMargin = dp(8)
                t.setOnClickListener { toggleListen() }
                micBtn = t
                bar.addView(t, lp)
            } else {
                t.text = icons[i] + "\n" + names[i]
                t.textSize = 11f
                t.setTextColor(C.SUB)
                t.setPadding(0, dp(4), 0, dp(4))
                t.setOnClickListener { showTab(i) }
                bar.addView(t, LinearLayout.LayoutParams(0, WRAP, 1f))
            }
            list.add(t)
        }
        navViews = list.toTypedArray()
        return bar
    }

    private fun showTab(i: Int) {
        tab = i
        content.removeAllViews()
        val v: View = when (i) {
            1 -> callTab()
            3 -> scenariosTab()
            4 -> profileTab()
            else -> chat()
        }
        content.addView(v, FrameLayout.LayoutParams(MATCH, MATCH))
        for (k in navViews.indices) {
            if (k != 2) {
                navViews[k].setTextColor(if (k == i) C.TEXT else C.SUB)
                navViews[k].background = if (k == i) bg(C.CARD, dp(16), 1, C.LINE) else null
            }
        }
    }

    private fun vbox(): LinearLayout {
        val l = LinearLayout(this)
        l.orientation = LinearLayout.VERTICAL
        l.setPadding(dp(16), dp(12), dp(16), dp(24))
        return l
    }

    private fun setStatus(s: String) {
        statusView.text = "ABOBYC · $s"
    }

    private fun setWave(on: Boolean) {
        if (on) {
            wave.visibility = View.VISIBLE
            wave.start()
        } else {
            wave.stop()
            wave.visibility = View.GONE
        }
    }

    private fun pulse(on: Boolean) {
        micAnim?.cancel()
        micAnim = null
        micBtn.scaleX = 1f
        micBtn.scaleY = 1f
        if (on) {
            val a = ObjectAnimator.ofPropertyValuesHolder(
                micBtn,
                android.animation.PropertyValuesHolder.ofFloat("scaleX", 1f, 1.15f),
                android.animation.PropertyValuesHolder.ofFloat("scaleY", 1f, 1.15f)
            )
            a.duration = 600
            a.repeatCount = ObjectAnimator.INFINITE
            a.repeatMode = ObjectAnimator.REVERSE
            a.interpolator = AccelerateDecelerateInterpolator()
            a.start()
            micAnim = a
        }
    }

    private fun restartIsland() {
        stopService(Intent(this, IslandService::class.java))
        ui.postDelayed({ startIslandIfPossible() }, 600)
    }

    private fun startIslandIfPossible() {
        if (Settings.canDrawOverlays(this) && hasPerm(Manifest.permission.RECORD_AUDIO)) {
            startForegroundService(Intent(this, IslandService::class.java))
        } else {
            toast("Нужны разрешения: микрофон и показ поверх окон")
        }
    }

    private fun copyText(t: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("ABOBYC", t))
        toast("Скопировано")
    }

    private fun toast(s: String) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    }

    private fun hasPerm(p: String): Boolean {
        return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestPerms() {
        val l = ArrayList<String>()
        l.add(Manifest.permission.RECORD_AUDIO)
        l.add(Manifest.permission.READ_CONTACTS)
        if (Build.VERSION.SDK_INT >= 33) l.add(Manifest.permission.POST_NOTIFICATIONS)
        requestPermissions(l.toTypedArray(), 11)
    }

    // ---------- имя при первом запуске ----------

    private fun askName() {
        val et = EditText(this)
        et.hint = "Как к вам обращаться?"
        et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        val box = LinearLayout(this)
        box.setPadding(dp(20), dp(10), dp(20), 0)
        box.addView(et, LinearLayout.LayoutParams(MATCH, WRAP))
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Добро пожаловать в ABOBYC")
            .setMessage("Голосовой помощник для телефона. Бесплатно, без аккаунта и рекламы.")
            .setView(box)
            .setCancelable(false)
            .setPositiveButton("Начать") { _, _ ->
                prefs.name = et.text.toString().trim()
                prefs.onboarded = true
                chatView = null
                showTab(0)
                requestPerms()
            }
            .show()
    }

    // ---------- голос ----------

    private fun toggleListen() {
        if (!hasPerm(Manifest.permission.RECORD_AUDIO)) {
            requestPerms()
            return
        }
        if (listening) voice.stop() else voice.start()
    }

    override fun onState(listening: Boolean) {
        this.listening = listening
        micBtn.text = if (listening) "■" else "🎤"
        setWave(listening)
        pulse(listening)
        if (listening) {
            setStatus("Слушаю…")
            micBtn.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        }
    }

    override fun onPartial(t: String) {
        setStatus("«$t»")
    }

    override fun onResult(t: String) {
        if (t.isNotBlank()) {
            if (tab != 0 || pageBuilder != null) {
                closePageQuiet()
                showTab(0)
            }
            submit(t, null)
        } else {
            setStatus("Готов")
        }
    }

    override fun onError(msg: String) {
        setStatus(msg)
        ui.postDelayed({ setStatus("Готов") }, 3000)
    }

    // ---------- чат ----------

    private fun greeting(): String {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return when {
            h < 5 -> "Доброй ночи"
            h < 11 -> "Доброе утро"
            h < 17 -> "Добрый день"
            else -> "Добрый вечер"
        }
    }

    private fun chat(): View {
        val cached = chatView
        if (cached != null) return cached

        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL

        val sc = ScrollView(this)
        val list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        list.setPadding(dp(12), dp(8), dp(12), dp(8))
        sc.addView(list, FrameLayout.LayoutParams(MATCH, WRAP))

        val heroV = LinearLayout(this)
        heroV.orientation = LinearLayout.VERTICAL
        heroV.gravity = Gravity.CENTER
        heroV.setPadding(dp(24), dp(48), dp(24), dp(24))
        val nm = prefs.name
        val logo = tv("A", 34f, C.TEXT, true)
        logo.gravity = Gravity.CENTER
        logo.background = bg(Color.TRANSPARENT, dp(36), 3, C.TEXT)
        val llp = LinearLayout.LayoutParams(dp(72), dp(72))
        llp.bottomMargin = dp(16)
        heroV.addView(logo, llp)
        val g = tv(greeting() + (if (nm.isNotEmpty()) ", $nm" else ""), 24f, C.TEXT, true)
        g.gravity = Gravity.CENTER
        heroV.addView(g)
        val g2 = tv("Скажите или напишите команду.\nНапример: «включи фонарик и поставь будильник на 7:00»", 14f, C.SUB)
        g2.gravity = Gravity.CENTER
        heroV.addView(g2)
        list.addView(heroV, LinearLayout.LayoutParams(MATCH, WRAP))

        box.addView(sc, LinearLayout.LayoutParams(MATCH, 0, 1f))

        val chipScroll = HorizontalScrollView(this)
        chipScroll.isHorizontalScrollBarEnabled = false
        val chipRow = LinearLayout(this)
        chipRow.orientation = LinearLayout.HORIZONTAL
        chipRow.setPadding(dp(10), dp(4), dp(10), dp(2))
        chipScroll.addView(chipRow, FrameLayout.LayoutParams(WRAP, WRAP))
        box.addView(chipScroll, LinearLayout.LayoutParams(MATCH, WRAP))

        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(12), dp(6), dp(12), dp(6))
        val et = EditText(this)
        et.hint = "Напишите ABOBYC…"
        et.setHintTextColor(C.SUB)
        et.setTextColor(C.TEXT)
        et.textSize = 15f
        et.background = bg(C.CARD, dp(24), 1, C.LINE)
        et.setPadding(dp(16), dp(10), dp(16), dp(10))
        et.maxLines = 4
        et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        val send = tv("➤", 20f, C.BG)
        send.gravity = Gravity.CENTER
        send.background = bg(C.TEXT, dp(22))
        send.setOnClickListener {
            val s = et.text.toString().trim()
            if (s.isNotEmpty()) {
                et.setText("")
                submit(s, null)
            }
        }
        inputField = et
        fun chip(label: String, send: String?, prefill: String) {
            val c = tv(label, 13f, C.TEXT)
            c.setPadding(dp(12), dp(7), dp(12), dp(7))
            c.background = bg(C.CARD, dp(18), 1, C.LINE)
            c.setOnClickListener {
                if (send != null) {
                    submit(send, null)
                } else {
                    et.setText(prefill)
                    et.setSelection(prefill.length)
                    et.requestFocus()
                }
            }
            val lp = LinearLayout.LayoutParams(WRAP, WRAP)
            lp.rightMargin = dp(6)
            chipRow.addView(c, lp)
        }
        chip("🔦 Фонарик", "включи фонарик", "")
        chip("🌤 Погода", "какая погода", "")
        chip("⏰ Будильник", null, "поставь будильник на ")
        chip("⏱ Таймер", null, "поставь таймер на ")
        chip("🔔 Напомнить", null, "напомни через 10 минут ")
        chip("🧮 Посчитать", null, "посчитай ")
        chip("🎵 Музыка", null, "включи песню ")
        chip("📝 Заметка", null, "запомни ")
        chip("❓ Умею", "что ты умеешь", "")
        row.addView(et, LinearLayout.LayoutParams(0, WRAP, 1f))
        val slp = LinearLayout.LayoutParams(dp(44), dp(44))
        slp.leftMargin = dp(8)
        row.addView(send, slp)
        box.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))

        chatBox = list
        chatScroll = sc
        hero = heroV
        chatView = box

        for (m in prefs.chat()) addBubble(m.role, m.text)
        return box
    }

    private fun rich(text: String): CharSequence {
        val out = SpannableStringBuilder()
        val lines = text.split("\n")
        for ((idx, ln) in lines.withIndex()) {
            val st = out.length
            out.append(md(ln))
            if (ln.isNotEmpty()) {
                val c = when (ln[0]) {
                    '✓' -> C.OK
                    '✗' -> C.BAD
                    '⚠' -> Color.parseColor("#FFD60A")
                    else -> 0
                }
                if (c != 0) out.setSpan(ForegroundColorSpan(c), st, st + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (idx < lines.size - 1) out.append("\n")
        }
        return out
    }

    private fun addBubble(role: String, text: String) {
        val box = chatBox ?: return
        hero?.visibility = View.GONE
        val user = role == "u"
        val b = tv("", 15f, if (user) C.BG else C.TEXT)
        b.text = if (user) text else rich(text)
        b.setPadding(dp(14), dp(10), dp(14), dp(10))
        b.background = bg(if (user) C.TEXT else C.CARD, dp(18), if (user) 0 else 1, C.LINE)
        b.maxWidth = (resources.displayMetrics.widthPixels * 0.84f).toInt()
        b.setOnLongClickListener {
            copyText(text)
            true
        }
        val lp = LinearLayout.LayoutParams(WRAP, WRAP)
        lp.topMargin = dp(6)
        lp.bottomMargin = dp(2)
        lp.gravity = if (user) Gravity.END else Gravity.START
        box.addView(b, lp)
        chatScroll?.post { chatScroll?.fullScroll(View.FOCUS_DOWN) }
    }

    private fun showTyping() {
        val box = chatBox ?: return
        if (typing != null) return
        val t = tv("Думаю…", 14f, C.SUB)
        t.setPadding(dp(14), dp(10), dp(14), dp(10))
        t.background = bg(C.CARD, dp(18), 1, C.LINE)
        val lp = LinearLayout.LayoutParams(WRAP, WRAP)
        lp.topMargin = dp(6)
        box.addView(t, lp)
        typing = t
        chatScroll?.post { chatScroll?.fullScroll(View.FOCUS_DOWN) }
    }

    private fun hideTyping() {
        val t = typing ?: return
        chatBox?.removeView(t)
        typing = null
    }

    private fun remember(role: String, text: String) {
        val l = prefs.chat()
        l.add(Msg(role, text, System.currentTimeMillis()))
        while (l.size > 100) l.removeAt(0)
        prefs.saveChat(l)
    }

    private fun submit(text: String, label: String?) {
        val shown = label ?: text
        addBubble("u", shown)
        remember("u", shown)
        setStatus("Выполняю…")
        var finished = false
        ui.postDelayed({ if (!finished) showTyping() }, 600)
        Brain.handle(this, prefs, text) { reply ->
            finished = true
            hideTyping()
            addBubble("a", reply)
            remember("a", reply)
            setStatus("Готово")
            if (prefs.speak) Speaker.say(reply)
            ui.postDelayed({ setStatus("Готов") }, 2500)
        }
    }

    private fun runScenario(name: String, cmds: String) {
        prefs.addRun(name)
        closePageQuiet()
        showTab(0)
        submit(cmds, "Сценарий «$name»")
    }

    // ---------- вкладка «Вызов» ----------

    private fun callTab(): View {
        val sc = ScrollView(this)
        val col = vbox()
        sc.addView(col, FrameLayout.LayoutParams(MATCH, WRAP))
        col.addView(tv("Вызов ABOBYC", 22f, C.TEXT, true))
        col.addView(tv("Островок — маленькая плашка поверх всех приложений. Нажмите на неё и говорите команду.", 13f, C.SUB))

        col.addView(switchRow("Островок поверх приложений", "Всегда под рукой, пока включён", IslandService.running) { on ->
            if (on) {
                if (!Settings.canDrawOverlays(this)) {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                    toast("Разрешите показ поверх других окон и включите снова")
                } else if (!hasPerm(Manifest.permission.RECORD_AUDIO)) {
                    requestPerms()
                } else {
                    startForegroundService(Intent(this, IslandService::class.java))
                }
            } else {
                stopService(Intent(this, IslandService::class.java))
            }
            ui.postDelayed({ if (tab == 1) showTab(1) }, 500)
        })

        col.addView(menuRow("Разрешения Android", "Микрофон, поверх окон, доступность и другое") {
            openPage("Разрешения Android") { permsPage() }
        })

        val mt = tv("Как это работает\n\n1. Включите островок.\n2. Откройте любое приложение.\n3. Нажмите на плашку сверху и скажите: «открой Telegram», «убавь яркость и включи фонарик».\n\nЧтобы ABOBYC нажимал кнопки и прокручивал чужие приложения, включите «Службу доступности» в разрешениях.", 13f, C.SUB)
        mt.setPadding(0, dp(16), 0, 0)
        col.addView(mt)
        return sc
    }

    // ---------- вкладка «Сценарии» ----------

    private fun scenariosTab(): View {
        val sc = ScrollView(this)
        val col = vbox()
        sc.addView(col, FrameLayout.LayoutParams(MATCH, WRAP))
        col.addView(tv("Сценарии", 22f, C.TEXT, true))
        col.addView(tv("Набор команд, который запускается одним нажатием.", 13f, C.SUB))

        col.addView(menuRow("＋ Создать сценарий", "Название и команды через запятую") {
            scenarioDialog("", "")
        })

        col.addView(menuRow("✨ Создать с ИИ", "Опишите словами — ИИ составит команды") {
            aiScenarioDialog()
        })

        col.addView(sectionTitle("Мои сценарии"))
        val mine = prefs.scenarios()
        if (mine.isEmpty()) {
            col.addView(tv("Пока нет сценариев. Создайте свой или добавьте шаблон.", 13f, C.SUB))
        }
        for (s in mine) {
            col.addView(scenarioRow(s.name, s.cmds, true))
        }

        col.addView(sectionTitle("Шаблоны"))
        for (t in templates) {
            col.addView(scenarioRow(t[0], t[1], false))
        }

        col.addView(sectionTitle("Последние запуски"))
        val runs = prefs.runs()
        if (runs.isEmpty()) {
            col.addView(tv("Пока пусто", 13f, C.SUB))
        } else {
            for (r in runs) col.addView(tv("• $r", 13f, C.SUB))
        }
        return sc
    }

    private fun sectionTitle(s: String): View {
        val t = tv(s, 16f, C.TEXT, true)
        t.setPadding(0, dp(20), 0, dp(4))
        return t
    }

    private fun scenarioRow(name: String, cmds: String, mine: Boolean): View {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.VERTICAL
        r.setPadding(dp(16), dp(12), dp(16), dp(12))
        r.background = bg(C.CARD, dp(16))
        r.addView(tv(name, 16f, C.TEXT, true))
        r.addView(tv(cmds, 12f, C.SUB))
        val btns = LinearLayout(this)
        btns.orientation = LinearLayout.HORIZONTAL
        btns.setPadding(0, dp(8), 0, 0)
        val run = tv("▶ Запустить", 14f, C.OK, true)
        run.setPadding(0, dp(4), dp(20), dp(4))
        run.setOnClickListener { runScenario(name, cmds) }
        btns.addView(run)
        if (mine) {
            val del = tv("Удалить", 14f, C.BAD)
            del.setPadding(0, dp(4), dp(20), dp(4))
            del.setOnClickListener {
                prefs.saveScenarios(prefs.scenarios().filter { it.name != name })
                showTab(3)
            }
            btns.addView(del)
        } else {
            val add = tv("＋ В мои", 14f, C.SUB)
            add.setPadding(0, dp(4), dp(20), dp(4))
            add.setOnClickListener {
                val l = prefs.scenarios()
                if (l.none { it.name == name }) {
                    l.add(Scenario(name, cmds))
                    prefs.saveScenarios(l)
                }
                showTab(3)
            }
            btns.addView(add)
        }
        r.addView(btns)
        val lp = LinearLayout.LayoutParams(MATCH, WRAP)
        lp.topMargin = dp(8)
        r.layoutParams = lp
        return r
    }

    private fun aiScenarioDialog() {
        val et = EditText(this)
        et.hint = "Например: сценарий для сна"
        val box = LinearLayout(this)
        box.setPadding(dp(20), dp(10), dp(20), 0)
        box.addView(et, LinearLayout.LayoutParams(MATCH, WRAP))
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Сценарий с ИИ")
            .setView(box)
            .setPositiveButton("Составить") { _, _ ->
                val d = et.text.toString().trim()
                if (d.isNotEmpty()) {
                    toast("Составляю…")
                    Ai.scenario(prefs, d) { cmds, err ->
                        if (cmds.isNullOrBlank()) {
                            toast(err ?: "ИИ не ответил")
                        } else {
                            scenarioDialog(d.take(30), cmds)
                        }
                    }
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun scenarioDialog(initName: String, initCmds: String) {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(10), dp(20), 0)
        val n = EditText(this)
        n.hint = "Название"
        n.setText(initName)
        val c = EditText(this)
        c.hint = "Команды через запятую"
        c.setText(initCmds)
        c.minLines = 3
        c.gravity = Gravity.TOP
        box.addView(n, LinearLayout.LayoutParams(MATCH, WRAP))
        box.addView(c, LinearLayout.LayoutParams(MATCH, WRAP))
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Новый сценарий")
            .setView(box)
            .setPositiveButton("Сохранить") { _, _ ->
                val name = n.text.toString().trim()
                val cmds = c.text.toString().trim()
                if (name.isNotEmpty() && cmds.isNotEmpty()) {
                    val l = prefs.scenarios()
                    l.add(Scenario(name, cmds))
                    prefs.saveScenarios(l)
                    showTab(3)
                } else {
                    toast("Нужны название и команды")
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    // ---------- вкладка «Профиль» ----------

    private fun profileTab(): View {
        val sc = ScrollView(this)
        val col = vbox()
        sc.addView(col, FrameLayout.LayoutParams(MATCH, WRAP))
        val nm = prefs.name
        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        val initial = if (nm.isNotEmpty()) nm.substring(0, 1).uppercase() else "A"
        val av = tv(initial, 22f, C.BG, true)
        av.gravity = Gravity.CENTER
        av.background = bg(C.TEXT, dp(28))
        head.addView(av, LinearLayout.LayoutParams(dp(56), dp(56)))
        val names = LinearLayout(this)
        names.orientation = LinearLayout.VERTICAL
        names.setPadding(dp(14), 0, 0, 0)
        names.addView(tv(if (nm.isNotEmpty()) nm else "Без имени", 18f, C.TEXT, true))
        names.addView(tv("Нажмите, чтобы изменить имя", 12f, C.SUB))
        names.setOnClickListener { renameDialog() }
        head.addView(names)
        col.addView(head)

        col.addView(menuRow("Напоминания", "Созданные голосом") { openPage("Напоминания") { remindersPage() } })
        col.addView(menuRow("Заметки", "Что вы просили запомнить") { openPage("Заметки") { notesPage() } })
        col.addView(menuRow("Настройки", "ИИ, город, озвучка, слово «Абобыч»") { openPage("Настройки") { settingsPage() } })
        col.addView(menuRow("Данные и чаты", "История чата") { openPage("Данные и чаты") { dataPage() } })
        col.addView(menuRow("Разрешения Android", "Что нужно выдать для работы") { openPage("Разрешения Android") { permsPage() } })
        col.addView(menuRow("Что я умею", "Примеры команд") { openPage("Что я умею") { helpPage() } })
        col.addView(menuRow("О приложении", "Версия 0.2") { openPage("О приложении") { aboutPage() } })
        return sc
    }

    private fun renameDialog() {
        val et = EditText(this)
        et.setText(prefs.name)
        val box = LinearLayout(this)
        box.setPadding(dp(20), dp(10), dp(20), 0)
        box.addView(et, LinearLayout.LayoutParams(MATCH, WRAP))
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Ваше имя")
            .setView(box)
            .setPositiveButton("Сохранить") { _, _ ->
                prefs.name = et.text.toString().trim()
                chatView = null
                showTab(4)
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    // ---------- страницы ----------

    private fun openPage(title: String, builder: () -> View) {
        pageTitle = title
        pageBuilder = builder
        pageHolder.removeAllViews()
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(dp(8), dp(10), dp(16), dp(10))
        val back = tv("←", 24f, C.TEXT)
        back.setPadding(dp(12), 0, dp(16), 0)
        back.setOnClickListener { closePage() }
        head.addView(back)
        head.addView(tv(title, 20f, C.TEXT, true))
        col.addView(head, LinearLayout.LayoutParams(MATCH, WRAP))
        val sc = ScrollView(this)
        sc.addView(builder(), FrameLayout.LayoutParams(MATCH, WRAP))
        col.addView(sc, LinearLayout.LayoutParams(MATCH, 0, 1f))
        pageHolder.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))
        pageHolder.visibility = View.VISIBLE
    }

    private fun closePageQuiet() {
        pageHolder.visibility = View.GONE
        pageHolder.removeAllViews()
        pageBuilder = null
        pageTitle = null
    }

    private fun closePage() {
        closePageQuiet()
        showTab(tab)
    }

    private fun permsPage(): View {
        val col = vbox()
        fun row(title: String, ok: Boolean, action: () -> Unit) {
            col.addView(menuRow((if (ok) "✓ " else "✗ ") + title, if (ok) "Выдано" else "Нажмите, чтобы выдать", action))
        }
        row("Микрофон", hasPerm(Manifest.permission.RECORD_AUDIO)) { requestPerms() }
        row("Контакты (позвонить / написать по имени)", hasPerm(Manifest.permission.READ_CONTACTS)) { requestPerms() }
        if (Build.VERSION.SDK_INT >= 33) {
            row("Уведомления (напоминания)", hasPerm(Manifest.permission.POST_NOTIFICATIONS)) { requestPerms() }
        }
        row("Поверх других окон (островок)", Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        row("Изменение системных настроек (яркость)", Settings.System.canWrite(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
        }
        row("Служба доступности (нажатия, прокрутка, ввод)", AbobycAccess.inst != null) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        val nmg = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        row("Режим «Не беспокоить»", nmg.isNotificationPolicyAccessGranted) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        }
        val note = tv(
            "Если Android не даёт включить службу доступности (серая кнопка): Настройки → Приложения → ABOBYC → ⋮ (три точки) → «Разрешить ограниченные настройки», затем включите службу снова.",
            12f, C.SUB
        )
        note.setPadding(0, dp(16), 0, 0)
        col.addView(note)
        return col
    }

    private fun remindersPage(): View {
        val col = vbox()
        val l = prefs.reminders().sortedBy { it.at }
        if (l.isEmpty()) {
            col.addView(tv("Напоминаний нет. Скажите: «напомни через 10 минут позвонить маме».", 14f, C.SUB))
        }
        val fmt = SimpleDateFormat("d MMM, HH:mm", Locale("ru", "RU"))
        for (r in l) {
            col.addView(menuRow(r.text, fmt.format(Date(r.at)) + " · нажмите, чтобы удалить") {
                Reminders.cancel(this, r)
                openPage("Напоминания") { remindersPage() }
            })
        }
        return col
    }

    private fun settingsPage(): View {
        val col = vbox()
        col.addView(sectionTitle("ИИ"))
        col.addView(switchRow("ИИ-ответы", "Если фраза — не команда, ответит ИИ и сам выполнит действия. Текст вопроса уходит выбранному сервису.", prefs.ai) { v ->
            prefs.ai = v
        })
        val prov = Ai.providers[prefs.aiProvider.coerceIn(0, Ai.providers.size - 1)]
        col.addView(menuRow("Сервис ИИ", prov.name) {
            val names = Ai.providers.map { it.name }.toTypedArray()
            AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Сервис ИИ")
                .setSingleChoiceItems(names, prefs.aiProvider) { d, which ->
                    prefs.aiProvider = which
                    prefs.aiModel = ""
                    d.dismiss()
                    openPage("Настройки") { settingsPage() }
                }
                .show()
        })
        if (prov.needsKey) {
            val k = prefs.aiKey
            val masked = if (k.isEmpty()) "не задан" else "••••" + k.takeLast(4)
            col.addView(menuRow("API-ключ", masked) {
                textDialog("API-ключ", prefs.aiKey) { v ->
                    prefs.aiKey = v.trim()
                    openPage("Настройки") { settingsPage() }
                }
            })
            if (prov.keyUrl.isNotEmpty()) {
                col.addView(menuRow("Получить бесплатный ключ", prov.keyUrl) {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(prov.keyUrl)))
                })
            }
        }
        if (prefs.aiProvider == 3) {
            col.addView(menuRow("Адрес сервера", if (prefs.aiUrl.isEmpty()) "не задан" else prefs.aiUrl) {
                textDialog("URL …/v1/chat/completions", prefs.aiUrl) { v ->
                    prefs.aiUrl = v.trim()
                    openPage("Настройки") { settingsPage() }
                }
            })
        }
        if (prefs.aiProvider != 0) {
            col.addView(menuRow("Модель", if (prefs.aiModel.isEmpty()) "по умолчанию" else prefs.aiModel) {
                textDialog("Название модели (пусто — по умолчанию)", prefs.aiModel) { v ->
                    prefs.aiModel = v.trim()
                    openPage("Настройки") { settingsPage() }
                }
            })
        }
        col.addView(menuRow("Проверить ИИ", "Отправит тестовый вопрос") {
            toast("Проверяю…")
            Ai.ask(prefs, emptyList(), "Скажи одним словом: привет") { r ->
                if (r.error != null) toast(r.error) else toast("ИИ работает: " + r.reply.take(60))
            }
        })

        col.addView(sectionTitle("Общее"))
        col.addView(menuRow("Город для погоды", if (prefs.city.isEmpty()) "не задан" else prefs.city) {
            textDialog("Ваш город", prefs.city) { v ->
                prefs.city = v.trim()
                openPage("Настройки") { settingsPage() }
            }
        })
        col.addView(switchRow("Озвучивать ответы", "Читать результат вслух", prefs.speak) { v ->
            prefs.speak = v
        })
        col.addView(switchRow("Слушать слово «Абобыч» (экспериментально)", "Островок постоянно слушает микрофон и реагирует на «Абобыч, …». Расходует батарею, система может пищать при перезапуске распознавания.", prefs.wake) { v ->
            prefs.wake = v
            if (IslandService.running) restartIsland()
        })
        return col
    }

    private fun textDialog(title: String, init: String, onOk: (String) -> Unit) {
        val et = EditText(this)
        et.setText(init)
        et.setSingleLine(true)
        val box = LinearLayout(this)
        box.setPadding(dp(20), dp(10), dp(20), 0)
        box.addView(et, LinearLayout.LayoutParams(MATCH, WRAP))
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(title)
            .setView(box)
            .setPositiveButton("Сохранить") { _, _ -> onOk(et.text.toString()) }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun notesPage(): View {
        val col = vbox()
        val l = prefs.notes()
        if (l.isEmpty()) {
            col.addView(tv("Заметок нет. Скажите: «запомни купить хлеб».", 14f, C.SUB))
        }
        for ((idx, n) in l.withIndex()) {
            col.addView(menuRow(n, "Нажмите, чтобы удалить") {
                val cur = prefs.notes()
                if (idx < cur.size) {
                    cur.removeAt(idx)
                    prefs.saveNotes(cur)
                }
                openPage("Заметки") { notesPage() }
            })
        }
        return col
    }

    private fun dataPage(): View {
        val col = vbox()
        col.addView(tv("История чата хранится только на этом телефоне.", 14f, C.SUB))
        col.addView(menuRow("Очистить историю чата", "Удалить все сообщения") {
            prefs.saveChat(ArrayList())
            chatView = null
            toast("История очищена")
        })
        return col
    }

    private fun helpPage(): View {
        val col = vbox()
        col.addView(tv(Exec.helpText(), 14f, C.TEXT))
        return col
    }

    private fun aboutPage(): View {
        val col = vbox()
        col.addView(tv("ABOBYC 0.2", 20f, C.TEXT, true))
        col.addView(
            tv(
                "Голосовой помощник для Android. Бесплатно, без аккаунта и рекламы.\n\n" +
                    "Команды разбираются прямо на телефоне. Распознавание речи — системное (Google). " +
                    "ИИ-ответы — по желанию, через бесплатный сторонний сервис.",
                14f, C.SUB
            )
        )
        return col
    }
}
