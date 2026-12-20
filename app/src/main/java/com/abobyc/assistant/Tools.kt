package com.abobyc.assistant

import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

data class HttpRes(val code: Int, val text: String, val retry: Int)

/** Простые HTTP-запросы. Вызывать только из фонового потока. */
object Net {
    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private val dnsOk = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Проверяет, что имя сервера находится за 6 секунд (иначе запрос мог бы «висеть» очень долго). */
    fun checkDns(url: String) {
        val host = try {
            URL(url).host
        } catch (e: Exception) {
            return
        }
        if (host.isNullOrEmpty() || host == "127.0.0.1" || host == "localhost") return
        val now = System.currentTimeMillis()
        val t = dnsOk[host]
        if (t != null && now - t < 300000L) return
        val ok = BooleanArray(1)
        val err = arrayOfNulls<Throwable>(1)
        val th = Thread {
            try {
                java.net.InetAddress.getAllByName(host)
                ok[0] = true
            } catch (e: Throwable) {
                err[0] = e
            }
        }
        th.isDaemon = true
        th.start()
        th.join(6000L)
        if (ok[0]) {
            dnsOk[host] = now
            return
        }
        throw (err[0] ?: java.net.UnknownHostException("DNS не ответил за 6 с: " + host))
    }

    fun get(url: String, timeoutMs: Int = 15000): HttpRes {
        checkDns(url)
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "GET"
        c.connectTimeout = timeoutMs
        c.readTimeout = timeoutMs
        c.setRequestProperty("User-Agent", "ABOBYC/0.3")
        val code = c.responseCode
        val stream = if (code in 200..299) c.inputStream else c.errorStream
        val text = if (stream != null) stream.bufferedReader().use { it.readText() } else ""
        c.disconnect()
        return HttpRes(code, text, 0)
    }

    fun getBytes(url: String, timeoutMs: Int = 60000): Pair<Int, ByteArray> {
        checkDns(url)
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "GET"
        c.connectTimeout = 15000
        c.readTimeout = timeoutMs
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "ABOBYC/3")
        val code = c.responseCode
        val stream = if (code in 200..299) c.inputStream else c.errorStream
        val bytes = if (stream != null) stream.use { it.readBytes() } else ByteArray(0)
        c.disconnect()
        return Pair(code, bytes)
    }

    fun request(method: String, url: String, headers: Map<String, String>, body: String?, timeoutMs: Int = 30000): HttpRes {
        checkDns(url)
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 15000
        c.readTimeout = timeoutMs
        for ((k, v) in headers) c.setRequestProperty(k, v)
        if (body != null) {
            c.doOutput = true
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        }
        val code = c.responseCode
        val retry = (c.getHeaderField("Retry-After") ?: "0").trim().toIntOrNull() ?: 0
        val stream = if (code in 200..299) c.inputStream else c.errorStream
        val text = if (stream != null) stream.bufferedReader().use { it.readText() } else ""
        c.disconnect()
        return HttpRes(code, text, retry)
    }

    /** Быстрая проверка, отвечает ли адрес (для локального ИИ-сервера). */
    fun reachable(url: String, ms: Int): Boolean {
        return try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.requestMethod = "GET"
            c.connectTimeout = ms
            c.readTimeout = ms
            val code = c.responseCode
            c.disconnect()
            code in 200..499
        } catch (e: Exception) {
            false
        }
    }

    fun post(url: String, key: String, body: String, timeoutMs: Int = 60000, connectMs: Int = 15000): HttpRes {
        checkDns(url)
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.connectTimeout = connectMs
        c.readTimeout = timeoutMs
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("User-Agent", "ABOBYC/0.3")
        if (key.isNotEmpty()) c.setRequestProperty("Authorization", "Bearer " + key)
        c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = c.responseCode
        val retry = (c.getHeaderField("Retry-After") ?: "0").trim().toIntOrNull() ?: 0
        val stream = if (code in 200..299) c.inputStream else c.errorStream
        val text = if (stream != null) stream.bufferedReader().use { it.readText() } else ""
        c.disconnect()
        return HttpRes(code, text, retry)
    }
}

/** Человеческое объяснение сетевых ошибок. */
object NetErr {
    fun explain(e: Throwable): String = when {
        e is java.net.UnknownHostException -> "нет интернета или DNS не находит сервер"
        e is java.net.SocketTimeoutException -> "таймаут: сервер не ответил вовремя"
        e is java.net.ConnectException -> "соединение отклонено или нет сети"
        e is javax.net.ssl.SSLException -> "ошибка защищённого соединения (проверьте дату/время и VPN)"
        e is IllegalArgumentException -> "в ключе или адресе лишние символы"
        e is java.io.IOException -> "обрыв связи (" + (e.message ?: "IO").take(50) + ")"
        else -> e.javaClass.simpleName + (if (e.message != null) ": " + e.message!!.take(60) else "")
    }
}

/** Калькулятор для голосовых выражений: «сколько будет пять плюс семь умножить на три». */
object Calc {
    fun fromWords(s0: String): String {
        var s = Parser.wordsToDigits(s0.lowercase(Locale("ru", "RU")).replace('ё', 'е'))
        s = s.replace(Regex("(\\d+(?:[.,]\\d+)?)\\s*процент[а-я]*\\s*от\\s*(\\d+(?:[.,]\\d+)?)"), "$1*$2/100")
        s = s.replace(" умножить на ", "*").replace(" умножь на ", "*").replace(" помножить на ", "*")
        s = s.replace(" разделить на ", "/").replace(" поделить на ", "/").replace(" делить на ", "/")
        s = s.replace(" плюс ", "+").replace(" минус ", "-").replace(" в степени ", "^")
        s = s.replace("×", "*").replace("÷", "/").replace(" x ", "*").replace(" х ", "*")
        s = s.replace(Regex("(\\d),(\\d)"), "$1.$2")
        return s.replace(Regex("[^0-9+\\-*/^().]"), "")
    }

