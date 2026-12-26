package com.abobyc.assistant

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * Цифровой помощник: шторка снизу поверх любого приложения.
 * Диалог тот же самый, что и в чате приложения (Dialogue), это один собеседник.
 */
class AssistActivity : Activity(), Dialogue.Listener {
    companion object {
        @Volatile
        var cur: AssistActivity? = null

        /** Вопрос, текст и снимок экрана, снятые, пока шторка была убрана. */
        @Volatile
        private var screenJob: Triple<String, String, String?>? = null
    }

    private lateinit var msgs: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var status: TextView
    private lateinit var input: EditText
    private lateinit var confirmRow: LinearLayout
    private lateinit var mic: View
    private var attach: Attach.Item? = null
    private var waiting = false
    private val thumbs = LruCache<String, Bitmap>(6)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = Prefs(this)
        if (!prefs.onboarded) {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }
        C.applyTheme(prefs.theme)
        Fx.load(prefs)
        Dialogue.init(this)
        build()
        Dialogue.add(this)
        render()
        onState(Dialogue.state)
        runScreenJob()
    }

    private fun build() {
        val root = FrameLayout(this)
        // нажатие мимо шторки закрывает помощника
        root.setOnClickListener { close() }

        val sheet = LinearLayout(this)
        sheet.orientation = LinearLayout.VERTICAL
        sheet.isClickable = true
        val back = GradientDrawable()
        back.setColor(C.alpha(C.CARD, 255))
        val r = dp(22).toFloat()
        back.cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        sheet.background = back
        sheet.setPadding(dp(10), dp(6), dp(10), dp(8))

        // живая цветная полоска сверху
        val glow = View(this)
        glow.background = LiquidBg(dp(3).toFloat())
        val gl = LinearLayout.LayoutParams(dp(64), dp(6))
        gl.gravity = Gravity.CENTER_HORIZONTAL
        sheet.addView(glow, gl)

        val head = LinearLayout(this)
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(0, dp(2), 0, dp(2))
        head.addView(tv(Persona.name, 15f, C.TEXT, true), LinearLayout.LayoutParams(0, WRAP, 1f))
        head.addView(circleBtn("chat", 30, false) { openApp() })
        val x = circleBtn("close", 30, false) { close() }
        val xl = LinearLayout.LayoutParams(dp(30), dp(30))
        xl.leftMargin = dp(8)
        head.addView(x, xl)
        sheet.addView(head)

        msgs = LinearLayout(this)
        msgs.orientation = LinearLayout.VERTICAL
        val maxH = (resources.displayMetrics.heightPixels * 0.30f).toInt()
        scroll = object : ScrollView(this) {
            override fun onMeasure(w: Int, h: Int) {
                super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST))
            }
        }
        scroll.addView(msgs)
        // текст у края плавно гаснет, а не обрезается по середине строки
        scroll.isVerticalFadingEdgeEnabled = true
        scroll.setFadingEdgeLength(dp(18))
        sheet.addView(scroll, LinearLayout.LayoutParams(MATCH, WRAP))

        status = tv("", 11f, C.SUB)
        status.gravity = Gravity.CENTER
        status.setPadding(0, dp(8), 0, dp(10))
        sheet.addView(status, LinearLayout.LayoutParams(MATCH, WRAP))

        val quick = LinearLayout(this)
        quick.gravity = Gravity.CENTER_HORIZONTAL
        quick.isBaselineAligned = false
        quick.setPadding(0, dp(3), 0, dp(6))
        val asks = listOf(
            "Что на экране" to "Кратко объясни, что сейчас на экране.",
            "Перевести" to "Переведи на русский язык текст с экрана.",
            "Ответить" to "Предложи три коротких варианта ответа на последнее сообщение на экране."
        )
        for ((title, question) in asks) {
            val chip = tv(title, 12f, C.TEXT, true)
            chip.setPadding(dp(12), dp(7), dp(12), dp(7))
            chip.background = LiquidBg(dp(18).toFloat(), true)
            chip.setOnClickListener { askScreen(question) }
            chip.press()
            val cl = LinearLayout.LayoutParams(WRAP, WRAP)
            cl.leftMargin = dp(4)
            cl.rightMargin = dp(4)
            quick.addView(chip, cl)
        }
        for ((title, action) in listOf<Pair<String, () -> Unit>>("Выделить" to { cropScreen() }, "Напомнить вечером" to { askScreen("напомни об этом вечером") })) {
            val chip = tv(title, 12f, C.TEXT, true)
            chip.setPadding(dp(12), dp(7), dp(12), dp(7))
            chip.background = LiquidBg(dp(18).toFloat(), true)
            chip.setOnClickListener { action() }
            chip.press()
            val cl = LinearLayout.LayoutParams(WRAP, WRAP)
            cl.leftMargin = dp(4)
            cl.rightMargin = dp(4)
            quick.addView(chip, cl)
        }
        val strip = android.widget.HorizontalScrollView(this)
        strip.isHorizontalScrollBarEnabled = false
        strip.addView(quick)
        sheet.addView(strip)

        confirmRow = LinearLayout(this)
        confirmRow.gravity = Gravity.CENTER
        confirmRow.addView(pillBtn("Да", "check") { Confirm.resolve(true) })
        confirmRow.addView(pillBtn("Нет", "close", false) { Confirm.resolve(false) })
        confirmRow.visibility = View.GONE
        sheet.addView(confirmRow)

        val bar = LinearLayout(this)
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.addView(circleBtn("plus", 36, false) { pick() })
        input = EditText(this)
        input.hint = L.tr("Сообщение")
        input.setTextColor(C.TEXT)
        input.setHintTextColor(C.SUB)
        input.textSize = 14f
        input.maxLines = 3
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        input.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
        input.background = bg(C.TILE, dp(18), 1, C.LINE)
        input.setPadding(dp(12), dp(6), dp(12), dp(6))
        val il = LinearLayout.LayoutParams(0, WRAP, 1f)
        il.leftMargin = dp(8)
        il.rightMargin = dp(8)
        bar.addView(input, il)
        val sendBtn = circleBtn("send", 36, false) { send() }
        bar.addView(sendBtn)
        mic = circleBtn("mic", 40, true) { if (hasMic()) Dialogue.toggleListen() else listen() }
        val ml = LinearLayout.LayoutParams(dp(40), dp(40))
        ml.leftMargin = dp(8)
        bar.addView(mic, ml)
        sheet.addView(bar, LinearLayout.LayoutParams(MATCH, WRAP))

        root.addView(sheet, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        setContentView(root, ViewGroup.LayoutParams(MATCH, MATCH))
        if (!Fx.reduce) {
            sheet.translationY = dp(320).toFloat()
            sheet.animate().translationY(0f).setDuration(320).start()
        }
    }

    // ---------- действия ----------

    private fun hasMic(): Boolean = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun listen() {
        if (hasMic()) Dialogue.listen()
        else {
            waiting = true
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 5)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        waiting = false
        if (requestCode == 5 && hasMic()) Dialogue.listen()
    }

    /** Убирает шторку, читает текст приложения под ней и возвращается с ответом. */
    fun askScreen(question: String) {
        val acc = AbobycAccess.inst
        if (acc == null) {
            toast("Включите службу доступности ABOBYC")
            return
        }
        if (Dialogue.state == Dialogue.State.LISTEN) Dialogue.stopAll()
        finish()
        val prefs = Prefs(this)
        Thread {
            val end = System.currentTimeMillis() + 3000L
            while (acc.ownFront() && System.currentTimeMillis() < end) Thread.sleep(80)
            Thread.sleep(350)
            val text = acc.nodes(220).map { it.label.trim() }.filter { it.isNotEmpty() }.distinct()
                .joinToString("\n").replace(Regex("\\d(?:[ -]?\\d){3,}"), "••••").take(8000)
            var img: String? = null
            val visual = text.length < 80 || Regex("ответ|реш|задач|тест|пример|уравнен|картин|фото|рисун|график|схем|видишь", RegexOption.IGNORE_CASE).containsMatchIn(question)
            if (visual && prefs.shareScreen && android.os.Build.VERSION.SDK_INT >= 30) {
                val latch = java.util.concurrent.CountDownLatch(1)
                acc.screenshot { b ->
                    img = b
                    latch.countDown()
                }
                latch.await(3500L, java.util.concurrent.TimeUnit.MILLISECONDS)
            }
            screenJob = Triple(question, text, img)
            acc.startActivity(Intent(acc, AssistActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.start()
    }

    /** Снимает экран под шторкой и открывает выделение пальцем. */
    private fun cropScreen() {
        val acc = AbobycAccess.inst
        if (acc == null || android.os.Build.VERSION.SDK_INT < 30) {
            toast(if (acc == null) "Включите службу доступности ABOBYC" else "Нужен Android 11 или новее")
            return
        }
        finish()
        Thread {
            val end = System.currentTimeMillis() + 3000L
            while (acc.ownFront() && System.currentTimeMillis() < end) Thread.sleep(80)
            Thread.sleep(350)
            acc.screenshot { b ->
                if (b != null) {
                    val f = java.io.File(acc.cacheDir, "crop.jpg")
                    f.writeBytes(android.util.Base64.decode(b, android.util.Base64.DEFAULT))
                    acc.startActivity(Intent(acc, CropActivity::class.java).putExtra("path", f.path).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } else Toast.makeText(acc, L.tr("Не получилось сделать снимок"), Toast.LENGTH_SHORT).show()
            }
        }.start()
    }

    /** true, если пришли с прочитанным экраном. */
    private fun runScreenJob(): Boolean {
        val job = screenJob ?: return false
        screenJob = null
        if (job.second.isEmpty() && job.third == null) toast("Не получилось прочитать экран")
        else Dialogue.submitScreen(job.first, job.second, job.third)
        return true
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        runScreenJob()
    }

    private fun send() {
        val t = input.text.toString().trim()
        val a = attach
        if (t.isEmpty() && a == null) return
        input.setText("")
        attach = null
        if (Dialogue.state == Dialogue.State.LISTEN) Dialogue.stopAll()
        if (a != null) Dialogue.submitAttach(t, a, "auto") else Dialogue.submit(t, false)
        onState(Dialogue.state)
    }

    private fun pick() {
        if (Dialogue.state == Dialogue.State.LISTEN) Dialogue.stopAll()
        val i = Intent(Intent.ACTION_GET_CONTENT)
        i.type = "*/*"
        i.addCategory(Intent.CATEGORY_OPENABLE)
        try {
            waiting = true
            startActivityForResult(Intent.createChooser(i, "Выберите"), 6)
        } catch (e: Exception) {
            waiting = false
            toast("Не нашёл приложение для выбора файла")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        waiting = false
        val uri: Uri = data?.data ?: return
        if (requestCode != 6 || resultCode != RESULT_OK) return
        status.text = L.tr("Читаю вложение…")
        Thread {
            val res = Attach.read(applicationContext, uri)
            runOnUiThread {
                val item = res.first
                if (item != null) {
                    attach = item
                    status.text = "📎 " + item.name.take(30) + L.tr(" · напишите вопрос и отправьте")
                } else status.text = L.tr(res.second ?: "Не получилось прочитать")
            }
        }.start()
    }

    private fun openApp() {
        startActivity(Intent(this, MainActivity::class.java).putExtra("chat", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    private fun close() {
        if (Dialogue.state == Dialogue.State.LISTEN) Dialogue.stopAll()
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = close()

    private fun toast(s: String) {
        Toast.makeText(this, L.tr(s), Toast.LENGTH_SHORT).show()
    }

    private fun download(path: String) {
        Thread {
            val saved = Imgs.saveToGallery(applicationContext, path)
            runOnUiThread { toast(if (saved != null) "Сохранено в галерею" else "Не получилось сохранить") }
        }.start()
    }

    // ---------- чат ----------

    private fun thumb(path: String): Bitmap? {
        thumbs.get(path)?.let { return it }
        val o = BitmapFactory.Options()
        o.inJustDecodeBounds = true
        BitmapFactory.decodeFile(path, o)
        o.inSampleSize = 1
        while (maxOf(o.outWidth, o.outHeight) / o.inSampleSize > 900) o.inSampleSize *= 2
        o.inJustDecodeBounds = false
        val b = BitmapFactory.decodeFile(path, o) ?: return null
        thumbs.put(path, b)
        return b
    }

    private fun render() {
        msgs.removeAllViews()
        val maxW = (resources.displayMetrics.widthPixels * 0.78f).toInt()
        val list = Dialogue.messages.takeLast(6)
        if (list.isEmpty()) {
            val hello = tv(L.tr("Чем помочь?"), 16f, C.TEXT, true)
            hello.gravity = Gravity.CENTER
            hello.setPadding(0, dp(4), 0, dp(4))
            msgs.addView(hello, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        for (m in list) {
            val mine = m.role == "u"
            val col = LinearLayout(this)
            col.orientation = LinearLayout.VERTICAL
            col.gravity = if (mine) Gravity.END else Gravity.START
            for ((isImg, s) in Imgs.split(m.text)) {
                if (isImg) {
                    val pic = thumb(s) ?: continue
                    val iv = ImageView(this)
                    iv.setImageBitmap(pic)
                    iv.adjustViewBounds = true
                    iv.maxHeight = dp(220)
                    iv.maxWidth = maxW
                    col.addView(iv, LinearLayout.LayoutParams(WRAP, WRAP))
                    col.addView(pillBtn("Скачать", "download", false) { download(s) })
                } else for ((isCode, part) in if (mine) listOf(Pair(false, s)) else splitCode(s)) {
                    if (isCode) {
                        col.addView(codeBlock(part, maxW))
                        continue
                    }
                    val t = tv("", 13f, C.TEXT)
                    t.text = if (mine) part else md(part)
                    t.maxWidth = maxW
                    t.setPadding(dp(10), dp(5), dp(10), dp(5))
                    if (mine) t.background = bg(C.TILE, dp(18))
                    t.setOnLongClickListener {
                        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("ABOBYC", part))
                        toast("Скопировано")
                        true
                    }
                    col.addView(t, LinearLayout.LayoutParams(WRAP, WRAP))
                }
            }
            val lp = LinearLayout.LayoutParams(MATCH, WRAP)
            lp.topMargin = dp(6)
            msgs.addView(col, lp)
        }
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    // ---------- Dialogue.Listener ----------

    override fun onState(s: Dialogue.State) {
        status.text = L.tr(
            when (s) {
                Dialogue.State.LISTEN -> "Слушаю…"
                Dialogue.State.THINK -> "Думаю…"
                Dialogue.State.SPEAK -> "Отвечаю…"
                else -> "Нажмите на микрофон или напишите"
            }
        )
        if (s != Dialogue.State.LISTEN) {
            mic.scaleX = 1f
            mic.scaleY = 1f
        }
    }

    override fun onPartial(t: String) {
        if (t.isNotBlank()) status.text = t
    }

    override fun onLevel(db: Float) {
        if (Fx.reduce || Dialogue.state != Dialogue.State.LISTEN) return
        val k = 1f + ((db + 2f) / 12f).coerceIn(0f, 1f) * 0.18f
        mic.scaleX = k
        mic.scaleY = k
    }

    override fun onChanged() {
        confirmRow.visibility = if (Confirm.pending != null) View.VISIBLE else View.GONE
        render()
    }

    override fun onNotice(s: String) {
        status.text = L.tr(s)
    }

    // ---------- жизнь окна ----------

    override fun onResume() {
        super.onResume()
        cur = this
        IslandRules.appVisible = true
        IslandService.inst?.evaluate()
    }

    override fun onPause() {
        IslandRules.appVisible = false
        IslandService.inst?.evaluate()
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        // открылось другое приложение: шторка не должна оставаться в фоне
        if (!waiting && !isChangingConfigurations) finish()
    }

    override fun onDestroy() {
        if (cur === this) cur = null
        Dialogue.remove(this)
        super.onDestroy()
    }
}
