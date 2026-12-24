package com.abobyc.assistant

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.TileService
import android.widget.RemoteViews

/** Виджет на рабочий стол: «Сказать» и «Чат». */
class AbobycWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val v = RemoteViews(context.packageName, R.layout.widget)
        v.setOnClickPendingIntent(R.id.w_listen, open(context, "listen", 1))
        v.setOnClickPendingIntent(R.id.w_chat, open(context, "chat", 2))
        for (id in ids) manager.updateAppWidget(id, v)
    }

    private fun open(ctx: Context, extra: String, code: Int): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).setAction("abobyc.widget.$extra").putExtra(extra, true)
        return PendingIntent.getActivity(ctx, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}

/** Плитка в шторке: сразу слушать. */
class AbobycTile : TileService() {
    override fun onClick() {
        super.onClick()
        if (isLocked) unlockAndRun { go() } else go()
    }

    @Suppress("DEPRECATION")
    private fun go() {
        val i = Intent(this, MainActivity::class.java).putExtra("listen", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 3, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        } else {
            startActivityAndCollapse(i)
        }
    }
}