    private class P(val s: String) {
        var i = 0

        fun expr(): Double {
            var v = term()
            while (i < s.length && (s[i] == '+' || s[i] == '-')) {
                val op = s[i]
                i++
                val r = term()
                v = if (op == '+') v + r else v - r
            }
            return v
        }

        fun term(): Double {
            var v = pow()
            while (i < s.length && (s[i] == '*' || s[i] == '/')) {
                val op = s[i]
                i++
                val r = pow()
                v = if (op == '*') v * r else v / r
            }
            return v
        }

        fun pow(): Double {
            val b = unary()
            if (i < s.length && s[i] == '^') {
                i++
                val e = pow()
                return Math.pow(b, e)
            }
            return b
        }

        fun unary(): Double {
            if (i < s.length && s[i] == '-') {
                i++
                return -unary()
            }
            if (i < s.length && s[i] == '+') {
                i++
                return unary()
            }
            return atom()
        }

        fun atom(): Double {
            if (i < s.length && s[i] == '(') {
                i++
                val v = expr()
                if (i < s.length && s[i] == ')') i++ else throw IllegalArgumentException("скобка")
                return v
            }
            val st = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            if (st == i) throw IllegalArgumentException("число")
            return s.substring(st, i).toDouble()
        }
    }

    fun eval(s: String): Double? {
        if (s.isEmpty() || !s.any { it.isDigit() }) return null
        return try {
            val p = P(s)
            val v = p.expr()
            if (p.i != s.length || v.isNaN() || v.isInfinite()) null else v
        } catch (e: Exception) {
            null
        }
    }

    fun format(v: Double): String {
        if (v == Math.floor(v) && Math.abs(v) < 1.0e15) return v.toLong().toString()
        return String.format(Locale.US, "%.6f", v).trimEnd('0').trimEnd('.')
    }
}

/** Погода через бесплатный open-meteo.com (без ключа). */
object Weather {
    fun fetch(city: String, cb: (String) -> Unit) {
        Thread {
            var out: String
            try {
                out = load(city)
            } catch (e: Exception) {
                out = "Не удалось получить погоду (" + (e.message ?: "нет сети") + ")"
            }
            Handler(Looper.getMainLooper()).post { cb(out) }
        }.start()
    }

    private fun desc(code: Int): String {
        return when (code) {
            0 -> "ясно"
            1 -> "в основном ясно"
            2 -> "переменная облачность"
            3 -> "пасмурно"
            45, 48 -> "туман"
            51, 53, 55 -> "морось"
            56, 57 -> "ледяная морось"
            61 -> "небольшой дождь"
            63 -> "дождь"
            65 -> "сильный дождь"
            66, 67 -> "ледяной дождь"
            71 -> "небольшой снег"
            73 -> "снег"
            75 -> "сильный снег"
            77 -> "снежные зёрна"
            80, 81, 82 -> "ливни"
            85, 86 -> "снегопад"
            95 -> "гроза"
            96, 99 -> "гроза с градом"
            else -> "переменная погода"
        }
    }

    private fun t(v: Double): String {
        val r = Math.round(v).toInt()
        return if (r > 0) "+" + r + "°" else r.toString() + "°"
    }

    private fun load(city0: String): String {
        val city = city0.trim()
        val variants = ArrayList<String>()
        variants.add(city)
        if (city.length > 4) variants.add(city.dropLast(1))
        if (city.length > 5) variants.add(city.dropLast(2))
        var lat = 0.0
        var lon = 0.0
        var name = city
        var found = false
        for (v in variants) {
            val r = Net.get("https://geocoding-api.open-meteo.com/v1/search?name=" + Net.enc(v) + "&count=1&language=ru&format=json")
            if (r.code != 200) continue
            val arr = JSONObject(r.text).optJSONArray("results")
            if (arr == null || arr.length() == 0) continue
            val o = arr.getJSONObject(0)
            lat = o.getDouble("latitude")
            lon = o.getDouble("longitude")
            name = o.optString("name", v)
            found = true
            break
        }
        if (!found) return "Не нашёл город «$city»"
        val u = "https://api.open-meteo.com/v1/forecast?latitude=" + lat + "&longitude=" + lon +
            "&current=temperature_2m,apparent_temperature,weather_code,wind_speed_10m" +
            "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
            "&timezone=auto&forecast_days=2&wind_speed_unit=ms"
        val r = Net.get(u)
        if (r.code != 200) return "Сервис погоды не ответил (код " + r.code + ")"
        val j = JSONObject(r.text)
        val cur = j.getJSONObject("current")
        val d = j.getJSONObject("daily")
        val mx = d.getJSONArray("temperature_2m_max")
        val mn = d.getJSONArray("temperature_2m_min")
        val pr = d.getJSONArray("precipitation_probability_max")
        val wind = Math.round(cur.getDouble("wind_speed_10m")).toInt()
        return name + ": сейчас " + t(cur.getDouble("temperature_2m")) +
            " (ощущается " + t(cur.getDouble("apparent_temperature")) + "), " +
            desc(cur.getInt("weather_code")) + ", ветер " + wind + " м/с.\n" +
            "Сегодня " + t(mn.getDouble(0)) + "…" + t(mx.getDouble(0)) + ", осадки " + pr.optInt(0, 0) + "%. " +
            "Завтра " + t(mn.getDouble(1)) + "…" + t(mx.getDouble(1)) + ", осадки " + pr.optInt(1, 0) + "%."
    }
}
