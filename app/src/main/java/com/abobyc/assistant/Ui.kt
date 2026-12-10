package com.abobyc.assistant

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

object C {
    val BG = Color.parseColor("#000000")
    val BG2 = Color.parseColor("#14141F")
    val CARD = Color.parseColor("#15151C")
    val LINE = Color.parseColor("#2A2A33")
    val TEXT = Color.parseColor("#FFFFFF")
    val SUB = Color.parseColor("#8E8E99")
    val OK = Color.parseColor("#4CD964")
    val BAD = Color.parseColor("#FF453A")
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

fun bg(color: Int, radiusPx: Int, strokePx: Int = 0, strokeColor: Int = 0): GradientDrawable {
    val d = GradientDrawable()
    d.shape = GradientDrawable.RECTANGLE
    d.setColor(color)
    d.cornerRadius = radiusPx.toFloat()
    if (strokePx > 0) d.setStroke(strokePx, strokeColor)
    return d
}

fun Context.tv(text: String, sp: Float = 15f, color: Int = C.TEXT, bold: Boolean = false): TextView {
    val t = TextView(this)
    t.text = text
    t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
    t.setTextColor(color)
    if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD)
    return t
}

fun Context.menuRow(title: String, sub: String, onClick: () -> Unit): View {
    val r = LinearLayout(this)
    r.orientation = LinearLayout.VERTICAL
    r.setPadding(dp(16), dp(14), dp(16), dp(14))
    r.background = bg(C.CARD, dp(18), 1, C.LINE)
    r.addView(tv(title, 16f, C.TEXT, true))
    if (sub.isNotEmpty()) r.addView(tv(sub, 12f, C.SUB))
    r.setOnClickListener { onClick() }
    val lp = LinearLayout.LayoutParams(MATCH, WRAP)
    lp.topMargin = dp(8)
    r.layoutParams = lp
    return r
}

fun Context.switchRow(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit): View {
    val r = LinearLayout(this)
    r.orientation = LinearLayout.HORIZONTAL
    r.gravity = Gravity.CENTER_VERTICAL
    r.setPadding(dp(16), dp(12), dp(16), dp(12))
    r.background = bg(C.CARD, dp(18), 1, C.LINE)
    val left = LinearLayout(this)
    left.orientation = LinearLayout.VERTICAL
    left.addView(tv(title, 16f, C.TEXT, true))
    if (sub.isNotEmpty()) left.addView(tv(sub, 12f, C.SUB))
    r.addView(left, LinearLayout.LayoutParams(0, WRAP, 1f))
    val sw = Switch(this)
    sw.isChecked = checked
    sw.setOnCheckedChangeListener { _, v -> onChange(v) }
    r.addView(sw, LinearLayout.LayoutParams(WRAP, WRAP))
    val lp = LinearLayout.LayoutParams(MATCH, WRAP)
    lp.topMargin = dp(8)
    r.layoutParams = lp
    return r
}

/** Лёгкая разметка ответов ИИ: **жирный**, списки через «•». */
fun md(s0: String): CharSequence {
    val s = s0.replace(Regex("(?m)^#+\\s*"), "").replace(Regex("(?m)^[-*]\\s+"), "• ")
    val sb = SpannableStringBuilder()
    var i = 0
    while (i < s.length) {
        val a = s.indexOf("**", i)
        if (a < 0) {
            sb.append(s.substring(i))
            break
        }
        val b = s.indexOf("**", a + 2)
        if (b < 0) {
            sb.append(s.substring(i))
            break
        }
        sb.append(s.substring(i, a))
        val st = sb.length
        sb.append(s.substring(a + 2, b))
        sb.setSpan(StyleSpan(Typeface.BOLD), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        i = b + 2
    }
    return sb
}

/** Анимированная «волна» — показывает, что ABOBYC слушает. */
class WaveView(ctx: Context) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hs = FloatArray(5)
    private var running = false
    private val handler = Handler(Looper.getMainLooper())

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            for (i in hs.indices) hs[i] = 0.25f + Math.random().toFloat() * 0.75f
            invalidate()
            handler.postDelayed(this, 110L)
        }
    }

    init {
        paint.color = Color.WHITE
        paint.strokeCap = Paint.Cap.ROUND
        for (i in hs.indices) hs[i] = 0.2f
    }

    fun start() {
        if (!running) {
            running = true
            handler.post(tick)
        }
    }

    fun stop() {
        running = false
        for (i in hs.indices) hs[i] = 0.2f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val n = hs.size
        val step = w / n
        paint.strokeWidth = step * 0.5f
        for (i in 0 until n) {
            val x = step * i + step / 2f
            val len = h * hs[i]
            canvas.drawLine(x, h / 2f - len / 2f, x, h / 2f + len / 2f, paint)
        }
    }

    override fun onDetachedFromWindow() {
        running = false
        super.onDetachedFromWindow()
    }
}
