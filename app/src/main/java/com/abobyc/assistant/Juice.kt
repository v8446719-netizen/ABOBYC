package com.abobyc.assistant

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.SeekBar
import kotlin.math.cos
import kotlin.math.sin

private val density: Float get() = Resources.getSystem().displayMetrics.density

/** Цвета неона: у чёрно-белых тем голографические, у остальных свои. */
fun neon(): IntArray {
    val hsv = FloatArray(3)
    Color.colorToHSV(C.ACC1, hsv)
    // тёмный графит: серебряная кромка, иначе её не видно
    if (hsv[1] < 0.3f && hsv[2] < 0.5f) return intArrayOf(
        0xFF6B7280.toInt(), 0xFFD1D5DB.toInt(), 0xFF374151.toInt(), 0xFF9CA3AF.toInt(), 0xFF6B7280.toInt()
    )
    return if (hsv[1] < 0.1f) intArrayOf(
        0xFF5EF2FF.toInt(), 0xFF9D7BFF.toInt(), 0xFFFF5EC4.toInt(), 0xFFFFD36E.toInt(), 0xFF5EF2FF.toInt()
    ) else intArrayOf(C.ACC1, C.ACC2, Fx.lighten(C.ACC1, 0.75f), C.ACC2, C.ACC1)
}

private var liquidCount = 0

/**
 * Живой фон кнопки: переливающаяся заливка, пробегающий блик и крутящаяся неоновая кромка.
 * glass = true: тёмное «стекло» для второстепенных кнопок.
 */
class LiquidBg(val radius: Float, private val glass: Boolean = false) : Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private val m = Matrix()
    private var flow: Shader? = null
    private var glint: Shader? = null
    private var sweep: Shader? = null
    private val offset = (liquidCount++ % 9) * 430L
    private val next = Runnable { invalidateSelf() }

    override fun onBoundsChange(b: Rect) {
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        if (w <= 0f || h <= 0f) return
        box.set(b)
        rim.style = Paint.Style.STROKE
        rim.strokeWidth = (if (glass) 1.3f else 2f) * density
        box.inset(rim.strokeWidth / 2f, rim.strokeWidth / 2f)

        val a = C.ACC1
        val hsv = FloatArray(3)
        Color.colorToHSV(a, hsv)
        val colors = when {
            glass -> intArrayOf(C.TILE, Fx.mix(C.TILE, neon()[0], 0.14f), C.TILE, Fx.mix(C.TILE, neon()[2], 0.12f), C.TILE)
            hsv[1] < 0.1f -> intArrayOf(a, 0xFFDDF6FF.toInt(), a, 0xFFF4E3FF.toInt(), a)
            else -> intArrayOf(a, Fx.lighten(a, 0.35f), C.ACC2, Fx.lighten(a, 0.18f), a)
        }
        flow = LinearGradient(b.left.toFloat(), b.top.toFloat(), b.left + w * 2f, b.top + h, colors, null, Shader.TileMode.REPEAT)

        // на светлой кнопке белый блик не виден, поэтому он сиреневый
        val light = !glass && Color.red(a) + Color.green(a) + Color.blue(a) > 660
        val s = if (light) 0x669D7BFF else if (glass) 0x30FFFFFF else 0x80FFFFFF.toInt()
        val clear = s and 0x00FFFFFF
        glint = LinearGradient(0f, 0f, w * 0.34f, w * 0.14f, intArrayOf(clear, s, clear), null, Shader.TileMode.CLAMP)
        sweep = SweepGradient(b.exactCenterX(), b.exactCenterY(), neon(), null)
        fill.shader = flow
        shine.shader = glint
        rim.shader = sweep
    }

    override fun draw(c: Canvas) {
        if (flow == null) return
        val now = if (Fx.reduce) 0L else SystemClock.uptimeMillis() + offset
        val b = bounds
        val r = minOf(radius, b.height() / 2f, b.width() / 2f)

        m.setTranslate((now % 4200L) / 4200f * b.width() * 2f, 0f)
        flow?.setLocalMatrix(m)
        c.drawRoundRect(box, r, r, fill)

        val p = (now % 3400L) / 3400f
        if (!Fx.reduce && p < 0.4f) {
            val x = b.left - b.width() * 0.5f + (p / 0.4f) * b.width() * 1.8f
            m.setTranslate(x, b.top.toFloat())
            glint?.setLocalMatrix(m)
            c.drawRoundRect(box, r, r, shine)
        }

        m.setRotate((now % 2800L) / 2800f * 360f, b.exactCenterX(), b.exactCenterY())
        sweep?.setLocalMatrix(m)
        rim.alpha = if (glass) 170 else 255
        c.drawRoundRect(box, r, r, rim)

        // перерисовываемся только пока кнопку реально видно
        unscheduleSelf(next)
        if (!Fx.reduce && isVisible) scheduleSelf(next, SystemClock.uptimeMillis() + 33L)
    }

    override fun setVisible(visible: Boolean, restart: Boolean): Boolean {
        val changed = super.setVisible(visible, restart)
        if (!visible) unscheduleSelf(next) else if (changed) invalidateSelf()
        return changed
    }

    override fun getOutline(outline: Outline) {
        outline.setRoundRect(bounds, radius)
    }

    override fun setAlpha(alpha: Int) {
        fill.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fill.colorFilter = colorFilter
    }

    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Волна от пальца внутри кнопки и искры, разлетающиеся за её пределы. */
