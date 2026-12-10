package com.abobyc.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/** «Островок»: плашка поверх всех приложений. Нажали — говорите. Опционально слушает слово «Абобыч». */
class IslandService : Service(), Voice.Callback {

    companion object {
        @Volatile
        var running = false
    }

    private var wm: WindowManager? = null
    private var pill: LinearLayout? = null
    private var label: TextView? = null
    private var wave: WaveView? = null
    private var voice: Voice? = null
    private var listening = false
    private var cmdMode = false
    private var wakeLoop = false
    private val h = Handler(Looper.getMainLooper())
    private val hw = Handler(Looper.getMainLooper())
    private var prefs: Prefs? = null

    private val idleText = "ABOBYC · нажмите и говорите"
    private val wakeText = "ABOBYC · скажите «Абобыч…»"

    private val wakeRe = Regex(
        "^(?:эй\\s+|привет\\s+|окей\\s+|ok\\s+)?(?:а\\s?бо[бп][ыи][чш]|обобыч|абобик|кортекс)[,.!\\s]*(.*)$"
    )

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onCreate() {
        super.onCreate()
        val pr = Prefs(this)
        prefs = pr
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
        voice = Voice(this, this)
        buildPill()
        wakeLoop = pr.wake
        if (wakeLoop) {
            setLabel(wakeText)
            hw.postDelayed({ listenWake() }, 800L)
        }
    }

    private fun buildPill() {
        val m = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        wm = m
        val p = LinearLayout(this)
        p.orientation = LinearLayout.HORIZONTAL
        p.gravity = Gravity.CENTER_VERTICAL
        p.setPadding(dp(14), dp(8), dp(14), dp(8))
        p.background = bg(C.BG, dp(22), 1, C.LINE)
        val w = WaveView(this)
        w.visibility = View.GONE
        val wlp = LinearLayout.LayoutParams(dp(26), dp(16))
        wlp.rightMargin = dp(8)
        p.addView(w, wlp)
        val t = tv(if (prefs?.wake == true) wakeText else idleText, 13f, C.TEXT)
        t.maxWidth = (resources.displayMetrics.widthPixels * 0.9f).toInt()
        p.addView(t, LinearLayout.LayoutParams(WRAP, WRAP))
        p.setOnClickListener {
            if (listening) {
                voice?.stop()
            } else {
                hw.removeCallbacksAndMessages(null)
                cmdMode = true
                voice?.start()
            }
        }
        val lp = WindowManager.LayoutParams(
            WRAP, WRAP,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        lp.y = dp(6)
        m.addView(p, lp)
        pill = p
        label = t
        wave = w
    }

    private fun setLabel(s: String) {
        label?.text = s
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
        Brain.handle(this, pr, text) { reply ->
            setLabel(reply.take(400))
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
        } else {
            w?.stop()
            w?.visibility = View.GONE
        }
    }

    override fun onPartial(t: String) {
        if (wakeLoop && !cmdMode) return
        setLabel("«$t»")
    }

    override fun onResult(t: String) {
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
        wakeLoop = false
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
