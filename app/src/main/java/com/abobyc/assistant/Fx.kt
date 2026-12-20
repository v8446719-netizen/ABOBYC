package com.abobyc.assistant

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator

/** Красота: анимации, отклик, градиенты. Можно упростить или выключить в настройках. */
object Fx {
    @Volatile
    var reduce = false

    @Volatile
    var haptics = true

    fun load(prefs: Prefs) {
        reduce = prefs.reduceMotion
        haptics = prefs.haptics
    }

    fun tick(v: View) {
        if (!haptics) return
        try {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        } catch (e: Exception) {
        }
    }

    fun mix(a: Int, b: Int, k: Float): Int {
        val r = (Color.red(a) + (Color.red(b) - Color.red(a)) * k).toInt()
        val g = (Color.green(a) + (Color.green(b) - Color.green(a)) * k).toInt()
        val bl = (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * k).toInt()
        return Color.rgb(r, g, bl)
    }

    fun lighten(c: Int, k: Float): Int = mix(c, Color.WHITE, k)

    fun withAlpha(c: Int, a: Int): Int = Color.argb(a, Color.red(c), Color.green(c), Color.blue(c))

    /** Фон экрана с мягким свечением акцентного цвета сверху. */
    fun glowBg(): Drawable {
        val top = mix(C.BG, C.ACC1, 0.13f)
        return GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, C.BG, C.BG))
    }

    /** Градиентная заливка кнопок акцентного цвета. */
    fun accBg(radiusPx: Int): Drawable {
        val g = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(lighten(C.ACC1, 0.22f), C.ACC1))
        g.cornerRadius = radiusPx.toFloat()
        return g
    }

    /** Круглое свечение за логотипом. */
    fun halo(radiusPx: Int): Drawable {
        val g = GradientDrawable()
        g.shape = GradientDrawable.OVAL
        g.gradientType = GradientDrawable.RADIAL_GRADIENT
        g.gradientRadius = radiusPx.toFloat()
        g.colors = intArrayOf(withAlpha(C.ACC1, 70), withAlpha(C.ACC1, 0))
        return g
    }

    /** Короткий «прыжок» значка. */
    fun bounce(v: View) {
        if (reduce) return
        v.animate().cancel()
        v.animate().scaleX(1.25f).scaleY(1.25f).setDuration(110).withEndAction {
            v.animate().scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(OvershootInterpolator(3f)).start()
        }.start()
    }

    /** Появление с пружинкой (например, смена кнопки отправки). */
    fun pop(v: View) {
        if (reduce) return
        v.scaleX = 0.6f
        v.scaleY = 0.6f
        v.alpha = 0.4f
        v.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(240).setInterpolator(OvershootInterpolator(2.4f)).start()
    }

    /** Постоянное мягкое «дыхание». */
    fun breathe(v: View) {
        if (reduce) return
        val a = ValueAnimator.ofFloat(1f, 1.07f)
        a.duration = 1800
        a.repeatMode = ValueAnimator.REVERSE
        a.repeatCount = ValueAnimator.INFINITE
        a.interpolator = AccelerateDecelerateInterpolator()
        a.addUpdateListener {
            val x = it.animatedValue as Float
            v.scaleX = x
            v.scaleY = x
        }
        v.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(x: View) {
                if (!a.isStarted) a.start()
            }

            override fun onViewDetachedFromWindow(x: View) {
                a.cancel()
            }
        })
    }

    /** Новое сообщение выезжает: своё справа, чужое снизу. */
    fun enter(v: View, fromRight: Boolean) {
        v.alpha = 0f
        if (reduce) {
            v.animate().alpha(1f).setDuration(120).start()
            return
        }
        val d = v.resources.displayMetrics.density
        if (fromRight) v.translationX = 28f * d else v.translationY = 14f * d
        v.scaleX = 0.97f
        v.scaleY = 0.97f
        v.animate().alpha(1f).translationX(0f).translationY(0f).scaleX(1f).scaleY(1f)
            .setDuration(280).setInterpolator(OvershootInterpolator(1.1f)).start()
    }
}

/** Три прыгающие точки: ассистент думает. */
class DotsView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var t = 0f
    private val anim = ValueAnimator.ofFloat(0f, 1f)

    init {
        anim.duration = 900
        anim.repeatCount = ValueAnimator.INFINITE
        anim.interpolator = LinearInterpolator()
        anim.addUpdateListener {
            t = it.animatedValue as Float
            invalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!Fx.reduce) anim.start()
    }

    override fun onDetachedFromWindow() {
        anim.cancel()
        super.onDetachedFromWindow()
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(context.dp(48), context.dp(26))
    }

    override fun onDraw(c: Canvas) {
        p.color = C.SUB
        val r = context.dp(3).toFloat()
        for (i in 0 until 3) {
            val ph = (t + (2 - i) * 0.18f) % 1f
            val lift = if (Fx.reduce) 0.5f else Math.sin(ph * Math.PI).toFloat()
            val y = height / 2f - lift * context.dp(5)
            p.alpha = (110 + 145 * lift).toInt()
            c.drawCircle(width / 2f + (i - 1) * context.dp(11), y, r + lift * context.dp(1), p)
        }
    }
}
