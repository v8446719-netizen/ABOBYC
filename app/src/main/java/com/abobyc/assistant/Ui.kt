package com.abobyc.assistant

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

object C {
    val BG = Color.parseColor("#000000")
    val BG2 = Color.parseColor("#0B0B12")
    val CARD = Color.parseColor("#14141C")
    val LINE = Color.parseColor("#2A2A36")
    val TEXT = Color.parseColor("#FFFFFF")
    val SUB = Color.parseColor("#8E8E99")
    val OK = Color.parseColor("#4CD964")
    val BAD = Color.parseColor("#FF453A")

    var ACC1 = Color.parseColor("#25F4EE")
    var ACC2 = Color.parseColor("#FE2C55")

    val themeNames = arrayOf(
        "TikTok: бирюзовый + малиновый",
        "Аврора: мятный + фиолетовый",
        "Закат: жёлтый + розовый",
        "Чёрно-белая"
    )

    fun applyTheme(i: Int) {
        when (i) {
            1 -> {
                ACC1 = Color.parseColor("#5CFFC8")
                ACC2 = Color.parseColor("#9B5CFF")
            }
            2 -> {
                ACC1 = Color.parseColor("#FFC93C")
                ACC2 = Color.parseColor("#FF3D81")
            }
            3 -> {
                ACC1 = Color.parseColor("#8A8A8A")
                ACC2 = Color.parseColor("#3D3D3D")
            }
            else -> {
                ACC1 = Color.parseColor("#25F4EE")
                ACC2 = Color.parseColor("#FE2C55")
            }
        }
    }

    fun alpha(c: Int, a: Int): Int = (c and 0x00FFFFFF) or (a shl 24)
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

fun grad(c1: Int, c2: Int, radiusPx: Int): GradientDrawable {
    val d = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(c1, c2))
    d.shape = GradientDrawable.RECTANGLE
    d.cornerRadius = radiusPx.toFloat()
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

/** Лёгкое «вдавливание» при нажатии. */
fun View.press() {
    setOnTouchListener { v, e ->
        val a = e.actionMasked
        if (a == MotionEvent.ACTION_DOWN) {
            v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(90).start()
        } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            v.animate().scaleX(1f).scaleY(1f).setDuration(150).start()
        }
        false
    }
}

private var popCounter = 0

/** Плавное появление снизу. */
fun View.popIn(extraDelay: Long = 0L) {
    alpha = 0f
    translationY = 18f * resources.displayMetrics.density
    val d = (popCounter % 9) * 35L + extraDelay
    popCounter++
    animate().alpha(1f).translationY(0f).setStartDelay(d).setDuration(300)
        .setInterpolator(DecelerateInterpolator()).start()
}

fun Switch.tintAcc() {
    val st = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
    trackTintList = ColorStateList(st, intArrayOf(C.alpha(C.ACC1, 0xCC), Color.parseColor("#3A3A46")))
    thumbTintList = ColorStateList(st, intArrayOf(Color.WHITE, Color.parseColor("#9A9AA6")))
}

fun Context.menuRow(title: String, sub: String, onClick: () -> Unit): View {
    val r = LinearLayout(this)
    r.orientation = LinearLayout.HORIZONTAL
    r.gravity = Gravity.CENTER_VERTICAL
    r.setPadding(dp(16), dp(14), dp(16), dp(14))
    r.background = bg(C.CARD, dp(20), 1, C.LINE)
    val left = LinearLayout(this)
    left.orientation = LinearLayout.VERTICAL
    left.addView(tv(title, 16f, C.TEXT, true))
    if (sub.isNotEmpty()) left.addView(tv(sub, 12f, C.SUB))
    r.addView(left, LinearLayout.LayoutParams(0, WRAP, 1f))
    r.addView(tv("›", 22f, C.ACC1, true), LinearLayout.LayoutParams(WRAP, WRAP))
    r.setOnClickListener { onClick() }
    r.press()
    val lp = LinearLayout.LayoutParams(MATCH, WRAP)
    lp.topMargin = dp(8)
    r.layoutParams = lp
    r.popIn()
    return r
}

