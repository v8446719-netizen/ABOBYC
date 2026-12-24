package com.abobyc.assistant

import android.content.Context
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.PowerManager
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout

/**
 * Видеофон (MP4/WebM): по кругу, без звука, обрезается по центру под экран.
 * Декодирует аппаратный декодер. Когда экран не виден, стоит на паузе.
 */
class VideoBg(ctx: Context) : FrameLayout(ctx), TextureView.SurfaceTextureListener {
    private val prefs = Prefs(ctx)
    private val video = TextureView(ctx)
    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var ready = false

    init {
        video.surfaceTextureListener = this
        video.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> crop() }
        addView(video, LayoutParams(MATCH, MATCH))
        val shade = View(ctx)
        val a = intArrayOf(60, 120, 180)[prefs.bgDim.coerceIn(0, 2)]
        shade.setBackgroundColor(Color.argb(a, 0, 0, 0))
        addView(shade, LayoutParams(MATCH, MATCH))
    }

    private fun still(): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        return Fx.reduce || pm?.isPowerSaveMode == true
    }

    private fun sync() {
        val p = player ?: return
        if (!ready) return
        try {
            if (windowVisibility == VISIBLE && !still()) p.start() else if (p.isPlaying) p.pause()
        } catch (e: IllegalStateException) {
        }
    }

    private fun crop() {
        val p = player ?: return
        if (!ready || p.videoWidth <= 0 || p.videoHeight <= 0) return
        val w = video.width.toFloat()
        val vh = video.height.toFloat()
        if (w <= 0f || vh <= 0f) return
        // высота по экрану, чтобы видео не прыгало, когда вылезает клавиатура
        val h = maxOf(vh, resources.displayMetrics.heightPixels.toFloat())
        val k = maxOf(w / p.videoWidth, h / p.videoHeight)
        val dw = p.videoWidth * k
        val dh = p.videoHeight * k
        val m = Matrix()
        m.setScale(dw / w, dh / vh)
        m.postTranslate((w - dw) / 2f, (h - dh) / 2f)
        video.setTransform(m)
    }

    private fun release() {
        ready = false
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
            p.setDataSource(UserBg.file(context).path)
            p.setSurface(s)
            p.setVolume(0f, 0f)
            p.isLooping = true
            p.setOnPreparedListener {
                ready = true
                crop()
                if (still()) it.seekTo(1) else sync()
            }
            p.setOnVideoSizeChangedListener { _, _, _ -> crop() }
            p.setOnErrorListener { _, _, _ ->
                ready = false
                true
            }
            p.prepareAsync()
        } catch (e: Exception) {
            release()
        }
    }

    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) = crop()

    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
        release()
        return true
    }

    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        sync()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) sync()
    }

    override fun onDetachedFromWindow() {
        release()
        super.onDetachedFromWindow()
    }
}
