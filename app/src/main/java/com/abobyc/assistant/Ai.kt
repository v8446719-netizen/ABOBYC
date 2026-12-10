package com.abobyc.assistant

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class Provider(
    val name: String,
    val url: String,
    val models: List<String>,
    val needsKey: Boolean,
    val keyUrl: String
)

data class AiResult(val reply: String, val actions: List<Act>, val error: String?)

/** ИИ: любой OpenAI-совместимый сервис. Без ключа — pollinations (ограничен), лучше свой бесплатный ключ. */
object Ai {
    val providers = listOf(
        Provider(
            "Без ключа (pollinations, 1 вопрос в 30 сек)",
            "https://text.pollinations.ai/openai",
            listOf("openai"), false, ""
        ),
        Provider(
            "Google Gemini (бесплатный ключ, лучший вариант)",
            "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
            listOf("gemini-3.8-flash", "gemini-2.5-flash", "gemini-2.0-flash"), true,
            "https://aistudio.google.com/apikey"
        ),
        Provider(
            "Groq (бесплатный ключ, очень быстрый)",
            "https://api.groq.com/openai/v1/chat/completions",
            listOf("llama-3.3-70b-versatile"), true,
            "https://console.groq.com/keys"
        ),
        Provider("Свой сервер (OpenAI-совместимый)", "", listOf(), true, "")
    )

    private val allowed = setOf(
        "TORCH", "ALARM", "TIMER", "REMIND", "BRIGHT_SET", "BRIGHT_DELTA", "VOL_SET", "VOL_DELTA",
        "SETTING", "DND", "MEDIA", "NAV", "SCROLL", "CLICK", "TYPE", "CALL", "SMS", "SEARCH", "URL",
        "OPEN", "WEATHER", "MAPS", "MAPSEARCH", "PLAY", "NOTE", "COPY", "CALC", "TIME", "DATE", "BATTERY"
    )

    @Volatile
    private var pollCache: String? = null

    fun system(prefs: Prefs): String {
        val now = SimpleDateFormat("d MMMM yyyy, EEEE, HH:mm", Locale("ru", "RU")).format(Date())
        val who = if (prefs.name.isNotEmpty()) " Пользователя зовут " + prefs.name + "." else ""
        return "Ты — ABOBYC, умный и дружелюбный голосовой ассистент на телефоне Android." + who +
            " Сейчас: " + now + ". Город пользователя по умолчанию: " +
            (if (prefs.city.isNotEmpty()) prefs.city else "не задан") + ".\n" +
            "Отвечай по-русски, коротко и по делу. Если пользователь просит что-то сделать на телефоне — " +
            "верни действия. Отвечай ТОЛЬКО одним JSON-объектом, без текста вне JSON:\n" +
            "{\"reply\":\"короткий ответ пользователю\",\"actions\":[{\"kind\":\"...\",\"arg\":\"\",\"arg2\":\"\",\"n\":0,\"n2\":0}]}\n" +
            "Если действия не нужны (просто вопрос или разговор) — actions: [].\n" +
            "Допустимые kind и их поля:\n" +
            "TORCH n=1 вкл/0 выкл; ALARM n=часы n2=минуты; TIMER n=секунды; REMIND arg=текст n=через сколько секунд; " +
            "BRIGHT_SET n=0..100; VOL_SET n=0..100; SETTING arg=wifi|bt|data|air|saver|loc|nfc; DND n=1/0; " +
            "MEDIA arg=play|pause|next|prev; NAV arg=home|back|recents|notif|lock|shot; SCROLL arg=up|down; " +
            "CLICK arg=текст кнопки на экране; TYPE arg=текст для ввода; CALL arg=имя или номер; SMS arg=кому arg2=текст; " +
            "SEARCH arg=запрос в Google; URL arg=адрес сайта; OPEN arg=название приложения; WEATHER arg=город; " +
            "MAPS arg=куда проложить маршрут; MAPSEARCH arg=что найти на карте; PLAY arg=песня или видео (поиск в YouTube); " +
            "NOTE arg=текст заметки; COPY arg=текст в буфер; CALC arg=выражение вроде 12*(3+4); TIME; DATE; BATTERY.\n" +
            "Для фактов и знаний отвечай сам в reply. Не придумывай kind вне списка."
    }

    private fun pollModel(): String {
        val c = pollCache
        if (c != null) return c
        try {
            val r = Net.get("https://text.pollinations.ai/models", 8000)
            if (r.code == 200) {
                val a = JSONArray(r.text)
                if (a.length() > 0) {
                    val first = a.get(0)
                    val m = if (first is JSONObject) first.optString("name", "openai") else first.toString()
                    pollCache = m
                    return m
                }
            }
        } catch (e: Exception) {
        }
        return "openai"
    }

    private fun errText(r: HttpRes, provider: Int): String {
        return when (r.code) {
            401, 403 -> "Ключ ИИ не подошёл (код " + r.code + "). Проверьте ключ в настройках."
            402, 429 -> if (provider == 0) {
                "Без ключа можно задавать 1 вопрос в 30 секунд. Подождите или добавьте свой бесплатный ключ (Профиль → Настройки → ИИ)."
            } else {
                "Лимит запросов ИИ исчерпан, подождите минуту."
            }
            in 500..599 -> "Сервис ИИ сейчас перегружен (код " + r.code + "). Повторите позже или подключите свой ключ."
            else -> "Ошибка ИИ " + r.code + ": " + r.text.take(160)
        }
    }

