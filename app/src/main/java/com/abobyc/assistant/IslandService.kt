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
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/** «Островок»: маленькая плашка поверх всех приложений. Нажали — говорите. */
class IslandService : Service(), Voice.Callback {

    companion object {
        @Volatile
        var running = false
    }

    private var wm: WindowManager? = null
    private var pill: LinearLayout? = null
    private var label: TextView? = null
    private var voice: Voice? = null
    private var listening = false
    private val h = Handler(Looper.getMainLooper())
    private var prefs: Prefs? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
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
    }

    private fun buildPill() {
        val m = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        wm = m
        val p = LinearLayout(this)
        p.orientation = LinearLayout.HORIZONTAL
        p.gravity = Gravity.CENTER_VERTICAL
        p.setPadding(dp(14), dp(8), dp(14), dp(8))
        p.background = bg(C.BG, dp(22), 1, C.LINE)
        val t = tv("ABOBYC · нажмите и говорите", 13f, C.TEXT)
        t.maxWidth = (resources.displayMetrics.widthPixels * 0.9f).toInt()
        p.addView(t, LinearLayout.LayoutParams(WRAP, WRAP))
        p.setOnClickListener {
            if (listening) {
                voice?.stop()
            } else {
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
    }

    private fun setLabel(s: String) {
        label?.text = s
    }

    private fun idleLater(ms: Long) {
        h.removeCallbacksAndMessages(null)
        h.postDelayed({ setLabel("ABOBYC · нажмите и говорите") }, ms)
    }

    override fun onState(listening: Boolean) {
        this.listening = listening
        if (listening) {
            h.removeCallbacksAndMessages(null)
            setLabel("ABOBYC · Слушаю…")
        }
    }

    override fun onPartial(t: String) {
        setLabel("«$t»")
    }

    override fun onResult(t: String) {
        val pr = prefs
        if (t.isBlank() || pr == null) {
            setLabel("ABOBYC · не расслышал")
            idleLater(2500)
            return
        }
        setLabel("ABOBYC · Выполняю…")
        Brain.handle(this, pr, t) { reply ->
            setLabel(reply.take(400))
            if (pr.speak) Speaker.say(reply)
            idleLater(5000)
        }
    }

    override fun onError(msg: String) {
        setLabel(msg)
        idleLater(3000)
    }

    override fun onDestroy() {
        running = false
        h.removeCallbacksAndMessages(null)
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
