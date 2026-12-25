package com.abobyc.assistant

import android.animation.ValueAnimator
import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

class Theme(val name: String, val a1: Int, val a2: Int, val bg: Int, val card: Int, val tile: Int, val line: Int)

/** Цвета приложения. Основа — чистый чёрный и плоские тёмные карточки; тема меняет акцент. */
object C {
    private fun h(s: String): Int = Color.parseColor(s)

    val themes = listOf(
        Theme("Мононуар", h("#FFFFFF"), h("#B8B8B8"), h("#000000"), h("#111111"), h("#1E1E1E"), h("#242424")),
        Theme("Бирюза", h("#25F4EE"), h("#7DF9FF"), h("#000000"), h("#0D1414"), h("#15231F"), h("#1D2B2A")),
        Theme("Неон", h("#FF2D95"), h("#FF7AC6"), h("#000000"), h("#140E12"), h("#251520"), h("#2E1A27")),
        Theme("Фиолет", h("#A78BFA"), h("#7C5CFF"), h("#000000"), h("#100E16"), h("#1B1730"), h("#241F3A")),
        Theme("Лайм", h("#A3E635"), h("#4ADE80"), h("#000000"), h("#10130C"), h("#1A2210"), h("#232C16")),
        Theme("Янтарь", h("#FFB020"), h("#FF7A00"), h("#000000"), h("#14110B"), h("#241C0E"), h("#2E2412")),
        Theme("Лёд", h("#7DD3FC"), h("#38BDF8"), h("#000000"), h("#0B1116"), h("#112230"), h("#172C3E")),
        Theme("Графит", h("#5B6372"), h("#2A2E37"), h("#0B0B0D"), h("#17171A"), h("#232328"), h("#2C2C32")),
        Theme("Закат", h("#FF7A59"), h("#FF2D95"), h("#000000"), h("#150E0E"), h("#271512"), h("#32191A")),
        Theme("Изумруд", h("#34D399"), h("#10B981"), h("#000000"), h("#0B1410"), h("#10261D"), h("#173528"))
    )

    var BG = h("#000000")
    var CARD = h("#111111")
    var TILE = h("#1E1E1E")
    var LINE = h("#242424")
    var ACC1 = h("#FFFFFF")
    var ACC2 = h("#B8B8B8")
    var ON_ACC = h("#000000")

    val TEXT = h("#FFFFFF")
    val SUB = h("#8E8E93")
    val MID = h("#B8B8BE")
    val OK = h("#4CD964")
    val BAD = h("#FF453A")
    val WARN = h("#FFD60A")

    val themeNames: Array<String> get() = themes.map { it.name }.toTypedArray()

    /** Насколько прозрачны карточки и кнопки, 0..85 %. 0 — сплошные. */
    var cardClear = 0

    fun applyTheme(i: Int) {
        val t = themes[i.coerceIn(0, themes.size - 1)]
        BG = t.bg
        CARD = t.card
        TILE = t.tile
        LINE = t.line
        ACC1 = t.a1
        ACC2 = t.a2
        val lum = (0.299 * Color.red(ACC1) + 0.587 * Color.green(ACC1) + 0.114 * Color.blue(ACC1)) / 255.0
        ON_ACC = if (lum > 0.55) h("#000000") else h("#FFFFFF")
    }

    fun alpha(c: Int, a: Int): Int = (c and 0x00FFFFFF) or (a shl 24)

    fun lerp(a: Int, b: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        val r = (Color.red(a) + (Color.red(b) - Color.red(a)) * k).toInt()
        val g = (Color.green(a) + (Color.green(b) - Color.green(a)) * k).toInt()
        val bl = (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * k).toInt()
        return Color.rgb(r, g, bl)
    }
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
fun Context.dpf(v: Float): Float = v * resources.displayMetrics.density

fun bg(color: Int, radiusPx: Int, strokePx: Int = 0, strokeColor: Int = 0): GradientDrawable {
    val d = GradientDrawable()
    d.shape = GradientDrawable.RECTANGLE
    d.setColor(color)
    d.cornerRadius = radiusPx.toFloat()
    if (strokePx > 0) d.setStroke(strokePx, strokeColor)
    return d
}

/** Фон карточки или плитки с настраиваемой прозрачностью. Умеет перекрашиваться на лету. */
class CardBg(private val tile: Boolean, radiusPx: Int, strokePx: Int = 0, strokeColor: Int = 0) : GradientDrawable() {
    init {
        shape = RECTANGLE
        cornerRadius = radiusPx.toFloat()
        if (strokePx > 0) setStroke(strokePx, strokeColor)
        refresh()
    }

