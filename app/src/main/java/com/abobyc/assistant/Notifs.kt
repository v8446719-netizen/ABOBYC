package com.abobyc.assistant

import android.app.Notification
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Уведомления держатся только в памяти: на диск не пишутся. */
object Notifs {
    private val items = LinkedHashMap<String, String>()

    private val ask = Regex(
        "^(сводка уведомлений|что (мне )?(писали|написали|пришло)( пока меня не было)?|что в уведомлениях)[?.!]*$",
        RegexOption.IGNORE_CASE
    )

    fun isRequest(text: String): Boolean = ask.matches(text.trim())

    fun enabled(ctx: Context): Boolean =
        Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners")
            ?.split(":")?.any { it.startsWith(ctx.packageName + "/") } == true

    @Synchronized
    fun put(key: String, line: String) {
        items.remove(key)
        items[key] = line
        while (items.size > 60) items.remove(items.keys.first())
    }

    @Synchronized
    fun dump(): String = items.values.joinToString("\n")
}

class NotifyService : NotificationListenerService() {
    override fun onListenerConnected() {
        try {
            activeNotifications?.forEach { onNotificationPosted(it) }
        } catch (e: Exception) {
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val n = sbn ?: return
        if (n.packageName == packageName || n.isOngoing) return
        if (n.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val x = n.notification.extras
        val title = x.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val text = x.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        if (title.isEmpty() && text.isEmpty()) return
        val app = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(n.packageName, 0)).toString()
        } catch (e: Exception) {
            n.packageName
        }
        // коды из смс и банков не должны уходить в ИИ
        val safe = (title + ": " + text).replace(Regex("\\d(?:[ -]?\\d){3,}"), "••••").replace("\n", " ").take(300)
        val time = SimpleDateFormat("HH:mm", Locale.US).format(Date(n.postTime))
        Notifs.put(n.key, "$time [$app] $safe")
    }
}