    /** Возвращает (текст, ошибка). Вызывать из фонового потока. */
    private fun complete(prefs: Prefs, system: String, history: List<Msg>, user: String): Pair<String?, String?> {
        val p = providers[prefs.aiProvider.coerceIn(0, providers.size - 1)]
        var url = if (p.url.isEmpty()) prefs.aiUrl.trim() else p.url
        val key = prefs.aiKey.trim()
        if (url.isEmpty()) return Pair(null, "Укажите адрес сервера: Профиль → Настройки → ИИ.")
        if (p.url.isEmpty() && !url.endsWith("/chat/completions")) url = url.trimEnd('/') + "/chat/completions"
        if (p.needsKey && key.isEmpty()) {
            return Pair(null, "Нужен ключ ИИ. Получите бесплатный: Профиль → Настройки → ИИ → «Получить бесплатный ключ».")
        }
        val models = ArrayList<String>()
        if (prefs.aiModel.isNotBlank()) {
            models.add(prefs.aiModel.trim())
        } else if (prefs.aiProvider == 0) {
            models.add(pollModel())
        } else {
            models.addAll(p.models)
        }
        if (models.isEmpty()) return Pair(null, "Укажите модель в настройках ИИ.")

        val msgs = JSONArray()
        msgs.put(JSONObject().put("role", "system").put("content", system))
        for (m in history) {
            msgs.put(JSONObject().put("role", if (m.role == "u") "user" else "assistant").put("content", m.text))
        }
        msgs.put(JSONObject().put("role", "user").put("content", user))

        var lastErr = "нет ответа"
        for (model in models) {
            var attempt = 0
            while (attempt < 2) {
                attempt++
                val body = JSONObject().put("model", model).put("messages", msgs).put("temperature", 0.4).toString()
                val r = try {
                    Net.post(url, key, body)
                } catch (e: Exception) {
                    return Pair(null, "Нет связи с ИИ (" + (e.message ?: "сеть") + ")")
                }
                if (r.code in 200..299) {
                    try {
                        val c = JSONObject(r.text).getJSONArray("choices").getJSONObject(0)
                            .getJSONObject("message").getString("content")
                        return Pair(c, null)
                    } catch (e: Exception) {
                        lastErr = "ИИ вернул непонятный ответ"
                        break
                    }
                }
                if ((r.code == 402 || r.code == 429) && prefs.aiProvider == 0 && attempt < 2 && r.retry in 1..35) {
                    Thread.sleep(r.retry * 1000L + 300L)
                    continue
                }
                lastErr = errText(r, prefs.aiProvider)
                if (r.code != 400 && r.code != 404) return Pair(null, lastErr)
                break
            }
        }
        return Pair(null, lastErr)
    }

    private fun parsePlan(content: String): AiResult {
        val s = content.indexOf('{')
        val e = content.lastIndexOf('}')
        if (s >= 0 && e > s) {
            try {
                val o = JSONObject(content.substring(s, e + 1))
                val reply = o.optString("reply", "").trim()
                val acts = ArrayList<Act>()
                val arr = o.optJSONArray("actions")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val x = arr.optJSONObject(i) ?: continue
                        val k = x.optString("kind", "").uppercase()
                        if (!allowed.contains(k)) continue
                        acts.add(Act(k, x.optString("arg", ""), x.optString("arg2", ""), x.optInt("n", -1), x.optInt("n2", -1)))
                    }
                }
                return AiResult(reply, acts, null)
            } catch (ex: Exception) {
            }
        }
        return AiResult(content.trim(), emptyList(), null)
    }

    /** Умный разбор: ИИ отвечает и/или возвращает действия. Колбэк — в главном потоке. */
    fun ask(prefs: Prefs, history: List<Msg>, user: String, cb: (AiResult) -> Unit) {
        Thread {
            val r = complete(prefs, system(prefs), history, user)
            val txt = r.first
            val res = if (txt != null) parsePlan(txt) else AiResult("", emptyList(), r.second ?: "ИИ не ответил")
            Handler(Looper.getMainLooper()).post { cb(res) }
        }.start()
    }

    /** Составить сценарий по описанию. Колбэк (команды, ошибка) — в главном потоке. */
    fun scenario(prefs: Prefs, description: String, cb: (String?, String?) -> Unit) {
        Thread {
            val sys = "Ты составляешь сценарии для телефона. По описанию верни ТОЛЬКО одну строку команд на русском " +
                "через запятую, без пояснений и кавычек. Примеры команд: включи фонарик, яркость на 30, громкость на 20, " +
                "включи не беспокоить, поставь таймер на 5 минут, открой Telegram, следующий трек, без звука, " +
                "поставь будильник на 7:00, какая погода."
            val r = complete(prefs, sys, emptyList(), description)
            val t = r.first
            val out = if (t != null) t.trim().trim('`').replace("\n", ", ") else null
            Handler(Looper.getMainLooper()).post { cb(out, r.second) }
        }.start()
    }
}