fun Context.switchRow(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit): View {
    val r = LinearLayout(this)
    r.orientation = LinearLayout.HORIZONTAL
    r.gravity = Gravity.CENTER_VERTICAL
    r.setPadding(dp(16), dp(12), dp(16), dp(12))
    r.background = bg(C.CARD, dp(20), 1, C.LINE)
    val left = LinearLayout(this)
    left.orientation = LinearLayout.VERTICAL
    left.addView(tv(title, 16f, C.TEXT, true))
    if (sub.isNotEmpty()) left.addView(tv(sub, 12f, C.SUB))
    r.addView(left, LinearLayout.LayoutParams(0, WRAP, 1f))
    val sw = Switch(this)
    sw.isChecked = checked
    sw.tintAcc()
    sw.setOnCheckedChangeListener { _, v -> onChange(v) }
    r.addView(sw, LinearLayout.LayoutParams(WRAP, WRAP))
    val lp = LinearLayout.LayoutParams(MATCH, WRAP)
    lp.topMargin = dp(8)
    r.layoutParams = lp
    r.popIn()
    return r
}

/** Логотип в стиле TikTok: две цветные «тени» и белая буква сверху. */
fun Context.glitchLogo(text: String, sp: Float): View {
    val f = FrameLayout(this)
    val a = tv(text, sp, C.ACC1, true)
    val b = tv(text, sp, C.ACC2, true)
    val c = tv(text, sp, C.TEXT, true)
    for (x in arrayOf(a, b, c)) {
        x.gravity = Gravity.CENTER
        f.addView(x, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
    }
    val d = dp(3).toFloat()
    a.translationX = -d
    b.translationX = d
    val aa = ObjectAnimator.ofFloat(a, "translationX", -d, d)
    aa.duration = 1700
    aa.repeatCount = ValueAnimator.INFINITE
    aa.repeatMode = ValueAnimator.REVERSE
    aa.start()
    val bb = ObjectAnimator.ofFloat(b, "translationX", d, -d)
    bb.duration = 1700
    bb.repeatCount = ValueAnimator.INFINITE
    bb.repeatMode = ValueAnimator.REVERSE
    bb.start()
    return f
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

/** Медленно плывущие цветные пятна на чёрном фоне. */
class AuroraView(ctx: Context) : View(ctx) {
    private val p1 = Paint(Paint.ANTI_ALIAS_FLAG)
    private val p2 = Paint(Paint.ANTI_ALIAS_FLAG)
    private var r = 1f
    private var t = 0f
    private val anim = ValueAnimator.ofFloat(0f, 1f)

    init {
        anim.duration = 24000
        anim.repeatCount = ValueAnimator.INFINITE
        anim.interpolator = LinearInterpolator()
        anim.addUpdateListener {
            t = it.animatedValue as Float
            invalidate()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        r = max(w, h) * 0.6f
        p1.shader = RadialGradient(0f, 0f, r, C.alpha(C.ACC1, 0x38), C.alpha(C.ACC1, 0), Shader.TileMode.CLAMP)
        p2.shader = RadialGradient(0f, 0f, r, C.alpha(C.ACC2, 0x38), C.alpha(C.ACC2, 0), Shader.TileMode.CLAMP)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        anim.start()
    }

    override fun onDetachedFromWindow() {
        anim.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(C.BG)
        val w = width.toFloat()
        val h = height.toFloat()
        val a = t * 2f * Math.PI.toFloat()
        c.save()
        c.translate(w * (0.15f + 0.15f * sin(a)), h * (0.12f + 0.08f * cos(a)))
        c.drawCircle(0f, 0f, r, p1)
        c.restore()
        c.save()
        c.translate(w * (0.9f - 0.15f * sin(a)), h * (0.9f - 0.08f * cos(a)))
        c.drawCircle(0f, 0f, r, p2)
        c.restore()
    }
}

/** Анимированная «волна»: реагирует на громкость голоса. */
class WaveView(ctx: Context) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hs = FloatArray(5)
    private val target = FloatArray(5)
    private var level = 0.5f
    private var running = false
    private val handler = Handler(Looper.getMainLooper())

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            for (i in hs.indices) {
                target[i] = 0.2f + Math.random().toFloat() * 0.8f * level
                hs[i] = hs[i] + (target[i] - hs[i]) * 0.55f
            }
            invalidate()
            handler.postDelayed(this, 70L)
        }
    }

    init {
        paint.strokeCap = Paint.Cap.ROUND
        for (i in hs.indices) hs[i] = 0.2f
    }

    /** Громкость в дБ из распознавателя (примерно от -2 до 10). */
    fun level(db: Float) {
        level = ((db + 2f) / 12f).coerceIn(0.15f, 1f)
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
        paint.strokeWidth = step * 0.55f
        for (i in 0 until n) {
            paint.color = if (i % 2 == 0) C.ACC1 else C.ACC2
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