    fun refresh() {
        setColor(C.alpha(if (tile) C.TILE else C.CARD, 255 * (100 - C.cardClear) / 100))
    }
}

/** Перекрашивает все карточки внутри view, не пересоздавая экран. */
fun refreshCardBg(v: View) {
    (v.background as? CardBg)?.refresh()
    if (v is ViewGroup) for (i in 0 until v.childCount) refreshCardBg(v.getChildAt(i))
}

fun grad(c1: Int, c2: Int, radiusPx: Int): GradientDrawable {
    val d = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(c1, c2))
    d.shape = GradientDrawable.RECTANGLE
    d.cornerRadius = radiusPx.toFloat()
    return d
}

fun Context.tv(text: String, sp: Float = 15f, color: Int = C.TEXT, bold: Boolean = false): TextView {
    val t = TextView(this)
    t.text = L.tr(text)
    t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
    t.setTextColor(color)
    if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD)
    return t
}

fun Context.lp(w: Int, h: Int, weight: Float = 0f): LinearLayout.LayoutParams =
    if (weight > 0f) LinearLayout.LayoutParams(w, h, weight) else LinearLayout.LayoutParams(w, h)

fun Context.ico(name: String, sizeDp: Int, tint: Int = C.TEXT): IconView = IconView(this, name, tint)

/** Желейное нажатие, волна от пальца, искры и трюк значка. */
fun View.press() {
    setOnTouchListener { v, e ->
        val a = e.actionMasked
        if (a == MotionEvent.ACTION_DOWN) {
            v.animate().cancel()
            if (Fx.reduce) v.animate().alpha(0.7f).setDuration(60).start()
            else v.animate().scaleX(0.95f).scaleY(0.89f).alpha(0.92f).setStartDelay(0).setDuration(90)
                .setInterpolator(DecelerateInterpolator()).start()
        } else if (a == MotionEvent.ACTION_UP) {
            if (Fx.reduce) v.animate().alpha(1f).setDuration(100).start()
            else v.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(420).setInterpolator(OvershootInterpolator(5f)).start()
            if (e.x >= 0f && e.x <= v.width.toFloat() && e.y >= 0f && e.y <= v.height.toFloat()) {
                Fx.tick(v)
                Juice.burst(v, e.x, e.y, v.background is LiquidBg)
                Juice.kick(v)
            }
        } else if (a == MotionEvent.ACTION_CANCEL) {
            v.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(140).start()
        }
        false
    }
}

private var popCounter = 0

/** Плавное появление снизу. */
fun View.popIn(extraDelay: Long = 0L) {
    alpha = 0f
    val d = (popCounter % 8) * 28L + extraDelay
    popCounter++
    if (Fx.reduce) {
        animate().alpha(1f).setStartDelay(d).setDuration(120).start()
        return
    }
    translationY = 14f * resources.displayMetrics.density
    scaleX = 0.97f
    scaleY = 0.97f
    animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setStartDelay(d).setDuration(300)
        .setInterpolator(DecelerateInterpolator(1.4f)).start()
}

/** Крупный заголовок экрана. */
fun Context.screenTitle(text: String): TextView {
    val t = tv(text, 32f, C.TEXT, true)
    t.setPadding(dp(4), dp(8), 0, dp(8))
    return t
}

/** Серая подпись раздела. */
fun Context.sectionLabel(text: String): TextView {
    val t = tv(text, 14f, C.SUB, true)
    t.setPadding(dp(8), dp(22), 0, dp(8))
    return t
}

fun Context.hintText(text: String): TextView {
    val t = tv(text, 13f, C.SUB)
    t.setPadding(dp(8), dp(6), dp(8), dp(6))
    t.setLineSpacing(0f, 1.1f)
    return t
}

// ---------- переключатель, галочка, радио ----------

class ToggleView(ctx: Context, checked: Boolean, private val onChange: (Boolean) -> Unit) : View(ctx) {
    var on = checked
        private set
    private var t = if (checked) 1f else 0f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var anim: ValueAnimator? = null

    init {
        setOnClickListener { toggle() }
    }

    fun toggle() {
        on = !on
        animateTo(if (on) 1f else 0f)
        Fx.tick(this)
        if (on) Juice.burst(this, width * 0.75f, height / 2f, true)
        onChange(on)
    }

    fun setOn(v: Boolean) {
        on = v
        t = if (v) 1f else 0f
        invalidate()
    }

