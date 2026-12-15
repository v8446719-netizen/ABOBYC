package com.abobyc.assistant

import android.content.Context
import android.os.BatteryManager
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** «Доброе утро» или «сводка»: дата, время, заряд и совет. */
object Briefing {
    private val cmd = Regex("^(?:доброе утро|добрый день|добрый вечер|сводка|мой день)[.! ]*$", RegexOption.IGNORE_CASE)

    fun handle(ctx: Context, text: String, done: (String) -> Unit): Boolean {
        if (!cmd.matches(text.trim())) return false
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val hello = when (hour) {
            in 5..11 -> "🌅 Доброе утро!"
            in 12..17 -> "☀️ Добрый день!"
            in 18..22 -> "🌆 Добрый вечер!"
            else -> "🌙 Доброй ночи!"
        }
        val now = SimpleDateFormat("EEEE, d MMMM, HH:mm", Locale("ru")).format(Date())
        val battery = (ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager)
            .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val tip = when {
            battery < 25 -> "🔌 Пора поставить телефон на зарядку."
            hour >= 22 || hour < 5 -> "😴 Не забудьте поставить будильник."
            else -> "✨ Хорошего дня!"
        }
        done("$hello\n📅 Сегодня $now\n🔋 Заряд $battery%\n$tip")
        return true
    }
}
