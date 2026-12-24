package com.abobyc.assistant

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.drawable.Animatable
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import java.io.File
import android.graphics.Paint
import android.os.PowerManager
import android.os.SystemClock
import android.view.View
import kotlin.math.sin

/** Своя картинка для фона: копия лежит внутри приложения, оригинал можно удалить. */
object UserBg {
    fun file(ctx: Context) = File(ctx.filesDir, "bg_user")

    /** Всё, что не открывается как картинка, при сохранении уже проверено как видео. */
    fun isVideo(ctx: Context): Boolean {
        if (!exists(ctx)) return false
        val o = BitmapFactory.Options()
        o.inJustDecodeBounds = true
        BitmapFactory.decodeFile(file(ctx).path, o)
        return o.outWidth <= 0
    }

    private fun hasVideo(f: File): Boolean {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(f.path)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes"
        } catch (e: Exception) {
            false
        } finally {
            r.release()
        }
    }

    fun exists(ctx: Context): Boolean = file(ctx).length() > 0L

    /** Копирует и проверяет файл. Вызывать не из главного потока. Старый фон цел, если что-то не так. */
    fun save(ctx: Context, uri: Uri): Boolean {
        val tmp = File(ctx.filesDir, "bg_user.tmp")
        return try {
            var total = 0L
            ctx.contentResolver.openInputStream(uri)!!.use { src ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(65536)
                    while (true) {
                        val n = src.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > 150L * 1024 * 1024) throw IllegalStateException("too big")
                        out.write(buf, 0, n)
                    }
                }
            }
            val o = BitmapFactory.Options()
            o.inJustDecodeBounds = true
            BitmapFactory.decodeFile(tmp.path, o)
            ((o.outWidth > 0 && o.outHeight > 0) || hasVideo(tmp)) && tmp.renameTo(file(ctx))
        } catch (e: Throwable) {
            false
        } finally {
            tmp.delete()
        }
    }

    /** Картинка сразу уменьшается: анимации до 960 px по длинной стороне, фото до 1920. */
    fun load(ctx: Context): Drawable? {
        if (!exists(ctx)) return null
        return try {
            if (Build.VERSION.SDK_INT >= 28) {
                ImageDecoder.decodeDrawable(ImageDecoder.createSource(file(ctx))) { dec, info, _ ->
                    val side = maxOf(info.size.width, info.size.height)
                    val limit = if (info.isAnimated) 960 else 1920
                    if (side > limit) {
                        val k = limit.toFloat() / side
                        dec.setTargetSize(
                            maxOf(1, (info.size.width * k).toInt()), maxOf(1, (info.size.height * k).toInt())
                        )
                    }
                    dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            } else {
                // Android 8: только неподвижный кадр
                val o = BitmapFactory.Options()
                o.inJustDecodeBounds = true
                BitmapFactory.decodeFile(file(ctx).path, o)
                o.inSampleSize = 1
                while (maxOf(o.outWidth, o.outHeight) / o.inSampleSize > 1920) o.inSampleSize *= 2
                o.inJustDecodeBounds = false
                BitmapFactory.decodeFile(file(ctx).path, o)?.let { BitmapDrawable(ctx.resources, it) }
            }
        } catch (e: Throwable) {
            null
        }
    }
}

/**
 * Живой фон: маленькая картинка (540x960) плавно «течёт» по сетке.
 * Ничего не считается по пикселям, рисует видеокарта, около 24 кадров в секунду.
 * В энергосбережении и при упрощённых анимациях картинка стоит на месте.
 */
class LiveBg(ctx: Context, style: Int) : View(ctx) {
    private val prefs = Prefs(ctx)
    private val own: Drawable? = if (style == 4) UserBg.load(ctx) else null
    private val gif: Drawable? = if (own is Animatable) own else null
    private val move = style != 4 || prefs.bgMove
    private val dim = if (own == null) 0 else intArrayOf(60, 120, 180)[prefs.bgDim.coerceIn(0, 2)]
    private val bmp: Bitmap? = when {
        gif != null -> null
        own is BitmapDrawable -> own.bitmap
        else -> BitmapFactory.decodeResource(
            resources,
            if (style == 3) R.drawable.bg_mist else R.drawable.bg_marble,
            BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
        )
    }

    init {
        gif?.let {
            it.callback = this
            it.setBounds(0, 0, it.intrinsicWidth, it.intrinsicHeight)
            if (Build.VERSION.SDK_INT >= 28 && it is AnimatedImageDrawable) {
                it.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
            }
        }
    }

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val cols = 12
    private val rows = 20
    private val verts = FloatArray((cols + 1) * (rows + 1) * 2)
    private var saver = false

    private fun checkPower() {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        saver = pm?.isPowerSaveMode == true
    }

    /** Гифка крутится, только пока экран виден и не включена экономия. */
    private fun sync() {
        val a = gif as? Animatable ?: return
        if (!Fx.reduce && !saver && windowVisibility == VISIBLE) a.start() else a.stop()
    }

    override fun verifyDrawable(who: Drawable): Boolean = who === gif || super.verifyDrawable(who)

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        sync()
    }

    override fun onDetachedFromWindow() {
        (gif as? Animatable)?.stop()
        super.onDetachedFromWindow()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        checkPower()
        sync()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) {
            checkPower()
            sync()
            invalidate()
        }
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        // высота по экрану, чтобы фон не сжимался, когда вылезает клавиатура
        val h = maxOf(height, resources.displayMetrics.heightPixels).toFloat()
        if (w <= 0f) return
        val g = gif
        if (g != null) {
            val s = maxOf(w / g.intrinsicWidth, h / g.intrinsicHeight)
            c.save()
            c.translate((w - g.intrinsicWidth * s) / 2f, (h - g.intrinsicHeight * s) / 2f)
            c.scale(s, s)
            g.draw(c)
            c.restore()
            c.drawColor(Color.argb(dim, 0, 0, 0))
            return
        }
        val b = bmp ?: return
        val still = Fx.reduce || saver || !move
        val t = if (still) 0.0 else SystemClock.uptimeMillis() / 1000.0

        // картинка чуть больше экрана, чтобы при изгибах не было видно краёв
        val k = maxOf(w / b.width, h / b.height) * (if (move) 1.2f else 1f)
        val dw = b.width * k
        val dh = b.height * k
        val left = (w - dw) / 2f
        val top = (h - dh) / 2f
        val amp = if (move) w * 0.045f else 0f

        var i = 0
        for (r in 0..rows) {
            val v = r.toDouble() / rows
            for (col in 0..cols) {
                val u = col.toDouble() / cols
                val dx = sin(t * 0.45 + v * 7.0) + 0.6 * sin(t * 0.27 + u * 5.0 + v * 11.0)
                val dy = sin(t * 0.36 + u * 6.0) + 0.6 * sin(t * 0.22 + v * 8.0 - u * 9.0)
                verts[i++] = left + (u * dw).toFloat() + amp * dx.toFloat()
                verts[i++] = top + (v * dh).toFloat() + amp * dy.toFloat()
            }
        }
        c.drawBitmapMesh(b, cols, rows, verts, 0, null, 0, paint)
        if (dim > 0) c.drawColor(Color.argb(dim, 0, 0, 0))
        if (!still) postInvalidateDelayed(42L)
    }
}
