package com.abobyc.assistant

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.sin

/** Анимация зарядки: капсула раскрывается из островка, внутри волна до уровня заряда. */
class ChargeView(ctx: Context, private val percent: Int) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private val clip = Path()
    private val wave = Path()
    private var t = 0f
    private var anim: ValueAnimator? = null

    fun play(done: () -> Unit) {
        val a = ValueAnimator.ofFloat(0f, 1f)
        a.duration = 3600L
        a.interpolator = LinearInterpolator()
        a.addUpdateListener {
            t = it.animatedValue as Float
            invalidate()
        }
        a.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) = done()
        })
        anim = a
        a.start()
    }

    fun stop() {
        anim?.removeAllListeners()
        anim?.cancel()
        anim = null
    }

    override fun onDraw(c: Canvas) {
        // раскрытие в начале и сворачивание в конце
        val open = minOf(1f, t / 0.12f, (1f - t) / 0.12f).coerceAtLeast(0f)
        val ease = 1f - (1f - open) * (1f - open)
        val w = width * (0.3f + 0.7f * ease)
        box.set((width - w) / 2f, 0f, (width + w) / 2f, height.toFloat())
        val r = height / 2f
        clip.reset()
        clip.addRoundRect(box, r, r, Path.Direction.CW)
        c.save()
        c.clipPath(clip)
        c.drawColor(0xFF0C0C0E.toInt())

        // волна заполняет капсулу слева направо до уровня заряда
        val fill = box.left + box.width() * (percent / 100f) * minOf(1f, t / 0.45f)
        val amp = height * 0.12f
        wave.reset()
        wave.moveTo(box.left, 0f)
        var y = 0f
        while (y <= height) {
            wave.lineTo(fill + amp * sin(y / height * 6.28f + t * 30f), y)
            y += 4f
        }
        wave.lineTo(box.left, height.toFloat())
        wave.close()
        paint.color = if (percent <= 20) 0xFFE5533D.toInt() else 0xFF2FBF71.toInt()
        c.drawPath(wave, paint)

        paint.color = 0xFFFFFFFF.toInt()
        paint.alpha = (255 * ease).toInt()
        paint.textSize = height * 0.36f
        paint.isFakeBoldText = true
        val base = height / 2f - (paint.ascent() + paint.descent()) / 2f
        paint.textAlign = Paint.Align.LEFT
        c.drawText("⚡ Заряжается", box.left + r, base, paint)
        paint.textAlign = Paint.Align.RIGHT
        c.drawText("$percent%", box.right - r, base, paint)
        paint.alpha = 255
        c.restore()
    }
}
