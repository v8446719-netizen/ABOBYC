package com.abobyc.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs

/** Решает, где островок виден: режим, ландшафт, игры и видео, правила по приложениям. */
object IslandRules {
    @Volatile
    var fg: String = ""

    /** Открыто окно самого ABOBYC. */
    @Volatile
    var appVisible = false

    private val catCache = HashMap<String, Int>()

    fun onForeground(ctx: Context, pkg: String) {
        if (pkg.isEmpty() || pkg == fg) return
        fg = pkg
        IslandService.inst?.evaluate()
    }

    /** 0 обычное, 1 игра, 2 видео. */
    fun kindOf(ctx: Context, pkg: String): Int {
        val c = catCache[pkg]
        if (c != null) return c
        var k = 0
        try {
            val ai = ctx.packageManager.getApplicationInfo(pkg, 0)
            if (Build.VERSION.SDK_INT >= 26) {
                if (ai.category == ApplicationInfo.CATEGORY_GAME) k = 1
                else if (ai.category == ApplicationInfo.CATEGORY_VIDEO) k = 2
            }
            @Suppress("DEPRECATION")
            if (k == 0 && (ai.flags and ApplicationInfo.FLAG_IS_GAME) != 0) k = 1
        } catch (e: Exception) {
        }
        catCache[pkg] = k
        return k
    }

    fun visible(ctx: Context, prefs: Prefs, active: Boolean): Boolean {
        if (prefs.islandMode == 2) return false
        if (appVisible) return false
        val land = ctx.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val real = AbobycAccess.inst?.foreground() ?: ""
        val cur = if (real.isNotEmpty()) real else fg
        val rule = prefs.appRules()[cur] ?: 0
        if (rule == 2) return false
        if (rule == 1) return true
        if (land && prefs.hideLandscape) return false
        val k = if (cur.isEmpty()) 0 else kindOf(ctx, cur)
        if (k == 1 && prefs.autoHideGames) return false
        if (k == 2 && prefs.autoHideVideo) return false
        if (prefs.islandMode == 1) return active
        return true
    }
}

/** Островок поверх приложений. Нажали — говорите. Перетащите — переместится. Долгое нажатие — открыть ABOBYC. */
class IslandService : Service(), Dialogue.Listener {

    companion object {
        @Volatile
        var running = false

        @Volatile
        var inst: IslandService? = null
    }

    private var wm: WindowManager? = null
    private var lp: WindowManager.LayoutParams? = null
    private var root: LinearLayout? = null
    private var pill: LinearLayout? = null
    private var label: TextView? = null
    private var wave: WaveView? = null
    private var card: TextView? = null
    private var added = false
    private val h = Handler(Looper.getMainLooper())
    private lateinit var prefs: Prefs