    private fun animateTo(target: Float) {
        anim?.cancel()
        val a = ValueAnimator.ofFloat(t, target)
        a.duration = if (Fx.reduce) 120L else 380L
        if (!Fx.reduce) a.interpolator = OvershootInterpolator(2.2f)
        a.addUpdateListener {
            t = it.animatedValue as Float
            invalidate()
        }
        a.start()
        anim = a
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(context.dp(54), context.dp(34))
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val k = t.coerceIn(0f, 1f)
        p.style = Paint.Style.FILL
        p.shader = null
        p.color = Color.parseColor("#2C2C2E")
        val all = RectF(0f, 0f, w, h)
        c.drawRoundRect(all, h / 2f, h / 2f, p)
        if (k > 0f) {
            p.shader = LinearGradient(0f, 0f, w, 0f, neon(), null, Shader.TileMode.CLAMP)
            p.alpha = (255 * k).toInt()
            c.drawRoundRect(all, h / 2f, h / 2f, p)
            p.shader = null
        }
        // кружок тянется, как капля, пока летит
        val r = h / 2f - context.dpf(5f) + context.dpf(1.5f) * k
        val stretch = sin(k * Math.PI.toFloat()) * context.dpf(7f)
        val cx = (h / 2f + (w - h) * t).coerceIn(r + stretch / 2f, w - r - stretch / 2f)
        p.color = C.lerp(Color.parseColor("#9A9AA0"), Color.WHITE, k)
        c.drawRoundRect(RectF(cx - r - stretch / 2f, h / 2f - r, cx + r + stretch / 2f, h / 2f + r), r, r, p)
    }
}

class CheckView(ctx: Context, checked: Boolean, private val onChange: (Boolean) -> Unit) : View(ctx) {
    var on = checked
        private set
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val chk = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        setOnClickListener {
            on = !on
            invalidate()
            Fx.tick(this)
            if (on) {
                Fx.bounce(this)
                Juice.burst(this, width / 2f, height / 2f, true)
            }
            onChange(on)
        }
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(context.dp(30), context.dp(30))
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val r = RectF(context.dpf(1.5f), context.dpf(1.5f), w - context.dpf(1.5f), w - context.dpf(1.5f))
        if (on) {
            p.style = Paint.Style.FILL
            p.shader = LinearGradient(0f, 0f, w, w, neon(), null, Shader.TileMode.CLAMP)
            c.drawRoundRect(r, context.dpf(8f), context.dpf(8f), p)
            p.shader = null
            chk.style = Paint.Style.STROKE
            chk.strokeWidth = context.dpf(2.4f)
            chk.strokeCap = Paint.Cap.ROUND
            chk.strokeJoin = Paint.Join.ROUND
            chk.color = Color.BLACK
            val pa = android.graphics.Path()
            pa.moveTo(w * 0.27f, w * 0.52f)
            pa.lineTo(w * 0.43f, w * 0.68f)
            pa.lineTo(w * 0.74f, w * 0.34f)
            c.drawPath(pa, chk)
        } else {
            p.style = Paint.Style.FILL
            p.color = Color.parseColor("#2A2A2D")
            c.drawRoundRect(r, context.dpf(8f), context.dpf(8f), p)
            p.style = Paint.Style.STROKE
            p.strokeWidth = context.dpf(1.5f)
            p.color = Color.parseColor("#4A4A50")
            c.drawRoundRect(r, context.dpf(8f), context.dpf(8f), p)
        }
    }
}

class RadioView(ctx: Context, var checked: Boolean) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    fun set(v: Boolean) {
        checked = v
        invalidate()
        if (v) Fx.pop(this)
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(context.dp(30), context.dp(30))
    }

    override fun onDraw(c: Canvas) {
        val w = width / 2f
        p.style = Paint.Style.STROKE
        p.strokeWidth = context.dpf(2f)
        p.color = if (checked) neon()[0] else Color.parseColor("#6A6A70")
        c.drawCircle(w, w, w - context.dpf(3f), p)
        if (checked) {
            p.style = Paint.Style.FILL
            p.color = neon()[2]
            c.drawCircle(w, w, w - context.dpf(8f), p)
        }
    }
}

// ---------- строки и карточки ----------

fun Context.iconTile(name: String, sizeDp: Int = 46): View {
    val f = FrameLayout(this)
    val colors = neon()
    val tint = colors[(name.hashCode() and 0x7fffffff) % (colors.size - 1)]
    val tile = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Fx.mix(C.TILE, tint, 0.38f), C.TILE))
    tile.cornerRadius = dp(16).toFloat()
    tile.setStroke(dp(1), Fx.withAlpha(tint, 90))
    f.background = tile
    val i = IconView(this, name, C.TEXT)
    f.addView(i, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
    f.layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    return f
}

