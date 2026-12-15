package com.abobyc.assistant

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.OpenableColumns
import java.util.zip.ZipInputStream

/** Вложения в чат: фото, PDF (первые страницы как картинка), Word и обычные текстовые файлы. */
object Attach {
    class Item(val kind: String, val name: String, val path: String?, val b64: String?, val text: String?)

    private val textExt = setOf(
        "txt", "md", "csv", "json", "xml", "html", "htm", "log", "kt", "java", "py", "js", "ts", "c", "cpp", "h",
        "cs", "go", "rs", "sh", "yml", "yaml", "ini", "cfg", "sql", "css", "tex", "srt", "rtf"
    )

    private fun displayName(ctx: Context, uri: Uri): String {
        try {
            ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (i >= 0 && c.moveToFirst()) {
                    val n = c.getString(i)
                    if (!n.isNullOrBlank()) return n
                }
            }
        } catch (e: Exception) {
        }
        return uri.lastPathSegment ?: "файл"
    }

    /** Возвращает (вложение, ошибка). Вызывать из фонового потока. */
    fun read(ctx: Context, uri: Uri): Pair<Item?, String?> {
        val name = displayName(ctx, uri)
        val low = name.lowercase()
        val mime = ctx.contentResolver.getType(uri) ?: ""
        try {
            if (mime.startsWith("image/")) {
                val bmp = Imgs.decode(ctx, uri, 1280) ?: return Pair(null, "Не получилось открыть фото")
                val path = Imgs.saveBitmap(ctx, bmp)
                val b64 = Imgs.b64(Imgs.scaleTo(bmp, 1024), 82)
                return Pair(Item("photo", name, path, b64, null), null)
            }
            if (low.endsWith(".pdf") || mime == "application/pdf") return readPdf(ctx, uri, name)
            if (low.endsWith(".docx")) return readDocx(ctx, uri, name)
            val ext = low.substringAfterLast('.', "")
            val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return Pair(null, "Не получилось открыть файл")
            val head = bytes.take(2000)
            val nuls = head.count { it.toInt() == 0 }
            if (nuls > 0 && !textExt.contains(ext)) {
                return Pair(null, "Этот тип файла я пока не читаю. Подойдут фото, PDF, Word (.docx) и текстовые файлы.")
            }
            val txt = String(bytes, Charsets.UTF_8).take(20000)
            if (txt.isBlank()) return Pair(null, "В файле нет текста")
            return Pair(Item("file", name, null, null, txt), null)
        } catch (e: Throwable) {
            return Pair(null, "Не получилось прочитать: " + (e.message ?: e.javaClass.simpleName))
        }
    }

    private fun readDocx(ctx: Context, uri: Uri, name: String): Pair<Item?, String?> {
        val st = ctx.contentResolver.openInputStream(uri) ?: return Pair(null, "Не получилось открыть файл")
        ZipInputStream(st).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.name == "word/document.xml") {
                    val xml = String(z.readBytes(), Charsets.UTF_8)
                    val t = xml.replace("</w:p>", "\n").replace("<w:tab/>", "\t")
                        .replace(Regex("<[^>]+>"), "")
                        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                        .replace("&quot;", "\"").replace("&apos;", "'")
                        .replace(Regex("\n{3,}"), "\n\n").trim()
                    if (t.isBlank()) return Pair(null, "В документе нет текста")
                    return Pair(Item("file", name, null, null, t.take(20000)), null)
                }
            }
        }
        return Pair(null, "Не нашёл текст в документе")
    }

    private fun readPdf(ctx: Context, uri: Uri, name: String): Pair<Item?, String?> {
        val pfd = ctx.contentResolver.openFileDescriptor(uri, "r") ?: return Pair(null, "Не получилось открыть PDF")
        try {
            val r = PdfRenderer(pfd)
            val n = minOf(2, r.pageCount)
            if (n == 0) {
                r.close()
                return Pair(null, "В PDF нет страниц")
            }
            val pages = ArrayList<Bitmap>()
            for (i in 0 until n) {
                val pg = r.openPage(i)
                val w = 900
                val h = maxOf(1, (pg.height * (w.toFloat() / pg.width.toFloat())).toInt())
                val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                b.eraseColor(Color.WHITE)
                pg.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                pg.close()
                pages.add(b)
            }
            r.close()
            var total = 0
            for (b in pages) total += b.height
            val sheet = Bitmap.createBitmap(900, total, Bitmap.Config.ARGB_8888)
            val cv = Canvas(sheet)
            var y = 0f
            for (b in pages) {
                cv.drawBitmap(b, 0f, y, null)
                y += b.height.toFloat()
            }
            return Pair(Item("pdf", name, null, Imgs.b64(Imgs.scaleTo(sheet, 1600), 80), null), null)
        } catch (e: Throwable) {
            return Pair(null, "Не получилось открыть PDF (возможно, он защищён паролем)")
        } finally {
            try {
                pfd.close()
            } catch (e: Exception) {
            }
        }
    }
}
