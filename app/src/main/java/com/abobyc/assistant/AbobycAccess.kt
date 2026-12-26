package com.abobyc.assistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.annotation.TargetApi
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.io.ByteArrayOutputStream

/** Элемент экрана для выбора и нажатия. */
class ANode(
    val info: AccessibilityNodeInfo,
    val text: String,
    val desc: String,
    val id: String,
    val cls: String,
    val b: Rect,
    val clickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val depth: Int
) {
    val label: String get() = if (text.isNotBlank()) text else desc
    val role: String
        get() = when {
            editable -> "поле"
            cls.contains("Button") -> "кнопка"
            cls.contains("Image") -> "картинка"
            cls.contains("CheckBox") || cls.contains("Switch") -> "переключатель"
            clickable -> "нажимаемое"
            else -> "текст"
        }
}

/** Служба доступности: видит экран, нажимает, вводит текст, делает снимок. Работает только по вашей команде. */
class AbobycAccess : AccessibilityService() {

    companion object {
        @Volatile
        var inst: AbobycAccess? = null

        @Volatile
        var lastEvent = 0L

        @Volatile
        var fgPkg = ""

        fun norm(s: String): String = s.lowercase().replace('ё', 'е').replace(Regex("[^a-zа-я0-9]"), "")

        /** Живой снимок экрана чужого приложения: обновляется сам при каждом изменении. */
        class Live(val pkg: String, val labels: List<String>, val at: Long)

        @Volatile
        var live: Live? = null

        fun tokens(s: String): List<String> =
            s.lowercase().replace('ё', 'е').split(Regex("[^a-zа-я0-9]+")).filter { it.isNotEmpty() && (it.length > 1 || it[0].isDigit()) }

        private fun lev(a: String, b: String): Int {
            if (a == b) return 0
            val d = IntArray(b.length + 1) { it }
            for (i in 1..a.length) {
                var prev = d[0]
                d[0] = i
                for (j in 1..b.length) {
                    val tmp = d[j]
                    d[j] = minOf(d[j] + 1, d[j - 1] + 1, prev + (if (a[i - 1] == b[j - 1]) 0 else 1))
                    prev = tmp
                }
            }
            return d[b.length]
        }

        private fun sameTok(x: String, y: String): Boolean {
            if (x == y) return true
            if (x.length >= 5 && y.length >= 5 && lev(x, y) <= 1) return true
            if (x.length >= 7 && y.length >= 7 && lev(x, y) <= 2) return true
            return false
        }

        fun sameWord(x: String, y: String): Boolean = sameTok(x, y)

        /** Какая доля слов подписи встречается в тексте. 0..1 */
        fun coverage(label: String, text: String): Float {
            val lt = tokens(label)
            if (lt.isEmpty()) return 0f
            val tt = ArrayList(tokens(text))
            var hit = 0
            for (x in lt) {
                val k = tt.indexOfFirst { sameTok(x, it) }
                if (k >= 0) {
                    hit++
                    tt.removeAt(k)
                }
            }
            return hit.toFloat() / lt.size.toFloat()
        }

        /** Доля слов запроса, найденных в подписи (с опечатками и «ошибками слуха»). 0..1 */
        fun tokenRatio(q: String, label: String): Float {
            val a = tokens(q)
            val b = ArrayList(tokens(label))
            if (a.isEmpty() || b.isEmpty()) return 0f
            var hit = 0
            for (x in a) {
                val k = b.indexOfFirst { sameTok(x, it) }
                if (k >= 0) {
                    hit++
                    b.removeAt(k)
                }
            }
            val denom = maxOf(a.size, tokens(label).size)
            return hit.toFloat() / denom.toFloat()
        }

        /** Варианты названия для поиска на экране: «50 на 50» = «50/50», без начального «с». */
        fun variants(q0: String): List<String> {
            val q = q0.trim()
            val num = q.replace(Regex("(\\d+)\\s*(?:на|из|/)\\s*(\\d+)"), "$1/$2")
            val out = LinkedHashSet<String>()
            out.add(q)
            out.add(num)
            out.add(num.replace(Regex("^(?:с|со)\\s+", RegexOption.IGNORE_CASE), ""))
            out.add(q.replace(Regex("^(?:с|со)\\s+", RegexOption.IGNORE_CASE), ""))
            return out.filter { it.isNotBlank() }
        }
    }

    private val main = Handler(Looper.getMainLooper())

    @Volatile
    private var full = false
    private val calm = Runnable { setFull(false) }