/** Одна строка меню: плитка со значком, заголовок, пояснение и что-то справа. */
fun Context.row(icon: String?, title: String, sub: String?, trailing: View?, onClick: (() -> Unit)?): View {
    val r = LinearLayout(this)
    r.orientation = LinearLayout.HORIZONTAL
    r.gravity = Gravity.CENTER_VERTICAL
    r.setPadding(dp(14), dp(12), dp(14), dp(12))
    if (icon != null) {
        val t = iconTile(icon)
        r.addView(t)
    }
    val col = LinearLayout(this)
    col.orientation = LinearLayout.VERTICAL
    val tt = tv(title, 17f, C.TEXT, true)
    col.addView(tt)
    if (!sub.isNullOrEmpty()) {
        val s = tv(sub, 13.5f, C.SUB)
        s.setLineSpacing(0f, 1.08f)
        s.setPadding(0, dp(2), 0, 0)
        col.addView(s)
    }
    val cl = LinearLayout.LayoutParams(0, WRAP, 1f)
    cl.leftMargin = if (icon != null) dp(14) else dp(4)
    r.addView(col, cl)
    if (trailing != null) {
        val lp = trailing.layoutParams
        val tl = if (lp != null && lp.width > 0 && lp.height > 0) LinearLayout.LayoutParams(lp.width, lp.height) else LinearLayout.LayoutParams(WRAP, WRAP)
        tl.leftMargin = dp(10)
        r.addView(trailing, tl)
    }
    if (onClick != null) {
        r.setOnClickListener { onClick() }
        r.press()
    }
    return r
}

fun Context.chevron(): View {
    val v = IconView(this, "chev", C.SUB)
    v.layoutParams = LinearLayout.LayoutParams(dp(20), dp(20))
    return v
}

fun Context.menuRow(icon: String?, title: String, sub: String?, onClick: () -> Unit): View =
    row(icon, title, sub, chevron(), onClick)

fun Context.valueRow(icon: String?, title: String, value: String, onClick: () -> Unit): View {
    val box = LinearLayout(this)
    box.orientation = LinearLayout.HORIZONTAL
    box.gravity = Gravity.CENTER_VERTICAL
    val v = tv(value, 14f, C.SUB)
    v.maxWidth = (resources.displayMetrics.widthPixels * 0.34f).toInt()
    v.maxLines = 1
    v.ellipsize = android.text.TextUtils.TruncateAt.END
    box.addView(v)
    val cv = chevron()
    val cl = LinearLayout.LayoutParams(dp(20), dp(20))
    cl.leftMargin = dp(4)
    box.addView(cv, cl)
    return row(icon, title, null, box, onClick)
}

fun Context.toggleRow(icon: String?, title: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit): View {
    val tg = ToggleView(this, checked, onChange)
    val r = row(icon, title, sub, tg, null)
    r.setOnClickListener { tg.toggle() }
    r.press()
    return r
}

fun Context.checkRow(icon: String?, title: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit, badge: String? = null): View {
    val cv = CheckView(this, checked, onChange)
    val r = row(icon, title, sub, cv, null)
    r.setOnClickListener { cv.performClick() }
    if (badge != null) {
        val col = (r as LinearLayout).getChildAt(if (icon != null) 1 else 0) as LinearLayout
        col.removeViewAt(0)
        val hl = LinearLayout(this)
        hl.orientation = LinearLayout.HORIZONTAL
        hl.gravity = Gravity.CENTER_VERTICAL
        hl.addView(tv(title, 17f, C.TEXT, true))
        val b = tv(badge, 11f, Color.parseColor("#FFD60A"), true)
        b.setPadding(dp(8), dp(2), dp(8), dp(2))
        b.background = bg(Color.parseColor("#33FFD60A"), dp(8))
        val bl = LinearLayout.LayoutParams(WRAP, WRAP)
        bl.leftMargin = dp(8)
        hl.addView(b, bl)
        col.addView(hl, 0)
    }
    return r
}

/** Карточка, в которой строки разделены тонкими линиями. */
fun Context.group(rows: List<View>): LinearLayout {
    val g = LinearLayout(this)
    g.orientation = LinearLayout.VERTICAL
    g.background = CardBg(false, dp(28))
    g.setPadding(0, dp(4), 0, dp(4))
    for ((i, r) in rows.withIndex()) {
        if (i > 0) {
            val d = View(this)
            d.setBackgroundColor(C.LINE)
            val dl = LinearLayout.LayoutParams(MATCH, 1)
            dl.leftMargin = dp(76)
            g.addView(d, dl)
        }
        g.addView(r, LinearLayout.LayoutParams(MATCH, WRAP))
    }
    val gl = LinearLayout.LayoutParams(MATCH, WRAP)
    gl.topMargin = dp(8)
    g.layoutParams = gl
    return g
}

fun Context.group(vararg rows: View): LinearLayout = group(rows.toList())

/** Отдельная карточка с произвольным содержимым. */
fun Context.card(content: View, padDp: Int = 16): LinearLayout {
    val g = LinearLayout(this)
    g.orientation = LinearLayout.VERTICAL
    g.background = CardBg(false, dp(28))
    g.setPadding(dp(padDp), dp(padDp), dp(padDp), dp(padDp))
    g.addView(content, LinearLayout.LayoutParams(MATCH, WRAP))
    val gl = LinearLayout.LayoutParams(MATCH, WRAP)
    gl.topMargin = dp(8)
    g.layoutParams = gl
    return g
}

