package com.abobyc.assistant

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * Картинки в чате: метки [[img:путь]], рисование и правка без ключа
 * (Pollinations, запасной вариант — Stable Horde), сохранение и отправка.
 */
object Imgs {
    private val mark = Regex("\\[\\[img:([^\\]]+)\\]\\]")
    private const val HORDE = "https://stablehorde.net/api/v2"

    fun marker(path: String): String = "[[img:$path]]"

    /** Для истории ИИ и списка чатов: метка вместо пути. */
    fun strip(t: String): String = t.replace(mark, "[картинка]")

    fun hasImage(t: String): Boolean = mark.containsMatchIn(t)

    fun firstPath(t: String): String? = mark.find(t)?.groupValues?.get(1)

    /** Разбор сообщения на куски: true — путь к картинке, false — текст. */
    fun split(t: String): List<Pair<Boolean, String>> {
        val out = ArrayList<Pair<Boolean, String>>()
        var last = 0
        for (m in mark.findAll(t)) {
            val before = t.substring(last, m.range.first).trim()
            if (before.isNotEmpty()) out.add(Pair(false, before))
            out.add(Pair(true, m.groupValues[1]))
            last = m.range.last + 1
        }
        val rest = t.substring(last).trim()
        if (rest.isNotEmpty()) out.add(Pair(false, rest))
        return out
    }

    // ---------- файлы и картинки ----------

    private fun dir(ctx: Context): File {
        val d = File(ctx.filesDir, "imgs")
        if (!d.exists()) d.mkdirs()
        return d
    }

    /** Старые картинки (старше 60 дней) удаляются, чтобы не занимать место. */
    fun cleanup(ctx: Context) {
        try {
            val limit = System.currentTimeMillis() - 60L * 24L * 3600L * 1000L
            for (f in dir(ctx).listFiles() ?: emptyArray()) if (f.lastModified() < limit) f.delete()
        } catch (e: Exception) {
        }
    }

    fun saveBitmap(ctx: Context, b: Bitmap): String {
        val f = File(dir(ctx), "i" + System.currentTimeMillis() + "_" + (Math.random() * 1000).toInt() + ".jpg")
        FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        return f.absolutePath
    }

    fun scaleTo(b: Bitmap, maxSide: Int): Bitmap {
        val m = maxOf(b.width, b.height)
        if (m <= maxSide) return b
        val k = maxSide.toFloat() / m.toFloat()
        return Bitmap.createScaledBitmap(b, maxOf(1, (b.width * k).toInt()), maxOf(1, (b.height * k).toInt()), true)
    }

