package com.abobyc.assistant

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Резервная копия в один zip: настройки, чаты, уроки, картинки и фон. Ключи ИИ и адреса не входят. */
object Backup {
    private val stores = listOf("abobyc", "abobyc_chats", "lessons")
    private val safeName = Regex("[A-Za-z0-9_-][A-Za-z0-9_.-]*")

    private fun secret(k: String): Boolean =
        k == "aiKey" || k.startsWith("key_") || k.contains("url", true) || k.contains("token", true)

    fun export(ctx: Context, uri: Uri): Boolean = try {
        val root = JSONObject().put("app", "abobyc").put("v", 1)
        for (name in stores) {
            val o = JSONObject()
            for ((k, v) in ctx.getSharedPreferences(name, Context.MODE_PRIVATE).all) {
                if (secret(k) || v == null) continue
                val item = JSONObject()
                when (v) {
                    is String -> item.put("t", "s").put("v", v)
                    is Boolean -> item.put("t", "b").put("v", v)
                    is Int -> item.put("t", "i").put("v", v)
                    is Long -> item.put("t", "l").put("v", v)
                    is Float -> item.put("t", "f").put("v", v.toDouble())
                    is Set<*> -> item.put("t", "ss").put("v", JSONArray(v.toList()))
                }
                o.put(k, item)
            }
            root.put(name, o)
        }
        ZipOutputStream(ctx.contentResolver.openOutputStream(uri, "wt")!!).use { z ->
            z.putNextEntry(ZipEntry("data.json"))
            z.write(root.toString().toByteArray())
            z.closeEntry()
            val files = ArrayList<Pair<String, File>>()
            File(ctx.filesDir, "imgs").listFiles()?.forEach { files.add(Pair("imgs/" + it.name, it)) }
            if (UserBg.exists(ctx)) files.add(Pair("bg_user", UserBg.file(ctx)))
            if (Avatar.file(ctx).exists()) files.add(Pair("avatar", Avatar.file(ctx)))
            for ((path, f) in files) {
                if (!f.isFile) continue
                z.putNextEntry(ZipEntry(path))
                f.inputStream().use { it.copyTo(z) }
                z.closeEntry()
            }
        }
        true
    } catch (e: Throwable) {
        false
    }

    /** Сначала всё читается во временную папку; данные меняются, только если копия целая. */
    fun restore(ctx: Context, uri: Uri): Boolean {
        val tmp = File(ctx.cacheDir, "restore")
        tmp.deleteRecursively()
        File(tmp, "imgs").mkdirs()
        return try {
            var total = 0L
            ZipInputStream(ctx.contentResolver.openInputStream(uri)!!).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    val n = e.name
                    val ok = n == "data.json" || n == "bg_user" || n == "avatar" ||
                        (n.startsWith("imgs/") && safeName.matches(n.removePrefix("imgs/")))
                    if (!ok) continue
                    File(tmp, n).outputStream().use { out ->
                        val buf = ByteArray(65536)
                        while (true) {
                            val c = z.read(buf)
                            if (c < 0) break
                            total += c
                            if (total > 600L * 1024 * 1024) throw IllegalStateException("too big")
                            out.write(buf, 0, c)
                        }
                    }
                }
            }
            val root = JSONObject(File(tmp, "data.json").readText())
            if (root.getString("app") != "abobyc") throw IllegalStateException("not ours")
            val parsed = stores.map { Pair(it, root.getJSONObject(it)) }

            for (r in Prefs(ctx).reminders()) Reminders.cancel(ctx, r)
            for ((name, o) in parsed) {
                val sp = ctx.getSharedPreferences(name, Context.MODE_PRIVATE)
                val ed = sp.edit()
                for (k in sp.all.keys) if (!secret(k)) ed.remove(k)
                for (k in o.keys()) {
                    if (secret(k)) continue
                    val it = o.getJSONObject(k)
                    when (it.optString("t")) {
                        "s" -> ed.putString(k, it.getString("v"))
                        "b" -> ed.putBoolean(k, it.getBoolean("v"))
                        "i" -> ed.putInt(k, it.getInt("v"))
                        "l" -> ed.putLong(k, it.getLong("v"))
                        "f" -> ed.putFloat(k, it.getDouble("v").toFloat())
                        "ss" -> {
                            val a = it.getJSONArray("v")
                            ed.putStringSet(k, (0 until a.length()).map { i -> a.getString(i) }.toSet())
                        }
                    }
                }
                ed.commit()
            }
            val imgs = File(ctx.filesDir, "imgs")
            imgs.mkdirs()
            File(tmp, "imgs").listFiles()?.forEach { it.copyTo(File(imgs, it.name), true) }
            val bg = File(tmp, "bg_user")
            if (bg.isFile) bg.copyTo(UserBg.file(ctx), true)
            val av = File(tmp, "avatar")
            if (av.isFile) av.copyTo(Avatar.file(ctx), true)
            val now = System.currentTimeMillis()
            for (r in Prefs(ctx).reminders()) if (r.at > now) Reminders.schedule(ctx, r)
            true
        } catch (e: Throwable) {
            false
        } finally {
            tmp.deleteRecursively()
        }
    }
}
