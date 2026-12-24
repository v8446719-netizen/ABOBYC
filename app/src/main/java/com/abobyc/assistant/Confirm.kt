package com.abobyc.assistant

import android.os.Handler
import android.os.Looper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Подтверждение перед отправкой: ассистент показывает текст и ждёт «да» или «нет». */
object Confirm {
    class Req(val text: String, val where: String, val action: Boolean = false)

    private val main = Handler(Looper.getMainLooper())

    @Volatile
    var pending: Req? = null
        private set

    private var latch: CountDownLatch? = null

    @Volatile
    private var answer = false

    /** Вызывать только из фонового потока. true — можно отправлять. */
    fun gate(prefs: Prefs, text: String, where: String): Boolean {
        if (!prefs.confirmSend) return true
        return wait(Req(text, where))
    }

    /** Подтверждение опасного действия. Только из фонового потока. */
    fun ask(prefs: Prefs, what: String): Boolean = !prefs.askDanger || wait(Req(what, "", true))

    private fun wait(req: Req): Boolean {
        if (Looper.myLooper() == Looper.getMainLooper()) return false
        val l = CountDownLatch(1)
        synchronized(this) {
            pending = req
            latch = l
            answer = false
        }
        main.post { Dialogue.onConfirm(true) }
        val got = try {
            l.await(45, TimeUnit.SECONDS)
        } catch (e: InterruptedException) {
            false
        }
        val ok = got && answer
        synchronized(this) {
            pending = null
            latch = null
        }
        main.post { Dialogue.onConfirm(false) }
        return ok
    }

    fun resolve(yes: Boolean) {
        synchronized(this) {
            answer = yes
            latch?.countDown()
        }
    }

    private val yesRe = Regex(
        "^(?:да|ага|угу|давай|отправляй|отправь|отправить|ок|окей|ok|подтверждаю|конечно|верно|да отправь|да давай|yes)[.!\\s]*$",
        RegexOption.IGNORE_CASE
    )
    private val noRe = Regex(
        "^(?:нет|не надо|не нужно|не отправляй|не отправлять|отмена|отмени|стоп|не|отставить|cancel|no)[.!\\s]*$",
        RegexOption.IGNORE_CASE
    )

    fun parseYesNo(t: String): Boolean? {
        val s = t.trim()
        if (yesRe.matches(s)) return true
        if (noRe.matches(s)) return false
        return null
    }
}
