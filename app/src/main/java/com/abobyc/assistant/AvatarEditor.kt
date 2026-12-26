package com.abobyc.assistant

import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout

/** Выбор места, которое попадёт в кружок аватарки: двигать пальцем, приближать двумя. */
object AvatarEditor {

    private class Mask(ctx: Context, private val box: CropBox, private val side: Int) : View(ctx) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = Path()
        private var lastX = 0f
        private var lastY = 0f
        private var fingers = 0
        private val pinch = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                box.move(0f, 0f, detector.scaleFactor)
                return true
            }
        })

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            path.reset()
            path.fillType = Path.FillType.EVEN_ODD
            path.addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
            path.addCircle(cx, cy, side / 2f, Path.Direction.CW)
            paint.style = Paint.Style.FILL
            paint.color = 0xB3000000.toInt()
            canvas.drawPath(path, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = context.dpf(2f)
            paint.color = Color.WHITE
            canvas.drawCircle(cx, cy, side / 2f, paint)
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            pinch.onTouchEvent(e)
            // середина между пальцами; при смене их числа начинаем отсчёт заново, чтобы не было скачка
            val up = e.actionMasked == MotionEvent.ACTION_POINTER_UP
            var x = 0f
            var y = 0f
            var n = 0
            for (i in 0 until e.pointerCount) {
                if (up && i == e.actionIndex) continue
                x += e.getX(i)
                y += e.getY(i)
                n++
            }
            if (n == 0) return true
            x /= n
            y /= n
            if (e.actionMasked == MotionEvent.ACTION_MOVE && n == fingers) box.move(x - lastX, y - lastY, 1f)
            lastX = x
            lastY = y
            fingers = n
            return true
        }
    }

    fun show(a: MainActivity, done: () -> Unit) {
        val prefs = Prefs(a)
        val screen = a.resources.displayMetrics
        val side = (minOf(screen.widthPixels, screen.heightPixels) * 0.86f).toInt()
        val fresh = Avatar.pending(a)
        val box = Avatar.cropBox(a, Crop(), side, fresh)
        if (box == null) {
            fresh.delete()
            a.toast("Не удалось открыть картинку")
            return
        }
        box.clipChildren = false

        val d = Dialog(a, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val root = FrameLayout(a)
        root.setBackgroundColor(Color.BLACK)
        root.clipChildren = false
        root.addView(box, FrameLayout.LayoutParams(side, side, Gravity.CENTER))
        root.addView(Mask(a, box, side), FrameLayout.LayoutParams(MATCH, MATCH))

        val bottom = LinearLayout(a)
        bottom.orientation = LinearLayout.VERTICAL
        bottom.gravity = Gravity.CENTER_HORIZONTAL
        bottom.setPadding(a.dp(20), 0, a.dp(20), a.dp(28))
        val hint = android.widget.TextView(a)
        hint.text = L.tr("Двигайте пальцем и приближайте двумя")
        hint.setTextColor(Color.WHITE)
        hint.textSize = 14f
        hint.gravity = Gravity.CENTER
        bottom.addView(hint, LinearLayout.LayoutParams(MATCH, WRAP))
        fun button(label: String, color: Int, click: () -> Unit): View {
            val t = android.widget.TextView(a)
            t.text = L.tr(label)
            t.setTextColor(color)
            t.textSize = 16f
            t.gravity = Gravity.CENTER
            t.background = bg(if (color == Color.BLACK) Color.WHITE else 0x33FFFFFF, a.dp(24))
            t.setOnClickListener { click() }
            return t
        }
        val row = LinearLayout(a)
        val cancel = LinearLayout.LayoutParams(0, a.dp(48), 1f)
        cancel.rightMargin = a.dp(6)
        row.addView(button("Отмена", Color.WHITE) { d.dismiss() }, cancel)
        val ok = LinearLayout.LayoutParams(0, a.dp(48), 1f)
        ok.leftMargin = a.dp(6)
        row.addView(button("Готово", Color.BLACK) {
            fresh.copyTo(Avatar.file(a), true)
            prefs.avatarCrop = box.crop.save()
            d.dismiss()
            done()
        }, ok)
        val lr = LinearLayout.LayoutParams(MATCH, WRAP)
        lr.topMargin = a.dp(16)
        bottom.addView(row, lr)
        root.addView(bottom, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))

        d.setContentView(root)
        d.setOnDismissListener { fresh.delete() }
        d.show()
    }
}
