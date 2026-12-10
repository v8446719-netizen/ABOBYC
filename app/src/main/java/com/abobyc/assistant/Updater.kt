package com.abobyc.assistant

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** Проверка и загрузка обновления из GitHub-релиза. */
object Updater {
    private const val REPO = "v8446719-netizen/ABOBYC"
    const val APK_URL = "https://github.com/v8446719-netizen/ABOBYC/releases/download/latest/ABOBYC.apk"

    data class Info(val available: Boolean, val error: String?)

    /** Колбэк вызывается в главном потоке. */
    fun check(ctx: Context, cb: (Info) -> Unit) {
        val app = ctx.applicationContext
        Thread {
            var info = Info(false, null)
            try {
                val r = Net.get("https://api.github.com/repos/" + REPO + "/releases/tags/latest", 12000)
                if (r.code != 200) {
                    info = Info(false, "Не удалось проверить (код " + r.code + ")")
                } else {
                    val assets = JSONObject(r.text).getJSONArray("assets")
                    var ts = ""
                    if (assets.length() > 0) ts = assets.getJSONObject(0).optString("updated_at", "")
                    val f = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
                    f.timeZone = TimeZone.getTimeZone("UTC")
                    val remote = if (ts.isNotEmpty()) f.parse(ts)?.time ?: 0L else 0L
                    val installed = app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime
                    info = if (remote == 0L) {
                        Info(false, "Не нашёл файл обновления")
                    } else {
                        Info(remote > installed + 120000L, null)
                    }
                }
            } catch (e: Exception) {
                info = Info(false, "Нет связи с GitHub")
            }
            val res = info
            Handler(Looper.getMainLooper()).post { cb(res) }
        }.start()
    }

    /** Скачивает APK в «Загрузки». По окончании нажмите на уведомление — откроется установка. */
    fun download(ctx: Context) {
        val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val req = DownloadManager.Request(Uri.parse(APK_URL))
        req.setTitle("ABOBYC: обновление")
        req.setDescription("Нажмите, когда загрузится, чтобы установить")
        req.setMimeType("application/vnd.android.package-archive")
        req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "ABOBYC-update.apk")
        dm.enqueue(req)
    }
}
