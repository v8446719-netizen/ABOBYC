package com.abobyc.assistant

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View

/** Маленький аккумулятор внутри островка: наполняется по уровню заряда, внутри проценты. */
class BatteryView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()

    var percent = 0
        set(v) {
            field = v.coerceIn(0, 100)
            invalidate()
        }

    var textColor = -1
        set(v) {
            field = v
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val line = maxOf(1f, h * 0.08f)
        val knob = w * 0.07f
        val r = h * 0.25f

        // корпус и носик
        box.set(line / 2f, line / 2f, w - knob - line / 2f, h - line / 2f)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = line
        paint.color = textColor
        canvas.drawRoundRect(box, r, r, paint)
        paint.style = Paint.Style.FILL
        canvas.drawRect(w - knob, h * 0.32f, w, h * 0.68f, paint)

        // заливка по уровню заряда
        val pad = line * 1.6f
        val full = w - knob - pad * 2f
        paint.color = if (percent <= 20) 0xFFE5484D.toInt() else 0xFF2FA86B.toInt()
        canvas.save()
        canvas.clipRect(pad, pad, pad + full * percent / 100f, h - pad)
        box.set(pad, pad, pad + full, h - pad)
        canvas.drawRoundRect(box, r * 0.6f, r * 0.6f, paint)
        canvas.restore()

        // проценты поверх заливки; тень, чтобы читалось на любой теме
        paint.color = 0xFFFFFFFF.toInt()
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = minOf(h * 0.62f, (w - knob) * 0.3f)
        paint.setShadowLayer(line * 1.5f, 0f, 0f, 0xE6000000.toInt())
        val y = h / 2f - (paint.ascent() + paint.descent()) / 2f
        canvas.drawText("$percent%", (w - knob) / 2f, y, paint)
        paint.clearShadowLayer()
    }
}