    /**
     * Слежение за всем экраном тормозит весь телефон, поэтому включаем его только
     * на время команды; через 45 секунд без обращений возвращаемся к лёгкому режиму.
     * Возвращает true, если режим только что включился.
     */
    fun boost(): Boolean {
        main.removeCallbacks(calm)
        main.postDelayed(calm, 45000L)
        if (full) return false
        setFull(true)
        return true
    }

    private fun setFull(on: Boolean) {
        try {
            val info = serviceInfo ?: return
            val content = AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            val all = android.accessibilityservice.AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
            info.eventTypes = if (on) info.eventTypes or content else info.eventTypes and content.inv()
            info.flags = if (on) info.flags or all else info.flags and all.inv()
            serviceInfo = info
            full = on
        } catch (e: Exception) {
        }
    }

    private var seen = ""
    private var seenAt = 0L

    /** То же, что foreground(), но не чаще двух раз в секунду: запрос экрана дорогой. */
    fun foregroundCached(): String {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - seenAt > 500L) {
            seen = foreground()
            seenAt = now
        }
        return seen
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Crash.install(this)
        inst = this
        setFull(false)
        // островок на экране блокировки появляется через службу доступности — перестроим его
        IslandService.inst?.reloadLayout()
        IslandService.restore(this)
    }

    private val liveThread = android.os.HandlerThread("abobyc-live").also { it.start() }
    private val liveHandler = Handler(liveThread.looper)
    private val liveRun = Runnable { snapLive() }

    private fun transient(p: String): Boolean =
        p.contains("systemui") || p.contains("inputmethod") || p == "android" || p.contains("permissioncontroller")

    private fun snapLive() {
        try {
            if (!Prefs(applicationContext).visualControl) return
            val root = rootInActiveWindow ?: return
            val p = root.packageName?.toString() ?: return
            if (p == packageName || p.contains("systemui") || p.contains("inputmethod")) return
            val list = ArrayList<ANode>()
            walk(root, 0, list, 140)
            val labels = ArrayList<String>()
            for (n in list) {
                val t = n.label.trim()
                if (t.length in 2..70 && !labels.contains(t)) labels.add(t)
                if (labels.size >= 60) break
            }
            live = Live(p, labels, System.currentTimeMillis())
        } catch (e: Throwable) {
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val e = event ?: return
        Macros.onEvent(this, e)
        lastEvent = System.currentTimeMillis()
        val et = e.eventType
        if (et == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED || et == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pk = e.packageName?.toString() ?: ""
            if (pk.isNotEmpty() && pk != packageName && !pk.contains("systemui") && !pk.contains("inputmethod")) {
                liveHandler.removeCallbacks(liveRun)
                liveHandler.postDelayed(liveRun, 1500L)
            }
        }
        if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            IslandService.inst?.poke()
            val p = e.packageName?.toString() ?: return
            if (transient(p) || p == packageName) return
            fgPkg = p
            IslandRules.onForeground(applicationContext, p)
            // через мгновение сверяем с тем, что реально на экране (диалоги и окна могли ввести в заблуждение)
            liveHandler.postDelayed({
                val real = foreground()
                if (real.isNotEmpty() && !transient(real) && real != fgPkg) {
                    fgPkg = real
                    IslandRules.onForeground(applicationContext, real)
                }
            }, 400L)
        }
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        inst = null
        IslandService.inst?.reloadLayout()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        inst = null
        super.onDestroy()
    }

    fun global(action: Int): Boolean = performGlobalAction(action)

    // ---------- чтение экрана ----------

    /** Пакет приложения на переднем плане (кроме нашего). */
    fun foreground(): String {
        val r = rootInActiveWindow
        val p = r?.packageName?.toString()
        if (p != null && p != packageName && !p.contains("inputmethod")) return p
        return ""
    }

    /** На экране сейчас само ABOBYC. */
    fun ownFront(): Boolean = rootInActiveWindow?.packageName?.toString() == packageName

    /** Последнее чужое приложение, которое было на экране. */
    fun lastForeignPkg(): String = fgPkg

    /** Если на экране ABOBYC — сворачивает его и ждёт, пока появится прошлое приложение. */
    fun leaveOwn(maxMs: Long = 3000L): Boolean {
        if (!ownFront()) return true
        if (Looper.myLooper() == Looper.getMainLooper()) return false
        val overlay = AssistActivity.cur
        val a = MainActivity.cur
        if (overlay != null) overlay.runOnUiThread { overlay.finish() }
        else if (a != null) a.runOnUiThread { a.moveTaskToBack(true) } else performGlobalAction(GLOBAL_ACTION_HOME)
        val end = System.currentTimeMillis() + maxMs
        while (System.currentTimeMillis() < end) {
            Thread.sleep(70)
            if (!ownFront() && foreground().isNotEmpty()) {
                settle(1400L, 240L)
                return true
            }
        }
        return !ownFront()
    }

    /** Все видимые элементы текущего окна. Пусто, если открыто само ABOBYC. */
    fun nodes(max: Int = 260): List<ANode> {
        val out = ArrayList<ANode>()
        // только что включили подробный режим: даём системе мгновение
        if (boost() && Looper.myLooper() != Looper.getMainLooper()) Thread.sleep(180)
        val root = rootInActiveWindow ?: return out
        if (root.packageName?.toString() == packageName) return out
        walk(root, 0, out, max)
        return out
    }

    private fun walk(n: AccessibilityNodeInfo, depth: Int, out: MutableList<ANode>, max: Int) {
        if (depth > 45 || out.size >= max) return
        if (!n.isVisibleToUser) return
        val r = Rect()
        n.getBoundsInScreen(r)
        val pass = n.isPassword
        val t = if (pass) "" else (n.text?.toString() ?: "")
        val d = n.contentDescription?.toString() ?: ""
        val hint = if (Build.VERSION.SDK_INT >= 26) (n.hintText?.toString() ?: "") else ""
        val label = if (t.isBlank() && n.isEditable) hint else t
        val interesting = label.isNotBlank() || d.isNotBlank() || n.isClickable || n.isEditable || n.isScrollable
        if (interesting && r.width() > 0 && r.height() > 0) {
            out.add(
                ANode(
                    n, label, d, n.viewIdResourceName ?: "", n.className?.toString() ?: "", r,
                    n.isClickable, n.isEditable, n.isScrollable, depth
                )
            )
        }
        for (i in 0 until n.childCount) {
            val c = n.getChild(i) ?: continue
            walk(c, depth + 1, out, max)
        }
    }

    /** Весь видимый текст экрана. */
    fun screenText(maxChars: Int = 4500): String {
        val sb = StringBuilder()
        for (n in nodes()) {
            val s = n.label
            if (s.isBlank()) continue
            if (sb.length + s.length > maxChars) break
            sb.append(s.trim()).append('\n')
        }
        return sb.toString().trim()
    }

    /** Нумерованный список элементов для ИИ-агента. */
    fun outline(max: Int = 70): Pair<String, List<ANode>> {
        val all = nodes().filter { it.label.isNotBlank() || it.editable || (it.clickable && it.desc.isNotBlank()) }
        val list = all.take(max)
        val sb = StringBuilder()
        for ((i, n) in list.withIndex()) {
            sb.append(i).append(". [").append(n.role).append("] ").append(n.label.replace("\n", " ").take(70))
            if (n.scrollable) sb.append(" (прокручивается)")
            sb.append('\n')
        }
        return Pair(sb.toString(), list)
    }

    // ---------- действия ----------

    private fun clickableAncestor(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var cur: AccessibilityNodeInfo? = n
        var depth = 0
        while (cur != null && depth < 9) {
            if (cur.isClickable && cur.isEnabled) return cur
            cur = cur.parent
            depth++
        }
        return null
    }

    fun clickNode(n: ANode): Boolean {
        ripple(n.b.centerX().toFloat(), n.b.centerY().toFloat())
        val a = clickableAncestor(n.info)
        if (a != null && a.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        tap(n.b.centerX().toFloat(), n.b.centerY().toFloat())
        return true
    }

    /** Находит элемент по подписи: точное совпадение, потом вхождение, потом похожее. */
    fun find(q: String, skipEditable: Boolean = true, list: List<ANode> = nodes()): ANode? {
        val nq = norm(q)
        if (nq.isEmpty()) return null
        var best: ANode? = null
        var bestScore = 0
        for (n in list) {
            if (skipEditable && n.editable) continue
            for (s in listOf(n.text, n.desc)) {
                if (s.isBlank()) continue
                val ns = norm(s)
                var sc = 0
                if (ns == nq) sc = 100
                else if (ns.contains(nq)) sc = 80 - minOf(30, (ns.length - nq.length) / 2)
                else if (nq.length >= 4 && nq.contains(ns) && ns.length >= 4) sc = 60
                else if (nq.length >= 4) sc = Fuzzy.scoreStem(q, s) - 25
                if (sc < 55 && nq.length >= 6) {
                    val tr = tokenRatio(q, s)
                    if (tr >= 0.6f) sc = maxOf(sc, (tr * 90f).toInt())
                }
                if (n.clickable) sc += 3
                if (sc > bestScore) {
                    bestScore = sc
                    best = n
                }
            }
        }
        return if (bestScore >= 55) best else null
    }

    fun clickText(text: String): Boolean {
        val n = find(text) ?: return false
        return clickNode(n)
    }

    /** n-й элемент списка (чат, результат поиска) сверху вниз. */
    fun clickNth(n: Int): Boolean {
        val all = nodes()
        val top = all.filter { it.b.top > resources.displayMetrics.heightPixels * 0.12f }
        // Строки списка: нажимаемые элементы шириной почти во весь экран
        val w = resources.displayMetrics.widthPixels
        var rows = top.filter { it.clickable && it.b.width() > w * 0.6f && it.b.height() > 80 }
        if (rows.size < n) rows = top.filter { it.clickable && it.b.width() > w * 0.35f && !it.editable && it.b.height() > 80 }
        rows = rows.sortedBy { it.b.top }
        // убираем вложенные дубли
        val uniq = ArrayList<ANode>()
        for (r in rows) if (uniq.none { Math.abs(it.b.top - r.b.top) < 30 }) uniq.add(r)
        if (n < 1 || uniq.size < n) return false
        return clickNode(uniq[n - 1])
    }

    fun firstEditable(list: List<ANode> = nodes()): ANode? = list.firstOrNull { it.editable }

    fun setText(n: AccessibilityNodeInfo, text: String): Boolean {
        n.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        n.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        val b = Bundle()
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        if (n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)) return true
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("ABOBYC", text))
            return n.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        } catch (e: Exception) {
            return false
        }
    }

    /** Вводит текст в поле: сначала в то, что в фокусе, иначе в первое видимое. */
    fun typeInOtherApp(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        if (root.packageName?.toString() == packageName) return false
        val f = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (f != null && f.isEditable && !f.isPassword) return setText(f, text)
        val e = firstEditable() ?: return false
        return setText(e.info, text)
    }

    fun typeText(text: String): Boolean = typeInOtherApp(text)

    /** Набор PIN по кнопкам на экране, когда обычного поля ввода нет. */
    fun tapDigits(digits: String): Boolean {
        if (digits.length !in 4..16 || !digits.all { it in '0'..'9' } || ownFront()) return false
        val list = nodes()
        val keys = digits.toSet().associateWith { d ->
            // подпись кнопки бывает «2» или «2, ABC»
            val label = Regex("^$d(?:[, ]+[A-Za-zА-Яа-я+ ]*)?$")
            list.firstOrNull { label.matches(it.label.trim()) }
        }
        if (keys.values.any { it == null }) return false
        for (d in digits) {
            clickNode(keys[d] ?: return false)
            Thread.sleep(180)
        }
        return true
    }

    /** Нажимает «Отправить» в мессенджере. */
    fun pressSend(): Boolean {
        val list = nodes()
        val names = setOf("отправить", "send", "отправитьсообщение", "sendmessage", "отправка")
        var cand: ANode? = null
        for (n in list) {
            val a = norm(n.desc)
            val b = norm(n.text)
            val idl = n.id.lowercase()
            if (!n.editable && (names.contains(a) || names.contains(b) || (idl.contains("send") && !idl.contains("sender") && n.clickable))) {
                cand = n
                break
            }
        }
        if (cand != null) return clickNode(cand)
        if (Build.VERSION.SDK_INT >= 30) {
            val e = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            if (e != null && e.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)) return true
        }
        return false
    }

    fun scroll(down: Boolean) {
        val sc = nodes().firstOrNull { it.scrollable }
        if (sc != null) {
            val act = if (down) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            if (sc.info.performAction(act)) return
        }
        val w = resources.displayMetrics.widthPixels.toFloat()
        val h = resources.displayMetrics.heightPixels.toFloat()
        if (down) swipe(w / 2f, h * 0.72f, w / 2f, h * 0.28f) else swipe(w / 2f, h * 0.28f, w / 2f, h * 0.72f)
    }

    private fun swipe(x1: Float, y1: Float, x2: Float, y2: Float) {
        val p = Path()
        p.moveTo(x1, y1)
        p.lineTo(x2, y2)
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0L, 350L)).build()
        dispatchGesture(g, null, null)
    }

    /** Долгое нажатие (выделить сообщение, открыть меню элемента). */
    fun longClickNode(n: ANode): Boolean {
        ripple(n.b.centerX().toFloat(), n.b.centerY().toFloat())
        val a = clickableAncestor(n.info)
        if (a != null && a.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) return true
        val p = Path()
        p.moveTo(n.b.centerX().toFloat(), n.b.centerY().toFloat())
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0L, 750L)).build()
        dispatchGesture(g, null, null)
        return true
    }

    fun tap(x: Float, y: Float) {
        ripple(x, y)
        val p = Path()
        p.moveTo(x, y)
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0L, 60L)).build()
        dispatchGesture(g, null, null)
    }

    // ---------- ожидание ----------

    /** Ждёт, пока экран перестанет меняться. Вызывать не из главного потока. */
    fun settle(maxMs: Long, quietMs: Long = 220L) {
        if (Looper.myLooper() == Looper.getMainLooper()) return
        val end = System.currentTimeMillis() + maxMs
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() < end) {
            Thread.sleep(80)
            val now = System.currentTimeMillis()
            if (now - lastEvent >= quietMs && now - start >= 250L) break
        }
    }

    /** Ждёт, пока на переднем плане окажется нужное приложение. */
    fun waitForeground(pkg: String, maxMs: Long): Boolean {
        if (Looper.myLooper() == Looper.getMainLooper()) return foreground() == pkg
        val end = System.currentTimeMillis() + maxMs
        while (System.currentTimeMillis() < end) {
            if (foreground() == pkg) return true
            Thread.sleep(120)
        }
        return foreground() == pkg
    }

    // ---------- снимок экрана ----------

    /** Снимок экрана в JPEG/Base64 (Android 11+). Колбэк в главном потоке; null — не удалось. */
    @TargetApi(30)
    fun screenshot(cb: (String?) -> Unit) = shot(true, cb)

    /** onlyWindow: снимается только окно приложения, поэтому островок в кадр не попадает (Android 14+). */
    @TargetApi(30)
    private fun shot(onlyWindow: Boolean, cb: (String?) -> Unit) {
        if (Build.VERSION.SDK_INT < 30) {
            cb(null)
            return
        }
        try {
            val win = if (onlyWindow && Build.VERSION.SDK_INT >= 34) rootInActiveWindow?.windowId else null
            val result = object : TakeScreenshotCallback {
                override fun onSuccess(result: ScreenshotResult) {
                    var out: String? = null
                    try {
                        val hb = result.hardwareBuffer
                        val hw = Bitmap.wrapHardwareBuffer(hb, result.colorSpace)
                        val soft = hw?.copy(Bitmap.Config.ARGB_8888, false)
                        hb.close()
                        if (soft != null) {
                            val k = 1600f / maxOf(soft.width, soft.height)
                            val scaled = if (k < 1f) Bitmap.createScaledBitmap(soft, (soft.width * k).toInt(), (soft.height * k).toInt(), true) else soft
                            val bm = scaled.copy(Bitmap.Config.ARGB_8888, true)
                            if (win == null) {
                                // на старых Android закрашиваем строку состояния, где сидит островок
                                val id = resources.getIdentifier("status_bar_height", "dimen", "android")
                                val top = if (id > 0) resources.getDimensionPixelSize(id) * minOf(1f, k) else 0f
                                android.graphics.Canvas(bm).drawRect(0f, 0f, bm.width.toFloat(), top, android.graphics.Paint())
                            }
                            val bos = ByteArrayOutputStream()
                            bm.compress(Bitmap.CompressFormat.JPEG, 85, bos)
                            out = Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
                        }
                    } catch (e: Throwable) {
                        Log.add("снимок: " + (e.message ?: ""))
                    }
                    cb(out)
                }

                override fun onFailure(errorCode: Int) {
                    Log.add("снимок: ошибка $errorCode")
                    if (win != null) main.postDelayed({ shot(false, cb) }, 400L) else cb(null)
                }
            }
            if (win != null && Build.VERSION.SDK_INT >= 34) takeScreenshotOfWindow(win, mainExecutor, result)
            else takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, result)
        } catch (e: Throwable) {
            cb(null)
        }
    }

    // ---------- «показывать, как открываются приложения» ----------

    fun ripple(x: Float, y: Float) {
        if (!Prefs(this).showOpening) return
        main.post {
            try {
                val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
                val size = (resources.displayMetrics.density * 64).toInt()
                val v = View(this)
                v.background = bg(C.alpha(C.ACC1, 0x55), size / 2, (resources.displayMetrics.density * 2).toInt(), C.ACC1)
                val lp = WindowManager.LayoutParams(
                    size, size, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
                )
                lp.gravity = Gravity.TOP or Gravity.START
                lp.x = (x - size / 2f).toInt()
                lp.y = (y - size / 2f).toInt()
                v.scaleX = 0.4f
                v.scaleY = 0.4f
                wm.addView(v, lp)
                v.animate().scaleX(1.1f).scaleY(1.1f).alpha(0f).setDuration(520).withEndAction {
                    try {
                        wm.removeView(v)
                    } catch (e: Exception) {
                    }
                }.start()
            } catch (e: Exception) {
            }
        }
    }
}
