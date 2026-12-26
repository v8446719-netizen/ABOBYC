package com.abobyc.assistant

import android.content.Context
import android.content.Intent
import android.net.Uri

/** Ссылки открываем в том браузере, который выбрал человек. */
object Web {
    /** Установленные браузеры: пакет и название. */
    fun browsers(ctx: Context): List<Pair<String, String>> {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse("http://")).addCategory(Intent.CATEGORY_BROWSABLE)
        val pm = ctx.packageManager
        return pm.queryIntentActivities(i, android.content.pm.PackageManager.MATCH_ALL)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
    }

    fun chosenName(ctx: Context): String {
        val p = Prefs(ctx).browser
        return browsers(ctx).firstOrNull { it.first == p }?.second ?: "Как в телефоне"
    }

    fun open(ctx: Context, url: String): Boolean {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val chosen = Prefs(ctx).browser
        if (chosen.isNotEmpty()) {
            try {
                ctx.startActivity(Intent(i).setPackage(chosen))
                return true
            } catch (e: Exception) {
                // браузер удалили: открываем обычным способом
            }
        }
        return try {
            ctx.startActivity(i)
            true
        } catch (e: Exception) {
            false
        }
    }
}
