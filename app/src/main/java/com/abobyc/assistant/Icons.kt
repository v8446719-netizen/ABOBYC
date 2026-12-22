package com.abobyc.assistant

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

/** Линейные значки, нарисованные кодом в сетке 24×24. Свой набор, без внешних файлов. */
object Icons {
    private fun line(c: Canvas, p: Paint, x1: Float, y1: Float, x2: Float, y2: Float) = c.drawLine(x1, y1, x2, y2, p)

    private fun rr(c: Canvas, p: Paint, l: Float, t: Float, r: Float, b: Float, rad: Float) =
        c.drawRoundRect(RectF(l, t, r, b), rad, rad, p)

    fun draw(c: Canvas, name: String, p: Paint, f: Paint) {
        val path = Path()
        when (name) {
            "chat" -> {
                rr(c, p, 3f, 4f, 21f, 17f, 5f)
                path.moveTo(8f, 17f); path.lineTo(8f, 21f); path.lineTo(12.5f, 17f)
                c.drawPath(path, p)
                c.drawCircle(8.5f, 10.5f, 1f, f); c.drawCircle(12f, 10.5f, 1f, f); c.drawCircle(15.5f, 10.5f, 1f, f)
            }
            "mic" -> {
                rr(c, p, 9f, 3f, 15f, 14f, 3f)
                path.moveTo(6f, 11f); path.lineTo(6f, 13f)
                path.arcTo(RectF(6f, 7f, 18f, 19f), 180f, -180f)
                path.lineTo(18f, 11f)
                c.drawPath(path, p)
                line(c, p, 12f, 19f, 12f, 22f); line(c, p, 9f, 22f, 15f, 22f)
            }
            "layers" -> {
                path.moveTo(12f, 3f); path.lineTo(21f, 8f); path.lineTo(12f, 13f); path.lineTo(3f, 8f); path.close()
                path.moveTo(3f, 12f); path.lineTo(12f, 17f); path.lineTo(21f, 12f)
                path.moveTo(3f, 16f); path.lineTo(12f, 21f); path.lineTo(21f, 16f)
                c.drawPath(path, p)
            }
            "user" -> {
                c.drawCircle(12f, 8f, 4f, p)
                path.moveTo(4.5f, 21f); path.cubicTo(4.5f, 16.5f, 8f, 14.5f, 12f, 14.5f)
                path.cubicTo(16f, 14.5f, 19.5f, 16.5f, 19.5f, 21f)
                c.drawPath(path, p)
            }
            "bell" -> {
                path.moveTo(5f, 17f); path.lineTo(19f, 17f)
                path.cubicTo(17.5f, 15.5f, 17f, 13.5f, 17f, 11f)
                path.cubicTo(17f, 7.5f, 15f, 5f, 12f, 5f)
                path.cubicTo(9f, 5f, 7f, 7.5f, 7f, 11f)
                path.cubicTo(7f, 13.5f, 6.5f, 15.5f, 5f, 17f)
                path.moveTo(10f, 20f); path.cubicTo(10.5f, 21f, 13.5f, 21f, 14f, 20f)
                path.moveTo(12f, 3f); path.lineTo(12f, 5f)
                c.drawPath(path, p)
            }
            "sliders" -> {
                line(c, p, 4f, 8f, 6.8f, 8f); line(c, p, 11.2f, 8f, 20f, 8f); c.drawCircle(9f, 8f, 2.2f, p)
                line(c, p, 4f, 16f, 12.8f, 16f); line(c, p, 17.2f, 16f, 20f, 16f); c.drawCircle(15f, 16f, 2.2f, p)
            }
            "folder" -> {
                path.moveTo(3f, 7f); path.cubicTo(3f, 5.9f, 3.9f, 5f, 5f, 5f); path.lineTo(9f, 5f); path.lineTo(11f, 7.5f)
                path.lineTo(19f, 7.5f); path.cubicTo(20.1f, 7.5f, 21f, 8.4f, 21f, 9.5f); path.lineTo(21f, 18f)
                path.cubicTo(21f, 19.1f, 20.1f, 20f, 19f, 20f); path.lineTo(5f, 20f)
                path.cubicTo(3.9f, 20f, 3f, 19.1f, 3f, 18f); path.close()
                c.drawPath(path, p)
            }
            "db" -> {
                c.drawOval(RectF(5f, 3.5f, 19f, 8.5f), p)
                path.moveTo(5f, 6f); path.lineTo(5f, 18f)
                path.cubicTo(5f, 19.7f, 8.1f, 21f, 12f, 21f); path.cubicTo(15.9f, 21f, 19f, 19.7f, 19f, 18f); path.lineTo(19f, 6f)
                path.moveTo(5f, 12f); path.cubicTo(5f, 13.7f, 8.1f, 15f, 12f, 15f); path.cubicTo(15.9f, 15f, 19f, 13.7f, 19f, 12f)
                c.drawPath(path, p)
            }
            "shield" -> {
                path.moveTo(12f, 3f); path.lineTo(19.5f, 6f); path.lineTo(19.5f, 12f)
                path.cubicTo(19.5f, 16.5f, 16.5f, 19.5f, 12f, 21f); path.cubicTo(7.5f, 19.5f, 4.5f, 16.5f, 4.5f, 12f)
                path.lineTo(4.5f, 6f); path.close()
                path.moveTo(8.8f, 12f); path.lineTo(11f, 14.2f); path.lineTo(15.2f, 9.8f)
                c.drawPath(path, p)
            }
            "headset" -> {
                path.moveTo(4f, 13f); path.arcTo(RectF(4f, 4f, 20f, 20f), 180f, 180f); path.lineTo(20f, 13f)
                c.drawPath(path, p)
                rr(c, p, 3f, 13f, 7f, 19f, 2f); rr(c, p, 17f, 13f, 21f, 19f, 2f)
                val q = Path()
                q.moveTo(19f, 19f); q.cubicTo(19f, 21f, 17f, 21.5f, 14f, 21.5f)
                c.drawPath(q, p)
            }
            "info" -> {
                c.drawCircle(12f, 12f, 9f, p)
                c.drawCircle(12f, 8f, 1f, f)
                line(c, p, 12f, 11f, 12f, 16.5f)
            }
            "chev" -> {
                path.moveTo(9f, 5f); path.lineTo(16f, 12f); path.lineTo(9f, 19f)
                c.drawPath(path, p)
            }
            "back" -> {
                path.moveTo(15f, 5f); path.lineTo(8f, 12f); path.lineTo(15f, 19f)
                c.drawPath(path, p)
            }
            "search" -> {
                c.drawCircle(10.5f, 10.5f, 6.5f, p)
                line(c, p, 15.5f, 15.5f, 20f, 20f)
            }
            "plus" -> {
                line(c, p, 12f, 5f, 12f, 19f); line(c, p, 5f, 12f, 19f, 12f)
            }
            "trash" -> {
                line(c, p, 4f, 7f, 20f, 7f)
                path.moveTo(6f, 7f); path.lineTo(7f, 19f); path.cubicTo(7.1f, 20.2f, 7.8f, 21f, 9f, 21f)
                path.lineTo(15f, 21f); path.cubicTo(16.2f, 21f, 16.9f, 20.2f, 17f, 19f); path.lineTo(18f, 7f)
                path.moveTo(9f, 7f); path.lineTo(9f, 4.5f); path.lineTo(15f, 4.5f); path.lineTo(15f, 7f)
                path.moveTo(10f, 11f); path.lineTo(10f, 17f); path.moveTo(14f, 11f); path.lineTo(14f, 17f)
                c.drawPath(path, p)
            }
            "sparkle" -> {
                path.moveTo(12f, 3f); path.cubicTo(12.8f, 8f, 16f, 11.2f, 21f, 12f)
                path.cubicTo(16f, 12.8f, 12.8f, 16f, 12f, 21f); path.cubicTo(11.2f, 16f, 8f, 12.8f, 3f, 12f)
                path.cubicTo(8f, 11.2f, 11.2f, 8f, 12f, 3f); path.close()
                c.drawPath(path, p)
            }
            "volume" -> {
                path.moveTo(4f, 9.5f); path.lineTo(8f, 9.5f); path.lineTo(13f, 5.5f); path.lineTo(13f, 18.5f)
                path.lineTo(8f, 14.5f); path.lineTo(4f, 14.5f); path.close()
                path.moveTo(16f, 9f); path.cubicTo(17.3f, 10f, 17.3f, 14f, 16f, 15f)
                path.moveTo(18.5f, 6.5f); path.cubicTo(21.5f, 9.5f, 21.5f, 14.5f, 18.5f, 17.5f)
                c.drawPath(path, p)
            }
            "sun" -> {
                c.drawCircle(12f, 12f, 4f, p)
                for (k in 0 until 8) {
                    val a = k * Math.PI / 4.0
                    line(c, p, 12f + (7f * cos(a)).toFloat(), 12f + (7f * sin(a)).toFloat(),
                        12f + (9.5f * cos(a)).toFloat(), 12f + (9.5f * sin(a)).toFloat())
                }
            }
            "bolt" -> {
                path.moveTo(13f, 3f); path.lineTo(5f, 13.5f); path.lineTo(11f, 13.5f); path.lineTo(10f, 21f)
                path.lineTo(19f, 10f); path.lineTo(13f, 10f); path.close()
                c.drawPath(path, p)
            }
            "wave" -> {
                line(c, p, 4f, 10f, 4f, 14f); line(c, p, 8f, 6f, 8f, 18f); line(c, p, 12f, 3f, 12f, 21f)
                line(c, p, 16f, 7f, 16f, 17f); line(c, p, 20f, 10f, 20f, 14f)
            }
            "close" -> {
                line(c, p, 6f, 6f, 18f, 18f); line(c, p, 18f, 6f, 6f, 18f)
            }
            "check" -> {
                path.moveTo(5f, 12.5f); path.lineTo(10f, 17.5f); path.lineTo(19f, 7f)
                c.drawPath(path, p)
            }
            "copy" -> {
                rr(c, p, 9f, 9f, 20f, 20f, 3f)
                path.moveTo(15f, 9f); path.lineTo(15f, 7f); path.cubicTo(15f, 5.9f, 14.1f, 5f, 13f, 5f); path.lineTo(7f, 5f)
                path.cubicTo(5.9f, 5f, 5f, 5.9f, 5f, 7f); path.lineTo(5f, 13f); path.cubicTo(5f, 14.1f, 5.9f, 15f, 7f, 15f); path.lineTo(9f, 15f)
                c.drawPath(path, p)
            }
            "play" -> {
                path.moveTo(8f, 5f); path.lineTo(19f, 12f); path.lineTo(8f, 19f); path.close()
                c.drawPath(path, p)
            }
            "stop" -> rr(c, f, 6f, 6f, 18f, 18f, 2.5f)
            "send" -> {
                line(c, p, 12f, 19f, 12f, 5f)
                path.moveTo(6f, 11f); path.lineTo(12f, 5f); path.lineTo(18f, 11f)
                c.drawPath(path, p)
            }
            "moon" -> {
                path.moveTo(20f, 14.5f); path.cubicTo(18.8f, 15f, 17.5f, 15.3f, 16f, 15.3f)
                path.cubicTo(11.9f, 15.3f, 8.7f, 12.1f, 8.7f, 8f); path.cubicTo(8.7f, 6.5f, 9f, 5.2f, 9.5f, 4f)
                path.cubicTo(6f, 5.2f, 3.5f, 8.4f, 3.5f, 12.2f); path.cubicTo(3.5f, 17f, 7.3f, 20.8f, 12.1f, 20.8f)
                path.cubicTo(15.9f, 20.8f, 19.1f, 18.3f, 20.3f, 14.8f); path.close()
                c.drawPath(path, p)
            }
            "book" -> {
                path.moveTo(12f, 6f); path.cubicTo(10f, 4.5f, 7f, 4.5f, 4f, 5f); path.lineTo(4f, 18f)
                path.cubicTo(7f, 17.5f, 10f, 17.5f, 12f, 19f); path.cubicTo(14f, 17.5f, 17f, 17.5f, 20f, 18f)
                path.lineTo(20f, 5f); path.cubicTo(17f, 4.5f, 14f, 4.5f, 12f, 6f); path.close()
                path.moveTo(12f, 6f); path.lineTo(12f, 19f)
                c.drawPath(path, p)
            }
            "clock" -> {
                c.drawCircle(12f, 12f, 9f, p)
                path.moveTo(12f, 7f); path.lineTo(12f, 12f); path.lineTo(15.5f, 14f)
                c.drawPath(path, p)
            }
            "phone" -> {
                rr(c, p, 7f, 3f, 17f, 21f, 2.5f)
                line(c, p, 10.5f, 18f, 13.5f, 18f)
            }
            "globe" -> {
                c.drawCircle(12f, 12f, 9f, p)
                c.drawOval(RectF(8f, 3f, 16f, 21f), p)
                line(c, p, 3f, 12f, 21f, 12f)
            }
            "key" -> {
                c.drawCircle(8f, 15f, 4f, p)
                path.moveTo(11f, 12f); path.lineTo(20f, 3f); path.moveTo(16f, 7f); path.lineTo(18.5f, 9.5f)
                c.drawPath(path, p)
            }
            "palette" -> {
                c.drawCircle(12f, 12f, 9f, p)
                c.drawCircle(8f, 10f, 1.1f, f); c.drawCircle(12f, 7.5f, 1.1f, f)
                c.drawCircle(16f, 10f, 1.1f, f); c.drawCircle(8.5f, 15f, 1.1f, f)
            }
            "download" -> {
                line(c, p, 12f, 4f, 12f, 15f)
                path.moveTo(7f, 10.5f); path.lineTo(12f, 15.5f); path.lineTo(17f, 10.5f)
                c.drawPath(path, p)
                line(c, p, 5f, 20f, 19f, 20f)
            }
            "island" -> {
                rr(c, p, 3f, 8.5f, 21f, 15.5f, 3.5f)
                c.drawCircle(8f, 12f, 1.2f, f)
            }
            "cursor" -> {
                path.moveTo(6f, 3f); path.lineTo(6f, 17f); path.lineTo(10f, 13.5f); path.lineTo(13f, 20f)
                path.lineTo(15.5f, 19f); path.lineTo(12.5f, 12.5f); path.lineTo(17.5f, 12f); path.close()
                c.drawPath(path, p)
            }
            "screen" -> {
                path.moveTo(4f, 8f); path.lineTo(4f, 6f); path.cubicTo(4f, 4.9f, 4.9f, 4f, 6f, 4f); path.lineTo(8f, 4f)
                path.moveTo(16f, 4f); path.lineTo(18f, 4f); path.cubicTo(19.1f, 4f, 20f, 4.9f, 20f, 6f); path.lineTo(20f, 8f)
                path.moveTo(20f, 16f); path.lineTo(20f, 18f); path.cubicTo(20f, 19.1f, 19.1f, 20f, 18f, 20f); path.lineTo(16f, 20f)
                path.moveTo(8f, 20f); path.lineTo(6f, 20f); path.cubicTo(4.9f, 20f, 4f, 19.1f, 4f, 18f); path.lineTo(4f, 16f)
                path.moveTo(8f, 12f); path.lineTo(16f, 12f)
                c.drawPath(path, p)
            }
            "pencil" -> {
                path.moveTo(4f, 20f); path.lineTo(4f, 16.5f); path.lineTo(15.5f, 5f); path.lineTo(19f, 8.5f)
                path.lineTo(7.5f, 20f); path.close()
                c.drawPath(path, p)
            }
            "brain" -> {
                path.moveTo(12f, 5f); path.cubicTo(10f, 3f, 6.5f, 4f, 6.5f, 7f)
                path.cubicTo(4f, 7.5f, 3f, 10.5f, 4.5f, 12.5f); path.cubicTo(3.5f, 15.5f, 5.5f, 18f, 8f, 18f)
                path.cubicTo(8.5f, 20.5f, 11f, 21f, 12f, 19f); path.cubicTo(13f, 21f, 15.5f, 20.5f, 16f, 18f)
                path.cubicTo(18.5f, 18f, 20.5f, 15.5f, 19.5f, 12.5f); path.cubicTo(21f, 10.5f, 20f, 7.5f, 17.5f, 7f)
                path.cubicTo(17.5f, 4f, 14f, 3f, 12f, 5f); path.lineTo(12f, 19f)
                c.drawPath(path, p)
            }
            "bulb" -> {
                path.moveTo(9f, 17f); path.lineTo(15f, 17f); path.moveTo(10f, 20f); path.lineTo(14f, 20f)
                path.moveTo(9f, 14.5f); path.cubicTo(7f, 13f, 6f, 11.5f, 6f, 9.5f); path.cubicTo(6f, 6.5f, 8.7f, 4f, 12f, 4f)
                path.cubicTo(15.3f, 4f, 18f, 6.5f, 18f, 9.5f); path.cubicTo(18f, 11.5f, 17f, 13f, 15f, 14.5f); path.close()
                c.drawPath(path, p)
            }
            "eye" -> {
                path.moveTo(2.5f, 12f); path.cubicTo(5f, 7f, 8.5f, 5f, 12f, 5f); path.cubicTo(15.5f, 5f, 19f, 7f, 21.5f, 12f)
                path.cubicTo(19f, 17f, 15.5f, 19f, 12f, 19f); path.cubicTo(8.5f, 19f, 5f, 17f, 2.5f, 12f); path.close()
                c.drawPath(path, p)
                c.drawCircle(12f, 12f, 3f, p)
            }
            "share" -> {
                c.drawCircle(6f, 12f, 2.5f, p); c.drawCircle(18f, 6f, 2.5f, p); c.drawCircle(18f, 18f, 2.5f, p)
                line(c, p, 8.2f, 10.8f, 15.8f, 7.2f); line(c, p, 8.2f, 13.2f, 15.8f, 16.8f)
            }
            "refresh" -> {
                path.moveTo(19f, 12f); path.arcTo(RectF(5f, 5f, 19f, 19f), 0f, 300f)
                c.drawPath(path, p)
                val q = Path()
                q.moveTo(15f, 2.3f); q.lineTo(15.5f, 5.9f); q.lineTo(11.9f, 6.6f)
                c.drawPath(q, p)
            }
            "lock" -> {
                rr(c, p, 5f, 10f, 19f, 20f, 3f)
                path.moveTo(8f, 10f); path.lineTo(8f, 7.5f); path.arcTo(RectF(8f, 3.5f, 16f, 11.5f), 180f, 180f); path.lineTo(16f, 10f)
                c.drawPath(path, p)
            }
            "user-plus" -> {
                c.drawCircle(10f, 8f, 4f, p)
                path.moveTo(3f, 21f); path.cubicTo(3f, 16.5f, 6f, 14.5f, 10f, 14.5f); path.cubicTo(12f, 14.5f, 13.8f, 15f, 15f, 16f)
                path.moveTo(19f, 13f); path.lineTo(19f, 19f); path.moveTo(16f, 16f); path.lineTo(22f, 16f)
                c.drawPath(path, p)
            }
            "message" -> {
                path.moveTo(3f, 6f); path.cubicTo(3f, 4.9f, 3.9f, 4f, 5f, 4f); path.lineTo(19f, 4f)
                path.cubicTo(20.1f, 4f, 21f, 4.9f, 21f, 6f); path.lineTo(21f, 16f); path.cubicTo(21f, 17.1f, 20.1f, 18f, 19f, 18f)
                path.lineTo(9f, 18f); path.lineTo(5f, 21f); path.lineTo(5f, 18f); path.cubicTo(3.9f, 18f, 3f, 17.1f, 3f, 16f); path.close()
                c.drawPath(path, p)
            }
            "like", "dislike" -> {
                if (name == "dislike") {
                    c.save()
                    c.scale(1f, -1f, 12f, 12f)
                }
                rr(c, p, 3f, 11f, 7f, 21f, 1.5f)
                path.moveTo(8.5f, 11.5f); path.lineTo(11.5f, 4f); path.quadTo(14.5f, 4f, 14.5f, 7f)
                path.lineTo(13.8f, 10f); path.lineTo(18.5f, 10f); path.quadTo(21f, 10f, 20.6f, 12.6f)
                path.lineTo(19.4f, 19f); path.quadTo(19f, 21f, 17f, 21f); path.lineTo(8.5f, 21f)
                c.drawPath(path, p)
                if (name == "dislike") c.restore()
            }
            "more" -> {
                c.drawCircle(5f, 12f, 1.7f, f)
                c.drawCircle(12f, 12f, 1.7f, f)
                c.drawCircle(19f, 12f, 1.7f, f)
            }
            "pin" -> {
                path.moveTo(9f, 3f); path.lineTo(15f, 3f); path.lineTo(14f, 9f); path.lineTo(18f, 13f)
                path.lineTo(6f, 13f); path.lineTo(10f, 9f); path.close()
                c.drawPath(path, p)
                line(c, p, 12f, 13f, 12f, 21f)
            }
            "image" -> {
                rr(c, p, 3f, 4f, 21f, 20f, 3.5f)
                c.drawCircle(9f, 10f, 1.7f, p)
                path.moveTo(4f, 18f); path.lineTo(10f, 12.5f); path.lineTo(14f, 16.5f); path.lineTo(16.5f, 14f); path.lineTo(20f, 17.5f)
                c.drawPath(path, p)
            }
            "file" -> {
                path.moveTo(6f, 3f); path.lineTo(14f, 3f); path.lineTo(19f, 8f); path.lineTo(19f, 21f); path.lineTo(6f, 21f); path.close()
                path.moveTo(14f, 3f); path.lineTo(14f, 8f); path.lineTo(19f, 8f)
                c.drawPath(path, p)
                line(c, p, 9f, 13f, 16f, 13f); line(c, p, 9f, 17f, 16f, 17f)
            }
            else -> c.drawCircle(12f, 12f, 8f, p)
        }
    }
}

