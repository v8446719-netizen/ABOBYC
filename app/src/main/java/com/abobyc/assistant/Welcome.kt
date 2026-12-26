package com.abobyc.assistant

import android.app.Dialog
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView

/** Заставка при первом запуске: что это за программа, имя, город, ник и аватарка. */
object Welcome {
    fun show(a: MainActivity, done: () -> Unit) {
        val prefs = a.prefs
        val d = Dialog(a, android.R.style.Theme_Black_NoTitleBar)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        d.setCancelable(false)

        val col = LinearLayout(a)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER_HORIZONTAL
        col.setPadding(a.dp(24), a.dp(36), a.dp(24), a.dp(28))

        val avatarBox = FrameLayout(a)
        fun drawAvatar() {
            avatarBox.removeAllViews()
            avatarBox.addView(Avatar.view(a, 112), FrameLayout.LayoutParams(a.dp(112), a.dp(112), Gravity.CENTER))
        }
        drawAvatar()
        avatarBox.setOnClickListener {
            a.pickContent("image/*") { uri ->
                if (uri != null) {
                    if (Avatar.save(a, uri)) drawAvatar() else a.toast("Не удалось открыть картинку")
                }
            }
        }
        col.addView(avatarBox, LinearLayout.LayoutParams(a.dp(128), a.dp(128)))
        val pick = a.tv("Нажмите на круг, чтобы поставить аватарку", 12.5f, C.SUB)
        pick.gravity = Gravity.CENTER
        col.addView(pick)

        val title = a.tv("Добро пожаловать в ABOBYC", 28f, C.TEXT, true)
        title.gravity = Gravity.CENTER
        title.setPadding(0, a.dp(18), 0, a.dp(8))
        title.post {
            title.paint.shader = LinearGradient(0f, 0f, title.width.toFloat(), 0f, neon(), null, Shader.TileMode.CLAMP)
            title.invalidate()
        }
        col.addView(title)
        val about = a.tv(
            "Это голосовой помощник на вашем телефоне: открывает приложения, ставит будильники, пишет сообщения, " +
                "решает задачи с экрана и просто разговаривает. Давайте познакомимся.", 15f, C.MID
        )
        about.gravity = Gravity.CENTER
        about.setLineSpacing(0f, 1.15f)
        col.addView(about)

        fun input(hint: String, init: String): android.widget.EditText {
            val et = a.field(hint, init)
            et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            val l = LinearLayout.LayoutParams(MATCH, WRAP)
            l.topMargin = a.dp(12)
            col.addView(et, l)
            return et
        }
        val name = input("Ваше имя", prefs.name)
        val city = input("Ваш город", prefs.city)
        val nick = input("Придумайте ник (можно позже)", prefs.nick)
        nick.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS

        fun finish() {
            prefs.name = name.text.toString().trim()
            prefs.city = city.text.toString().trim()
            prefs.welcomed = true
            prefs.onboarded = true
            d.dismiss()
            done()
        }
        val start = a.pillBtn("Начать", "sparkle") {
            val wanted = Nick.normalize(nick.text.toString())
            if (wanted.isEmpty() || wanted == prefs.nick) {
                finish()
            } else {
                Nick.claim(a, wanted) { r ->
                    a.toast(Nick.message(r))
                    // занятый или неправильный ник нужно поменять; без сети пускаем дальше
                    if (r != Nick.Result.TAKEN && r != Nick.Result.BAD && d.isShowing) finish()
                }
            }
        }
        val l = LinearLayout.LayoutParams(MATCH, WRAP)
        l.topMargin = a.dp(22)
        col.addView(start, l)

        val scroll = ScrollView(a)
        scroll.isFillViewport = true
        scroll.addView(col)
        val tint = neon()[0]
        scroll.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Fx.mix(C.BG, tint, 0.28f), C.BG, C.BG))
        d.setContentView(scroll)
        d.window?.setLayout(MATCH, MATCH)
        d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        d.show()
        var i = 0
        for (k in 0 until col.childCount) col.getChildAt(k).popIn(60L * i++)
    }
}
