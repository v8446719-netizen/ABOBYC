package com.abobyc.assistant

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicBoolean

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

    /**
     * Скачивает APK внутрь приложения и проверяет его. Оба колбэка вызываются в главном потоке.
     * Если cancel стал true, загрузка молча прекращается.
     */
    fun fetch(ctx: Context, cancel: AtomicBoolean, onProgress: (Int) -> Unit, done: (File?, String?) -> Unit) {
        val app = ctx.applicationContext
        val ui = Handler(Looper.getMainLooper())
        Thread {
            val file = File(app.cacheDir, "update.apk")
            var error: String? = null
            var conn: HttpURLConnection? = null
            try {
                val c = URL(APK_URL).openConnection() as HttpURLConnection
                conn = c
                c.connectTimeout = 15000
                c.readTimeout = 30000
                if (c.responseCode != 200) {
                    error = "Не удалось скачать (код " + c.responseCode + ")"
                } else {
                    val total = c.contentLength.toLong()
                    var got = 0L
                    var shown = -1
                    c.inputStream.use { src ->
                        file.outputStream().use { out ->
                            val buf = ByteArray(65536)
                            while (!cancel.get()) {
                                val n = src.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                got += n
                                val pct = if (total > 0) (got * 100 / total).toInt() else 0
                                if (pct != shown) {
                                    shown = pct
                                    ui.post { onProgress(pct) }
                                }
                            }
                        }
                    }
                    if (total > 0 && got < total) error = "Загрузка оборвалась, попробуйте ещё раз"
                    else if (app.packageManager.getPackageArchiveInfo(file.path, 0)?.packageName != app.packageName) {
                        error = "Скачанный файл повреждён или это другое приложение"
                    }
                }
            } catch (e: Exception) {
                error = "Ошибка загрузки. Проверьте интернет и свободное место"
            } finally {
                conn?.disconnect()
            }
            if (!cancel.get()) ui.post { done(if (error == null) file else null, error) }
        }.start()
    }

    /** Передаёт APK системному установщику. Android сам спросит подтверждение. */
    fun install(ctx: Context, apk: File, onError: (String) -> Unit) {
        val app = ctx.applicationContext
        Thread {
            try {
                val installer = app.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                params.setAppPackageName(app.packageName)
                val id = installer.createSession(params)
                installer.openSession(id).use { session ->
                    session.openWrite("apk", 0, apk.length()).use { out ->
                        apk.inputStream().use { it.copyTo(out) }
                        session.fsync(out)
                    }
                    var flags = PendingIntent.FLAG_UPDATE_CURRENT
                    if (Build.VERSION.SDK_INT >= 31) flags = flags or PendingIntent.FLAG_MUTABLE
                    val back = PendingIntent.getBroadcast(app, id, Intent(app, UpdateReceiver::class.java), flags)
                    session.commit(back.intentSender)
                }
            } catch (e: Exception) {
                Handler(Looper.getMainLooper()).post { onError("Не удалось запустить установку") }
            }
        }.start()
    }
}

/** Ответы системного установщика. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val ask = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
            ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(ask)
        } else if (status != PackageInstaller.STATUS_SUCCESS) {
            val why = when (status) {
                PackageInstaller.STATUS_FAILURE_ABORTED -> "Установка отменена"
                PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                    "Не установилось: другая подпись или более старая версия"
                PackageInstaller.STATUS_FAILURE_STORAGE -> "Не хватает места для установки"
                else -> "Не установилось: " + (intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: status.toString())
            }
            Toast.makeText(context, L.tr(why), Toast.LENGTH_LONG).show()
        }
    }
}
