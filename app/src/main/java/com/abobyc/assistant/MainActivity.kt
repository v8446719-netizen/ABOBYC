package com.abobyc.assistant

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.util.LruCache
import android.view.ViewOutlineProvider
import android.widget.ImageView
import java.util.Calendar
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
        Crash.install(this)
        prefs = Prefs(this)
        Fx.load(prefs)
        C.applyTheme(prefs.theme)
        C.cardClear = prefs.cardClear
        window.statusBarColor = C.BG
        window.navigationBarColor = C.BG
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        chats = Chats(this)
        Dialogue.init(this)
        pages = Pages(this)
        buildRoot()
        showTab(0)
        if (!prefs.welcomed) {
            Welcome.show(this) {
                showTab(tab)
                openSetup()
            }
        } else if (!prefs.setupShown && savedInstanceState == null && intent?.action == Intent.ACTION_MAIN &&
            !isAssist(intent) && intent?.extras?.let { it.containsKey("listen") || it.containsKey("chat") || it.containsKey("scan") } != true
        ) {
            ui.postDelayed({ openSetup() }, 600L)
        }
        val now = System.currentTimeMillis()
        if (prefs.onboarded && now - prefs.lastUpdateCheck > 6L * 3600L * 1000L) {
            prefs.lastUpdateCheck = now
            ui.postDelayed({ pages.checkUpdate(false) }, 2500L)
        }
        // приветствие голосом при запуске (не при пересоздании экрана и не при вызове помощника)
        val assist = intent?.getBooleanExtra("listen", false) == true || isAssist(intent)
        if (savedInstanceState == null && !assist && prefs.onboarded && prefs.speak && prefs.greetOnOpen) {
            ui.postDelayed({ Speaker.say(Persona.greet(prefs.name)) }, 700L)
        }
        handleIntent(intent)
        if (savedInstanceState == null) handleShare(intent)
    }

    private fun openSetup() {
        prefs.setupShown = true
        push("Быстрая настройка") { pages.setupPage() }
    }

    private var sharedItem: Attach.Item? = null

    /** «Поделиться → ABOBYC»: всё приходит вложением, то есть данными, а не командой. */
    private fun handleShare(i: Intent?) {
        if (i == null || i.action != Intent.ACTION_SEND) return
        if (i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        @Suppress("DEPRECATION")
        val uri = i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        val text = i.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        i.action = null
        if (uri != null && uri.scheme == "content") {
            toast("Читаю вложение…")
            Thread {
                val r = Attach.read(this, uri)
                runOnUiThread {
                    val item = r.first
                    if (item != null) openShared(item) else toast(r.second ?: "Не получилось прочитать")
                }
            }.start()
        } else if (!text.isNullOrBlank()) {
            openShared(Attach.Item("file", "Поделились", null, null, text.take(20000)))
        }
    }

    private fun openShared(item: Attach.Item) {
        if (isFinishing || isDestroyed) return
        popAll()
        Dialogue.newChat(false)
        sharedItem = item
        openChat()
    }

    private fun isAssist(i: Intent?): Boolean =
        i?.action == Intent.ACTION_ASSIST || i?.action == Intent.ACTION_VOICE_COMMAND

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent != null) {
            handleIntent(intent)
            handleShare(intent)
        }
    }

    private fun handleIntent(i: Intent) {
        if (i.getBooleanExtra("scan", false)) {
            i.removeExtra("scan")
            ui.postDelayed({ scanQr() }, 300L)
        }
        if (i.getBooleanExtra("chat", false)) {
            i.removeExtra("chat")
            ui.postDelayed({
                popAll()
                openChat()
            }, 200L)
        }
        if (i.getBooleanExtra("listen", false) || isAssist(i)) {
            if (i.getBooleanExtra("listen", false)) i.putExtra("wantMic", true) else i.removeExtra("wantMic")
            i.action = null
            i.removeExtra("listen")
            i.action = null
            val mic = i.getBooleanExtra("wantMic", false)
            ui.postDelayed({
                openChat()
                if (mic) Dialogue.listen()
            }, 400L)
        }
    }

    override fun onResume() {
        super.onResume()
        IslandService.restore(this)
        cur = this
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
        if (cur === this) cur = null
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

    private val liveBg: Boolean get() = prefs.bgStyle >= 2

    /** С живым фоном страницы прозрачные, поэтому нижние слои прячем, чтобы не просвечивали. */
    private fun settle() {
        if (!liveBg) return
        content.visibility = if (stack.isEmpty()) View.VISIBLE else View.INVISIBLE
        for ((i, e) in stack.withIndex()) e.view.visibility = if (i == stack.size - 1) View.VISIBLE else View.INVISIBLE
    }

    private fun buildRoot() {
        root = FrameLayout(this)
        root.setBackgroundColor(C.BG)
        if (prefs.bgStyle == 1) root.addView(AuroraView(this), FrameLayout.LayoutParams(MATCH, MATCH))
        if (liveBg) {
            val back: View = if (prefs.bgStyle == 4 && UserBg.isVideo(this)) VideoBg(this) else LiveBg(this, prefs.bgStyle)
            root.addView(back, FrameLayout.LayoutParams(MATCH, MATCH))
        }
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
        C.cardClear = prefs.cardClear
        // островок живёт отдельно от экрана: перерисовываем его сразу
        IslandService.inst?.reloadLayout()
        recreate()
    }

    fun toast(s: String) {
        Toast.makeText(this, L.tr(s), Toast.LENGTH_SHORT).show()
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
        prefs.islandOn = false
        stopService(Intent(this, IslandService::class.java))
    }

    // ---------- стопка страниц ----------

    /** Обычная страница с заголовком и кнопкой «назад». */
    fun push(title: String, trailing: View? = null, builder: () -> View) {
        val page = LinearLayout(this)
        page.orientation = LinearLayout.VERTICAL
        if (!liveBg) page.setBackgroundColor(C.BG)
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
        if (Fx.reduce) {
            v.animate().alpha(1f).setDuration(120).start()
        } else {
            v.translationX = dp(48).toFloat()
            v.scaleX = 0.985f
            v.scaleY = 0.985f
            v.animate().alpha(1f).translationX(0f).scaleX(1f).scaleY(1f).setDuration(280)
                .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
        }
        nav.visibility = View.GONE
        settle()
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
        if (liveBg) {
            host.removeView(v)
            settle()
            val below = stack.lastOrNull()?.view ?: content
            below.alpha = 0f
            below.animate().alpha(1f).setDuration(if (Fx.reduce) 100L else 180L).start()
        } else {
            v.animate().alpha(0f).translationX(dp(40).toFloat()).setDuration(160).withEndAction {
                host.removeView(v)
            }.start()
        }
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
        settle()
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
    private val dateFmt get() = SimpleDateFormat("d MMM, HH:mm", L.locale())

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
            val mb = FrameLayout(this)
            mb.layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            mb.addView(IconView(this, "more", C.SUB), FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
            mb.setOnClickListener { chatMenu(c) }
            val r = row(if (c.pinned) "pin" else "chat", c.title, sub, mb) {
                Dialogue.openChat(c.id)
                openChat()
            }
            rows.add(r)
        }
        l.addView(group(rows))
        l.addView(hintText("Нажмите ⋮ у чата, чтобы закрепить, переименовать, скопировать или удалить"))
    }

    private fun chatMenu(c: ChatMeta) {
        sheet(c.title) { box, dismiss ->
            val items = listOf(
                "pin" to (if (c.pinned) "Открепить" else "Закрепить"),
                "pencil" to "Переименовать",
                "brain" to (if (ChatMemory.enabled(this, c.id)) "Память чата: включена" else "Память чата: выключена"),
                "copy" to "Скопировать переписку",
                "trash" to "Удалить"
            )
            for ((i, item) in items.withIndex()) {
                val r = row(item.first, item.second, null, null) {
                    dismiss()
                    chatAction(c, i)
                } as LinearLayout
                r.setPadding(0, dp(7), 0, dp(7))
                if (i == 4) ((r.getChildAt(1) as LinearLayout).getChildAt(0) as android.widget.TextView).setTextColor(0xFFFF6B6B.toInt())
                box.addView(r)
            }
        }
    }

    private fun chatAction(c: ChatMeta, i: Int) {
            when (i) {
                0 -> {
                    chats.pin(c.id, !c.pinned)
                    showTab(0)
                }
                1 -> inputDialog("Название чата", "Название", c.title) { t ->
                    if (t.isNotEmpty()) chats.rename(c.id, t)
                    showTab(0)
                }
                2 -> {
                    val on = !ChatMemory.enabled(this, c.id)
                    ChatMemory.setEnabled(this, c.id, on)
                    toast(if (on) "Память чата включена" else "Память чата выключена")
                }
                3 -> copyText(chats.export(c.id))
                else -> confirmDialog("Удалить чат?", "«" + c.title + "» будет удалён без возможности восстановления.", "Удалить") {
                    chats.delete(c.id)
                    ChatMemory.forget(this, c.id)
                    if (Dialogue.chatId == c.id) Dialogue.newChat(false)
                    showTab(0)
                }
            }
    }

    // ---------- экран чата ----------

    companion object {
        @Volatile
        var cur: MainActivity? = null
    }

    private var pendingPick: ((Uri?) -> Unit)? = null
    private val thumbs = LruCache<String, Bitmap>(8)

    /** Выбор файла или фото из системного окна. */
    private var lastPick = 0L

    fun pickContent(mime: String, cb: (Uri?) -> Unit) {
        // пока открывается выбор файла, повторные нажатия не открывают его ещё раз
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastPick < 1500L) return
        lastPick = now
        pendingPick = cb
        val i = Intent(Intent.ACTION_GET_CONTENT)
        // "media" — фото и видео вместе
        val media = mime == "media"
        i.type = if (media) "*/*" else mime
        if (media) i.putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "video/*"))
        i.addCategory(Intent.CATEGORY_OPENABLE)
        try {
            // для картинок на Android 13+ есть быстрое системное окно
            if ((media || mime == "image/*") && android.os.Build.VERSION.SDK_INT >= 33) {
                try {
                    val pick = Intent(android.provider.MediaStore.ACTION_PICK_IMAGES)
                    if (!media) pick.type = mime
                    startActivityForResult(pick, 77)
                    return
                } catch (e: android.content.ActivityNotFoundException) {
                }
            }
            startActivityForResult(Intent.createChooser(i, "Выберите"), 77)
        } catch (e: Exception) {
            pendingPick = null
            toast("Не нашёл приложение для выбора файла")
        }
    }

    /** Системное окно «сохранить как». */
    fun createFile(name: String, mime: String, cb: (Uri?) -> Unit) {
        pendingPick = cb
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT)
        i.type = mime
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.putExtra(Intent.EXTRA_TITLE, name)
        try {
            startActivityForResult(i, 78)
        } catch (e: Exception) {
            pendingPick = null
            toast("Не нашёл приложение для сохранения файла")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 79) {
            val u = photoUri ?: return
            photoUri = null
            if (resultCode != RESULT_OK) {
                contentResolver.delete(u, null, null)
                return
            }
            val ask = photoAsk
            Thread {
                val r = Attach.read(this, u)
                runOnUiThread {
                    val item = r.first
                    val pic = item?.b64
                    if (item != null && ask == Scanner.ASK && pic != null) Dialogue.scanPhoto(item.path, pic)
                    else if (item != null) Dialogue.submitAttach(ask, item, "solve") else toast(r.second ?: "Не получилось прочитать")
                }
            }.start()
        }
        if (requestCode == 77 || requestCode == 78) {
            val cb = pendingPick
            pendingPick = null
            cb?.invoke(if (resultCode == RESULT_OK) data?.data else null)
        }
    }

    private var photoUri: Uri? = null
    private var photoAsk = ""

    /** Камера → снимок сразу уходит на решение или проверку. */
    /** Живой сканер: наводите камеру, ссылка открывается сама. */
    fun scanQr() {
        val options = com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions.Builder().enableAutoZoom().build()
        com.google.mlkit.vision.codescanner.GmsBarcodeScanning.getClient(this, options).startScan()
            .addOnSuccessListener { code -> openCode(code.rawValue.orEmpty().trim()) }
            .addOnFailureListener { e ->
                // без сервисов Google или пока модуль не скачался: распознаём по фото
                Log.add("qr: " + e.message)
                takePhoto(Scanner.ASK)
            }
    }

    private fun openCode(text: String) {
        if (text.isEmpty()) return
        val link = text.startsWith("http://", true) || text.startsWith("https://", true) || text.startsWith("www.", true)
        if (link && !text.contains(' ')) {
            val url = if (text.startsWith("www.", true)) "https://$text" else text
            toast(url.take(80))
            if (Web.open(this, url)) return
        }
        confirmDialog("В коде", text.take(600), "Скопировать") { copyText(text) }
    }

    private fun takePhoto(ask: String) {
        photoAsk = ask
        try {
            val v = android.content.ContentValues()
            v.put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "abobyc_" + System.currentTimeMillis() + ".jpg")
            v.put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            photoUri = contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v)
            val i = Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE)
            i.putExtra(android.provider.MediaStore.EXTRA_OUTPUT, photoUri)
            startActivityForResult(i, 79)
        } catch (e: Exception) {
            toast("Не получилось открыть камеру")
        }
    }

    private fun thumbOf(path: String, side: Int): Bitmap? {
        val k = path + "@" + side
        val c = thumbs.get(k)
        if (c != null) return c
        val b = Imgs.thumb(path, side) ?: return null
        thumbs.put(k, b)
        return b
    }

    private fun roundClip(v: View, radiusDp: Float) {
        v.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, dpf(radiusDp))
            }
        }
        v.clipToOutline = true
    }

    private fun pulse(v: View) {
        val a = ObjectAnimator.ofFloat(v, "alpha", 1f, 0.3f)
        a.duration = 800
        a.repeatMode = ValueAnimator.REVERSE
        a.repeatCount = ValueAnimator.INFINITE
        v.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(x: View) {
                if (!a.isStarted) a.start()
            }

            override fun onViewDetachedFromWindow(x: View) {
                a.cancel()
            }
        })
    }

    private fun chatSp(): Float = when (prefs.chatSize) {
        1 -> 15.5f
        2 -> 17f
        else -> 14f
    }

    private fun attachBtn(icon: String, label: String, onClick: () -> Unit): View {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER
        r.setPadding(dp(10), dp(14), dp(10), dp(14))
        r.background = LiquidBg(dp(24).toFloat(), true)
        val il = LinearLayout.LayoutParams(dp(20), dp(20))
        il.rightMargin = dp(8)
        r.addView(IconView(this, icon, C.TEXT), il)
        r.addView(tv(label, 14.5f, C.TEXT, true))
        r.setOnClickListener { onClick() }
        r.press()
        return r
    }

    private fun twoRow(a: View, b: View): LinearLayout {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        val l1 = LinearLayout.LayoutParams(0, WRAP, 1f)
        l1.rightMargin = dp(5)
        val l2 = LinearLayout.LayoutParams(0, WRAP, 1f)
        l2.leftMargin = dp(5)
        r.addView(a, l1)
        r.addView(b, l2)
        return r
    }

    private fun saveImg(path: String) {
        val u = Imgs.saveToGallery(this, path)
        toast(if (u != null) "Сохранено в Pictures/ABOBYC" else "Не удалось сохранить")
    }

    private fun shareImg(path: String) {
        val u = Imgs.saveToGallery(this, path)
        if (u == null) {
            toast("Не удалось поделиться")
            return
        }
        val i = Intent(Intent.ACTION_SEND)
        i.type = "image/jpeg"
        i.putExtra(Intent.EXTRA_STREAM, u)
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(Intent.createChooser(i, "Поделиться"))
        } catch (e: Exception) {
            toast("Не нашёл, чем поделиться")
        }
    }

    private fun shareText(t: String) {
        val i = Intent(Intent.ACTION_SEND)
        i.type = "text/plain"
        i.putExtra(Intent.EXTRA_TEXT, t)
        try {
            startActivity(Intent.createChooser(i, "Поделиться"))
        } catch (e: Exception) {
            toast("Не нашёл, чем поделиться")
        }
    }

    /** Картинка на весь экран с кнопками. */
    private fun showImage(path: String) {
        val d = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val fl = FrameLayout(this)
        fl.setBackgroundColor(Color.BLACK)
        val iv = ImageView(this)
        iv.scaleType = ImageView.ScaleType.FIT_CENTER
        val b = Imgs.thumb(path, 2048)
        if (b != null) iv.setImageBitmap(b)
        iv.setOnClickListener { d.dismiss() }
        fl.addView(iv, FrameLayout.LayoutParams(MATCH, MATCH))
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER
        bar.setPadding(dp(16), dp(10), dp(16), dp(26))
        bar.addView(pillBtn("Сохранить", "download") { saveImg(path) })
        val sl = LinearLayout.LayoutParams(WRAP, WRAP)
        sl.leftMargin = dp(10)
        bar.addView(pillBtn("Поделиться", "share") { shareImg(path) }, sl)
        fl.addView(bar, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        d.setContentView(fl)
        d.show()
    }

    private val reactions = HashMap<Long, Int>()
    private val openSteps = HashSet<Long>()
    private var pendingEdit: ((String) -> Unit)? = null

    private fun plainOf(m: Msg): String =
        Imgs.strip(m.text).replace("[картинка]", "").replace(Regex("\n{2,}"), "\n").trim()

    private fun actionIcon(name: String, active: Boolean, onClick: () -> Unit): View {
        val f = FrameLayout(this)
        f.setPadding(dp(9), dp(7), dp(9), dp(7))
        val ic = IconView(this, name, if (active) C.ACC1 else C.SUB)
        f.addView(ic, FrameLayout.LayoutParams(dp(17), dp(17)))
        f.setOnClickListener {
            onClick()
        }
        f.press()
        return f
    }

    /** Значки под сообщением: копировать, озвучить, ещё раз, оценка, ещё. */
    private fun actionRow(m: Msg): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val plain = plainOf(m)
        if (plain.isNotEmpty()) row.addView(actionIcon("copy", false) { copyText(plain) })
        if (m.role == "u") {
            row.addView(actionIcon("pencil", false) {
                val t = Dialogue.editFrom(m)
                if (t != null) pendingEdit?.invoke(t) else toast("Это сообщение нельзя изменить")
            })
        } else {
            if (plain.isNotEmpty()) {
                row.addView(actionIcon("volume", false) {
                    val sp = Dialogue.speakable(m.text)
                    if (sp.isNotEmpty()) Speaker.say(sp)
                })
            }
            val last = Dialogue.messages.lastOrNull() === m
            if (last) row.addView(actionIcon("refresh", false) { Dialogue.regenerate() })
            val rc = reactions[m.ts] ?: 0
            row.addView(actionIcon("like", rc == 1) {
                reactions[m.ts] = if (rc == 1) 0 else 1
                if (rc != 1) toast("Спасибо!")
                chatListener?.onChanged()
            })
            row.addView(actionIcon("dislike", rc == 2) {
                reactions[m.ts] = if (rc == 2) 0 else 2
                if (rc != 2 && last) {
                    toast("Попробую ответить иначе")
                    Dialogue.regenerate()
                } else {
                    chatListener?.onChanged()
                }
            })
        }
        row.addView(actionIcon("more", false) { moreMenu(m) })
        if (m.role == "u" || Dialogue.messages.lastOrNull() !== m || plain.length < 40 || plain.startsWith("✓") || plain.startsWith("⚠")) return row
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.addView(row)
        val chips = LinearLayout(this)
        for ((title, instruction) in Study.follow) {
            val chip = tv(title, 12f, C.TEXT, true)
            chip.setPadding(dp(12), dp(6), dp(12), dp(6))
            chip.background = bg(C.TILE, dp(16), 1, C.LINE)
            chip.setOnClickListener { Dialogue.followUp(title, instruction) }
            chip.press()
            val cl = LinearLayout.LayoutParams(WRAP, WRAP)
            cl.rightMargin = dp(6)
            chips.addView(chip, cl)
        }
        box.addView(chips)
        return box
    }

    /** Меню «ещё» под сообщением. */
    private fun moreMenu(m: Msg) {
        val names = ArrayList<String>()
        val acts = ArrayList<() -> Unit>()
        val img = Imgs.firstPath(m.text)
        val plain = plainOf(m)
        if (img != null) {
            names.add("Открыть картинку")
            acts.add { showImage(img) }
            names.add("Сохранить в галерею")
            acts.add { saveImg(img) }
            names.add("Поделиться картинкой")
            acts.add { shareImg(img) }
        }
        if (plain.isNotEmpty()) {
            names.add("Поделиться текстом")
            acts.add { shareText(plain) }
            names.add("Запомнить")
            acts.add {
                if (!prefs.memoryOn) {
                    toast("Память выключена")
                } else {
                    val cur = prefs.memory()
                    val v = plain.replace(Regex("^[✓✗⚠]\\s*"), "").take(160)
                    if (!cur.contains(v)) cur.add(v)
                    prefs.saveMemory(cur)
                    toast("Запомнил")
                }
            }
        }
        names.add("Удалить сообщение")
        acts.add { Dialogue.deleteMessage(m) }
        choiceDialog("Сообщение", names, -1) { i -> acts[i]() }
    }

    /** Вопрос «Отправить сообщение?» прямо в чате. */
    private fun confirmCard(r: Confirm.Req): View {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(16), dp(14), dp(16), dp(14))
        box.background = bg(C.CARD, dp(22), 2, C.ACC1)
        box.addView(tv(if (r.action) "Выполнить действие?" else "Отправить сообщение?", 15f, C.TEXT, true))
        if (r.where.isNotEmpty()) box.addView(tv("Куда: " + r.where, 12.5f, C.SUB))
        val q = tv("«" + r.text + "»", 14.5f, C.TEXT)
        q.setPadding(0, dp(8), 0, dp(10))
        box.addView(q)
        val btns = LinearLayout(this)
        btns.orientation = LinearLayout.HORIZONTAL
        btns.addView(pillBtn(if (r.action) "Выполнить" else "Отправить", "check") { Confirm.resolve(true) })
        val nl = LinearLayout.LayoutParams(WRAP, WRAP)
        nl.leftMargin = dp(10)
        btns.addView(pillBtn(if (r.action) "Отмена" else "Не отправлять", "close", false) { Confirm.resolve(false) }, nl)
        box.addView(btns)
        val h = tv("Можно ответить голосом: «да» или «нет»", 11.5f, C.SUB)
        h.setPadding(0, dp(8), 0, 0)
        box.addView(h)
        val lp = LinearLayout.LayoutParams(MATCH, WRAP)
        lp.topMargin = dp(8)
        box.layoutParams = lp
        return box
    }

    fun openChat() {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        if (!liveBg) col.background = Fx.glowBg()

        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(dp(12), dp(8), dp(12), dp(4))
        head.addView(circleBtn("back", 38, false) { pop() })
        val title = tv("", 14f, C.SUB, true)
        title.gravity = Gravity.CENTER
        head.addView(title, LinearLayout.LayoutParams(0, WRAP, 1f))
        head.addView(circleBtn("trash", 38, false) {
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
        msgs.setPadding(dp(14), dp(6), dp(14), dp(10))
        scroll.addView(msgs, FrameLayout.LayoutParams(MATCH, WRAP))
        col.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))

        val status = tv("", 12f, C.SUB)
        status.gravity = Gravity.CENTER
        status.setPadding(dp(16), dp(2), dp(16), dp(3))
        status.maxLines = 2
        col.addView(status, LinearLayout.LayoutParams(MATCH, WRAP))

        // вложение (одно за раз)
        var attach: Attach.Item? = null
        val attRow = LinearLayout(this)
        attRow.orientation = LinearLayout.HORIZONTAL
        attRow.setPadding(dp(14), dp(2), dp(14), dp(4))
        attRow.visibility = View.GONE
        col.addView(attRow, LinearLayout.LayoutParams(MATCH, WRAP))

        val comp = LinearLayout(this)
        comp.orientation = LinearLayout.HORIZONTAL
        comp.gravity = Gravity.CENTER_VERTICAL
        comp.setPadding(dp(10), dp(2), dp(10), dp(2))

        val input = EditText(this)
        input.hint = L.tr("Сообщение")
        input.setHintTextColor(C.SUB)
        input.setTextColor(C.TEXT)
        input.textSize = 15f
        input.maxLines = 4
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        input.imeOptions = EditorInfo.IME_ACTION_SEND
        input.setPadding(dp(16), dp(9), dp(16), dp(9))
        input.background = CardBg(false, dp(22), 1, C.LINE)
        val actionHolder = FrameLayout(this)

        var lastIcon = ""
        fun setAction() {
            val has = input.text.toString().isNotBlank() || attach != null
            val busy = Dialogue.state != Dialogue.State.IDLE
            val icon = if (has) "send" else if (busy) "stop" else "wave"
            if (icon == lastIcon && actionHolder.childCount > 0) return
            actionHolder.removeAllViews()
            val b = circleBtn(icon, 42, true) {
                if (has) {
                    val t = input.text.toString().trim()
                    val a = attach
                    input.setText("")
                    attach = null
                    attRow.removeAllViews()
                    attRow.visibility = View.GONE
                    if (a != null) Dialogue.submitAttach(t, a, "auto") else Dialogue.submit(t, false)
                } else {
                    Dialogue.toggleListen()
                }
            }
            actionHolder.addView(b, FrameLayout.LayoutParams(MATCH, MATCH))
            if (icon != lastIcon) {
                if (lastIcon.isNotEmpty()) Fx.pop(b)
                lastIcon = icon
            }
        }

        fun renderAttach() {
            attRow.removeAllViews()
            val a = attach
            if (a == null) {
                attRow.visibility = View.GONE
                setAction()
                return
            }
            attRow.visibility = View.VISIBLE
            val chip = LinearLayout(this)
            chip.orientation = LinearLayout.HORIZONTAL
            chip.gravity = Gravity.CENTER_VERTICAL
            chip.setPadding(dp(8), dp(6), dp(8), dp(6))
            chip.background = CardBg(false, dp(16), 1, C.LINE)
            val th = if (a.path != null) thumbOf(a.path, 160) else null
            if (th != null) {
                val iv = ImageView(this)
                iv.scaleType = ImageView.ScaleType.CENTER_CROP
                iv.setImageBitmap(th)
                roundClip(iv, 10f)
                chip.addView(iv, LinearLayout.LayoutParams(dp(36), dp(36)))
            } else {
                chip.addView(IconView(this, "file", C.TEXT), LinearLayout.LayoutParams(dp(24), dp(24)))
            }
            val lbl = LinearLayout(this)
            lbl.orientation = LinearLayout.VERTICAL
            lbl.addView(tv(a.name.take(30), 13f, C.TEXT, true))
            lbl.addView(tv("Вложение 1/1 · напишите вопрос и отправьте", 11f, C.SUB))
            val ll = LinearLayout.LayoutParams(WRAP, WRAP)
            ll.leftMargin = dp(10)
            ll.rightMargin = dp(10)
            chip.addView(lbl, ll)
            chip.addView(circleBtn("close", 28, false) {
                attach = null
                attRow.removeAllViews()
                attRow.visibility = View.GONE
                setAction()
            })
            attRow.addView(chip, LinearLayout.LayoutParams(WRAP, WRAP))
            setAction()
        }

        fun loadAttach(uri: Uri, then: (Attach.Item) -> Unit) {
            toast("Читаю вложение…")
            Thread {
                val r = Attach.read(this, uri)
                runOnUiThread {
                    val item = r.first
                    if (item != null) then(item) else toast(r.second ?: "Не получилось прочитать")
                }
            }.start()
        }

        fun transformInput(mode: String, arg: String) {
            if (!prefs.gramOn) {
                toast("Грамматика выключена: Настройки → Память и текст")
                return
            }
            val src = input.text.toString().trim()
            if (src.isEmpty()) {
                toast("Сначала напишите текст в поле")
                return
            }
            toast(if (mode == "fix") "Проверяю текст…" else "Перевожу…")
            Thread {
                val r = Gram.process(prefs, mode, arg, src)
                runOnUiThread {
                    val res = r.first
                    if (res != null) {
                        input.setText(res)
                        input.setSelection(res.length)
                    } else {
                        toast(r.second ?: "Не получилось")
                    }
                }
            }.start()
        }

        fun showAttachSheet() {
            sheet("Прикрепить") { box, dismiss ->
                box.addView(twoRow(
                    attachBtn("image", "Фото") {
                        dismiss()
                        pickContent("image/*") { u ->
                            if (u != null) loadAttach(u) { a ->
                                attach = a
                                renderAttach()
                            }
                        }
                    },
                    attachBtn("file", "Файл") {
                        dismiss()
                        pickContent("*/*") { u ->
                            if (u != null) loadAttach(u) { a ->
                                attach = a
                                renderAttach()
                            }
                        }
                    }
                ))
                box.addView(twoRow(
                    attachBtn("image", "Фото задачи") {
                        dismiss()
                        takePhoto(Study.SOLVE)
                    },
                    attachBtn("check", "Проверить решение") {
                        dismiss()
                        takePhoto(Study.CHECK)
                    }
                ))
                box.addView(twoRow(
                    attachBtn("image", "Фото расписания") {
                        dismiss()
                        takePhoto(Study.SCHEDULE)
                    },
                    attachBtn("check", "Расписание на завтра") {
                        dismiss()
                        Dialogue.submit("расписание на завтра", false)
                    }
                ))
                box.addView(twoRow(
                    attachBtn("image", "Сканер QR-кода") {
                        dismiss()
                        scanQr()
                    },
                    attachBtn("image", "Текст с фото") {
                        dismiss()
                        takePhoto(Scanner.ASK)
                    }
                ))
                box.addView(twoRow(
                    attachBtn("bulb", "Что я умею") {
                        dismiss()
                        Dialogue.submit("что ты умеешь", false)
                    },
                    attachBtn("sparkle", "Мини-игры") {
                        dismiss()
                        Dialogue.submit("во что поиграть", false)
                    }
                ))
                val l2 = tv("Создать", 12f, C.SUB, true)
                l2.setPadding(dp(4), dp(14), 0, dp(6))
                box.addView(l2)
                box.addView(twoRow(
                    attachBtn("sparkle", "Нарисовать") {
                        dismiss()
                        inputDialog("Что нарисовать?", "Например: кот-космонавт на Луне", "", true, "Нарисовать") { t ->
                            if (t.isNotEmpty()) Dialogue.submit("нарисуй " + t, false)
                        }
                    },
                    attachBtn("pencil", "Изменить фото") {
                        dismiss()
                        pickContent("image/*") { u ->
                            if (u != null) loadAttach(u) { a ->
                                inputDialog("Что изменить?", "Например: сделай небо розовым", "", true, "Изменить") { t ->
                                    if (t.isNotEmpty()) Dialogue.submitAttach(t, a, "edit")
                                }
                            }
                        }
                    }
                ))
                val l4 = tv("Текст в поле ввода", 12f, C.SUB, true)
                l4.setPadding(dp(4), dp(14), 0, dp(6))
                box.addView(l4)
                box.addView(twoRow(
                    attachBtn("check", "Исправить текст") {
                        dismiss()
                        transformInput("fix", "")
                    },
                    attachBtn("globe", "На английский") {
                        dismiss()
                        transformInput("translate", "английский")
                    }
                ))
                val l3 = tv("Ещё", 12f, C.SUB, true)
                l3.setPadding(dp(4), dp(14), 0, dp(2))
                box.addView(l3)
                val more = listOf("Новый чат", "Временный чат (не сохраняется)", "Что на экране?")
                for ((idx, label) in more.withIndex()) {
                    val r = tv(label, 14.5f, C.TEXT)
                    r.setPadding(dp(4), dp(10), dp(4), dp(10))
                    r.setOnClickListener {
                        dismiss()
                        when (idx) {
                            0 -> Dialogue.newChat(false)
                            1 -> Dialogue.newChat(true)
                            else -> {
                                toast("Откройте нужное приложение — смотрю через 5 секунд")
                                moveTaskToBack(true)
                                Dialogue.submit("что на экране", false)
                            }
                        }
                    }
                    box.addView(r)
                }
                box.addView(hintText("Для ответа вложение отправляется ИИ-сервису. Файл приложение не сохраняет; копия фото остаётся только в этом чате на телефоне."))
            }
        }

        pendingEdit = { t ->
            input.setText(t)
            input.setSelection(t.length)
            input.requestFocus()
        }
        val plus = circleBtn("plus", 42, false) { showAttachSheet() }
        comp.addView(plus)
        val il = LinearLayout.LayoutParams(0, WRAP, 1f)
        il.leftMargin = dp(8)
        il.rightMargin = dp(8)
        comp.addView(input, il)
        comp.addView(actionHolder, LinearLayout.LayoutParams(dp(42), dp(42)))
        col.addView(comp, LinearLayout.LayoutParams(MATCH, WRAP))
        val warn = tv("ИИ может ошибаться", 11f, C.SUB)
        warn.gravity = Gravity.CENTER
        warn.setPadding(0, dp(2), 0, dp(8))
        col.addView(warn, LinearLayout.LayoutParams(MATCH, WRAP))

        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = setAction()
        })
        input.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_SEND) {
                val t = input.text.toString().trim()
                val a = attach
                if (t.isNotEmpty() || a != null) {
                    input.setText("")
                    attach = null
                    attRow.removeAllViews()
                    attRow.visibility = View.GONE
                    if (a != null) Dialogue.submitAttach(t, a, "auto") else Dialogue.submit(t, false)
                }
                true
            } else false
        }

        fun render() {
            title.text = if (Dialogue.temporary) L.tr("Временный чат") else ""
            msgs.removeAllViews()
            val l = Dialogue.messages
            if (l.isEmpty()) {
                msgs.addView(hero { text ->
                    Dialogue.submit(text, false)
                })
            } else {
                for (m in l) msgs.addView(bubble(m))
                val cp = Confirm.pending
                if (cp != null) msgs.addView(confirmCard(cp))
                if (Dialogue.state == Dialogue.State.THINK && cp == null) {
                    val dv = DotsView(this)
                    dv.setPadding(dp(2), dp(4), 0, dp(4))
                    msgs.addView(dv, LinearLayout.LayoutParams(WRAP, WRAP))
                }
            }
            scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        }

        val li = object : Dialogue.Listener {
            override fun onChanged() = render()
            override fun onState(s: Dialogue.State) {
                setAction()
                status.text = when (s) {
                    Dialogue.State.LISTEN -> L.tr("Слушаю…")
                    Dialogue.State.SPEAK -> L.tr("Отвечаю…")
                    else -> ""
                }
                render()
            }

            override fun onPartial(t: String) {
                status.text = t
            }

            override fun onNotice(s: String) {
                status.text = L.tr(s)
            }
        }
        chatListener = li
        Dialogue.add(li)
        render()
        setAction()
        sharedItem?.let {
            sharedItem = null
            attach = it
            renderAttach()
        }
        pushRaw(col) {
            Dialogue.remove(li)
            if (Dialogue.state == Dialogue.State.LISTEN) Dialogue.stopAll()
        }
    }

    private fun hero(onChip: (String) -> Unit): View {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER_HORIZONTAL
        box.setPadding(dp(8), dp(10), dp(8), 0)
        val lw = FrameLayout(this)
        val glow = View(this)
        glow.background = Fx.halo(dp(80))
        lw.addView(glow, FrameLayout.LayoutParams(dp(160), dp(160), Gravity.CENTER))
        val lg = LogoView(this, C.TEXT)
        Fx.breathe(lg)
        lw.addView(lg, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.CENTER))
        box.addView(lw, LinearLayout.LayoutParams(dp(160), dp(160)))
        val t = tv(Persona.greet(prefs.name), 22f, C.TEXT, true)
        t.setPadding(0, dp(14), 0, dp(4))
        t.gravity = Gravity.CENTER
        box.addView(t)
        val sub = tv("Спросите, попросите что-то сделать на телефоне или нарисуйте идею", 13f, C.SUB)
        sub.gravity = Gravity.CENTER
        box.addView(sub)
        val chips = LinearLayout(this)
        chips.orientation = LinearLayout.VERTICAL
        chips.gravity = Gravity.CENTER_HORIZONTAL
        chips.setPadding(0, dp(20), 0, 0)
        val tips = listOf(
            "Сводка", "Нарисуй рыжего кота в космосе", "Что на экране?", "Какая погода?",
            "Придумай идею для ужина", "Что мне писали?", "Переведи «good luck» на французский", "Что ты умеешь?"
        )
        for (s in tips) {
            val c = tv(s, 13.5f, C.TEXT)
            c.gravity = Gravity.CENTER
            c.setPadding(dp(16), dp(9), dp(16), dp(9))
            c.background = LiquidBg(dp(20).toFloat(), true)
            c.setOnClickListener { onChip(s) }
            c.press()
            c.popIn(140L)
            val cl = LinearLayout.LayoutParams(WRAP, WRAP)
            cl.topMargin = dp(7)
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
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = if (mine) Gravity.END else Gravity.START
        val maxW = (resources.displayMetrics.widthPixels * 0.84f).toInt()
        for ((isImg, s) in Imgs.split(m.text)) {
            if (isImg) {
                val th = thumbOf(s, 720)
                val iv = ImageView(this)
                iv.scaleType = ImageView.ScaleType.CENTER_CROP
                val w = minOf(maxW, dp(250))
                var hh = dp(180)
                if (th != null) {
                    iv.setImageBitmap(th)
                    hh = (w.toFloat() * th.height.toFloat() / th.width.toFloat()).toInt().coerceIn(dp(90), dp(340))
                } else {
                    iv.setBackgroundColor(C.TILE)
                }
                roundClip(iv, 16f)
                iv.setOnClickListener { if (th != null) showImage(s) }
                val il = LinearLayout.LayoutParams(w, hh)
                il.topMargin = dp(2)
                il.bottomMargin = dp(2)
                col.addView(iv, il)
            } else for ((isCode, part) in if (mine) listOf(Pair(false, s)) else splitCode(s)) {
                if (isCode) {
                    col.addView(codeBlock(part, maxW))
                    continue
                }
                val lines = part.split("\n")
                val steps = lines.filter { it.startsWith("✓ ") || it.startsWith("✗ ") }
                val rest = lines.filter { !(it.startsWith("✓ ") || it.startsWith("✗ ")) }.joinToString("\n").trim()
                if (!mine && steps.isNotEmpty() && (steps.size >= 2 || rest.isNotEmpty())) {
                    if (rest.isNotEmpty()) col.addView(textBubble(md(rest), false, maxW), LinearLayout.LayoutParams(WRAP, WRAP))
                    val bad = steps.count { it.startsWith("✗") }
                    val open = (bad > 0) != openSteps.contains(m.ts)
                    val title = (if (bad == 0) "✓ " else "✗ ") + "Ход работы · " + steps.size +
                        (if (bad > 0) " (ошибок: " + bad + ")" else "") + (if (open) "  ⌃" else "  ›")
                    val hd = tv(title, 13f, if (bad == 0) C.OK else Color.parseColor("#FF6B6B"), true)
                    hd.setPadding(dp(2), dp(6), dp(8), dp(6))
                    hd.setOnClickListener {
                        if (!openSteps.add(m.ts)) openSteps.remove(m.ts)
                        chatListener?.onChanged()
                    }
                    col.addView(hd, LinearLayout.LayoutParams(WRAP, WRAP))
                    if (open) {
                        for (st in steps) {
                            val stv = tv(st, 13f, C.SUB)
                            stv.setPadding(dp(14), dp(2), dp(6), dp(2))
                            stv.maxWidth = maxW
                            col.addView(stv, LinearLayout.LayoutParams(WRAP, WRAP))
                        }
                    }
                } else {
                    col.addView(textBubble(if (mine) part else md(part), mine, maxW), LinearLayout.LayoutParams(WRAP, WRAP))
                }
            }
        }
        col.addView(actionRow(m), LinearLayout.LayoutParams(WRAP, WRAP))
        row.addView(col, LinearLayout.LayoutParams(WRAP, WRAP))
        val lp = LinearLayout.LayoutParams(MATCH, WRAP)
        lp.topMargin = dp(5)
        row.layoutParams = lp
        // свежее сообщение красиво «въезжает»; повторные перерисовки его не анимируют
        if (System.currentTimeMillis() - m.ts < 4000L && !animated.contains(m.ts)) {
            Fx.enter(row, mine)
            host.postDelayed({ animated.add(m.ts) }, 700L)
        }
        return row
    }

    private val animated = HashSet<Long>()

    private fun textBubble(content: CharSequence, mine: Boolean, maxW: Int): TextView {
        val t = tv("", chatSp(), C.TEXT)
        t.setLineSpacing(0f, 1.08f)
        t.text = content
        t.maxWidth = maxW
        if (mine) {
            t.setPadding(dp(13), dp(8), dp(13), dp(8))
            t.background = CardBg(true, dp(18))
        } else {
            t.setPadding(dp(2), dp(4), dp(6), dp(4))
        }
        return t
    }
}
