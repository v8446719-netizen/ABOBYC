package com.abobyc.assistant

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Outline
import android.graphics.SurfaceTexture
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import java.io.File

/** Какая часть картинки или видео видна в кружке: центр (доли) и приближение. */
class Crop(var x: Float = 0.5f, var y: Float = 0.5f, var zoom: Float = 1f) {
    fun save(): String = "$x,$y,$zoom"

    companion object {
        fun parse(s: String): Crop {
            val p = s.split(",").mapNotNull { it.toFloatOrNull() }
            return if (p.size == 3) Crop(p[0], p[1], p[2].coerceIn(1f, 5f)) else Crop()
        }
    }
}

/** Квадратное окошко: содержимое растянуто с сохранением пропорций и сдвинуто по Crop. */
class CropBox(ctx: Context, val crop: Crop, private val mediaW: Int, private val mediaH: Int) : ViewGroup(ctx) {
    private fun childW(side: Int): Float = mediaW * (side.toFloat() / minOf(mediaW, mediaH)) * crop.zoom
    private fun childH(side: Int): Float = mediaH * (side.toFloat() / minOf(mediaW, mediaH)) * crop.zoom

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val side = MeasureSpec.getSize(widthMeasureSpec)
        for (i in 0 until childCount) {
            getChildAt(i).measure(
                MeasureSpec.makeMeasureSpec(childW(side).toInt(), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(childH(side).toInt(), MeasureSpec.EXACTLY)
            )
        }
        setMeasuredDimension(side, side)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val side = r - l
        if (side <= 0) return
        val w = childW(side)
        val h = childH(side)
        // не даём краю картинки заехать внутрь кружка
        val hx = side / (2f * w)
        val hy = side / (2f * h)
        crop.x = crop.x.coerceIn(minOf(hx, 0.5f), maxOf(1f - hx, 0.5f))
        crop.y = crop.y.coerceIn(minOf(hy, 0.5f), maxOf(1f - hy, 0.5f))
        val left = (side / 2f - crop.x * w).toInt()
        val top = (side / 2f - crop.y * h).toInt()
        for (i in 0 until childCount) {
            getChildAt(i).layout(left, top, left + w.toInt(), top + h.toInt())
        }
    }

    /** Сдвиг пальцем (в пикселях экрана) и приближение двумя пальцами. */
    fun move(dx: Float, dy: Float, scale: Float) {
        if (width <= 0) return
        crop.zoom = (crop.zoom * scale).coerceIn(1f, 5f)
        crop.x -= dx / childW(width)
        crop.y -= dy / childH(width)
        requestLayout()
    }
}

/** Своя аватарка: фото, анимированная картинка (GIF, WebP) или видео. */
object Avatar {
    private const val IMAGE_LIMIT = 15L * 1024 * 1024
    private const val VIDEO_LIMIT = 80L * 1024 * 1024

    fun file(ctx: Context): File = File(ctx.filesDir, "avatar")

    private class Media(val w: Int, val h: Int, val video: Boolean)

