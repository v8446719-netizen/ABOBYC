package com.abobyc.assistant

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

object Reminders {
    const val CH = "abobyc_reminders"

    fun add(ctx: Context, text: String, delaySec: Int): Reminder {
        val p = Prefs(ctx)
        val l = p.reminders()
        val id = ((System.currentTimeMillis() / 1000L) % 1000000000L).toInt() + l.size
        val r = Reminder(id, System.currentTimeMillis() + delaySec * 1000L, text)
        l.add(r)
        p.saveReminders(l)
        schedule(ctx, r)
        return r
    }

    fun schedule(ctx: Context, r: Reminder) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.at, pending(ctx, r.id, r.text))
    }

    fun cancel(ctx: Context, r: Reminder) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(pending(ctx, r.id, r.text))
        val p = Prefs(ctx)
        p.saveReminders(p.reminders().filter { it.id != r.id })
    }

    private fun pending(ctx: Context, id: Int, text: String): PendingIntent {
        val i = Intent(ctx, ReminderReceiver::class.java)
        i.putExtra("id", id)
        i.putExtra("text", text)
        return PendingIntent.getBroadcast(ctx, id, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        val id = i.getIntExtra("id", 0)
        val text = i.getStringExtra("text") ?: "Напоминание"
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(Reminders.CH, "Напоминания", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(ctx, Reminders.CH)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(L.tr("ABOBYC · напоминание"))
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        nm.notify(id, n)
        val p = Prefs(ctx)
        p.saveReminders(p.reminders().filter { it.id != id })
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        if (i.action != Intent.ACTION_BOOT_COMPLETED && i.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        IslandService.restore(ctx)
        val now = System.currentTimeMillis()
        for (r in Prefs(ctx).reminders()) {
            if (r.at > now) Reminders.schedule(ctx, r)
        }
    }
}
