package com.abobyc.assistant

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Оболочка: вкладки, стопка страниц, экран чата. Страницы настроек — в Pages.kt. */
class MainActivity : Activity() {

    private class Entry(val view: View, val builder: (() -> View)?, val body: FrameLayout?, val onClose: (() -> Unit)?)

    lateinit var prefs: Prefs
    private lateinit var chats: Chats
    private lateinit var root: FrameLayout
    private lateinit var content: FrameLayout
    private lateinit var host: FrameLayout
    private lateinit var nav: NavBar
    private lateinit var pages: Pages
    private val stack = ArrayList<Entry>()
    private val ui = Handler(Looper.getMainLooper())
    private var tab = 0
    private var chatListener: Dialogue.Listener? = null

    // ---------- жизненный цикл ----------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        C.applyTheme(prefs.theme)
        window.statusBarColor = C.BG
        window.navigationBarColor = C.BG
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        chats = Chats(this)
        Dialogue.init(this)
        pages = Pages(this)
        buildRoot()
        showTab(0)
        if (!prefs.onboarded) askName()
        val now = System.currentTimeMillis()
        if (prefs.onboarded && now - prefs.lastUpdateCheck > 6L * 3600L * 1000L) {
            prefs.lastUpdateCheck = now
            ui.postDelayed({ pages.checkUpdate(false) }, 2500L)
        }
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent != null) handleIntent(intent)
    }

    private fun handleIntent(i: Intent) {
        if (i.getBooleanExtra("listen", false)) {
            i.removeExtra("listen")
            ui.postDelayed({
                openChat()
                Dialogue.listen()
            }, 400L)
        }
    }

    override fun onResume() {
        super.onResume()
        IslandRules.appVisible = true
        IslandService.inst?.evaluate()
        refreshTop()
        if (stack.isEmpty()) showTab(tab)
    }

    override fun onPause() {
        IslandRules.appVisible = false
        IslandService.inst?.evaluate()
        super.onPause()
    }

    override fun onDestroy() {
        for (e in stack) e.onClose?.invoke()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (stack.isNotEmpty()) pop() else super.onBackPressed()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshTop()
    }

    // ---------- каркас ----------

    private fun buildRoot() {
        root = FrameLayout(this)
        root.setBackgroundColor(C.BG)
        if (prefs.bgStyle == 1) root.addView(AuroraView(this), FrameLayout.LayoutParams(MATCH, MATCH))
        content = FrameLayout(this)
        root.addView(content, FrameLayout.LayoutParams(MATCH, MATCH))
        nav = NavBar(this, { i -> showTab(i) }, { openChat() }, { openChat(); Dialogue.listen() })
        root.addView(nav, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        host = FrameLayout(this)
        root.addView(host, FrameLayout.LayoutParams(MATCH, MATCH))
        setContentView(root)
    }

    fun recreateTheme() {
        C.applyTheme(prefs.theme)
        recreate()
    }

    fun toast(s: String) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    }

    fun copyText(t: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("ABOBYC", t))
        toast("Скопировано")
    }

    fun hasPerm(p: String): Boolean = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    fun requestPerms() {
        val l = ArrayList<String>()
        l.add(Manifest.permission.RECORD_AUDIO)
        l.add(Manifest.permission.READ_CONTACTS)
        l.add(Manifest.permission.CALL_PHONE)
        l.add(Manifest.permission.SEND_SMS)
        if (Build.VERSION.SDK_INT >= 33) l.add(Manifest.permission.POST_NOTIFICATIONS)
        requestPermissions(l.toTypedArray(), 11)
    }

    fun startIsland() {
        if (Settings.canDrawOverlays(this) && hasPerm(Manifest.permission.RECORD_AUDIO)) {
            startForegroundService(Intent(this, IslandService::class.java))
        } else {
            toast("Нужны разрешения: микрофон и показ поверх окон")
            if (!hasPerm(Manifest.permission.RECORD_AUDIO)) requestPerms()
            else startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
    }

    fun stopIsland() {
        stopService(Intent(this, IslandService::class.java))
    }

    // ---------- стопка страниц ----------

    /** Обычная страница с заголовком и кнопкой «назад». */
    fun push(title: String, trailing: View? = null, builder: () -> View) {
        val page = LinearLayout(this)
        page.orientation = LinearLayout.VERTICAL
        page.setBackgroundColor(C.BG)
        page.isClickable = true
        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(dp(14), dp(10), dp(14), dp(6))
        head.addView(circleBtn("back", 44, false) { pop() })
        val t = tv(title, 22f, C.TEXT, true)
        val tl = LinearLayout.LayoutParams(0, WRAP, 1f)
        tl.leftMargin = dp(14)
        head.addView(t, tl)
        if (trailing != null) head.addView(trailing)
        page.addView(head, LinearLayout.LayoutParams(MATCH, WRAP))
        val body = FrameLayout(this)
        page.addView(body, LinearLayout.LayoutParams(MATCH, 0, 1f))
        val e = Entry(page, builder, body, null)
        stack.add(e)
        fill(e)
        attach(page)
    }

    /** Страница без стандартной шапки (экран чата). */
    fun pushRaw(view: View, onClose: () -> Unit) {
        view.isClickable = true
        stack.add(Entry(view, null, null, onClose))
        attach(view)
    }

    private fun attach(v: View) {
        host.addView(v, FrameLayout.LayoutParams(MATCH, MATCH))
        v.alpha = 0f
        v.translationX = dp(40).toFloat()
        v.animate().alpha(1f).translationX(0f).setDuration(200).start()
        nav.visibility = View.GONE
    }

    private fun fill(e: Entry) {
        val b = e.builder ?: return
        val body = e.body ?: return
        body.removeAllViews()
        val sc = ScrollView(this)
        sc.isVerticalScrollBarEnabled = false
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(16), dp(4), dp(16), dp(40))
        col.addView(b(), LinearLayout.LayoutParams(MATCH, WRAP))
        sc.addView(col, FrameLayout.LayoutParams(MATCH, WRAP))
        body.addView(sc, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    fun refreshTop() {
        val e = stack.lastOrNull() ?: return
        if (e.builder != null) fill(e)
    }

    fun pop() {
        val e = stack.removeAt(stack.size - 1)
        e.onClose?.invoke()
        val v = e.view
        v.animate().alpha(0f).translationX(dp(40).toFloat()).setDuration(160).withEndAction {
            host.removeView(v)
        }.start()
        if (stack.isEmpty()) {
            nav.visibility = View.VISIBLE
            showTab(tab)
        }
    }

    fun popAll() {
        while (stack.isNotEmpty()) {
            val e = stack.removeAt(stack.size - 1)
            e.onClose?.invoke()
            host.removeView(e.view)
        }
        nav.visibility = View.VISIBLE
    }

    // ---------- вкладки ----------

    fun showTab(i: Int) {
        tab = i
        nav.select(i)
        content.removeAllViews()
        val sc = ScrollView(this)
        sc.isVerticalScrollBarEnabled = false
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(16), dp(14), dp(16), dp(130))
        val v = when (i) {
            1 -> pages.callTab()
            3 -> pages.scenariosTab()
            4 -> pages.profileTab()
            else -> chatsTab()
        }
        col.addView(v, LinearLayout.LayoutParams(MATCH, WRAP))
        sc.addView(col, FrameLayout.LayoutParams(MATCH, WRAP))
        content.addView(sc, FrameLayout.LayoutParams(MATCH, MATCH))
        v.popIn()
    }

    fun refreshTab() = showTab(tab)

    // ---------- вкладка «Чаты» ----------

    private var query = ""
    private var searching = false

    private fun chatsTab(): View {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        head.addView(screenTitle("Чаты"), LinearLayout.LayoutParams(0, WRAP, 1f))
        head.addView(circleBtn("search", 46, false) {
            searching = !searching
            if (!searching) query = ""
            showTab(0)
        })
        val np = pillBtn("Новый чат", "plus") {
            Dialogue.newChat(false)
            openChat()
        }
        val npl = LinearLayout.LayoutParams(WRAP, WRAP)
        npl.leftMargin = dp(10)
        head.addView(np, npl)
        col.addView(head)
        if (searching) {
            val et = field("Поиск по чатам", query)
            et.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    query = s?.toString() ?: ""
                    renderChatList(list)
                }
            })
            val el = LinearLayout.LayoutParams(MATCH, WRAP)
            el.topMargin = dp(10)
            col.addView(et, el)
        }
        list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        col.addView(list, LinearLayout.LayoutParams(MATCH, WRAP))
        renderChatList(list)
        return col
    }

    private lateinit var list: LinearLayout
    private val dateFmt = SimpleDateFormat("d MMM, HH:mm", Locale("ru", "RU"))

    private fun renderChatList(l: LinearLayout) {
        l.removeAllViews()
        var all = chats.list()
        val q = query.trim().lowercase()
        if (q.isNotEmpty()) all = all.filter { it.title.lowercase().contains(q) || chats.export(it.id).lowercase().contains(q) }
        if (all.isEmpty()) {
            val box = LinearLayout(this)
            box.orientation = LinearLayout.VERTICAL
            box.gravity = Gravity.CENTER
            box.setPadding(0, dp(110), 0, 0)
            box.addView(IconView(this, "chat", C.SUB), LinearLayout.LayoutParams(dp(56), dp(56)))
            val t = tv(if (q.isEmpty()) "Нет чатов" else "Ничего не найдено", 22f, C.TEXT, true)
            t.setPadding(0, dp(14), 0, dp(4))
            box.addView(t)
            box.addView(tv(if (q.isEmpty()) "Начните новый чат или нажмите на кнопку по центру" else "Попробуйте другое слово", 14f, C.SUB))
            l.addView(box, LinearLayout.LayoutParams(MATCH, WRAP))
            return
        }
        val rows = ArrayList<View>()
        for (c in all) {
            val sub = chats.preview(c.id) + "\n" + dateFmt.format(Date(c.ts))
            val r = menuRow("chat", c.title, sub) {
                Dialogue.openChat(c.id)
                openChat()
            }
            r.setOnLongClickListener {
                chatMenu(c)
                true
            }
            rows.add(r)
        }
        l.addView(group(rows))
        l.addView(hintText("Удерживайте чат, чтобы переименовать, скопировать или удалить"))
    }

    private fun chatMenu(c: ChatMeta) {
        choiceDialog(c.title, listOf("Переименовать", "Скопировать переписку", "Удалить"), -1) { i ->
            when (i) {
                0 -> inputDialog("Название чата", "Название", c.title) { t ->
                    if (t.isNotEmpty()) chats.rename(c.id, t)
                    showTab(0)
                }
                1 -> copyText(chats.export(c.id))
                else -> confirmDialog("Удалить чат?", "«" + c.title + "» будет удалён без возможности восстановления.", "Удалить") {
                    chats.delete(c.id)
                    if (Dialogue.chatId == c.id) Dialogue.newChat(false)
                    showTab(0)
                }
            }
        }
    }

    // ---------- имя при первом запуске ----------

    private fun askName() {
        sheet("Как к вам обращаться?") { box, dismiss ->
            val et = field("Ваше имя", "")
            et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            box.addView(et, LinearLayout.LayoutParams(MATCH, WRAP))
            dialogButtons(box, "Готово", "Пропустить", {
                prefs.onboarded = true
                dismiss()
                requestPerms()
            }, {
                prefs.name = et.text.toString().trim()
                prefs.onboarded = true
                dismiss()
                requestPerms()
                showTab(tab)
            })
        }
    }

    // ---------- экран чата ----------

    fun openChat() {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setBackgroundColor(C.BG)

        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(dp(14), dp(10), dp(14), dp(6))
        head.addView(circleBtn("back", 44, false) { pop() })
        val title = tv("", 15f, C.SUB, true)
        title.gravity = Gravity.CENTER
        head.addView(title, LinearLayout.LayoutParams(0, WRAP, 1f))
        head.addView(circleBtn("trash", 44, false) {
            if (Dialogue.messages.isEmpty()) {
                toast("Чат пуст")
            } else {
                confirmDialog("Очистить чат?", "Все сообщения этого чата будут удалены.", "Очистить") { Dialogue.clearCurrent() }
            }
        })
        col.addView(head, LinearLayout.LayoutParams(MATCH, WRAP))

        val scroll = ScrollView(this)
        scroll.isVerticalScrollBarEnabled = false
        val msgs = LinearLayout(this)
        msgs.orientation = LinearLayout.VERTICAL
        msgs.setPadding(dp(16), dp(8), dp(16), dp(12))
        scroll.addView(msgs, FrameLayout.LayoutParams(MATCH, WRAP))
        col.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))

        val status = tv("", 13f, C.SUB)
        status.gravity = Gravity.CENTER
        status.setPadding(dp(16), dp(2), dp(16), dp(4))
        status.maxLines = 2
        col.addView(status, LinearLayout.LayoutParams(MATCH, WRAP))

        val comp = LinearLayout(this)
        comp.orientation = LinearLayout.HORIZONTAL
        comp.gravity = Gravity.CENTER_VERTICAL
        comp.setPadding(dp(12), dp(4), dp(12), dp(4))
        val plus = circleBtn("plus", 48, false) {
            choiceDialog("Действия", listOf("Новый чат", "Временный чат (не сохраняется)", "Что на экране?", "Что ты умеешь?"), -1) { i ->
                when (i) {
                    0 -> Dialogue.newChat(false)
                    1 -> Dialogue.newChat(true)
                    2 -> {
                        toast("Откройте нужное приложение — смотрю через 5 секунд")
                        moveTaskToBack(true)
                        Dialogue.submit("что на экране", false)
                    }
                    else -> Dialogue.submit("что ты умеешь", false)
                }
            }
        }
        comp.addView(plus)
        val input = EditText(this)
        input.hint = "Сообщение"
        input.setHintTextColor(C.SUB)
        input.setTextColor(C.TEXT)
        input.textSize = 16f
        input.maxLines = 4
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        input.imeOptions = EditorInfo.IME_ACTION_SEND
        input.setPadding(dp(18), dp(12), dp(18), dp(12))
        input.background = bg(C.CARD, dp(26), 1, C.LINE)
        val il = LinearLayout.LayoutParams(0, WRAP, 1f)
        il.leftMargin = dp(8)
        il.rightMargin = dp(8)
        comp.addView(input, il)
        val actionHolder = FrameLayout(this)
        comp.addView(actionHolder, LinearLayout.LayoutParams(dp(48), dp(48)))
        col.addView(comp, LinearLayout.LayoutParams(MATCH, WRAP))
        val warn = tv("ИИ может ошибаться", 11.5f, C.SUB)
        warn.gravity = Gravity.CENTER
        warn.setPadding(0, dp(2), 0, dp(10))
        col.addView(warn, LinearLayout.LayoutParams(MATCH, WRAP))

        fun send() {
            val t = input.text.toString().trim()
            if (t.isEmpty()) return
            input.setText("")
            Dialogue.submit(t, false)
        }

        fun setAction() {
            actionHolder.removeAllViews()
            val has = input.text.toString().isNotBlank()
            val busy = Dialogue.state != Dialogue.State.IDLE
            val icon = if (has) "send" else if (busy) "stop" else "wave"
            val b = circleBtn(icon, 48, true) {
                if (has) send() else Dialogue.toggleListen()
            }
            actionHolder.addView(b, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = setAction()
        })
        input.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_SEND) {
                send()
                true
            } else false
        }

        fun render() {
            title.text = if (Dialogue.temporary) "Временный чат" else ""
            msgs.removeAllViews()
            val l = Dialogue.messages
            if (l.isEmpty()) {
                msgs.addView(hero { text ->
                    Dialogue.submit(text, false)
                })
            } else {
                for (m in l) msgs.addView(bubble(m))
                if (Dialogue.state == Dialogue.State.THINK) {
                    val t = tv("Думаю…", 15f, C.SUB)
                    t.setPadding(dp(6), dp(8), 0, dp(8))
                    msgs.addView(t)
                }
            }
            scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        }

        val li = object : Dialogue.Listener {
            override fun onChanged() = render()
            override fun onState(s: Dialogue.State) {
                setAction()
                status.text = when (s) {
                    Dialogue.State.LISTEN -> "Слушаю…"
                    Dialogue.State.THINK -> "Думаю…"
                    Dialogue.State.SPEAK -> "Отвечаю…"
                    else -> ""
                }
                render()
            }

            override fun onPartial(t: String) {
                status.text = t
            }

            override fun onNotice(s: String) {
                status.text = s
            }
        }
        chatListener = li
        Dialogue.add(li)
        render()
        setAction()
        pushRaw(col) {
            Dialogue.remove(li)
            if (Dialogue.state == Dialogue.State.LISTEN) Dialogue.stopAll()
        }
    }

    private fun hero(onChip: (String) -> Unit): View {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER_HORIZONTAL
        box.setPadding(0, dp(60), 0, 0)
        box.addView(LogoView(this, C.TEXT), LinearLayout.LayoutParams(dp(84), dp(84)))
        val n = prefs.name
        val t = tv(if (n.isNotEmpty()) "Привет, " + n else "Привет", 28f, C.TEXT, true)
        t.setPadding(0, dp(18), 0, dp(6))
        box.addView(t)
        box.addView(tv("Скажите или напишите, что сделать", 14f, C.SUB))
        val chips = LinearLayout(this)
        chips.orientation = LinearLayout.VERTICAL
        chips.setPadding(0, dp(26), 0, 0)
        for (s in listOf("Что ты умеешь?", "Какая погода?", "Открой Telegram", "Поставь таймер на 5 минут")) {
            val c = tv(s, 15f, C.TEXT)
            c.gravity = Gravity.CENTER
            c.setPadding(dp(20), dp(12), dp(20), dp(12))
            c.background = bg(C.CARD, dp(24), 1, C.LINE)
            c.setOnClickListener { onChip(s) }
            c.press()
            val cl = LinearLayout.LayoutParams(WRAP, WRAP)
            cl.topMargin = dp(8)
            cl.gravity = Gravity.CENTER_HORIZONTAL
            chips.addView(c, cl)
        }
        box.addView(chips)
        return box
    }

    private fun bubble(m: Msg): View {
        val mine = m.role == "u"
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = if (mine) Gravity.END else Gravity.START
        val t = TextView(this)
        t.setTextColor(if (mine) C.TEXT else C.TEXT)
        t.textSize = 16f
        t.setLineSpacing(0f, 1.1f)
        t.setTextIsSelectable(false)
        t.text = if (mine) m.text else md(m.text)
        t.maxWidth = (resources.displayMetrics.widthPixels * 0.82f).toInt()
        if (mine) {
            t.setPadding(dp(16), dp(11), dp(16), dp(11))
            t.background = bg(C.TILE, dp(22))
        } else {
            t.setPadding(dp(4), dp(8), dp(8), dp(8))
        }
        t.setOnLongClickListener {
            copyText(m.text)
            true
        }
        row.addView(t, LinearLayout.LayoutParams(WRAP, WRAP))
        val lp = LinearLayout.LayoutParams(MATCH, WRAP)
        lp.topMargin = dp(6)
        row.layoutParams = lp
        return row
    }
}
