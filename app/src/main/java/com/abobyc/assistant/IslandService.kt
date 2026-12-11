package com.abobyc.assistant

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs

/**
 * «Островок»: плашка поверх всех приложений.
 * Нажали — говорите. Перетащите пальцем, чтобы переместить; щипком двух пальцев — изменить размер.
 * Долгое нажатие открывает приложение. Опционально слушает слово «Абобыч».
 */
class IslandService : Service(), Voice.Callback {

    companion object {
        @Volatile
        var running = false

        @Volatile
        var inst: IslandService? = null
    }

    private var wm: WindowManager? = null
    private var lp: WindowManager.LayoutParams? = null
    private var pill: LinearLayout? = null
    private var pillBg: GradientDrawable? = null
    private var label: TextView? = null
    private var wave: WaveView? = null
    private var voice: Voice? = null
    private var listening = false
    private var cmdMode = false
    private var wakeLoop = false
    private val h = Handler(Looper.getMainLooper())
    private val hw = Handler(Looper.getMainLooper())
    private var prefs: Prefs? = null
    private var glow: ValueAnimator? = null

    // перетаскивание и масштаб
    private var downX = 0f
    private var downY = 0f
    private var startX = 0
    private var startY = 0
    private var moved = false
    private var scaling = false
    private var longFired = false
    private var scale = 1f
    private lateinit var sd: ScaleGestureDetector
    private val longRun = Runnable {
        if (!moved && !scaling) {
            longFired = true
            val i = Intent(this, MainActivity::class.java)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(i)
        }
    }

