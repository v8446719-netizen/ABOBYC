package com.abobyc.assistant

import android.content.Context
import java.io.File

/** Если приложение закрылось с ошибкой, причину можно потом посмотреть в «Поддержке». */
object Crash {
    private var installed = false

    private fun file(ctx: Context) = File(ctx.filesDir, "crash.txt")

    fun install(ctx: Context) {
        if (installed) return
        installed = true
        val app = ctx.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            try {
                val time = java.text.SimpleDateFormat("dd.MM HH:mm", java.util.Locale.US).format(java.util.Date())
                file(app).writeText(time + "\n" + android.util.Log.getStackTraceString(e).take(4000))
            } catch (x: Throwable) {
            }
            previous?.uncaughtException(thread, e)
        }
    }

    fun last(ctx: Context): String = try {
        val f = file(ctx)
        if (f.exists()) "Последнее падение: " + f.readText() else ""
    } catch (e: Exception) {
        ""
    }
}
