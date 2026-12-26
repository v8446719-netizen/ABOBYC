package com.abobyc.assistant

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Outline
import android.graphics.drawable.AnimatedImageDrawable
import android.net.Uri
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import java.io.File

/** Своя аватарка: фото или анимированная картинка (GIF, WebP). */
object Avatar {
    private const val LIMIT = 12L * 1024 * 1024

    fun file(ctx: Context): File = File(ctx.filesDir, "avatar")

    fun save(ctx: Context, uri: Uri): Boolean = try {
        val tmp = File(ctx.cacheDir, "avatar.tmp")
        var total = 0L
        ctx.contentResolver.openInputStream(uri)!!.use { input ->
            tmp.outputStream().use { out ->
                val buf = ByteArray(65536)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > LIMIT) throw IllegalStateException("too big")
                    out.write(buf, 0, n)
                }
            }
        }
        val check = BitmapFactory.Options()
        check.inJustDecodeBounds = true
        BitmapFactory.decodeFile(tmp.path, check)
        if (check.outWidth <= 0) throw IllegalStateException("not an image")
        tmp.copyTo(file(ctx), true)
        tmp.delete()
        true
    } catch (e: Throwable) {
        false
    }

    /** Круглый аватар заданного размера; без своей картинки — логотип. */
    fun view(ctx: Context, sizeDp: Int): View {
        val box = FrameLayout(ctx)
        box.background = bg(C.TILE, ctx.dp(sizeDp / 2))
        box.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setOval(0, 0, view.width, view.height)
            }
        }
        box.clipToOutline = true
        val f = file(ctx)
        val img = if (f.exists()) load(ctx, f, ctx.dp(sizeDp)) else null
        if (img != null) {
            box.addView(img, FrameLayout.LayoutParams(MATCH, MATCH))
        } else {
            box.addView(LogoView(ctx, C.TEXT), FrameLayout.LayoutParams(ctx.dp(sizeDp * 2 / 3), ctx.dp(sizeDp * 2 / 3), Gravity.CENTER))
        }
        return box
    }

    private fun load(ctx: Context, f: File, side: Int): ImageView? = try {
        val img = ImageView(ctx)
        img.scaleType = ImageView.ScaleType.CENTER_CROP
        if (Build.VERSION.SDK_INT >= 28) {
            val d = ImageDecoder.decodeDrawable(ImageDecoder.createSource(f)) { dec, info, _ ->
                val small = minOf(info.size.width, info.size.height)
                if (small > side * 2) dec.setTargetSampleSize(small / (side * 2) + 1)
            }
            img.setImageDrawable(d)
            if (d is AnimatedImageDrawable) {
                d.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                d.start()
            }
        } else {
            val o = BitmapFactory.Options()
            o.inSampleSize = 2
            img.setImageBitmap(BitmapFactory.decodeFile(f.path, o))
        }
        img
    } catch (e: Throwable) {
        null
    }
}
