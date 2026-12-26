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

    /** 0 приложения, 1 рабочий стол, 2 экран блокировки. */
    @Volatile
    var zone = 0

    private var home: String? = null

    fun zoneNow(ctx: Context): Int {
        val kg = ctx.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
        if (kg.isKeyguardLocked) return 2
        if (home == null) {
            val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            home = ctx.packageManager.resolveActivity(i, 0)?.activityInfo?.packageName
        }
        return if (fg == home) 1 else 0
    }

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
        if (zone == 2) return prefs.islandOnLock && (prefs.islandMode != 1 || active)
        if (appVisible) return false
        val land = ctx.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        var real = AbobycAccess.inst?.foregroundCached() ?: ""
        // шторка и системные окна не считаются сменой приложения
        if (real.contains("systemui") || real == "android" || real.contains("permissioncontroller")) real = ""
        if (real.isNotEmpty()) fg = real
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

        /** Поднимает островок, если он был включён (после перезагрузки или обновления). */
        fun restore(ctx: Context) {
            val prefs = Prefs(ctx)
            if (!prefs.islandOn || (running && inst?.micType == true)) return
            if (!android.provider.Settings.canDrawOverlays(ctx)) return
            if (ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
            try {
                ctx.startForegroundService(Intent(ctx, IslandService::class.java))
            } catch (e: Exception) {
                Log.add("островок: не поднялся " + (e.message ?: ""))
            }
        }
    }

    private var micType = false
    private var note: Notification? = null

    /** После перезагрузки Android не даёт службе микрофон — стартуем без него и добираем позже. */
    private fun foreground(n: Notification) {
        if (Build.VERSION.SDK_INT < 30) {
            startForeground(7, n)
            micType = true
            return
        }
        try {
            startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            micType = true
        } catch (e: Exception) {
            if (Build.VERSION.SDK_INT < 34) throw e
            startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            micType = false
        }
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
    private var swiped = false
    private val longRun = Runnable {
        if (!moved) {
            longFired = true
            showMenu()
        }
    }

    private var menu: View? = null
    private val closeMenu = Runnable { hideMenu() }

    private fun hideMenu() {
        h.removeCallbacks(closeMenu)
        val m = menu ?: return
        root?.removeView(m)
        menu = null
    }

    /** Меню по долгому нажатию прямо под островком. */
    private fun showMenu() {
        val r = root ?: return
        if (menu != null) {
            hideMenu()
            return
        }
        r.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(6), dp(6), dp(6), dp(6))
        box.background = bg(C.CARD, dp(22), 1, C.LINE)
        fun item(title: String, action: () -> Unit) {
            val t = tv(title, 15f, C.TEXT, true)
            t.setPadding(dp(18), dp(12), dp(18), dp(12))
            t.setOnClickListener {
                hideMenu()
                action()
            }
            t.press()
            box.addView(t)
        }
        if (cam == null) {
            item("Поставить по середине") {
                val params = lp ?: return@item
                params.x = 0
                prefs.islandX = 0
                try {
                    (addedWm ?: wm)?.updateViewLayout(root, params)
                } catch (e: Exception) {
                }
            }
        } else {
            item("Открепить от камеры") {
                prefs.islandCamera = false
                reloadLayout()
            }
        }
        item("Открыть ABOBYC") {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        item("Закрыть меню") {}
        val l = LinearLayout.LayoutParams(WRAP, WRAP)
        l.topMargin = dp(6)
        r.addView(box, 1, l)
        menu = box
        h.postDelayed(closeMenu, 6000L)
    }

    private val hideCard = Runnable {
        card?.visibility = View.GONE
        evaluate()
    }

    /** Регулярная перепроверка: события системы о смене окна приходят не всегда. */
    private val tick: Runnable = object : Runnable {
        override fun run() {
            evaluate()
            // при выключенном экране проверяем реже, чтобы беречь батарею
            val on = (getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isInteractive
            h.postDelayed(this, if (on) 2500L else 8000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = note
        if (!micType && n != null) {
            try {
                foreground(n)
            } catch (e: Exception) {
            }
        }
        return START_STICKY
    }

    private val screenWatch = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            poke()
            h.postDelayed({ evaluate() }, 700L)
        }
    }
    private var watching = false

    private var battery: BatteryView? = null
    private var charging = false
    private var batteryPercent = 0

    /** Заряд показываем прямо в своём островке, пока телефон на зарядке. */
    private val powerWatch = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            readBattery(intent ?: return)
        }
    }

    private fun readBattery(i: Intent) {
        val level = i.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100)
        val was = charging
        charging = i.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) != 0
        if (level >= 0 && scale > 0) batteryPercent = level * 100 / scale
        battery?.percent = batteryPercent
        // размер островка меняется только при подключении и отключении
        if (was != charging) refreshLabel()
    }

    override fun onCreate() {
        super.onCreate()
        Crash.install(this)
        prefs = Prefs(this)
        C.applyTheme(prefs.theme)
        Dialogue.init(this)
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("abobyc_island", "Островок", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "abobyc_island")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(L.tr("ABOBYC работает"))
            .setContentText(L.tr("Островок включён"))
            .setContentIntent(open)
            .build()
        try {
            note = n
            foreground(n)
        } catch (e: Exception) {
            Toast.makeText(this, L.tr("Не удалось запустить островок: " + (e.message ?: "")), Toast.LENGTH_LONG).show()
            stopSelf()
            return
        }
        if (!android.provider.Settings.canDrawOverlays(this)) {
            Toast.makeText(this, L.tr("Разрешите «Поверх других приложений»"), Toast.LENGTH_LONG).show()
            stopSelf()
            return
        }
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        running = true
        inst = this
        prefs.islandOn = true
        build()
        val screenEvents = android.content.IntentFilter(Intent.ACTION_SCREEN_ON)
        screenEvents.addAction(Intent.ACTION_SCREEN_OFF)
        screenEvents.addAction(Intent.ACTION_USER_PRESENT)
        // это системные события, чужие приложения их отправить не могут
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenWatch, screenEvents, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(screenWatch, screenEvents)
        watching = true
        val power = android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val now = if (Build.VERSION.SDK_INT >= 33) registerReceiver(powerWatch, power, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(powerWatch, power)
        if (now != null) readBattery(now)
        Dialogue.add(this)
        Dialogue.setWake(prefs.wake)
        h.post(tick)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (prefs.islandCamera) reloadLayout() else evaluate()
    }

    override fun onDestroy() {
        running = false
        inst = null
        if (watching) {
            unregisterReceiver(screenWatch)
            unregisterReceiver(powerWatch)
        }
        watching = false
        Dialogue.remove(this)
        Dialogue.setWake(false)
        h.removeCallbacksAndMessages(null)
        removeView()
        super.onDestroy()
    }

    private var addedWm: WindowManager? = null

    private fun removeView() {
        hideMenu()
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
        prefs.resetIslandPos()
        reloadLayout()
    }

    private val recheck = Runnable { evaluate() }

    /** Окно сменилось: проверить сразу и ещё раз, когда анимация перехода закончится. */
    fun poke() {
        evaluate()
        h.removeCallbacks(recheck)
        h.postDelayed(recheck, 120L)
        h.postDelayed(recheck, 320L)
    }

    /** Вырез камеры, если островок встроен вокруг неё. */
    private var cam: android.graphics.Rect? = null

    private var waveBox: View? = null
    private var textBox: View? = null
    private var docksize: LinearLayout.LayoutParams? = null

    /** -1 камера в левом углу, 1 в правом, 0 по центру. */
    private var camSide = 0

    private fun px(v: Float): Int = (v * resources.displayMetrics.density).toInt()

    private fun statusHeight(): Int {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else px(28f)
    }

    /** Где объектив по данным системы. */
    private fun detectCamera(): android.graphics.Rect? = try {
        val cut = when {
            Build.VERSION.SDK_INT >= 30 ->
                (getSystemService(Context.WINDOW_SERVICE) as WindowManager).maximumWindowMetrics.windowInsets.displayCutout
            Build.VERSION.SDK_INT >= 29 ->
                (getSystemService(Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager).getDisplay(0).cutout
            else -> null
        }
        val found = cut?.boundingRects?.firstOrNull { it.top < px(60f) }
        if (found == null) null else {
            val box = android.graphics.Rect(found)
            if (Build.VERSION.SDK_INT >= 31) {
                // точный контур выреза обычно намного меньше прямоугольника
                val path = cut?.cutoutPath
                if (path != null) {
                    val f = android.graphics.RectF()
                    path.computeBounds(f, true)
                    val exact = android.graphics.Rect()
                    f.roundOut(exact)
                    if (!exact.isEmpty && android.graphics.Rect.intersects(exact, box) &&
                        exact.width() <= box.width() + 2 && exact.height() <= box.height() + 2
                    ) box.set(exact)
                }
            }
            // многие телефоны отдают вырез от самого верха экрана: объектив внизу этой полосы
            if (box.height() > box.width() * 1.15f) box.top = box.bottom - box.width()
            box
        }
    } catch (e: Exception) {
        null
    }

    /** Камера: найденная сама или указанная вручную, плюс подстройка пользователя. */
    private fun cameraRect(): android.graphics.Rect? {
        val screen = resources.displayMetrics.widthPixels
        val pick = prefs.islandCamPos
        val rect = if (pick == 0) detectCamera() else {
            val half = px(11f)
            val cx = when (pick) {
                1 -> px(28f)
                3 -> screen - px(28f)
                else -> screen / 2
            }
            val cy = statusHeight() / 2
            android.graphics.Rect(cx - half, cy - half, cx + half, cy + half)
        }
        rect?.offset(px(prefs.islandCamDx.toFloat()), px(prefs.islandCamDy.toFloat()))
        return rect
    }

    private fun camHeight(hole: android.graphics.Rect): Int =
        maxOf(px(26f * prefs.islandScale.coerceIn(0.6f, 1.8f)), hole.height() + px(6f))

    private fun position(params: WindowManager.LayoutParams) {
        if (builtDocked) {
            params.gravity = Gravity.TOP or (if (prefs.islandDock == 1) Gravity.LEFT else Gravity.RIGHT)
            params.x = 0
            params.y = if (prefs.islandY < 0) resources.displayMetrics.heightPixels / 3 else prefs.islandY
            return
        }
        val hole = cam
        if (hole == null) {
            params.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            params.x = prefs.islandX
            params.y = if (prefs.islandY < 0) px(30f) else prefs.islandY
            return
        }
        val screen = resources.displayMetrics.widthPixels
        // в углу островок растёт от камеры внутрь экрана
        when (camSide) {
            -1 -> {
                params.gravity = Gravity.TOP or Gravity.LEFT
                params.x = maxOf(0, hole.left - px(4f))
            }
            1 -> {
                params.gravity = Gravity.TOP or Gravity.RIGHT
                params.x = maxOf(0, screen - hole.right - px(4f))
            }
            else -> {
                params.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                params.x = hole.centerX() - screen / 2
            }
        }
        params.y = maxOf(0, hole.centerY() - maxOf((camHeight(hole) * prefs.islandH / 100f).toInt(), hole.height() + px(6f)) / 2)
    }

    /** Ставит островок на место, выбранное для текущего экрана. */
    private fun place() {
        var real = AbobycAccess.inst?.foregroundCached() ?: ""
        if (real.contains("systemui") || real == "android" || real.contains("permissioncontroller")) real = ""
        if (real.isNotEmpty()) IslandRules.fg = real
        val z = IslandRules.zoneNow(this)
        val params = lp ?: return
        val r = root ?: return
        if (z == IslandRules.zone || !added) return
        IslandRules.zone = z
        if (docked() != builtDocked) {
            reloadLayout()
            return
        }
        position(params)
        try {
            (addedWm ?: wm)?.updateViewLayout(r, params)
        } catch (e: Exception) {
        }
    }

    /** Показать или спрятать по правилам. */
    fun evaluate() {
        h.post {
            place()
            val r = root ?: return@post
            val active = Dialogue.state != Dialogue.State.IDLE || card?.visibility == View.VISIBLE
            val show = IslandRules.visible(this, prefs, active)
            val v = if (show) View.VISIBLE else View.GONE
            if (r.visibility != v) r.visibility = v
        }
    }

    /** Боковая полоска сейчас нужна? */
    private fun docked(): Boolean =
        prefs.islandDock != 0 && (!prefs.islandDockDesk || IslandRules.zone == 1)

    private var builtDocked = false

    private fun build() {
        builtDocked = docked()
        val kw = prefs.islandW / 100f
        val kh = prefs.islandH / 100f
        val sc = prefs.islandScale.coerceIn(0.6f, 1.8f)
        fun d(v: Float): Int = (v * sc * resources.displayMetrics.density).toInt()
        val r = LinearLayout(this)
        r.orientation = LinearLayout.VERTICAL
        r.gravity = Gravity.CENTER_HORIZONTAL

        val p = LinearLayout(this)
        p.orientation = LinearLayout.HORIZONTAL
        p.gravity = Gravity.CENTER_VERTICAL
        p.setPadding(d(14f * kw), d(8f * kh), d(16f * kw), d(8f * kh))
        val h0 = d(40f * kh)
        val radius = (h0 / 2f * prefs.islandRadius.coerceIn(0, 100) / 100f).toInt()
        val look = IslandLook(prefs)
        val fill = look.fill
        val stroke = look.stroke
        val text = look.text
        p.background = bg(fill, radius, maxOf(1, d(1f)), stroke)
        if (prefs.islandGlow && Build.VERSION.SDK_INT >= 21) p.elevation = d(6f).toFloat()

        val w = WaveView(this)
        w.style = prefs.islandIndicator.coerceIn(0, 2)
        w.color = look.wave
        cam = if (!builtDocked && prefs.islandCamera && resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE) cameraRect() else null
        val hole = cam
        val screen = resources.displayMetrics.widthPixels
        camSide = if (hole == null) 0 else if (hole.centerX() < screen * 0.33f) -1 else if (hole.centerX() > screen * 0.67f) 1 else 0
        val t = TextView(this)
        t.setTextColor(text)
        t.maxLines = 1
        t.ellipsize = android.text.TextUtils.TruncateAt.END
        waveBox = null
        textBox = null
        docksize = null
        dockHit = null
        val b = BatteryView(this)
        b.percent = batteryPercent
        b.textColor = text
        b.visibility = View.GONE
        battery = b
        if (builtDocked) {
            // маленькая капсула у края экрана
            p.orientation = LinearLayout.VERTICAL
            p.gravity = Gravity.CENTER
            p.setPadding(d(3f), d(6f), d(3f), d(6f))
            val wide = d(22f * kw)
            p.background = bg(fill, (wide / 2f * prefs.islandRadius.coerceIn(0, 100) / 100f).toInt(), maxOf(1, d(1f)), stroke)
            p.addView(w, LinearLayout.LayoutParams(d(16f * kw), d(20f)))
            t.visibility = View.GONE
            r.gravity = if (prefs.islandDock == 1) Gravity.LEFT else Gravity.RIGHT
            val lpB = LinearLayout.LayoutParams(d(20f * kw), d(12f))
            lpB.topMargin = d(4f)
            p.addView(b, lpB)
            val lpP = LinearLayout.LayoutParams(wide, d(72f * kh))
            docksize = lpP
            // нажимать можно и рядом с капсулой: по узкой полоске трудно попасть
            val hit = LinearLayout(this)
            hit.orientation = LinearLayout.VERTICAL
            hit.gravity = if (prefs.islandDock == 1) Gravity.LEFT else Gravity.RIGHT
            val inner = d(22f)
            hit.setPadding(if (prefs.islandDock == 1) 0 else inner, d(14f), if (prefs.islandDock == 1) inner else 0, d(14f))
            hit.addView(p, lpP)
            dockHit = hit
            r.addView(hit, LinearLayout.LayoutParams(WRAP, WRAP))
        } else if (hole == null) {
            p.minimumHeight = h0
            if (prefs.islandW > 100) p.minimumWidth = minOf(d(130f * kw), (screen * 0.92f).toInt())
            p.gravity = Gravity.CENTER
            p.addView(w, LinearLayout.LayoutParams(d(30f * kw), d(22f * kh)))
            t.textSize = 13f * sc
            t.maxWidth = (screen * 0.62f * minOf(kw, 1.3f)).toInt()
            val lpT = LinearLayout.LayoutParams(WRAP, WRAP)
            lpT.leftMargin = d(8f)
            p.addView(t, lpT)
            val lpB = LinearLayout.LayoutParams(d(26f), d(13f))
            lpB.leftMargin = d(8f)
            p.addView(b, lpB)
            r.addView(p, LinearLayout.LayoutParams(WRAP, WRAP))
        } else {
            val height = maxOf((camHeight(hole) * kh).toInt(), hole.height() + px(6f))
            val side = LinearLayout(this)
            side.gravity = Gravity.CENTER
            side.addView(w, LinearLayout.LayoutParams(d(18f * kw), minOf(d(14f), height - px(6f))))
            waveBox = side
            val gap = View(this)
            val gapW = hole.width() + px(8f)
            t.textSize = 11f * minOf(sc, 1.2f)
            t.includeFontPadding = false
            t.gravity = Gravity.CENTER
            p.setPadding(0, 0, 0, 0)
            p.background = bg(fill, (height / 2f * prefs.islandRadius.coerceIn(0, 100) / 100f).toInt(), maxOf(1, px(1f)), stroke)
            p.elevation = 0f
            when (camSide) {
                -1 -> {
                    p.addView(gap, LinearLayout.LayoutParams(gapW, 1))
                    p.addView(side, LinearLayout.LayoutParams(d(28f * kw), height))
                    t.maxWidth = d(110f * kw)
                    p.addView(t, LinearLayout.LayoutParams(WRAP, WRAP))
                    p.addView(b, LinearLayout.LayoutParams(d(23f), minOf(d(11.5f), height - px(8f))))
                    p.setPadding(0, 0, px(6f), 0)
                }
                1 -> {
                    p.addView(b, LinearLayout.LayoutParams(d(23f), minOf(d(11.5f), height - px(8f))))
                    t.maxWidth = d(110f * kw)
                    p.addView(t, LinearLayout.LayoutParams(WRAP, WRAP))
                    p.addView(side, LinearLayout.LayoutParams(d(28f * kw), height))
                    p.addView(gap, LinearLayout.LayoutParams(gapW, 1))
                    p.setPadding(px(6f), 0, 0, 0)
                }
                else -> {
                    // по бокам от камеры равные половины, иначе она уедет из середины
                    p.addView(side, LinearLayout.LayoutParams(d(30f), height))
                    p.addView(gap, LinearLayout.LayoutParams(gapW, 1))
                    // справа от камеры: в разговоре текст, в покое аккумулятор
                    val right = LinearLayout(this)
                    right.gravity = Gravity.CENTER
                    right.addView(t, LinearLayout.LayoutParams(WRAP, WRAP))
                    right.addView(b, LinearLayout.LayoutParams(d(23f), minOf(d(11.5f), height - px(8f))))
                    textBox = right
                    p.addView(right, LinearLayout.LayoutParams(d(30f), height))
                }
            }
            r.gravity = when (camSide) {
                -1 -> Gravity.LEFT
                1 -> Gravity.RIGHT
                else -> Gravity.CENTER_HORIZONTAL
            }
            r.addView(p, LinearLayout.LayoutParams(WRAP, height))
        }

        val c = TextView(this)
        c.setTextColor(0xFFFFFFFF.toInt())
        c.textSize = prefs.answerText.toFloat()
        c.ellipsize = android.text.TextUtils.TruncateAt.END
        c.setPadding(d(14f), d(10f), d(14f), d(10f))
        c.background = bg(C.alpha(0xFF0C0C0E.toInt(), 240), d(18f), 1, C.alpha(0xFFFFFFFF.toInt(), 40))
        c.maxLines = prefs.answerLines
        c.maxWidth = resources.displayMetrics.widthPixels * prefs.answerWidth / 100
        c.minWidth = c.maxWidth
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
        val useA11y = a11y != null
        val wmx: WindowManager? = if (useA11y) (a11y?.getSystemService(Context.WINDOW_SERVICE) as? WindowManager) else wm
        val wtype = if (useA11y) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        val params = WindowManager.LayoutParams(
            WRAP, WRAP, wtype,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        position(params)
        // разрешаем заходить в область выреза камеры
        if (Build.VERSION.SDK_INT >= 28) {
            params.layoutInDisplayCutoutMode =
                if (Build.VERSION.SDK_INT >= 30) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        if (Build.VERSION.SDK_INT >= 30) params.setFitInsetsTypes(0)
        (dockHit ?: p).setOnTouchListener { _, e -> touch(e, params) }

        // цвет по состоянию: зелёный слушает, жёлтый думает, синий отвечает
        val docked = builtDocked
        val pillRadius = (p.background as? android.graphics.drawable.GradientDrawable)
        val corner = if (docked) (d(22f * kw) / 2f * prefs.islandRadius.coerceIn(0, 100) / 100f).toInt()
            else if (cam == null) radius else (p.layoutParams?.height?.let { it / 2f * prefs.islandRadius.coerceIn(0, 100) / 100f } ?: radius.toFloat()).toInt()
        paintState = { color ->
            if (color == null) {
                p.background = pillRadius
                w.color = look.wave
            } else if (docked) {
                p.background = bg(color, corner, maxOf(1, d(2f)), 0xFFFFFFFF.toInt())
                w.color = 0xFFFFFFFF.toInt()
            } else {
                p.background = bg(fill, corner, maxOf(2, d(2f)), color)
                w.color = color
            }
            w.invalidate()
        }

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
            Toast.makeText(this, L.tr("Островок: " + (e.message ?: "")), Toast.LENGTH_LONG).show()
        }
        if (Dialogue.state != Dialogue.State.IDLE) w.start()
        refreshLabel()
    }

    private var dockHit: View? = null
    private var paintState: ((Int?) -> Unit)? = null

    private fun stateColor(): Int? = when (Dialogue.state) {
        Dialogue.State.LISTEN -> 0xFF2FA86B.toInt()
        Dialogue.State.THINK -> 0xFFE6A23C.toInt()
        Dialogue.State.SPEAK -> 0xFF3B82F6.toInt()
        else -> null
    }

    private fun refreshLabel() {
        val t = label ?: return
        val idle = if (prefs.wake) "ABOBYC · скажите «" + (if (Persona.wakeWords().isNotEmpty()) Persona.name else prefs.wakeWords.split(",").first().trim()) + "»" else "ABOBYC"
        when (Dialogue.state) {
            Dialogue.State.LISTEN -> t.text = L.tr("Слушаю…")
            Dialogue.State.THINK -> t.text = L.tr("Думаю…")
            Dialogue.State.SPEAK -> t.text = L.tr("Отвечаю…")
            else -> t.text = L.tr(idle)
        }
        val idleNow = Dialogue.state == Dialogue.State.IDLE
        val scale = prefs.islandScale.coerceIn(0.6f, 1.8f)
        battery?.visibility = if (charging) View.VISIBLE else View.GONE
        val state = stateColor()
        paintState?.invoke(state)
        val words = prefs.islandWords
        docksize?.let {
            val dp = scale * resources.displayMetrics.density
            it.width = ((if (state == null) 22f else 32f) * prefs.islandW / 100f * dp).toInt()
            // боковой капсуле нужно чуть больше высоты под аккумулятор
            it.height = ((72f * prefs.islandH / 100f + if (charging) 16f else 0f) * scale * resources.displayMetrics.density).toInt()
            pill?.layoutParams = it
        }
        if (builtDocked) {
            t.visibility = View.GONE
            return
        }
        if (cam == null) {
            t.setTextColor(IslandLook(prefs).text)
            t.visibility = if (prefs.islandCompact && (idleNow || !words)) View.GONE else View.VISIBLE
            return
        }
        // вокруг камеры: в покое только маленькая капсула, текст появляется при разговоре
        val sc = prefs.islandScale.coerceIn(0.6f, 1.8f)
        if (camSide == 0) {
            // без текста островок не расширяется: состояние видно по цвету
            val width = px((if (idleNow || !words) 30f else 76f) * sc * prefs.islandW / 100f)
            if (!idleNow && !words) t.text = "●"
            // в разговоре место справа занимает текст или точка
            if (!idleNow) battery?.visibility = View.GONE
            for (v in listOfNotNull(waveBox, textBox)) {
                val lp = v.layoutParams ?: continue
                lp.width = width
                v.layoutParams = lp
            }
            t.visibility = if (!idleNow) View.VISIBLE else if (charging) View.GONE else View.INVISIBLE
        } else {
            t.visibility = if (idleNow || !words) View.GONE else View.VISIBLE
        }
        t.setTextColor(if (!words && state != null && camSide == 0) state else IslandLook(prefs).text)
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
                swiped = false
                h.postDelayed(longRun, 700L)
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.rawX - downX
                val dy = e.rawY - downY
                val slop = android.view.ViewConfiguration.get(this).scaledTouchSlop
                if (abs(dx) > slop || abs(dy) > slop) {
                    swiped = true
                    h.removeCallbacks(longRun)
                }
                if (!prefs.islandPinned && cam == null && (abs(dx) > 14f || abs(dy) > 14f)) {
                    moved = true
                    h.removeCallbacks(longRun)
                    var x = if (builtDocked) 0 else startX + dx.toInt()
                    // прилипание к центру по горизонтали, высота остаётся вашей
                    if (!builtDocked && abs(x) < resources.displayMetrics.density * 24) {
                        if (params.x != 0) root?.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                        x = 0
                    }
                    params.x = x
                    params.y = maxOf(0, startY + dy.toInt())
                    try {
                        (addedWm ?: wm)?.updateViewLayout(root, params)
                    } catch (ex: Exception) {
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                h.removeCallbacks(longRun)
                if (moved) {
                    prefs.islandX = params.x
                    prefs.islandY = params.y
                    refreshLabel()
                } else if (!longFired && !swiped && e.actionMasked == MotionEvent.ACTION_UP && e.eventTime - e.downTime in 40L..600L) {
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
        if (s == Dialogue.State.LISTEN) root?.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        if (s == Dialogue.State.IDLE) wave?.stop() else wave?.start()
        // прошлый ответ не должен закрывать экран, когда идёт новый вопрос
        if (s == Dialogue.State.THINK) card?.visibility = View.GONE
        wave?.level(if (s == Dialogue.State.LISTEN) -2f else if (s == Dialogue.State.IDLE) -30f else -12f)
        evaluate()
    }

    override fun onPartial(t: String) {
        if (prefs.islandWords && Dialogue.state == Dialogue.State.LISTEN && t.isNotBlank()) label?.text = t
    }

    override fun onLevel(db: Float) {
        wave?.level(db)
    }

    override fun onAnswer(user: String, answer: String) {
        if (IslandRules.appVisible) return
        val c = card ?: return
        val clean = answer.lines().joinToString("\n") { it.removePrefix("✓").trim() }.trim()
        if (clean.isEmpty()) return
        // режим «только голос»: окно не показываем, кроме погоды
        if (!prefs.islandCard && prefs.speak && !clean.contains("°")) return
        c.text = clean
        c.visibility = View.VISIBLE
        evaluate()
        h.removeCallbacks(hideCard)
        h.postDelayed(hideCard, (4000 + clean.length * 45L).coerceAtMost(20000L))
    }

    override fun onNotice(s: String) {
        if (IslandRules.appVisible) return
        if (Dialogue.state == Dialogue.State.IDLE) Toast.makeText(this, L.tr(s), Toast.LENGTH_SHORT).show()
    }
}