/** Светлая «таблетка»-кнопка. */
fun Context.pillBtn(text: String, icon: String?, filled: Boolean = true, onClick: () -> Unit): View {
    val r = LinearLayout(this)
    r.orientation = LinearLayout.HORIZONTAL
    r.gravity = Gravity.CENTER
    r.setPadding(dp(22), dp(14), dp(24), dp(14))
    r.background = LiquidBg(dp(30).toFloat(), !filled)
    if (icon != null) {
        val i = IconView(this, icon, if (filled) C.ON_ACC else C.TEXT)
        val il = LinearLayout.LayoutParams(dp(22), dp(22))
        il.rightMargin = dp(10)
        r.addView(i, il)
    }
    r.addView(tv(text, 17f, if (filled) C.ON_ACC else C.TEXT, true))
    r.setOnClickListener { onClick() }
    r.press()
    return r
}

fun Context.circleBtn(icon: String, sizeDp: Int, filled: Boolean, onClick: () -> Unit): View {
    val f = FrameLayout(this)
    f.background = LiquidBg(dp(sizeDp / 2).toFloat(), !filled)
    val i = IconView(this, icon, if (filled) C.ON_ACC else C.TEXT)
    f.addView(i, FrameLayout.LayoutParams(dp(sizeDp / 2 + 2), dp(sizeDp / 2 + 2), Gravity.CENTER))
    f.layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    f.setOnClickListener { onClick() }
    f.press()
    return f
}

/** Ползунок с подписью. */
fun Context.sliderRow(title: String, min: Int, max: Int, value: Int, fmt: (Int) -> String, onChange: (Int) -> Unit): View {
    val box = LinearLayout(this)
    box.orientation = LinearLayout.VERTICAL
    box.setPadding(dp(18), dp(12), dp(18), dp(10))
    val head = LinearLayout(this)
    head.orientation = LinearLayout.HORIZONTAL
    val t = tv(title, 16f, C.TEXT, true)
    head.addView(t, LinearLayout.LayoutParams(0, WRAP, 1f))
    val v = tv(fmt(value), 14f, C.SUB)
    head.addView(v)
    box.addView(head)
    val sb = SeekBar(this)
    sb.max = max - min
    Juice.slider(sb)
    sb.progress = (value - min).coerceIn(0, max - min)
    sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
            v.text = fmt(progress + min)
            if (fromUser) onChange(progress + min)
        }

        override fun onStartTrackingTouch(bar: SeekBar?) {}
        override fun onStopTrackingTouch(bar: SeekBar?) {}
    })
    box.addView(sb, LinearLayout.LayoutParams(MATCH, WRAP))
    return box
}

/** Выбор из нескольких вариантов чипами в одной карточке. */
fun Context.chipsRow(title: String, options: List<String>, current: Int, onPick: (Int) -> Unit): View {
    val box = LinearLayout(this)
    box.orientation = LinearLayout.VERTICAL
    box.setPadding(dp(18), dp(12), dp(18), dp(12))
    box.addView(tv(title, 16f, C.TEXT, true))
    val hs = android.widget.HorizontalScrollView(this)
    hs.isHorizontalScrollBarEnabled = false
    val line = LinearLayout(this)
    line.orientation = LinearLayout.HORIZONTAL
    line.setPadding(0, dp(10), 0, 0)
    val chips = ArrayList<TextView>()
    for ((i, o) in options.withIndex()) {
        val c = tv(o, 14f, C.TEXT, true)
        c.setPadding(dp(16), dp(9), dp(16), dp(9))
        chips.add(c)
        val l = LinearLayout.LayoutParams(WRAP, WRAP)
        l.rightMargin = dp(8)
        line.addView(c, l)
    }
    fun paint(sel: Int) {
        for ((i, c) in chips.withIndex()) {
            val on = i == sel
            c.background = if (on) LiquidBg(dp(20).toFloat()) else CardBg(true, dp(20), 1, C.LINE)
            c.setTextColor(if (on) C.ON_ACC else C.TEXT)
        }
    }
    paint(current)
    for ((i, c) in chips.withIndex()) {
        c.setOnClickListener {
            paint(i)
            Fx.pop(c)
            onPick(i)
        }
        c.press()
    }
    hs.addView(line, FrameLayout.LayoutParams(WRAP, WRAP))
    box.addView(hs, LinearLayout.LayoutParams(MATCH, WRAP))
    return box
}

// ---------- диалоги ----------