    private val idleText = "ABOBYC · нажмите и говорите"
    private fun words(): List<String> =
        Prefs(this).wakeWords.lowercase().split(",").map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("абобус") }

    private val wakeText: String
        get() = "ABOBYC · скажите «" + words()[0] + "…»"

    private val wakeRe: Regex
        get() = Regex("^(?:эй\\s+|привет\\s+|окей\\s+)?(?:" + words().joinToString("|") { Regex.escape(it) } + ")(?![а-яёa-z])[,.!\\s]*(.*)$")

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onCreate() {
        super.onCreate()
        val pr = Prefs(this)
        prefs = pr
        C.applyTheme(pr.theme)
        Speaker.init(this)
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("abobyc_island", "Островок", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "abobyc_island")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("ABOBYC работает")
            .setContentText("Островок поверх приложений включён")
            .setContentIntent(open)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(7, n)
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Не удалось запустить островок: " + (e.message ?: ""), Toast.LENGTH_LONG).show()
            stopSelf()
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Разрешите показ поверх других окон", Toast.LENGTH_LONG).show()
            stopSelf()
            return
        }
        running = true
        inst = this
        voice = Voice(this, this)
        buildPill()
        wakeLoop = pr.wake
        if (wakeLoop) {
            setLabel(wakeText)
            hw.postDelayed({ listenWake() }, 800L)
        }
    }

    private fun buildPill() {
        val pr = prefs ?: return
        val acc = AbobycAccess.inst
        val m = (acc ?: this).getSystemService(Context.WINDOW_SERVICE) as WindowManager
        wm = m
        scale = pr.islandScale.coerceIn(0.6f, 1.8f)

        val p = LinearLayout(this)
        p.orientation = LinearLayout.HORIZONTAL
        p.gravity = Gravity.CENTER_VERTICAL
        val d = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Color0(), Color1()))
        pillBg = d
        p.background = d
        p.elevation = dp(8).toFloat()

        val w = WaveView(this)
        w.visibility = View.GONE
        p.addView(w, LinearLayout.LayoutParams(dp(26), dp(16)))

        val t = tv(if (pr.wake) wakeText else idleText, 13f, C.TEXT)
        t.gravity = Gravity.CENTER
        p.addView(t, LinearLayout.LayoutParams(WRAP, WRAP))

        pill = p
        label = t
        wave = w

        val params = WindowManager.LayoutParams(
            WRAP, WRAP,
            if (acc != null) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        params.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        params.x = pr.islandX
        params.y = if (pr.islandY >= 0) pr.islandY else 0
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        lp = params
        applyScale()

        sd = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                scale = (scale * detector.scaleFactor).coerceIn(0.6f, 1.8f)
                applyScale()
                return true
            }
        })

        p.setOnTouchListener { _, e -> onTouch(e) }
        m.addView(p, params)
        IslandDim.view = java.lang.ref.WeakReference(p)
        p.alpha = 0f
        p.scaleX = 0.3f
        p.animate().alpha(1f).scaleX(1f).setDuration(450)
            .setInterpolator(android.view.animation.OvershootInterpolator()).start()
        p.alpha = 0f
        p.scaleX = 0.7f
        p.scaleY = 0.7f
        p.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(320).start()
    }

    private fun Color0(): Int = C.alpha(C.ACC1, 0x33).let { blend(0xFF0A0A10.toInt(), it) }
    private fun Color1(): Int = C.alpha(C.ACC2, 0x33).let { blend(0xFF0A0A10.toInt(), it) }

    /** Наложение полупрозрачного цвета на тёмную подложку. */
    private fun blend(base: Int, over: Int): Int {
        val a = (over ushr 24) / 255f
        val r = ((base shr 16 and 0xFF) * (1 - a) + (over shr 16 and 0xFF) * a).toInt()
        val g = ((base shr 8 and 0xFF) * (1 - a) + (over shr 8 and 0xFF) * a).toInt()
        val b = ((base and 0xFF) * (1 - a) + (over and 0xFF) * a).toInt()
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /** Применяет размер: меняет текст, отступы, скругление и волну. */
    private fun applyScale() {
        val p = pill ?: return
        val t = label ?: return
        val w = wave ?: return
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f * scale)
        t.maxWidth = (resources.displayMetrics.widthPixels * 0.88f).toInt()
        p.setPadding(dp((14 * scale).toInt()), dp((8 * scale).toInt()), dp((14 * scale).toInt()), dp((8 * scale).toInt()))
        val wl = LinearLayout.LayoutParams(dp((26 * scale).toInt()), dp((16 * scale).toInt()))
        wl.rightMargin = dp((8 * scale).toInt())
        w.layoutParams = wl
        pillBg?.cornerRadius = dp((24 * scale).toInt()).toFloat()
        pillBg?.setStroke(dp(1).coerceAtLeast(1), C.alpha(C.ACC1, 0x99))
        val params = lp
        val m = wm
        if (params != null && m != null && p.isAttachedToWindow) {
            try {
                m.updateViewLayout(p, params)
            } catch (e: Exception) {
            }
        }
    }

    /** Вызывается из настроек, когда меняют размер ползунком. */
    fun reloadLayout() {
        val pr = prefs ?: return
        scale = pr.islandScale.coerceIn(0.6f, 1.8f)
        applyScale()
    }

    /** Вернуть в исходное положение и размер. */
    fun resetPosition() {
        val pr = prefs ?: return
        val params = lp ?: return
        pr.islandX = 0
        pr.islandY = -1
        pr.islandScale = 1f
        params.x = 0
        params.y = 0
        scale = 1f
        applyScale()
    }

    private fun onTouch(e: MotionEvent): Boolean {
        val p = pill ?: return false
        val params = lp ?: return false
        sd.onTouchEvent(e)
        if (sd.isInProgress) {
            scaling = true
            h.removeCallbacks(longRun)
            return true
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX
                downY = e.rawY
                startX = params.x
                startY = params.y
                moved = false
                scaling = false
                longFired = false
                h.postDelayed(longRun, 700L)
                p.animate().scaleX(0.96f).scaleY(0.96f).setDuration(90).start()
            }
            MotionEvent.ACTION_MOVE -> if (!Prefs(this).islandLock) {
                if (!scaling && e.pointerCount == 1) {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!moved && (abs(dx) > dp(8) || abs(dy) > dp(8))) {
                        moved = true
                        h.removeCallbacks(longRun)
                    }
                    if (moved) {
                        val maxX = resources.displayMetrics.widthPixels / 2
                        val maxY = resources.displayMetrics.heightPixels - dp(60)
                        params.x = (startX + dx).toInt().coerceIn(-maxX, maxX)
                        params.y = (startY + dy).toInt().coerceIn(0, maxY)
                        try {
                            wm?.updateViewLayout(p, params)
                        } catch (ex: Exception) {
                        }
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                h.removeCallbacks(longRun)
                p.animate().scaleX(1f).scaleY(1f).setDuration(160).start()
                val pr = prefs
                if (pr != null) {
                    if (moved) {
                        pr.islandX = params.x
                        pr.islandY = params.y
                    }
                    if (scaling) pr.islandScale = scale
                }
                if (e.actionMasked == MotionEvent.ACTION_UP && !moved && !scaling && !longFired) onTap()
                scaling = false
            }
        }
        return true
    }

    private fun onTap() {
        hw.removeCallbacksAndMessages(null)
        guard.removeCallbacksAndMessages(null)
        if (listening && (cmdMode || !wakeLoop)) {
            // Остановка: сразу убираем «Слушаю»
            voice?.stop()
            reset()
        } else {
            voice?.release()
            listening = false
            cmdMode = true
            setLabel("ABOBYC · Слушаю…")
            voice?.start()
            guard.postDelayed({ reset() }, 15000L)
        }
    }

    private val guard = android.os.Handler(android.os.Looper.getMainLooper())

    /** Вернуть островок в обычное состояние, если что-то зависло. */
    private fun reset() {
        voice?.release()
        onState(false)
        listening = false
        cmdMode = false
        setLabel(idleText())
        restartWake(500L)
    }

    private fun setLabel(s: String) {
        label?.text = s
    }

    private fun bounce() {
        val p = pill ?: return
        p.animate().scaleX(1.07f).scaleY(1.07f).setDuration(120).withEndAction {
            p.animate().scaleX(1f).scaleY(1f).setDuration(180).start()
        }.start()
    }

    private fun startGlow() {
        glow?.cancel()
        val a = ValueAnimator.ofObject(ArgbEvaluator(), C.ACC1, C.ACC2)
        a.duration = 700
        a.repeatCount = ValueAnimator.INFINITE
        a.repeatMode = ValueAnimator.REVERSE
        a.addUpdateListener {
            pillBg?.setStroke(dp(2), it.animatedValue as Int)
        }
        a.start()
        glow = a
    }

    private fun stopGlow() {
        glow?.cancel()
        glow = null
        pillBg?.setStroke(dp(1).coerceAtLeast(1), C.alpha(C.ACC1, 0x99))
    }

    private fun idleText(): String = if (wakeLoop) wakeText else idleText

    private fun idleLater(ms: Long) {
        h.removeCallbacksAndMessages(null)
        h.postDelayed({ setLabel(idleText()) }, ms)
    }

    private fun listenWake() {
        if (!wakeLoop || !running) return
        cmdMode = false
        voice?.start()
    }

    private fun restartWake(ms: Long) {
        if (!wakeLoop) return
        hw.removeCallbacksAndMessages(null)
        hw.postDelayed({ listenWake() }, ms)
    }

    private fun execute(text: String) {
        val pr = prefs ?: return
        cmdMode = false
        setLabel("ABOBYC · Выполняю…")
        guard.removeCallbacksAndMessages(null)
        Brain.handle(this, pr, text) { reply ->
            guard.removeCallbacksAndMessages(null)
            setLabel(reply.take(400))
            bounce()
            if (pr.speak) Speaker.say(reply)
            idleLater(5000L)
            restartWake(4000L)
        }
    }

    // ---------- Voice.Callback ----------

    override fun onState(listening: Boolean) {
        this.listening = listening
        val w = wave
        if (listening) {
            if (wakeLoop && !cmdMode) return
            h.removeCallbacksAndMessages(null)
            setLabel("ABOBYC · Слушаю…")
            w?.visibility = View.VISIBLE
            w?.start()
            startGlow()
            bounce()
        } else {
            w?.stop()
            w?.visibility = View.GONE
            stopGlow()
        }
    }

    override fun onLevel(db: Float) {
        if (wakeLoop && !cmdMode) return
        wave?.level(db)
    }

    override fun onPartial(t: String) {
        if (wakeLoop && !cmdMode) return
        setLabel("«$t»")
    }

    override fun onResult(t: String) {
        guard.removeCallbacksAndMessages(null)
        if (wakeLoop && !cmdMode) {
            val m = wakeRe.find(t.lowercase())
            if (m == null) {
                restartWake(300L)
                return
            }
            val rest = m.groupValues[1].trim()
            if (rest.isNotEmpty()) {
                execute(rest)
            } else {
                cmdMode = true
                setLabel("ABOBYC · Слушаю…")
                voice?.start()
            }
            return
        }
        if (t.isBlank()) {
            setLabel("ABOBYC · не расслышал")
            idleLater(2500L)
            restartWake(2000L)
            return
        }
        execute(t)
    }

    override fun onError(msg: String) {
        guard.removeCallbacksAndMessages(null)
        if (wakeLoop && !cmdMode) {
            restartWake(if (msg.startsWith("Не расслышал")) 300L else 1500L)
            return
        }
        cmdMode = false
        setLabel(msg)
        idleLater(3000L)
        restartWake(3000L)
    }

    override fun onDestroy() {
        running = false
        inst = null
        wakeLoop = false
        glow?.cancel()
        h.removeCallbacksAndMessages(null)
        hw.removeCallbacksAndMessages(null)
        voice?.release()
        try {
            val v = pill
            if (v != null) wm?.removeView(v)
        } catch (e: Exception) {
        }
        pill = null
        super.onDestroy()
    }
}

/** Делает островок почти незаметным в видеоприложениях. */
object IslandDim {
    var view: java.lang.ref.WeakReference<android.view.View>? = null
    private val video = listOf("youtube", "musically", "ugc.trill", "rutube", "vkvideo", "kinopoisk")

    fun onApp(pkg: String) {
        if (pkg.contains("systemui") || pkg.contains("inputmethod") || pkg.startsWith("com.abobyc")) return
        val v = view?.get() ?: return
        val hide = video.any { pkg.contains(it) }
        v.animate().alpha(if (hide) 0.15f else 1f).scaleX(if (hide) 0.4f else 1f)
            .scaleY(if (hide) 0.4f else 1f).setDuration(250).start()
    }
}
