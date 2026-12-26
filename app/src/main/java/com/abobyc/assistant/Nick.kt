package com.abobyc.assistant

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID

/**
 * Уникальный ник на всех телефонах. Нужна бесплатная база Firebase Realtime Database:
 * вставьте её адрес в URL_BASE (инструкция в файле NICK-SETUP.txt). Пока адрес пустой,
 * ник просто сохраняется на телефоне.
 */
object Nick {
    const val URL_BASE = "https://abobyc-default-rtdb.europe-west1.firebasedatabase.app"

    enum class Result { OK, TAKEN, BAD, OFFLINE, LOCAL }

    private val allowed = Regex("[a-zа-яё0-9_]{3,20}")

    fun normalize(s: String): String = s.trim().removePrefix("@").lowercase().replace('ё', 'е')

    /** Как показывать свой ник: с теми буквами, что ввёл человек. */
    fun shown(p: Prefs): String = when {
        p.nick.isEmpty() -> ""
        normalize(p.nickShown) == p.nick -> p.nickShown.trim().removePrefix("@")
        normalize(p.name) == p.nick -> p.name.trim().removePrefix("@")
        else -> p.nick
    }

    private fun owner(ctx: Context): String {
        val prefs = Prefs(ctx)
        if (prefs.nickSecret.isEmpty()) prefs.nickSecret = UUID.randomUUID().toString()
        return MessageDigest.getInstance("SHA-256").digest(prefs.nickSecret.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    /** Занимает ник. Ответ приходит в главный поток. */
    fun claim(ctx: Context, raw: String, done: (Result) -> Unit) {
        val app = ctx.applicationContext
        val nick = normalize(raw)
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        if (!allowed.matches(nick)) {
            done(Result.BAD)
            return
        }
        if (URL_BASE.isEmpty()) {
            Prefs(app).nick = nick
            Prefs(app).nickShown = raw.trim()
            done(Result.LOCAL)
            return
        }
        Thread {
            val res = try {
                remote(app, nick)
            } catch (e: Exception) {
                Result.OFFLINE
            }
            main.post {
                if (res == Result.OK) {
                    Prefs(app).nick = nick
                    Prefs(app).nickShown = raw.trim()
                }
                done(res)
            }
        }.start()
    }

    private fun open(nick: String): HttpURLConnection {
        val c = URL(URL_BASE.trimEnd('/') + "/nicks/" + URLEncoder.encode(nick, "UTF-8") + ".json")
            .openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        return c
    }

    private fun remote(ctx: Context, nick: String): Result {
        val me = owner(ctx)
        val get = open(nick)
        if (get.responseCode != 200) return Result.OFFLINE
        val body = get.inputStream.bufferedReader().use { it.readText() }.trim()
        if (body != "null") {
            return if (JSONObject(body).optString("o") == me) Result.OK else Result.TAKEN
        }
        val put = open(nick)
        put.requestMethod = "PUT"
        put.doOutput = true
        put.outputStream.use { it.write(JSONObject().put("o", me).toString().toByteArray()) }
        return when (put.responseCode) {
            200 -> Result.OK
            // правила базы запрещают перезаписывать чужой ник
            401, 403 -> Result.TAKEN
            else -> Result.OFFLINE
        }
    }

    fun message(r: Result): String = when (r) {
        Result.OK -> "Ник занят за вами"
        Result.TAKEN -> "Этот ник уже занят, придумайте другой"
        Result.BAD -> "Ник: от 3 до 20 букв, цифр или _"
        Result.OFFLINE -> "Нет связи с сервером ников, попробуйте позже"
        Result.LOCAL -> "Ник сохранён на телефоне (проверка занятости ещё не настроена)"
    }
}