    fun b64(b: Bitmap, q: Int = 85): String {
        val bo = ByteArrayOutputStream()
        b.compress(Bitmap.CompressFormat.JPEG, q, bo)
        return Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP)
    }

    /** Картинка из галереи с учётом поворота и ограничением размера. */
    fun decode(ctx: Context, uri: Uri, maxSide: Int): Bitmap? {
        try {
            val bo = BitmapFactory.Options()
            bo.inJustDecodeBounds = true
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bo) }
            if (bo.outWidth <= 0) return null
            var s = 1
            while (maxOf(bo.outWidth, bo.outHeight) / s > maxSide * 2) s *= 2
            val o2 = BitmapFactory.Options()
            o2.inSampleSize = s
            var bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o2) } ?: return null
            val rot = try {
                ctx.contentResolver.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) } ?: 1
            } catch (e: Exception) {
                1
            }
            val deg = when (rot) {
                6 -> 90f
                3 -> 180f
                8 -> 270f
                else -> 0f
            }
            if (deg != 0f) {
                val mx = Matrix()
                mx.postRotate(deg)
                bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, mx, true)
            }
            return scaleTo(bmp, maxSide)
        } catch (e: Throwable) {
            return null
        }
    }

    /** Уменьшенная копия для показа в чате. */
    fun thumb(path: String, maxSide: Int): Bitmap? {
        return try {
            val bo = BitmapFactory.Options()
            bo.inJustDecodeBounds = true
            BitmapFactory.decodeFile(path, bo)
            if (bo.outWidth <= 0) return null
            var s = 1
            while (maxOf(bo.outWidth, bo.outHeight) / s > maxSide * 2) s *= 2
            val o2 = BitmapFactory.Options()
            o2.inSampleSize = s
            val b = BitmapFactory.decodeFile(path, o2) ?: return null
            scaleTo(b, maxSide)
        } catch (e: Throwable) {
            null
        }
    }

    /** Кладёт картинку в галерею (Pictures/ABOBYC). Возвращает адрес или null. */
    fun saveToGallery(ctx: Context, path: String): Uri? {
        return try {
            val v = ContentValues()
            v.put(MediaStore.Images.Media.DISPLAY_NAME, "ABOBYC_" + System.currentTimeMillis() + ".jpg")
            v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= 29) v.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/ABOBYC")
            val u = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: return null
            ctx.contentResolver.openOutputStream(u)?.use { o -> File(path).inputStream().use { it.copyTo(o) } }
            u
        } catch (e: Exception) {
            null
        }
    }

    // ---------- разбор фраз ----------

    private const val ASK = "(?:(?:пожалуйста|плиз|можешь|а|ну|давай)[, ]+)*"
    private val drawStrong = Regex(
        "^(?:(?:${Persona.NAMES})[, ]+)?" + ASK + "(?:нарисуй|нарисуйте|нарисовать|изобрази)\\s+(?:мне\\s+|нам\\s+)?(.+)$",
        RegexOption.IGNORE_CASE
    )
    private val drawNoun = Regex(
        "^(?:(?:${Persona.NAMES})[, ]+)?" + ASK + "(?:сгенерируй|сгенерировать|сгенери|создай|создать|сделай|сделать|придумай)\\s+(?:мне\\s+|нам\\s+)?" +
            "(?:картинку|картину|картиночку|изображение|рисунок|фото|фотку|фотографию|пикчу|арт|иллюстрацию|аватарку|аватар|обои|постер|логотип)(?![а-я])\\s*(.*)$",
        RegexOption.IGNORE_CASE
    )
    // «сгенерируй кота» без слова «картинка»: это тоже рисование, если просят не текст
    private val drawBare = Regex(
        "^(?:(?:${Persona.NAMES})[, ]+)?" + ASK + "(?:сгенерируй|сгенерировать|сгенери)\\s+(?:мне\\s+|нам\\s+)?" +
            "(?!(?:пароль|текст|иде|код|стих|рассказ|сказк|ответ|список|назван|имя|ник|пост|письм|сообщен|план|числ|шутк|анекдот|поздравлен|описан|рецепт|тост|слоган))(.+)$",
        RegexOption.IGNORE_CASE
    )
    private val lead = Regex("^(?:на тему|[:,–-])\\s*", RegexOption.IGNORE_CASE)

    /** null — это не просьба нарисовать; пустая строка — нарисовать просят, но не сказали что. */
    fun matchDraw(raw: String): String? {
        val t = raw.trim().trimEnd('.', '!')
        // «сделай фото» — это про камеру, а не про рисование
        if (Regex("(?:сделай|сделать) +(?:мне +|нам +)?фот").containsMatchIn(t.lowercase())) return null
        val m = drawStrong.find(t) ?: drawNoun.find(t) ?: drawBare.find(t) ?: return null
        var rest = m.groupValues[1].trim()
        while (true) {
            val n = rest.replace(lead, "").trim()
            if (n == rest) break
            rest = n
        }
        return rest
    }

    private val editVerb = Regex(
        "^(?:(?:${Persona.NAMES})[, ]+)?(?:измени|изменить|отредактируй|редактируй|перерисуй|преврати|замени|поменяй|добавь|убери|удали|" +
            "раскрась|стилизуй|улучши|состарь|омолоди|сделай|нарисуй)(?![а-я])",
        RegexOption.IGNORE_CASE
    )

    fun isEditRequest(t: String): Boolean = editVerb.containsMatchIn(t.trim())

    // ---------- перевод запроса на английский ----------

    private fun toEnglish(prefs: Prefs, ru: String, edit: Boolean): String {
        if (!prefs.imagePromptAi || !Regex("[а-яА-ЯёЁ]").containsMatchIn(ru)) return ru
        val sys = if (edit) {
            "You turn a photo edit request into a short English prompt describing the desired final picture " +
                "(keep the same scene, add the requested change, add style keywords). Reply with ONE line only, no quotes."
        } else {
            "You turn a request into a vivid English prompt for an image generator " +
                "(subject, style, lighting, details). Reply with ONE line only, no quotes, no explanations."
        }
        val box = arrayOfNulls<String>(1)
        val t = Thread {
            try {
                box[0] = if (prefs.imageKeys) Ai.complete(prefs, sys, emptyList(), ru).first else Ai.keyless(prefs, sys, ru)
            } catch (e: Exception) {
            }
        }
        t.start()
        t.join(4000)
        val s = box[0]?.trim()?.trim('"', '`')?.lines()?.firstOrNull { it.isNotBlank() }?.trim()
        return if (!s.isNullOrBlank() && s.length < 900) s else ru
    }

    // ---------- FLUX.2 klein на Hugging Face: без ключа, дневная норма на IP ----------

    private const val KLEIN = "https://black-forest-labs-flux-2-klein-4b.hf.space/gradio_api"

    /** Свой ключ Hugging Face (если человек ввёл) даёт норму побольше. */
    private fun hfOpen(prefs: Prefs, url: String): java.net.HttpURLConnection {
        val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 120000
        val key = if (prefs.imageKeys) prefs.keyFor("hf").trim() else ""
        if (key.isNotEmpty()) c.setRequestProperty("Authorization", "Bearer $key")
        return c
    }

    private fun hfText(c: java.net.HttpURLConnection): String {
        val code = c.responseCode
        if (code !in 200..299) throw java.io.IOException("код $code")
        return c.inputStream.bufferedReader().use { it.readText() }
    }

    private fun hfUpload(prefs: Prefs, b: Bitmap): String {
        val bound = "abobyc" + System.currentTimeMillis()
        val c = hfOpen(prefs, "$KLEIN/upload")
        c.requestMethod = "POST"
        c.doOutput = true
        c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$bound")
        c.outputStream.use { o ->
            o.write("--$bound\r\nContent-Disposition: form-data; name=\"files\"; filename=\"photo.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n".toByteArray())
            b.compress(Bitmap.CompressFormat.JPEG, 92, o)
            o.write("\r\n--$bound--\r\n".toByteArray())
        }
        return org.json.JSONArray(hfText(c)).getString(0)
    }

    /** source != null — изменить это фото. Возвращает (путь, ошибка). */
    private fun klein(
        ctx: Context, prefs: Prefs, prompt: String, source: Bitmap?, w: Int, h: Int, cancelled: () -> Boolean
    ): Pair<String?, String?> {
        return try {
            val images = org.json.JSONArray()
            if (source != null) {
                val file = JSONObject().put("path", hfUpload(prefs, source))
                    .put("meta", JSONObject().put("_type", "gradio.FileData"))
                images.put(JSONObject().put("image", file).put("caption", JSONObject.NULL))
            }
            val data = org.json.JSONArray().put(prompt.take(1800)).put(images).put("Distilled (4 steps)")
                .put(0).put(true).put(w).put(h).put(4).put(1.0).put(false)
            val c = hfOpen(prefs, "$KLEIN/call/infer")
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(JSONObject().put("data", data).toString().toByteArray(Charsets.UTF_8)) }
            val id = JSONObject(hfText(c)).getString("event_id")

            val stream = hfOpen(prefs, "$KLEIN/call/infer/$id")
            var event = ""
            var result = ""
            stream.inputStream.bufferedReader().use { r ->
                while (result.isEmpty()) {
                    if (cancelled()) return Pair(null, "Остановлено")
                    val line = r.readLine() ?: break
                    if (line.startsWith("event:")) event = line.substringAfter(':').trim()
                    else if (line.startsWith("data:") && event == "complete") result = line.substringAfter(':').trim()
                    else if (line.startsWith("data:") && event == "error") {
                        return Pair(null, "FLUX: сервер отказал (возможно, дневная норма кончилась)")
                    }
                }
            }
            if (result.isEmpty()) return Pair(null, "FLUX: нет ответа")
            val image = org.json.JSONArray(result).getJSONObject(0)
            val link = image.optString("url").ifEmpty { "$KLEIN/file=" + image.getString("path") }
            val g = hfOpen(prefs, link)
            if (g.responseCode != 200) return Pair(null, "FLUX: картинка не скачалась")
            val bytes = g.inputStream.use { it.readBytes() }
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return Pair(null, "FLUX: битая картинка")
            Pair(saveBitmap(ctx, bmp), null)
        } catch (e: Exception) {
            Pair(null, "FLUX: " + NetErr.explain(e))
        }
    }

    // ---------- рисование своими ключами ----------

    private fun postJson(url: String, header: String, value: String, body: JSONObject): JSONObject {
        val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        c.requestMethod = "POST"
        c.connectTimeout = 10000
        c.readTimeout = 90000
        c.doOutput = true
        c.setRequestProperty(header, value)
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("Accept", "application/json")
        c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = c.responseCode
        if (code !in 200..299) throw java.io.IOException("код $code")
        return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
    }

    private fun keep(ctx: Context, bytes: ByteArray): String? =
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { saveBitmap(ctx, it) }

    private fun keep64(ctx: Context, data: String): String? = keep(ctx, Base64.decode(data, Base64.DEFAULT))

    /** Один сервис по ключу человека. null — этот сервис так не умеет. */
    private fun drawWith(ctx: Context, id: String, key: String, prompt: String, photo: String?): String? {
        val bearer = "Bearer $key"
        return when (id) {
            "gemini" -> {
                val parts = org.json.JSONArray().put(JSONObject().put("text", prompt))
                if (photo != null) parts.put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", photo)))
                val o = postJson(
                    "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.1-flash-lite-image:generateContent",
                    "x-goog-api-key", key,
                    JSONObject().put("contents", org.json.JSONArray().put(JSONObject().put("parts", parts)))
                )
                val out = o.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
                var data = ""
                for (i in 0 until out.length()) {
                    val d = out.getJSONObject(i).optJSONObject("inlineData")?.optString("data", "") ?: ""
                    if (d.isNotEmpty()) data = d
                }
                keep64(ctx, data)
            }
            "siliconflow" -> {
                val body = JSONObject().put("prompt", prompt)
                if (photo == null) body.put("model", "black-forest-labs/FLUX.1-schnell").put("image_size", "1024x1024")
                else body.put("model", "Qwen/Qwen-Image-Edit").put("image", "data:image/jpeg;base64,$photo")
                val link = postJson("https://api.siliconflow.com/v1/images/generations", "Authorization", bearer, body)
                    .getJSONArray("images").getJSONObject(0).getString("url")
                keep(ctx, Net.getBytes(link, 60000).second)
            }
            "openrouter" -> {
                val body = JSONObject().put("model", "google/gemini-2.5-flash-image").put("prompt", prompt)
                if (photo != null) body.put(
                    "input_references", org.json.JSONArray().put(
                        JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$photo"))
                    )
                )
                val o = postJson("https://openrouter.ai/api/v1/images", "Authorization", bearer, body)
                keep64(ctx, o.getJSONArray("data").getJSONObject(0).getString("b64_json"))
            }
            "nvidia" -> if (photo != null) null else {
                val body = JSONObject().put("prompt", prompt.take(1900)).put("width", 1024).put("height", 1024).put("steps", 20)
                val o = postJson("https://ai.api.nvidia.com/v1/genai/black-forest-labs/flux-3-image-klein", "Authorization", bearer, body)
                keep64(ctx, o.getJSONArray("artifacts").getJSONObject(0).getString("base64"))
            }
            "zai" -> if (photo != null) null else {
                val body = JSONObject().put("model", "glm-image").put("prompt", prompt).put("quality", "standard")
                val link = postJson("https://api.z.ai/api/paas/v4/images/generations", "Authorization", bearer, body)
                    .getJSONArray("data").getJSONObject(0).getString("url")
                keep(ctx, Net.getBytes(link, 60000).second)
            }
            else -> null
        }
    }

    private val drawKeys = listOf("gemini" to "Gemini", "siliconflow" to "SiliconFlow", "openrouter" to "OpenRouter", "nvidia" to "NVIDIA", "zai" to "Z.ai")

    /** Пробует по очереди все ключи, которые умеют рисовать. null — ни один не нарисовал. */
    private fun ownKeys(ctx: Context, prefs: Prefs, prompt: String, photo: Bitmap?, say: (String) -> Unit, cancelled: () -> Boolean): String? {
        val data = photo?.let { b64(scaleTo(it, 1024), 90) }
        if (!prefs.imageKeys) return null
        for ((id, name) in drawKeys) {
            if (cancelled()) return null
            val key = prefs.keyFor(id).trim()
            if (key.isEmpty()) continue
            try {
                val path = drawWith(ctx, id, key, prompt, data)
                if (path != null) return path
            } catch (e: Exception) {
                say("$name не нарисовал (" + NetErr.explain(e) + "), пробую дальше…")
            }
        }
        return null
    }

    // ---------- рисование ----------

    private fun looksImage(b: ByteArray): Boolean {
        if (b.size < 1500) return false
        val x0 = b[0].toInt() and 0xFF
        val x1 = b[1].toInt() and 0xFF
        if (x0 == 0xFF && x1 == 0xD8) return true
        if (x0 == 0x89 && x1 == 0x50) return true
        if (x0 == 0x52 && x1 == 0x49) return true
        return false
    }

    private fun pollImage(ctx: Context, prompt: String, model: String, seed: Int): Pair<String?, String?> {
        val clean = prompt.replace('/', ' ').replace('\n', ' ').take(900)
        val url = "https://image.pollinations.ai/prompt/" + Net.enc(clean) +
            "?width=768&height=768&model=" + model + "&nologo=true&seed=" + seed
        val r = try {
            Net.getBytes(url, 25000)
        } catch (e: Exception) {
            return Pair(null, "Pollinations: нет связи")
        }
        if (r.first == 200 && looksImage(r.second)) {
            val bmp = BitmapFactory.decodeByteArray(r.second, 0, r.second.size) ?: return Pair(null, "Pollinations: битая картинка")
            return Pair(saveBitmap(ctx, bmp), null)
        }
        return Pair(null, "Pollinations: код " + r.first)
    }

    private fun hordeHeaders(): Map<String, String> =
        mapOf("apikey" to "0000000000", "Client-Agent" to "abobyc:3:android", "Content-Type" to "application/json")

    private fun hordeMsg(r: HttpRes): String {
        return try {
            JSONObject(r.text).optString("message", "").ifEmpty { "код " + r.code }.take(140)
        } catch (e: Exception) {
            "код " + r.code
        }
    }

    private fun hordeCancel(id: String) {
        try {
            Net.request("DELETE", "$HORDE/generate/status/$id", hordeHeaders(), null, 10000)
        } catch (e: Exception) {
        }
    }

    /** Stable Horde без ключа: очередь добровольных видеокарт. Умеет и рисовать, и менять фото. */
    private fun horde(
        ctx: Context, prompt: String, source: String?, w: Int, h: Int,
        say: (String) -> Unit, cancelled: () -> Boolean
    ): Pair<String?, String?> {
        val params = JSONObject().put("sampler_name", "k_euler_a").put("cfg_scale", 7).put("width", w)
            .put("height", h).put("steps", 25).put("n", 1)
        val body = JSONObject().put("prompt", prompt.take(900)).put("params", params).put("nsfw", false)
            .put("censor_nsfw", true).put("r2", true).put("slow_workers", true).put("trusted_workers", false)
        if (source != null) {
            body.put("source_image", source).put("source_processing", "img2img")
            params.put("denoising_strength", 0.62)
        }
        val r0 = try {
            Net.request("POST", "$HORDE/generate/async", hordeHeaders(), body.toString(), 60000)
        } catch (e: Exception) {
            return Pair(null, "Stable Horde: нет связи")
        }
        if (r0.code != 202 && r0.code != 200) return Pair(null, "Stable Horde: " + hordeMsg(r0))
        val id = try {
            JSONObject(r0.text).getString("id")
        } catch (e: Exception) {
            return Pair(null, "Stable Horde: непонятный ответ")
        }
        val end = System.currentTimeMillis() + 240000L
        var lastPos = -2
        var done = false
        while (System.currentTimeMillis() < end) {
            if (cancelled()) {
                hordeCancel(id)
                return Pair(null, "Остановлено")
            }
            Thread.sleep(3500)
            val c = try {
                Net.request("GET", "$HORDE/generate/check/$id", hordeHeaders(), null, 20000)
            } catch (e: Exception) {
                continue
            }
            if (c.code != 200) continue
            val o = try {
                JSONObject(c.text)
            } catch (e: Exception) {
                continue
            }
            if (o.optBoolean("faulted")) return Pair(null, "Stable Horde: сбой генерации")
            if (o.optBoolean("done")) {
                done = true
                break
            }
            val pos = o.optInt("queue_position", -1)
            if (pos != lastPos) {
                lastPos = pos
                if (pos > 0) say("В очереди: №" + pos + " · жду видеокарту…") else say("Рисую…")
            }
        }
        if (!done) {
            hordeCancel(id)
            return Pair(null, "Очередь бесплатных видеокарт сейчас длинная. Попробуйте чуть позже.")
        }
        val st = try {
            Net.request("GET", "$HORDE/generate/status/$id", hordeHeaders(), null, 30000)
        } catch (e: Exception) {
            return Pair(null, "Stable Horde: нет связи")
        }
        val img = try {
            JSONObject(st.text).getJSONArray("generations").getJSONObject(0).getString("img")
        } catch (e: Exception) {
            return Pair(null, "Stable Horde: нет картинки в ответе")
        }
        val bytes = if (img.startsWith("http")) {
            try {
                val g = Net.getBytes(img, 60000)
                if (g.first == 200) g.second else return Pair(null, "Stable Horde: не скачалась картинка")
            } catch (e: Exception) {
                return Pair(null, "Stable Horde: не скачалась картинка")
            }
        } else {
            try {
                Base64.decode(img, Base64.DEFAULT)
            } catch (e: Exception) {
                return Pair(null, "Stable Horde: битая картинка")
            }
        }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return Pair(null, "Stable Horde: битая картинка")
        return Pair(saveBitmap(ctx, bmp), null)
    }

    /** Нарисовать по описанию. Возвращает (путь, ошибка). Вызывать из фонового потока. */
    fun generate(ctx: Context, prefs: Prefs, prompt: String, say: (String) -> Unit, cancelled: () -> Boolean): Pair<String?, String?> {
        say("Придумываю картинку…")
        val en = toEnglish(prefs, prompt, false)
        if (cancelled()) return Pair(null, "Остановлено")
        say("Рисую… обычно до минуты")
        val seed = (Math.random() * 1000000).toInt()
        var err = ""
        ownKeys(ctx, prefs, en, null, say, cancelled)?.let { return Pair(it, null) }
        if (prefs.imageKeys && prefs.keyFor("hf").isNotBlank()) {
            val own = klein(ctx, prefs, en, null, 1024, 1024, cancelled)
            if (own.first != null) return own
        }
        for (model in listOf("flux", "turbo")) {
            if (cancelled()) return Pair(null, "Остановлено")
            val r = pollImage(ctx, en, model, seed)
            if (r.first != null) return r
            err = r.second ?: ""
            if (err.contains("нет связи")) break
        }
        say("Первый сервис занят, пробую запасной…")
        val k = klein(ctx, prefs, en, null, 1024, 1024, cancelled)
        if (k.first != null) return k
        err += "; " + (k.second ?: "")
        val h = horde(ctx, en, null, 512, 512, say, cancelled)
        if (h.first != null) return h
        return Pair(null, "Не получилось нарисовать. " + err + "; " + (h.second ?: ""))
    }

    private fun fit64(w: Int, h: Int, maxSide: Int): Pair<Int, Int> {
        val k = maxSide.toFloat() / maxOf(w, h).toFloat()
        val rw = maxOf(256, Math.round(w * k / 64f) * 64)
        val rh = maxOf(256, Math.round(h * k / 64f) * 64)
        return Pair(rw, rh)
    }

    /** Изменить фото по описанию (бесплатно, без ключа, через очередь Stable Horde). */
    fun edit(ctx: Context, prefs: Prefs, srcPath: String, instruction: String, say: (String) -> Unit, cancelled: () -> Boolean): Pair<String?, String?> {
        val src = BitmapFactory.decodeFile(srcPath) ?: return Pair(null, "Не получилось открыть фото")
        say("Готовлю описание…")
        val en = toEnglish(prefs, instruction, true)
        if (cancelled()) return Pair(null, "Остановлено")
        say("Меняю фото…")
        ownKeys(ctx, prefs, en + ". Keep everything else in the photo unchanged.", src, say, cancelled)?.let { return Pair(it, null) }
        val big = fit64(src.width, src.height, 768)
        val k = klein(ctx, prefs, en + ". Keep everything else in the photo unchanged.", scaleTo(src, 768), big.first, big.second, cancelled)
        if (k.first != null) return k
        if (cancelled()) return Pair(null, "Остановлено")
        say((k.second ?: "") + ". Пробую запасной сервис…")
        val sz = fit64(src.width, src.height, 512)
        val small = Bitmap.createScaledBitmap(src, sz.first, sz.second, true)
        say("Меняю фото… это может занять несколько минут")
        return horde(ctx, en, b64(small, 88), sz.first, sz.second, say, cancelled)
    }
}