    private var downX = 0f
    private var downY = 0f
    private var startX = 0
    private var startY = 0
    private var moved = false
    private var longFired = false
    private val longRun = Runnable {
        if (!moved) {
            longFired = true
            val i = Intent(this, MainActivity::class.java)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(i)
        }
    }
    private val hideCard = Runnable { card?.visibility = View.GONE }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        C.applyTheme(prefs.theme)
        Dialogue.init(this)
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("abobyc_island", "Островок", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "abobyc_island")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("ABOBYC работает")
            .setContentText("Островок включён")
            .setContentIntent(open)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 30) startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            else startForeground(7, n)
        } catch (e: Exception) {
            Toast.makeText(this, "Не удалось запустить островок: " + (e.message ?: ""), Toast.LENGTH_LONG).show()
            stopSelf()
            return
        }
        if (!android.provider.Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Разрешите «Поверх других приложений»", Toast.LENGTH_LONG).show()
            stopSelf()
            return
        }
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        running = true
        inst = this
        build()
        Dialogue.add(this)
        Dialogue.setWake(prefs.wake)
        evaluate()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        evaluate()
    }

    override fun onDestroy() {
        running = false
        inst = null
        Dialogue.remove(this)
        Dialogue.setWake(false)
        h.removeCallbacksAndMessages(null)
        removeView()
        super.onDestroy()
    }

    private var addedWm: WindowManager? = null

    /** Прячет островок на время снимка экрана, чтобы ИИ не принял его за часть экрана. */
    fun hideForShot(hide: Boolean) {
        h.post { root?.alpha = if (hide) 0f else 1f }
    }

    private fun removeView() {
        val r = root
        if (r != null && added) {
            try {
                (addedWm ?: wm)?.removeView(r)
            } catch (e: Exception) {
            }
        }
        added = false
        wave?.stop()
    }

    /** Пересобрать после смены настроек оформления. */
    fun reloadLayout() {
        prefs = Prefs(this)
        C.applyTheme(prefs.theme)
        removeView()
        build()
        Dialogue.setWake(prefs.wake)
        evaluate()
    }

    fun resetPosition() {
        prefs.islandX = 0
        prefs.islandY = -1
        reloadLayout()
    }

    /** Показать или спрятать по правилам. */
    fun evaluate() {
        h.post {
            val r = root ?: return@post
            val active = Dialogue.state != Dialogue.State.IDLE || card?.visibility == View.VISIBLE
            val show = IslandRules.visible(this, prefs, active)
            r.visibility = if (show) View.VISIBLE else View.GONE
        }
    }

    private fun build() {
        val sc = prefs.islandScale.coerceIn(0.6f, 1.8f)
        fun d(v: Float): Int = (v * sc * resources.displayMetrics.density).toInt()
        val r = LinearLayout(this)
        r.orientation = LinearLayout.VERTICAL
        r.gravity = Gravity.CENTER_HORIZONTAL

        val p = LinearLayout(this)
        p.orientation = LinearLayout.HORIZONTAL
        p.gravity = Gravity.CENTER_VERTICAL
        p.setPadding(d(14f), d(8f), d(16f), d(8f))
        val h0 = d(40f)
        val radius = (h0 / 2f * prefs.islandRadius.coerceIn(0, 100) / 100f).toInt()
        val a = (prefs.islandAlpha.coerceIn(30, 100) * 255 / 100)
        var fill: Int
        var stroke = 0
        var text = 0xFFFFFFFF.toInt()
        when (prefs.islandStyle) {
            1 -> {
                fill = C.alpha(0xFF1A1A1E.toInt(), minOf(a, 190))
                stroke = C.alpha(0xFFFFFFFF.toInt(), 60)
            }
            2 -> {
                fill = C.alpha(C.ACC1, a)
                text = C.ON_ACC
            }
            3 -> {
                fill = C.alpha(0xFF000000.toInt(), minOf(a, 120))
                stroke = C.ACC1
            }
            else -> {
                fill = C.alpha(0xFF000000.toInt(), a)
                stroke = C.alpha(C.LINE, 255)
            }
        }
        p.background = bg(fill, radius, maxOf(1, d(1f)), stroke)
        if (prefs.islandGlow && Build.VERSION.SDK_INT >= 21) p.elevation = d(6f).toFloat()

        val w = WaveView(this)
        w.style = prefs.islandIndicator.coerceIn(0, 2)
        w.color = if (prefs.islandStyle == 2) C.ON_ACC else C.ACC1
        p.addView(w, LinearLayout.LayoutParams(d(30f), d(22f)))
        val t = TextView(this)
        t.setTextColor(text)
        t.textSize = 13f * sc
        t.maxLines = 1
        t.ellipsize = android.text.TextUtils.TruncateAt.END
        t.maxWidth = (resources.displayMetrics.widthPixels * 0.62f).toInt()
        val lpT = LinearLayout.LayoutParams(WRAP, WRAP)
        lpT.leftMargin = d(8f)
        p.addView(t, lpT)
        r.addView(p, LinearLayout.LayoutParams(WRAP, WRAP))

        val c = TextView(this)
        c.setTextColor(0xFFFFFFFF.toInt())
        c.textSize = 14f
        c.setPadding(d(14f), d(10f), d(14f), d(10f))
        c.background = bg(C.alpha(0xFF0C0C0E.toInt(), 240), d(18f), 1, C.alpha(0xFFFFFFFF.toInt(), 40))
        c.maxLines = 12
        c.maxWidth = (resources.displayMetrics.widthPixels * 0.86f).toInt()
        c.visibility = View.GONE
        c.setOnClickListener {
            h.removeCallbacks(hideCard)
            c.visibility = View.GONE
            evaluate()
        }
        val lpC = LinearLayout.LayoutParams(WRAP, WRAP)
        lpC.topMargin = d(8f)
        r.addView(c, lpC)

        // поверх экрана блокировки окно можно показать только через службу доступности
        val a11y = AbobycAccess.inst
        val useA11y = prefs.islandLock && a11y != null
        val wmx: WindowManager? = if (useA11y) (a11y?.getSystemService(Context.WINDOW_SERVICE) as? WindowManager) else wm
        val wtype = if (useA11y) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        val params = WindowManager.LayoutParams(
            WRAP, WRAP, wtype,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        params.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        params.x = prefs.islandX
        params.y = if (prefs.islandY < 0) (resources.displayMetrics.density * 30).toInt() else prefs.islandY
        p.setOnTouchListener { _, e -> touch(e, params) }

        root = r
        pill = p
        label = t
        wave = w
        card = c
        lp = params
        try {
            wmx?.addView(r, params)
            added = true
            addedWm = wmx
        } catch (e: Exception) {
            Toast.makeText(this, "Островок: " + (e.message ?: ""), Toast.LENGTH_LONG).show()
        }
        w.start()
        refreshLabel()
    }

    private fun refreshLabel() {
        val t = label ?: return
        val idle = if (prefs.wake) "ABOBYC · скажите «" + (prefs.wakeWords.split(",").firstOrNull()?.trim() ?: "абобус") + "»" else "ABOBYC"
        when (Dialogue.state) {
            Dialogue.State.LISTEN -> t.text = "Слушаю…"
            Dialogue.State.THINK -> t.text = "Думаю…"
            Dialogue.State.SPEAK -> t.text = "Отвечаю…"
            else -> t.text = idle
        }
        t.visibility = if (prefs.islandCompact && Dialogue.state == Dialogue.State.IDLE) View.GONE else View.VISIBLE
    }

    private fun touch(e: MotionEvent, params: WindowManager.LayoutParams): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX
                downY = e.rawY
                startX = params.x
                startY = params.y
                moved = false
                longFired = false
                h.postDelayed(longRun, 700L)
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.rawX - downX
                val dy = e.rawY - downY
                if (!prefs.islandLock && (abs(dx) > 14f || abs(dy) > 14f)) {
                    moved = true
                    h.removeCallbacks(longRun)
                    params.x = startX + dx.toInt()
                    params.y = maxOf(0, startY + dy.toInt())
                    try {
                        wm?.updateViewLayout(root, params)
                    } catch (ex: Exception) {
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                h.removeCallbacks(longRun)
                if (moved) {
                    prefs.islandX = params.x
                    prefs.islandY = params.y
                } else if (!longFired && e.actionMasked == MotionEvent.ACTION_UP) {
                    card?.visibility = View.GONE
                    Dialogue.toggleListen()
                }
            }
        }
        return true
    }

    // ---------- Dialogue.Listener ----------

    override fun onState(s: Dialogue.State) {
        refreshLabel()
        wave?.level(if (s == Dialogue.State.LISTEN) -2f else if (s == Dialogue.State.IDLE) -30f else -12f)
        evaluate()
    }

    override fun onPartial(t: String) {
        if (Dialogue.state == Dialogue.State.LISTEN && t.isNotBlank()) label?.text = t
    }

    override fun onLevel(db: Float) {
        wave?.level(db)
    }

    override fun onAnswer(user: String, answer: String) {
        if (IslandRules.appVisible) return
        val c = card ?: return
        val clean = answer.lines().joinToString("\n") { it.removePrefix("✓").trim() }.trim()
        if (clean.isEmpty()) return
        c.text = clean
        c.visibility = View.VISIBLE
        evaluate()
        h.removeCallbacks(hideCard)
        h.postDelayed(hideCard, (4000 + clean.length * 45L).coerceAtMost(20000L))
    }

    override fun onNotice(s: String) {
        if (IslandRules.appVisible) return
        if (Dialogue.state == Dialogue.State.IDLE) Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    }
}