fun Context.sheet(titleText: String?, build: (LinearLayout, () -> Unit) -> Unit): Dialog {
    val d = Dialog(this)
    d.requestWindowFeature(Window.FEATURE_NO_TITLE)
    val box = LinearLayout(this)
    box.orientation = LinearLayout.VERTICAL
    box.setPadding(dp(22), dp(22), dp(22), dp(18))
    box.background = bg(C.CARD, dp(30), 1, C.LINE)
    if (titleText != null) {
        val t = tv(titleText, 21f, C.TEXT, true)
        t.setPadding(0, 0, 0, dp(10))
        box.addView(t)
    }
    build(box) { d.dismiss() }
    d.setContentView(box)
    d.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
    d.window?.setLayout((resources.displayMetrics.widthPixels * 0.92f).toInt(), WindowManager.LayoutParams.WRAP_CONTENT)
    d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    d.show()
    return d
}

fun Context.field(hint: String, init: String, multi: Boolean = false): EditText {
    val et = EditText(this)
    et.hint = L.tr(hint)
    et.setText(init)
    et.setHintTextColor(C.SUB)
    et.setTextColor(C.TEXT)
    et.textSize = 16f
    et.background = CardBg(true, dp(18))
    et.setPadding(dp(16), dp(13), dp(16), dp(13))
    if (multi) {
        et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        et.minLines = 3
        et.gravity = Gravity.TOP
    } else {
        et.setSingleLine(true)
    }
    return et
}

fun Context.dialogButtons(box: LinearLayout, ok: String, cancel: String?, dismiss: () -> Unit, onOk: () -> Unit, neutral: String? = null, onNeutral: (() -> Unit)? = null) {
    val row = LinearLayout(this)
    row.orientation = LinearLayout.HORIZONTAL
    row.gravity = Gravity.END or Gravity.CENTER_VERTICAL
    row.setPadding(0, dp(16), 0, 0)
    if (neutral != null && onNeutral != null) {
        val n = tv(neutral, 15f, C.BAD, true)
        n.setPadding(dp(8), dp(10), dp(14), dp(10))
        n.setOnClickListener {
            dismiss()
            onNeutral()
        }
        n.press()
        row.addView(n, LinearLayout.LayoutParams(0, WRAP, 1f))
    }
    if (cancel != null) {
        val c = tv(cancel, 15f, C.SUB, true)
        c.setPadding(dp(16), dp(10), dp(16), dp(10))
        c.setOnClickListener { dismiss() }
        c.press()
        row.addView(c)
    }
    val b = tv(ok, 15f, C.ON_ACC, true)
    b.setPadding(dp(22), dp(11), dp(22), dp(11))
    b.background = LiquidBg(dp(22).toFloat())
    b.setOnClickListener {
        dismiss()
        onOk()
    }
    b.press()
    row.addView(b)
    box.addView(row)
}

fun Context.inputDialog(title: String, hint: String, init: String, multi: Boolean = false, ok: String = "Сохранить", onOk: (String) -> Unit) {
    sheet(title) { box, dismiss ->
        val et = field(hint, init, multi)
        box.addView(et, LinearLayout.LayoutParams(MATCH, WRAP))
        dialogButtons(box, ok, "Отмена", dismiss, { onOk(et.text.toString().trim()) })
    }
}

fun Context.confirmDialog(title: String, text: String, ok: String, onOk: () -> Unit) {
    sheet(title) { box, dismiss ->
        val m = tv(text, 15f, C.MID)
        m.setLineSpacing(0f, 1.1f)
        box.addView(m)
        dialogButtons(box, ok, "Отмена", dismiss, onOk)
    }
}

fun Context.choiceDialog(title: String, options: List<String>, current: Int, onPick: (Int) -> Unit) {
    sheet(title) { box, dismiss ->
        val sc = ScrollView(this)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        for ((i, o) in options.withIndex()) {
            val on = i == current
            val r = LinearLayout(this)
            r.orientation = LinearLayout.HORIZONTAL
            r.gravity = Gravity.CENTER_VERTICAL
            r.setPadding(dp(14), dp(13), dp(14), dp(13))
            r.background = if (on) LiquidBg(dp(18).toFloat(), true) else bg(C.alpha(C.TEXT, 14), dp(18))
            val red = o.startsWith("Удалить")
            val color = if (red) 0xFFFF6B6B.toInt() else C.TEXT
            // в списке действий (без выбранного пункта) у каждого свой значок
            if (current < 0) {
                val name = when {
                    red -> "trash"
                    o.startsWith("Копир") || o.startsWith("Скопир") -> "copy"
                    o.startsWith("Поделиться") -> "share"
                    o.startsWith("Запомнить") -> "brain"
                    o.startsWith("Озвуч") || o.startsWith("Прочитать") -> "volume"
                    o.startsWith("Измен") || o.startsWith("Редакт") || o.startsWith("Переимен") -> "pencil"
                    o.startsWith("Повтор") -> "refresh"
                    o.startsWith("Сохран") || o.startsWith("Скачать") -> "download"
                    title == "Контакт" -> "user"
                    else -> "chev"
                }
                val iv = IconView(this, name, if (red) color else C.ACC1)
                val il = LinearLayout.LayoutParams(dp(22), dp(22))
                il.rightMargin = dp(14)
                r.addView(iv, il)
            }
            r.addView(tv(o, 16f, color, on), LinearLayout.LayoutParams(0, WRAP, 1f))
            if (on) r.addView(IconView(this, "check", C.ACC1), LinearLayout.LayoutParams(dp(20), dp(20)))
            r.setOnClickListener {
                dismiss()
                onPick(i)
            }
            r.press()
            val rl = LinearLayout.LayoutParams(MATCH, WRAP)
            rl.topMargin = dp(8)
            col.addView(r, rl)
        }
        sc.addView(col, FrameLayout.LayoutParams(MATCH, WRAP))
        box.addView(sc, LinearLayout.LayoutParams(MATCH, WRAP))
    }
}