    /** Размеры картинки или видео с учётом поворота; null, если файл не открывается. */
    private fun probe(f: File): Media? {
        val o = BitmapFactory.Options()
        o.inJustDecodeBounds = true
        BitmapFactory.decodeFile(f.path, o)
        if (o.outWidth > 0 && o.outHeight > 0) return Media(o.outWidth, o.outHeight, false)
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(f.path)
            val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val turn = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (w <= 0 || h <= 0) null else if (turn == 90 || turn == 270) Media(h, w, true) else Media(w, h, true)
        } catch (e: Throwable) {
            null
        } finally {
            try {
                r.release()
            } catch (e: Throwable) {
            }
        }
    }

    /** Выбранный, но ещё не подтверждённый файл. */
    fun pending(ctx: Context): File = File(ctx.filesDir, "avatar.new")

    private fun save(ctx: Context, uri: Uri): Boolean {
        val tmp = File(ctx.cacheDir, "avatar.tmp")
        return try {
            var total = 0L
            ctx.contentResolver.openInputStream(uri)!!.use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(65536)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > VIDEO_LIMIT) throw IllegalStateException("too big")
                        out.write(buf, 0, n)
                    }
                }
            }
            val m = probe(tmp) ?: throw IllegalStateException("not media")
            if (!m.video && total > IMAGE_LIMIT) throw IllegalStateException("too big")
            // видео, из которого не достать ни одного кадра, телефон показать не сможет
            if (m.video && poster(tmp, m.w, m.h, 100) == null) throw IllegalStateException("codec")
            tmp.copyTo(pending(ctx), true)
            true
        } catch (e: Throwable) {
            false
        } finally {
            tmp.delete()
        }
    }

    /** Выбрать файл, затем нужное место в кружке. */
    fun pick(a: MainActivity, done: () -> Unit) {
        a.pickContent("media") { uri ->
            // большие файлы копируются не на главном потоке, чтобы экран не замирал
            if (uri != null) Thread {
                val ok = save(a, uri)
                a.runOnUiThread {
                    if (a.isFinishing || a.isDestroyed) return@runOnUiThread
                    if (ok) {
                        AvatarEditor.show(a, done)
                    } else {
                        a.toast("Не удалось открыть: фото до 15 МБ, видео до 80 МБ, лучше MP4")
                    }
                }
            }.start()
        }
    }

    /** Окошко с картинкой или видео по кадру; null, если своей аватарки нет. */
    fun cropBox(ctx: Context, crop: Crop, side: Int, f: File = file(ctx)): CropBox? = try {
        val m = if (f.exists()) probe(f) else null
        when {
            m == null -> null
            m.video -> CropBox(ctx, crop, m.w, m.h).also { box ->
                // первый кадр лежит под видео: пока оно загружается или не играет, кружок не серый
                poster(f, m.w, m.h, side)?.let { frame ->
                    val still = ImageView(ctx)
                    still.scaleType = ImageView.ScaleType.FIT_XY
                    still.setImageBitmap(frame)
                    box.addView(still)
                }
                box.addView(video(ctx, f))
            }
            else -> image(ctx, f, side)?.let { (view, d) ->
                // у повёрнутых фото стороны берём из раскодированной картинки
                val w = if (d.intrinsicWidth > 0) d.intrinsicWidth else m.w
                val h = if (d.intrinsicHeight > 0) d.intrinsicHeight else m.h
                CropBox(ctx, crop, w, h).also { it.addView(view) }
            }
        }
    } catch (e: Throwable) {
        null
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
        val media = cropBox(ctx, Crop.parse(Prefs(ctx).avatarCrop), ctx.dp(sizeDp))
        if (media != null) {
            box.addView(media, FrameLayout.LayoutParams(MATCH, MATCH))
        } else {
            box.addView(LogoView(ctx, C.TEXT), FrameLayout.LayoutParams(ctx.dp(sizeDp * 2 / 3), ctx.dp(sizeDp * 2 / 3), Gravity.CENTER))
        }
        return box
    }

    private fun image(ctx: Context, f: File, side: Int): Pair<ImageView, Drawable>? {
        val img = ImageView(ctx)
        img.scaleType = ImageView.ScaleType.FIT_XY
        if (Build.VERSION.SDK_INT >= 28) {
            val d = ImageDecoder.decodeDrawable(ImageDecoder.createSource(f)) { dec, info, _ ->
                val small = minOf(info.size.width, info.size.height)
                // с запасом на приближение
                if (small > side * 4) dec.setTargetSampleSize(small / (side * 4) + 1)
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
        val d = img.drawable ?: return null
        return Pair(img, d)
    }

    private fun poster(f: File, w: Int, h: Int, side: Int): Bitmap? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(f.path)
            val k = minOf(1f, side * 2f / minOf(w, h))
            if (Build.VERSION.SDK_INT >= 27) {
                r.getScaledFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, (w * k).toInt(), (h * k).toInt())
            } else {
                r.getFrameAtTime(1_000_000L)
            }
        } catch (e: Throwable) {
            null
        } finally {
            try {
                r.release()
            } catch (e: Throwable) {
            }
        }
    }

    /** Видео по кругу без звука; плеер освобождается, когда окошко убрано с экрана. */
    private fun video(ctx: Context, f: File): TextureView {
        val t = TextureView(ctx)
        t.isOpaque = false
        t.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            private var player: MediaPlayer? = null
            private var surface: Surface? = null

            private fun release() {
                player?.release()
                player = null
                surface?.release()
                surface = null
            }

            override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                release()
                try {
                    val s = Surface(st)
                    surface = s
                    val p = MediaPlayer()
                    player = p
                    p.setDataSource(f.path)
                    p.setSurface(s)
                    p.setVolume(0f, 0f)
                    p.isLooping = true
                    p.setOnPreparedListener { it.start() }
                    p.setOnErrorListener { _, what, extra ->
                        Log.add("аватарка: видео не играет " + what + "/" + extra)
                        t.visibility = View.INVISIBLE
                        true
                    }
                    p.prepareAsync()
                } catch (e: Throwable) {
                    release()
                }
            }

            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {}

            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                release()
                return true
            }

            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
        return t
    }
}