private class BurstDrawable(
    private val area: RectF, private val radius: Float,
    private val x: Float, private val y: Float, private val sparks: Boolean
) : Drawable() {
    var t = 0f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val colors = neon()
    private val count = 14
    private val angle = FloatArray(count) { (it + Math.random().toFloat() * 0.7f) * 6.2832f / count }
    private val speed = FloatArray(count) { 0.6f + Math.random().toFloat() * 0.7f }

    override fun draw(c: Canvas) {
        val fade = 1f - t
        path.reset()
        path.addRoundRect(area, radius, radius, Path.Direction.CW)
        c.save()
        c.clipPath(path)
        p.style = Paint.Style.FILL
        p.color = colors[1]
        p.alpha = (70 * fade).toInt()
        c.drawCircle(x, y, area.width() * t, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f * density * fade
        p.color = colors[0]
        p.alpha = (220 * fade).toInt()
        c.drawCircle(x, y, area.width() * t, p)
        c.restore()
        if (!sparks) return

        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = 2.6f * density * fade
        for (i in 0 until count) {
            val far = 46f * density * speed[i] * t
            val dx = cos(angle[i])
            val dy = sin(angle[i])
            // искры стартуют от края кнопки, а не из середины
            val sx = area.centerX() + dx * (area.width() / 2f + far)
            val sy = area.centerY() + dy * (area.height() / 2f + far) + 14f * density * t * t
            p.color = colors[i % colors.size]
            p.alpha = (255 * fade).toInt()
            c.drawLine(sx, sy, sx + dx * 7f * density * fade, sy + dy * 7f * density * fade, p)
        }
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

object Juice {
    /** x, y: точка касания внутри v. Рисуется поверх всего окна, чтобы искры не обрезались. */
    fun burst(v: View, x: Float, y: Float, sparks: Boolean) {
        if (Fx.reduce || !v.isAttachedToWindow || v.width == 0) return
        val root = v.rootView
        val at = IntArray(2)
        val base = IntArray(2)
        v.getLocationInWindow(at)
        root.getLocationInWindow(base)
        val left = (at[0] - base[0]).toFloat()
        val top = (at[1] - base[1]).toFloat()
        val bgd = v.background
        val rad = when (bgd) {
            is LiquidBg -> bgd.radius
            is GradientDrawable -> bgd.cornerRadius
            else -> 16f * density
        }
        val d = BurstDrawable(
            RectF(left, top, left + v.width, top + v.height),
            minOf(rad, v.height / 2f), left + x, top + y, sparks
        )
        d.setBounds(0, 0, root.width, root.height)
        root.overlay.add(d)
        val a = ValueAnimator.ofFloat(0f, 1f)
        a.duration = 520
        a.interpolator = DecelerateInterpolator(1.6f)
        a.addUpdateListener {
            d.t = it.animatedValue as Float
            d.invalidateSelf()
        }
        a.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                root.overlay.remove(d)
            }
        })
        a.start()
    }

    private fun findIcon(v: View): IconView? {
        if (v is IconView) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) {
            val found = findIcon(v.getChildAt(i))
            if (found != null) return found
        }
        return null
    }

    private fun move(v: View, prop: String, time: Long, vararg values: Float) {
        val a = ObjectAnimator.ofFloat(v, prop, *values)
        a.duration = time
        a.start()
    }

    /** У каждого значка свой трюк при нажатии. */
    fun kick(button: View) {
        if (Fx.reduce) return
        val i = findIcon(button) ?: return
        val d = density
        when (i.iconName) {
            "plus", "close" -> move(i, "rotation", 420, -180f, 15f, 0f)
            "refresh" -> move(i, "rotation", 600, -360f, 0f)
            "send" -> {
                move(i, "translationX", 420, 0f, 22f * d, -16f * d, 0f)
                move(i, "translationY", 420, 0f, -22f * d, 16f * d, 0f)
            }
            "back" -> move(i, "translationX", 360, 0f, -8f * d, 3f * d, 0f)
            "chev" -> move(i, "translationX", 360, 0f, 7f * d, -2f * d, 0f)
            "download" -> move(i, "translationY", 420, 0f, 8f * d, -5f * d, 0f)
            else -> move(i, "rotation", 450, 0f, -20f, 16f, -9f, 4f, 0f)
        }
    }

    /** Ползунок: неоновая дорожка и круглый бегунок. */
    fun slider(sb: SeekBar) {
        val h = (8 * density).toInt()
        val track = GradientDrawable()
        track.setColor(0xFF2A2A2E.toInt())
        track.cornerRadius = h / 2f
        val line = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, neon())
        line.cornerRadius = h / 2f
        val layers = LayerDrawable(arrayOf<Drawable>(track, ClipDrawable(line, Gravity.START, ClipDrawable.HORIZONTAL)))
        layers.setId(0, android.R.id.background)
        layers.setId(1, android.R.id.progress)
        for (i in 0..1) {
            layers.setLayerHeight(i, h)
            layers.setLayerGravity(i, Gravity.CENTER_VERTICAL or Gravity.FILL_HORIZONTAL)
        }
        sb.progressDrawable = layers
        val thumb = GradientDrawable()
        thumb.shape = GradientDrawable.OVAL
        thumb.setColor(Color.WHITE)
        thumb.setStroke((4 * density).toInt(), neon()[1])
        thumb.setSize((22 * density).toInt(), (22 * density).toInt())
        sb.thumb = thumb
        sb.splitTrack = false
    }
}