// ---------- текст ответов ----------

/** Лёгкая разметка ответов ИИ: **жирный**, списки через «•». */
/** Формулы LaTeX → обычные символы. Блоки кода не трогаем. */
fun plainMath(x: String): String {
    if (x.contains("```") || !(x.contains("\\(") || x.contains("\\[") || x.contains("\\frac") || x.contains("\\sqrt"))) return x
    var s = x.replace("\\[", "").replace("\\]", "").replace("\\(", "").replace("\\)", "").replace("$$", "")
    val frac = Regex("\\\\[dt]?frac\\{([^{}]*)\\}\\{([^{}]*)\\}")
    val root = Regex("\\\\sqrt\\{([^{}]*)\\}")
    fun wrap(v: String) = if (v.any { it in "+- " }) "($v)" else v
    repeat(4) {
        s = root.replace(s) { "√" + wrap(it.groupValues[1]) }
        s = frac.replace(s) { wrap(it.groupValues[1]) + "/" + wrap(it.groupValues[2]) }
    }
    for ((a, b) in listOf("\\cdot" to "·", "\\times" to "×", "\\pm" to "±", "\\leq" to "≤", "\\geq" to "≥", "\\neq" to "≠",
        "\\approx" to "≈", "\\angle" to "∠", "\\triangle" to "△", "\\circ" to "°", "\\pi" to "π", "\\perp" to "⊥", "\\parallel" to "∥",
        "\\left" to "", "\\right" to "", "^°" to "°", "^{2}" to "²", "^2" to "²", "^{3}" to "³", "^3" to "³", "\\," to " ")) s = s.replace(a, b)
    return s.replace(Regex("\\\\text\\{([^{}]*)\\}"), "$1").replace(Regex("\n{3,}"), "\n\n").trim()
}

