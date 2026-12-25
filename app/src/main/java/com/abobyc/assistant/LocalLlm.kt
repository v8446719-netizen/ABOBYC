package com.abobyc.assistant

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import java.io.File

/** Встроенный ИИ на телефоне (без Termux): модель скачивается один раз и работает без интернета. */
object LocalLlm {
    @Volatile
    var app: Context? = null

    class Model(val id: String, val title: String, val gb: String, val need: String, val file: String, val size: Long, val url: String)

    private const val HF = "https://huggingface.co/litert-community/"

    val models = listOf(
        Model("lite", "Лёгкий ИИ", "0,5 ГБ", "для слабых телефонов, от 3 ГБ ОЗУ", "llm-lite.task", 546660344L,
            HF + "Qwen2.5-0.5B-Instruct/resolve/main/Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task"),
        Model("mid", "Средний ИИ", "1,6 ГБ", "от 4 ГБ ОЗУ", "llm.task", 1597913616L,
            HF + "Qwen2.5-1.5B-Instruct/resolve/main/Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv1280.task"),
        Model("max", "Мощный ИИ", "3,9 ГБ", "от 8 ГБ ОЗУ, отвечает медленнее", "llm-max.task", 3944275882L,
            HF + "Phi-4-mini-instruct/resolve/main/Phi-4-mini-instruct_multi-prefill-seq_q8_ekv1280.task")
    )

    private var llm: LlmInference? = null
    private var loaded = ""

    private fun file(m: Model): File? = app?.getExternalFilesDir(null)?.let { File(it, m.file) }

    fun has(m: Model): Boolean = file(m)?.length() == m.size

    /** Выбранная модель, если скачана; иначе любая скачанная. */
    fun current(): Model? {
        val pick = store()?.getString("pick", null)
        return models.firstOrNull { it.id == pick && has(it) } ?: models.firstOrNull { has(it) }
    }

    fun ready(): Boolean = current() != null

    fun select(m: Model) {
        store()?.edit()?.putString("pick", m.id)?.apply()
    }

    private fun manager(): DownloadManager? = app?.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
    private fun store() = app?.getSharedPreferences("llm", Context.MODE_PRIVATE)
    private fun downloadId(m: Model): Long = store()?.getLong("id_" + m.id, -1L) ?: -1L

    /** Состояние одной строкой для настроек. */
    fun status(m: Model): String {
        if (has(m)) return if (current()?.id == m.id) "Выбрана · работает без интернета" else "Скачана · нажмите, чтобы выбрать"
        val id = downloadId(m)
        if (id >= 0) {
            manager()?.query(DownloadManager.Query().setFilterById(id))?.use { c ->
                if (c.moveToFirst()) {
                    val st = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    val got = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                    if (st == DownloadManager.STATUS_FAILED) return "Загрузка не удалась. Нажмите, чтобы повторить"
                    if (st != DownloadManager.STATUS_SUCCESSFUL) return "Скачивается: " + (got * 100 / m.size) + "%"
                }
            }
        }
        return m.gb + " · " + m.need
    }

    /** Идущая загрузка: сколько байт получено и ждёт ли она сеть. null — не качается. */
    fun progress(m: Model): Pair<Long, Boolean>? {
        val id = downloadId(m)
        if (id < 0 || has(m)) return null
        manager()?.query(DownloadManager.Query().setFilterById(id))?.use { c ->
            if (c.moveToFirst()) {
                val st = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                if (st == DownloadManager.STATUS_FAILED || st == DownloadManager.STATUS_SUCCESSFUL) return null
                val got = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                return Pair(got, st != DownloadManager.STATUS_RUNNING)
            }
        }
        return null
    }

    fun busy(m: Model): Boolean = status(m).startsWith("Скачивается")

    fun download(m: Model) {
        val ctx = app ?: return
        val dm = manager() ?: return
        val old = downloadId(m)
        if (old >= 0) dm.remove(old)
        file(m)?.delete()
        val r = DownloadManager.Request(Uri.parse(m.url))
            .setTitle("ABOBYC: " + m.title)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setAllowedOverMetered(true)
            .setDestinationInExternalFilesDir(ctx, null, m.file)
        store()?.edit()?.putLong("id_" + m.id, dm.enqueue(r))?.apply()
        select(m)
    }

    @Synchronized
    fun delete(m: Model) {
        llm?.close()
        llm = null
        loaded = ""
        val id = downloadId(m)
        if (id >= 0) manager()?.remove(id)
        store()?.edit()?.remove("id_" + m.id)?.apply()
        file(m)?.delete()
    }

    /** Возвращает (текст, ошибка). Вызывать из фонового потока. */
    @Synchronized
    fun generate(prompt: String): Pair<String?, String?> {
        return try {
            val m = current() ?: return Pair(null, "Встроенный ИИ: модель не скачана")
            if (loaded != m.file) {
                llm?.close()
                llm = null
            }
            val engine = llm ?: LlmInference.createFromOptions(
                app!!,
                LlmInference.LlmInferenceOptions.builder()
                    .setModelPath(file(m)!!.absolutePath)
                    .setMaxTokens(1280)
                    .build()
            ).also {
                llm = it
                loaded = m.file
            }
            val out = engine.generateResponse(prompt).trim()
            if (out.isEmpty()) Pair(null, "Встроенный ИИ: пустой ответ") else Pair(out, null)
        } catch (e: Throwable) {
            Pair(null, "Встроенный ИИ: " + (e.message ?: e.javaClass.simpleName))
        }
    }
}