/** Значок по имени. Размер берётся из размеров вида. */
class IconView(ctx: Context, var iconName: String, var tint: Int = C.TEXT, private val stroke: Float = 1.8f) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val f = Paint(Paint.ANTI_ALIAS_FLAG)

    fun set(name: String, color: Int) {
        iconName = name
        tint = color
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) {
        val d = (resources.displayMetrics.density * 24f).toInt()
        setMeasuredDimension(resolveSize(d, w), resolveSize(d, h))
    }

    override fun onDraw(c: Canvas) {
        val k = minOf(width, height) / 24f
        c.save()
        c.translate((width - 24f * k) / 2f, (height - 24f * k) / 2f)
        c.scale(k, k)
        p.style = Paint.Style.STROKE
        p.strokeWidth = stroke
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        p.color = tint
        f.style = Paint.Style.FILL
        f.color = tint
        Icons.draw(c, iconName, p, f)
        c.restore()
    }
}

/** Фирменный знак ABOBYC: капсула-«островок» с волной голоса внутри. Цвет задаётся снаружи. */
class LogoView(ctx: Context, var color: Int = C.TEXT) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onMeasure(w: Int, h: Int) {
        val d = (resources.displayMetrics.density * 44f).toInt()
        setMeasuredDimension(resolveSize(d, w), resolveSize(d, h))
    }

    override fun onDraw(c: Canvas) {
        val s = minOf(width, height).toFloat()
        val cx = width / 2f
        val cy = height / 2f
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.color = color
        // капсула
        p.strokeWidth = s * 0.07f
        val hw = s * 0.40f
        val hh = s * 0.22f
        c.drawRoundRect(RectF(cx - hw, cy - hh, cx + hw, cy + hh), hh, hh, p)
        // волна голоса
        p.strokeWidth = s * 0.06f
        val xs = floatArrayOf(-0.20f, -0.10f, 0f, 0.10f, 0.20f)
        val hs = floatArrayOf(0.04f, 0.09f, 0.13f, 0.09f, 0.04f)
        for (i in xs.indices) {
            c.drawLine(cx + s * xs[i], cy - s * hs[i], cx + s * xs[i], cy + s * hs[i], p)
        }
    }
}