fun md(s0: String): CharSequence {
    val s = plainMath(s0).replace(Regex("(?m)^#+\\s*"), "").replace(Regex("(?m)^[-*]\\s+"), "• ")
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

// ---------- фон и волна ----------

/** Мягкое свечение вместо чистого чёрного (по желанию в «Оформлении»). */
class AuroraView(ctx: Context) : View(ctx) {
    private val p1 = Paint(Paint.ANTI_ALIAS_FLAG)
    private val p2 = Paint(Paint.ANTI_ALIAS_FLAG)
    private var r = 1f
    private var t = 0f
    private val anim = ValueAnimator.ofFloat(0f, 1f)

    init {
        anim.duration = 28000
        anim.repeatCount = ValueAnimator.INFINITE
        anim.interpolator = LinearInterpolator()
        anim.addUpdateListener {
            t = it.animatedValue as Float
            invalidate()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        r = max(w, h) * 0.65f
        p1.shader = RadialGradient(0f, 0f, r, C.alpha(C.ACC1, 0x1C), C.alpha(C.ACC1, 0), Shader.TileMode.CLAMP)
        p2.shader = RadialGradient(0f, 0f, r, C.alpha(C.ACC2, 0x18), C.alpha(C.ACC2, 0), Shader.TileMode.CLAMP)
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

/** Анимированный индикатор голоса. style: 0 столбики, 1 точки, 2 кольцо. */
class WaveView(ctx: Context) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hs = FloatArray(5)
    private val target = FloatArray(5)
    private var level = 0.5f
    private var running = false
    private var phase = 0f
    private val handler = Handler(Looper.getMainLooper())
    var style = 0
    var color = C.ACC1

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            for (i in hs.indices) {
                target[i] = 0.2f + Math.random().toFloat() * 0.8f * level
                hs[i] = hs[i] + (target[i] - hs[i]) * 0.55f
            }
            phase += 0.18f
            invalidate()
            handler.postDelayed(this, 60L)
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
        handler.removeCallbacks(tick)
        for (i in hs.indices) hs[i] = 0.2f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val n = hs.size
        paint.color = color
        when (style) {
            1 -> {
                paint.style = Paint.Style.FILL
                val step = w / n
                for (i in 0 until n) {
                    val rr = step * (0.18f + 0.22f * hs[i])
                    canvas.drawCircle(step * i + step / 2f, h / 2f, rr, paint)
                }
            }
            2 -> {
                val rr = minOf(w, h) / 2f
                val k = (level * 0.5f + 0.5f * hs[0])
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = rr * 0.16f
                canvas.drawCircle(w / 2f, h / 2f, rr * (0.45f + 0.4f * k), paint)
                paint.alpha = 90
                canvas.drawCircle(w / 2f, h / 2f, rr * (0.6f + 0.4f * ((phase % 1f))), paint)
                paint.alpha = 255
            }
            else -> {
                paint.style = Paint.Style.STROKE
                val step = w / n
                paint.strokeWidth = step * 0.5f
                for (i in 0 until n) {
                    val x = step * i + step / 2f
                    val len = h * hs[i]
                    canvas.drawLine(x, h / 2f - len / 2f, x, h / 2f + len / 2f, paint)
                }
            }
        }
    }

    override fun onDetachedFromWindow() {
        running = false
        super.onDetachedFromWindow()
    }
}

/** Плавающая нижняя панель: четыре вкладки и круглая кнопка ассистента по центру. */
class NavBar(ctx: Context, private val onTab: (Int) -> Unit, private val onCenter: () -> Unit, private val onCenterLong: () -> Unit) : FrameLayout(ctx) {
    private val labels = arrayOf("Чаты", "Вызов", "", "Сценарии", "Профиль")
    private val icons = arrayOf("chat", "mic", "", "layers", "user")
    private val items = ArrayList<LinearLayout>()
    private val iconViews = ArrayList<IconView?>()
    private val textViews = ArrayList<TextView?>()
    private var sel = 0

    init {
        val bar = LinearLayout(ctx)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.background = bg(Color.parseColor("#0E0E0F"), ctx.dp(40), 1, Color.parseColor("#2A2A2D"))
        bar.setPadding(ctx.dp(8), ctx.dp(8), ctx.dp(8), ctx.dp(8))
        for (i in 0 until 5) {
            val cell = LinearLayout(ctx)
            cell.orientation = LinearLayout.VERTICAL
            cell.gravity = Gravity.CENTER
            if (i == 2) {
                val circle = FrameLayout(ctx)
                circle.background = Fx.accBg(ctx.dp(40))
                val lg = LogoView(ctx, C.ON_ACC)
                circle.addView(lg, FrameLayout.LayoutParams(ctx.dp(44), ctx.dp(44), Gravity.CENTER))
                circle.setOnClickListener { onCenter() }
                circle.setOnLongClickListener {
                    onCenterLong()
                    true
                }
                circle.press()
                val cl = LinearLayout.LayoutParams(ctx.dp(66), ctx.dp(66))
                cl.leftMargin = ctx.dp(6)
                cl.rightMargin = ctx.dp(6)
                bar.addView(circle, cl)
                items.add(cell)
                iconViews.add(null)
                textViews.add(null)
                continue
            }
            cell.setPadding(0, ctx.dp(8), 0, ctx.dp(7))
            val ic = IconView(ctx, icons[i], C.SUB)
            cell.addView(ic, LinearLayout.LayoutParams(ctx.dp(25), ctx.dp(25)))
            val tx = ctx.tv(labels[i], 11.5f, C.SUB, true)
            tx.gravity = Gravity.CENTER
            tx.setPadding(0, ctx.dp(3), 0, 0)
            cell.addView(tx)
            val idx = i
            cell.setOnClickListener { onTab(idx) }
            cell.press()
            bar.addView(cell, LinearLayout.LayoutParams(0, WRAP, 1f))
            items.add(cell)
            iconViews.add(ic)
            textViews.add(tx)
        }
        val fl = LayoutParams(MATCH, WRAP)
        fl.leftMargin = ctx.dp(14)
        fl.rightMargin = ctx.dp(14)
        fl.bottomMargin = ctx.dp(10)
        addView(bar, fl)
        select(0)
    }

    fun select(i: Int) {
        val prev = sel
        sel = i
        for (k in items.indices) {
            if (k == 2) continue
            val on = k == i
            iconViews[k]?.set(icons[k], if (on) C.TEXT else C.SUB)
            textViews[k]?.setTextColor(if (on) C.TEXT else C.SUB)
            items[k].background = if (on) {
                bg(
                    Fx.mix(Color.parseColor("#1C1C1F"), C.ACC1, 0.14f), context.dp(30), 1,
                    Fx.mix(Color.parseColor("#3A3A3F"), C.ACC1, 0.35f)
                )
            } else null
            if (on && prev != i) iconViews[k]?.let { Fx.bounce(it) }
        }
    }
}
