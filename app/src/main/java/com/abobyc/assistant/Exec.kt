package com.abobyc.assistant

import android.Manifest
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class Res(val ok: Boolean, val msg: String)

/** Выполнение одного действия на телефоне. */
object Exec {
    private val RU = Locale("ru", "RU")

    private val aliases: Map<String, List<String>> = mapOf(
        "телеграм" to listOf("telegram"),
        "телега" to listOf("telegram"),
        "ватсап" to listOf("whatsapp"),
        "вацап" to listOf("whatsapp"),
        "ютуб" to listOf("youtube"),
        "вк" to listOf("vk", "вконтакте"),
        "вконтакте" to listOf("vk", "вконтакте"),
        "хром" to listOf("chrome"),
        "гугл хром" to listOf("chrome"),
        "браузер" to listOf("chrome", "browser", "браузер", "firefox", "yandex"),
        "камера" to listOf("camera", "камера"),
        "камеру" to listOf("camera", "камера"),
        "настройки" to listOf("settings", "настройки"),
        "часы" to listOf("clock", "часы"),
        "калькулятор" to listOf("calculator", "калькулятор"),
        "карты" to listOf("maps", "карты"),
        "галерея" to listOf("gallery", "галерея", "photos", "фото"),
        "галерею" to listOf("gallery", "галерея", "photos", "фото"),
        "тикток" to listOf("tiktok"),
        "инстаграм" to listOf("instagram"),
        "сбербанк" to listOf("sber", "сбер"),
        "сбер" to listOf("sber", "сбер"),
        "почта" to listOf("mail", "gmail", "почта"),
        "почту" to listOf("mail", "gmail", "почта"),
        "музыка" to listOf("music", "музыка", "spotify"),
        "музыку" to listOf("music", "музыка", "spotify"),
        "плей маркет" to listOf("play store", "play маркет"),
        "контакты" to listOf("contacts", "контакты"),
        "телефон" to listOf("phone", "телефон", "dialer"),
        "сообщения" to listOf("messages", "сообщения", "sms"),
        "календарь" to listOf("calendar", "календарь"),
        "заметки" to listOf("notes", "keep", "заметки")
    )

    private var torchOn = false

    private val needOther = setOf("CLICK", "PICK", "OPEN_CHAT", "TYPE", "SEND", "SCROLL")

    fun run(ctx: Context, a: Act): Res {
        return try {
            val acc0 = AbobycAccess.inst
            val needs = needOther.contains(a.kind) ||
                (a.kind == "NAV" && a.arg == "back") ||
                ((a.kind == "MSG" || a.kind == "MSG_DRAFT") && a.app.isBlank())
            // Команда пришла из чата ABOBYC: действовать нужно в приложении, которое было открыто до него
            if (needs && acc0 != null && acc0.ownFront() && !acc0.leaveOwn()) {
                return Res(false, "Откройте нужное приложение: ABOBYC сейчас на экране")
            }
            inner(ctx, a)
        } catch (e: Exception) {
            Res(false, "Ошибка: " + (e.message ?: e.javaClass.simpleName))
        }
    }

    private fun start(ctx: Context, i: Intent) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
    }

    private fun needAccess(ctx: Context): Res {
        start(ctx, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        return Res(false, "Включите службу доступности ABOBYC (Настройки → Управление телефоном → Разрешения) и повторите")
    }

    private fun hms(sec: Int): String {
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s = sec % 60
        val b = StringBuilder()
        if (h > 0) b.append(h).append(" ч ")
        if (m > 0) b.append(m).append(" мин ")
        if (s > 0 && h == 0) b.append(s).append(" с")
        return b.toString().trim()
    }

    private fun inner(ctx: Context, a: Act): Res {
        when (a.kind) {
            "SAY" -> return Res(true, a.arg)

            "HELP" -> return Res(true, helpText())

            "TORCH" -> {
                val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
                var id: String? = null
                for (cid in cm.cameraIdList) {
                    val ok = cm.getCameraCharacteristics(cid).get(CameraCharacteristics.FLASH_INFO_AVAILABLE)
                    if (ok == true) {
                        id = cid
                        break
                    }
                }
                if (id == null) return Res(false, "На устройстве нет вспышки")
                val on = a.n == 1
                cm.setTorchMode(id, on)
                torchOn = on
                return Res(true, if (on) "Фонарик включён" else "Фонарик выключен")
            }

            "ALARM" -> {
                val i = Intent(AlarmClock.ACTION_SET_ALARM)
                i.putExtra(AlarmClock.EXTRA_HOUR, a.n)
                i.putExtra(AlarmClock.EXTRA_MINUTES, a.n2)
                i.putExtra(AlarmClock.EXTRA_MESSAGE, "ABOBYC")
                i.putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                start(ctx, i)
                return Res(true, "Будильник на " + String.format(Locale.US, "%02d:%02d", a.n, a.n2))
            }

            "ALARMS_UI" -> {
                start(ctx, Intent(AlarmClock.ACTION_SHOW_ALARMS))
                return Res(true, "Открыл будильники. Чтобы поставить: «поставь будильник на 7:00»")
            }

            "TIMER" -> {
                val i = Intent(AlarmClock.ACTION_SET_TIMER)
                i.putExtra(AlarmClock.EXTRA_LENGTH, a.n)
                i.putExtra(AlarmClock.EXTRA_MESSAGE, "ABOBYC")
                i.putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                start(ctx, i)
                return Res(true, "Таймер на " + hms(a.n))
            }

            "TIMER_UI" -> return Res(false, "На сколько поставить таймер? Например: «поставь таймер на 5 минут»")

            "REMIND" -> {
                if (a.n <= 0) return Res(false, "Когда напомнить? Например: «напомни через 10 минут позвонить маме»")
                Reminders.add(ctx, a.arg, a.n)
                var msg = "Напомню через " + hms(a.n) + ": " + a.arg
                if (Build.VERSION.SDK_INT >= 33 &&
                    ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    msg += " (выдайте разрешение на уведомления, иначе не увижу)"
                }
                return Res(true, msg)
            }

            "SCREEN_AWAKE", "SCREEN_TIMEOUT" -> {
                if (!Settings.System.canWrite(ctx)) {
                    start(ctx, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + ctx.packageName)))
                    return Res(false, "Разрешите изменение системных настроек, затем повторите команду")
                }
                val cr = ctx.contentResolver
                val want = if (a.kind == "SCREEN_AWAKE") Int.MAX_VALUE else a.n.coerceIn(15, 86400) * 1000
                Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, want)
                // проверяем, что телефон действительно принял значение
                Thread.sleep(400)
                val now = Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 0)
                if (now != want) return Res(false, "Телефон не дал это поставить, сейчас экран гаснет через " + hms(now / 1000))
                return Res(true, if (a.kind == "SCREEN_AWAKE") "Экран больше не будет гаснуть сам" else "Экран будет гаснуть через " + hms(want / 1000))
            }

            "BRIGHT_SET", "BRIGHT_DELTA" -> {
                if (!Settings.System.canWrite(ctx)) {
                    val i = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + ctx.packageName))
                    start(ctx, i)
                    return Res(false, "Разрешите изменение системных настроек, затем повторите команду")
                }
                val cr = ctx.contentResolver
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                val cur = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128) * 100 / 255
                val pct = if (a.kind == "BRIGHT_SET") a.n else cur + a.n
                val p = pct.coerceIn(1, 100)
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, (p * 255 / 100).coerceIn(1, 255))
                return Res(true, "Яркость $p%")
            }

            "VOL_SET", "VOL_DELTA" -> {
                val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                val target = if (a.kind == "VOL_SET") {
                    max * a.n.coerceIn(0, 100) / 100
                } else {
                    val step = maxOf(1, max * 20 / 100)
                    if (a.n < 0) cur - step else cur + step
                }
                val t = target.coerceIn(0, max)
                am.setStreamVolume(AudioManager.STREAM_MUSIC, t, AudioManager.FLAG_SHOW_UI)
                return Res(true, "Громкость " + (t * 100 / maxOf(1, max)) + "%")
            }

            "SETTING" -> {
                val action: String
                val label: String
                when (a.arg) {
                    "wifi" -> {
                        action = if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_INTERNET_CONNECTIVITY else Settings.ACTION_WIFI_SETTINGS
                        label = "Wi-Fi"
                    }
                    "data" -> {
                        action = Settings.ACTION_NETWORK_OPERATOR_SETTINGS
                        label = "мобильные данные"
                    }
                    "bt" -> {
                        action = Settings.ACTION_BLUETOOTH_SETTINGS
                        label = "Bluetooth"
                    }
                    "air" -> {
                        action = Settings.ACTION_AIRPLANE_MODE_SETTINGS
                        label = "авиарежим"
                    }
                    "saver" -> {
                        action = Settings.ACTION_BATTERY_SAVER_SETTINGS
                        label = "экономию энергии"
                    }
                    "loc" -> {
                        action = Settings.ACTION_LOCATION_SOURCE_SETTINGS
                        label = "геолокацию"
                    }
                    else -> {
                        action = Settings.ACTION_NFC_SETTINGS
                        label = "NFC"
                    }
                }
                start(ctx, Intent(action))
                return Res(true, "Открыл настройки: $label (Android не даёт приложениям переключать это самостоятельно)")
            }

            "DND" -> {
                val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (!nm.isNotificationPolicyAccessGranted) {
                    start(ctx, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                    return Res(false, "Разрешите ABOBYC доступ к «Не беспокоить» и повторите")
                }
                nm.setInterruptionFilter(
                    if (a.n == 1) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL
                )
                return Res(true, if (a.n == 1) "Режим «Не беспокоить» включён" else "Режим «Не беспокоить» выключен")
            }

            "MEDIA" -> {
                val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val code = when (a.arg) {
                    "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
                    "prev" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                    "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
                    else -> KeyEvent.KEYCODE_MEDIA_PLAY
                }
                am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
                am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
                val m = when (a.arg) {
                    "next" -> "Следующий трек"
                    "prev" -> "Предыдущий трек"
                    "pause" -> "Пауза"
                    else -> "Воспроизведение"
                }
                return Res(true, m)
            }

            "NAV" -> {
                val acc = AbobycAccess.inst ?: return needAccess(ctx)
                val ok = when (a.arg) {
                    "home" -> acc.global(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
                    "back" -> acc.global(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                    "recents" -> acc.global(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS)
                    "notif" -> acc.global(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
                    "lock" -> if (Build.VERSION.SDK_INT >= 28) acc.global(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN) else false
                    else -> if (Build.VERSION.SDK_INT >= 28) acc.global(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT) else false
                }
                val name = when (a.arg) {
                    "home" -> "Домой"
                    "back" -> "Назад"
                    "recents" -> "Недавние приложения"
                    "notif" -> "Шторка уведомлений"
                    "lock" -> "Экран заблокирован"
                    else -> "Скриншот"
                }
                return if (ok) Res(true, name) else Res(false, "Не удалось: $name (нужен Android 9+ для этого действия)")
            }

            "SCROLL" -> {
                val acc = AbobycAccess.inst ?: return needAccess(ctx)
                acc.scroll(a.arg == "down")
                return Res(true, if (a.arg == "down") "Прокрутил вниз" else "Прокрутил вверх")
            }

            "CLICK" -> {
                val acc = AbobycAccess.inst ?: return needAccess(ctx)
                for (attempt in 0 until 3) {
                    val before = acc.outline().first
                    for (v in AbobycAccess.variants(a.arg)) {
                        if (acc.clickText(v)) {
                            // проверяем, что нажатие что-то изменило (повторно не жмём, чтобы не переключить обратно)
                            acc.settle(1200L, 250L)
                            return if (acc.outline().first != before) Res(true, "Нажал «" + a.arg + "»")
                            else Res(true, "Нажал «" + a.arg + "», но на экране ничего не изменилось. Проверьте")
                        }
                    }
                    // кнопка может быть ниже: ждём загрузку, потом прокручиваем
                    if (attempt == 0) acc.settle(1200L, 250L)
                    else if (attempt == 1) {
                        acc.scroll(true)
                        acc.settle(900L, 250L)
                    }
                }
                return Res(false, "Не нашёл на экране «" + a.arg + "»")
            }

            "TYPE" -> {
                val acc = AbobycAccess.inst ?: return needAccess(ctx)
                if (acc.typeText(a.arg)) return Res(true, "Ввёл текст")
                val digits = a.arg.filter { it != ' ' && it != '-' }
                return if (acc.tapDigits(digits)) Res(true, "Набрал цифры на клавиатуре")
                else Res(false, "Нет поля ввода и цифровой клавиатуры на экране")
            }

            "CALL" -> {
                val c = findContact(ctx, a.arg)
                if (c == null) {
                    return Res(false, "Не нашёл контакт «" + a.arg + "» (проверьте доступ к контактам)")
                }
                val uri = Uri.parse("tel:" + Uri.encode(c.second))
                if (ctx.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
                    start(ctx, Intent(Intent.ACTION_CALL, uri))
                    return Res(true, "Звоню: " + c.first)
                }
                start(ctx, Intent(Intent.ACTION_DIAL, uri))
                return Res(true, "Набираю: " + c.first + " (выдайте разрешение на звонки в профиле, чтобы я звонил сам)")
            }

            "SMS", "MSG", "MSG_DRAFT" -> {
                // Имя может быть из нескольких слов, поэтому делим по контактам и псевдонимам
                val words = (a.arg + " " + a.arg2).trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
                var who = a.arg
                var body = a.arg2
                if (a.kind == "SMS" || body.isBlank() || (a.app.isBlank() && Contacts.find(ctx, who) == null)) {
                    val sp = Contacts.split(ctx, words)
                    who = sp.who
                    body = sp.rest
                }
                if ((a.kind == "MSG" || a.kind == "MSG_DRAFT") && a.app.isBlank() && words.isNotEmpty()) {
                    val sp0 = Contacts.split(ctx, words)
                    val acc0 = AbobycAccess.inst
                    if (sp0.hit == null && acc0 != null) {
                        val fg = acc0.foreground()
                        if (fg.isNotEmpty() && fg != ctx.packageName && acc0.firstEditable() != null) {
                            val msg = Gram.dictation(Prefs(ctx), words.joinToString(" "))
                            if (acc0.typeInOtherApp(msg)) {
                                if (a.kind == "MSG_DRAFT") return Res(true, "Набрал «" + msg + "», не отправляю. Скажите «отправь», когда нужно")
                                acc0.settle(500L)
                                if (!Confirm.gate(Prefs(ctx), msg, labelOf(ctx, fg))) {
                                    return Res(false, "Не отправил. Текст «" + msg.take(60) + "» остался в поле")
                                }
                                val sent = acc0.pressSend()
                                return Res(true, if (sent) "Написал и отправил: «" + msg + "»" else "Ввёл «" + msg + "». Скажите «отправь»")
                            }
                        }
                    }
                }
                val appName = if (a.kind == "SMS") "смс" else a.app
                return Messenger.send(ctx, Prefs(ctx), appName, who, Gram.dictation(Prefs(ctx), body), { }, a.kind != "MSG_DRAFT")
            }

            "SEARCH" -> {
                val engine = if (Prefs(ctx).searchGoogle) "google" else "yandex"
                return if (Web.open(ctx, WebFind.Query(a.arg, engine).url())) Res(true, "Ищу: " + a.arg)
                else Res(false, "Не нашёл браузер для поиска")
            }

            "URL" -> {
                val u = if (a.arg.startsWith("http")) a.arg else "https://" + a.arg
                return if (Web.open(ctx, u)) Res(true, "Открываю " + a.arg)
                else Res(false, "Не нашёл браузер для поиска")
            }

            "TIME" -> return Res(true, "Сейчас " + SimpleDateFormat("HH:mm", L.locale()).format(Date()))

            "DATE" -> return Res(true, "Сегодня " + SimpleDateFormat("d MMMM yyyy, EEEE", L.locale()).format(Date()))

            "BATTERY" -> {
                val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
                val p = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                return Res(true, "Заряд батареи: $p%")
            }

            "MAPS" -> {
                val u = "https://www.google.com/maps/dir/?api=1&destination=" + URLEncoder.encode(a.arg, "UTF-8")
                start(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(u)))
                return Res(true, "Строю маршрут до «" + a.arg + "»")
            }

            "MAPSEARCH" -> {
                val u = "https://www.google.com/maps/search/?api=1&query=" + URLEncoder.encode(a.arg, "UTF-8")
                start(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(u)))
                return Res(true, "Ищу на карте: " + a.arg)
            }

            "PLAY" -> {
                val u = "https://www.youtube.com/results?search_query=" + URLEncoder.encode(a.arg, "UTF-8")
                start(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(u)))
                return Res(true, "Ищу в YouTube: " + a.arg)
            }

            "NOTE" -> {
                val p = Prefs(ctx)
                val l = p.notes()
                l.add(a.arg)
                p.saveNotes(l)
                return Res(true, "Записал: " + a.arg)
            }

            "NOTES_SHOW" -> {
                val l = Prefs(ctx).notes()
                if (l.isEmpty()) return Res(true, "Заметок пока нет. Скажите: «запомни купить хлеб»")
                val sb = StringBuilder("Ваши заметки:")
                for (i in l.indices) sb.append("\n").append(i + 1).append(". ").append(l[i])
                return Res(true, sb.toString())
            }

            "NOTES_CLEAR" -> {
                Prefs(ctx).saveNotes(ArrayList<String>())
                return Res(true, "Заметки удалены")
            }

            "COPY" -> {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("ABOBYC", a.arg))
                return Res(true, "Скопировал в буфер обмена")
            }

            "CALC" -> {
                val e = if (Calc.eval(a.arg) != null) a.arg else Calc.fromWords(a.arg)
                val v = Calc.eval(e) ?: return Res(false, "Не смог посчитать «" + a.arg + "»")
                return Res(true, e + " = " + Calc.format(v))
            }

            "OPEN" -> return openApp(ctx, a.arg)

            "WAIT" -> return Res(true, "")

            "REMEMBER" -> {
                val p = Prefs(ctx)
                if (!p.memoryOn) return Res(false, "Память выключена (Настройки → Память и текст → Память)")
                val l = p.memory()
                if (!l.contains(a.arg)) l.add(a.arg)
                p.saveMemory(l)
                return Res(true, "Запомнил: " + a.arg)
            }

            "PICK" -> {
                val acc = AbobycAccess.inst ?: return needAccess(ctx)
                return if (acc.clickNth(maxOf(1, a.n))) Res(true, "Выбрал №" + maxOf(1, a.n)) else Res(false, "Не нашёл в списке элемент №" + a.n)
            }

            "SEND" -> {
                val acc = AbobycAccess.inst ?: return needAccess(ctx)
                return if (acc.pressSend()) Res(true, "Отправил") else Res(false, "Не нашёл кнопку отправки")
            }

            "OPEN_CHAT" -> {
                val acc = AbobycAccess.inst ?: return needAccess(ctx)
                return if (acc.clickNth(maxOf(1, a.n))) Res(true, "Открыл чат №" + maxOf(1, a.n)) else Res(false, "Не нашёл чат")
            }

            else -> return Res(false, "Не понял: «" + a.arg + "». Скажите «что ты умеешь» — покажу примеры")
        }
    }

    /** Варианты названия для поиска на экране: «50 на 50» = «50/50», без начального «с». */
    private fun clickVariants(q0: String): List<String> {
        val q = q0.trim()
        val num = q.replace(Regex("(\\d+)\\s*(?:на|из|/)\\s*(\\d+)"), "$1/$2")
        val out = LinkedHashSet<String>()
        out.add(q)
        out.add(num)
        out.add(num.replace(Regex("^(?:с|со)\\s+"), ""))
        out.add(q.replace(Regex("^(?:с|со)\\s+"), ""))
        return out.filter { it.isNotBlank() }
    }

    private fun norm(s: String): String {
        return s.lowercase(RU).replace('ё', 'е').replace(Regex("[^a-zа-я0-9]"), "")
    }

    private class AppInfo(val label: String, val pkg: String)

    private var appCache: List<AppInfo> = emptyList()
    private var appCacheAt = 0L

    private fun apps(ctx: Context): List<AppInfo> {
        val now = System.currentTimeMillis()
        if (appCache.isNotEmpty() && now - appCacheAt < 60000L) return appCache
        val pm = ctx.packageManager
        val main = Intent(Intent.ACTION_MAIN)
        main.addCategory(Intent.CATEGORY_LAUNCHER)
        val out = ArrayList<AppInfo>()
        val seen = HashSet<String>()
        for (ri in pm.queryIntentActivities(main, 0)) {
            val pkg = ri.activityInfo.packageName
            if (!seen.add(pkg)) continue
            out.add(AppInfo(ri.loadLabel(pm).toString(), pkg))
        }
        appCache = out
        appCacheAt = now
        return out
    }

    /** Названия всех установленных приложений (для подсказки ИИ). */
    fun appNames(ctx: Context): List<String> {
        return try {
            apps(ctx).map { it.label }.distinct()
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun appLabels(ctx: Context): String {
        return try {
            apps(ctx).map { it.label }.distinct().sorted().take(220).joinToString(", ")
        } catch (e: Exception) {
            ""
        }
    }

    /** Открывает системное окно удаления: подтверждает сам пользователь. */
    fun uninstall(ctx: Context, name: String): String {
        val n = name.lowercase(RU).replace('ё', 'е').trim()
        val keys = listOf(n) + (aliases[n] ?: aliases[n.replace(" ", "")] ?: emptyList())
        val found = apps(ctx).map { a -> a to keys.maxOf { Fuzzy.score(it, a.label) } }.maxByOrNull { it.second }
        if (found == null || found.second < 60) return "✗ Не нашёл приложение «$name»"
        val i = Intent(Intent.ACTION_DELETE, android.net.Uri.parse("package:" + found.first.pkg))
        start(ctx, i)
        return "🗑 Удаление «" + found.first.label + "»: подтвердите в окне"
    }

    private fun openApp(ctx: Context, name: String): Res {
        val n = name.lowercase(RU).replace('ё', 'е').trim()
            .replace(Regex("^яндекс[ .]*музык\\S*$"), "я.музыка")
            .replace(Regex("^(?:хаб|хап|хапп|хэпп|хепп)$"), "happ")
        if (n == "камера" || n == "камеру") {
            start(ctx, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
            return Res(true, "Открыл камеру")
        }
        if (n == "настройки" || n == "настройка") {
            start(ctx, Intent(Settings.ACTION_SETTINGS))
            return Res(true, "Открыл настройки")
        }
        val f = findApp(ctx, n) ?: return Res(false, "Не нашёл приложение «$name»")
        val li = ctx.packageManager.getLaunchIntentForPackage(f.second) ?: return Res(false, "Не могу запустить «" + f.first + "»")
        start(ctx, li)
        Messenger.remember(f.second)
        val acc = AbobycAccess.inst
        if (acc != null && android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            // ждём, пока приложение действительно появится на экране
            var shown = acc.waitForeground(f.second, 4500L)
            if (!shown) {
                start(ctx, li)
                shown = acc.waitForeground(f.second, 3000L)
            }
            acc.settle(1600L, 260L)
            if (!shown) return Res(true, "Запустил " + f.first + ", но не вижу, что оно открылось")
        }
        return Res(true, "Открыл " + f.first)
    }

    /** Ищет контакт по имени (с падежами, псевдонимами). Возвращает (имя, номер). */
    private fun findContact(ctx: Context, who: String): Pair<String, String>? {
        val h = Contacts.find(ctx, who) ?: return null
        return Pair(h.name, h.number)
    }

    private val messengerWords = listOf(
        "telegram", "whatsapp", "vkontakte", "com.vkontakte", "viber", "ayugram", "nekogram", "messenger",
        "instagram", "discord", "signal", "max.", "ru.oneme", "icq", "skype", "imo", "line", "wechat", "kate", "vk.", "mms", "messaging"
    )

    fun isMessenger(pkg: String): Boolean {
        val p = pkg.lowercase(Locale.US)
        return messengerWords.any { p.contains(it) }
    }

    fun labelOf(ctx: Context, pkg: String): String {
        return apps(ctx).firstOrNull { it.pkg == pkg }?.label ?: pkg
    }

    /** (название, пакет) по произнесённому названию приложения. */
    private val appFillers = setOf(
        "наверное", "пожалуйста", "ну", "мне", "там", "вот", "ка", "плиз", "быстро", "сейчас", "тогда", "приложение",
        "приложуху", "программу", "программа", "давай", "эм", "типа", "короче", "может", "бы", "нибудь"
    )
    private val verbWords = appFillers + setOf(
        "открой", "открыть", "запусти", "включи", "найди", "покажи", "поставь", "позвони", "напиши", "зайди", "нажми", "выбери", "перейди"
    )

    private fun appTokens(s: String): List<String> = AbobycAccess.tokens(s).filter { !appFillers.contains(it) }

    private fun dice(q: List<String>, l: List<String>): Int {
        if (q.isEmpty() || l.isEmpty()) return 0
        val rest = ArrayList(l)
        var hit = 0
        for (x in q) {
            val k = rest.indexOfFirst { AbobycAccess.sameWord(x, it) }
            if (k >= 0) {
                hit++
                rest.removeAt(k)
            }
        }
        return 200 * hit / (q.size + l.size)
    }

    private fun appKeys(name: String): List<String> {
        val n1 = name.lowercase(RU).replace('ё', 'е').trim()
            .replace(Regex("^а[ юй]*[ -]?грам\\S*$"), "ayugram")
        val n = appTokens(n1).joinToString(" ").ifEmpty { n1 }
        val keys = ArrayList<String>()
        keys.add(n)
        val al = aliases[n]
        if (al != null) keys.addAll(al)
        return keys
    }

    private fun bestByDice(ctx: Context, keys: List<String>): Triple<AppInfo?, Int, Boolean> {
        var best: AppInfo? = null
        var bestD = 0
        var tie = false
        for (app in apps(ctx)) {
            val lt = AbobycAccess.tokens(app.label)
            var d = 0
            for (k in keys) d = maxOf(d, dice(appTokens(k), lt))
            if (d > bestD) {
                bestD = d
                best = app
                tie = false
            } else if (d == bestD && d > 0) {
                tie = true
            }
        }
        return Triple(best, bestD, tie)
    }

    /** Приложение определено однозначно и точно (можно открывать без ИИ). */
    fun appSure(ctx: Context, name: String): Boolean {
        val bd = bestByDice(ctx, appKeys(name))
        return bd.first != null && bd.second >= 100 && !bd.third
    }

    /** Приложения, названия которых похожи на сказанное: подсказка для ИИ. */
    fun similarApps(ctx: Context, text: String, max: Int): List<String> {
        val q = appTokens(text).filter { it.length >= 3 && !verbWords.contains(it) }
        if (q.isEmpty()) return emptyList()
        val scored = ArrayList<Pair<Int, String>>()
        for (app in apps(ctx)) {
            val lt = AbobycAccess.tokens(app.label)
            var hit = 0
            for (x in q) {
                if (lt.any { AbobycAccess.sameWord(x, it) || (x.length >= 4 && it.startsWith(x.take(4))) }) hit++
            }
            if (hit > 0) scored.add(Pair(hit * 100 - app.label.length, app.label))
        }
        return scored.sortedByDescending { it.first }.map { it.second }.distinct().take(max)
    }

    fun findApp(ctx: Context, name: String): Pair<String, String>? {
        val keys = appKeys(name)
        val n = keys[0]
        // точное совпадение по словам названия: «Яндекс Музыка», а не просто «Яндекс»
        val bd = bestByDice(ctx, keys)
        val a0 = bd.first
        if (a0 != null && bd.second >= 80 && !bd.third) return Pair(a0.label, a0.pkg)
        var best: AppInfo? = null
        var bestScore = 0
        for (app in apps(ctx)) {
            var score = 0
            for (k in keys) {
                score = maxOf(score, Fuzzy.score(k, app.label))
                if (k.length >= 4 && app.pkg.lowercase(Locale.US).contains(norm(k))) score = maxOf(score, 45)
            }
            if (score > bestScore) {
                bestScore = score
                best = app
            }
        }
        val b = best
        return if (b == null || bestScore < 50) null else Pair(b.label, b.pkg)
    }

    fun helpText(): String {
        return "Примеры команд (можно несколько сразу через «и» или запятую):\n" +
            "• включи фонарик и поставь будильник на 7:00\n" +
            "• яркость на 30, громкость на 50\n" +
            "• убавь яркость / прибавь громкость\n" +
            "• поставь таймер на 5 минут\n" +
            "• напомни через 10 минут позвонить маме\n" +
            "• открой Telegram / открой камеру\n" +
            "• позвони маме / напиши маме привет\n" +
            "• открой вк, отправь сообщение подруге привет (так же Telegram, WhatsApp, СМС)\n" +
            "• открой вк, выбери первый чат и напиши привет\n" +
            "• что на экране / реши задачу на экране / дай ответ\n" +
            "• запомни, что мою подругу зовут …\n" +
            "• найди в гугле погода на завтра\n" +
            "• найди крымское вино в Яндексе\n" +
            "• сканируй QR\n" +
            "• следующий трек / пауза\n" +
            "• домой / назад / недавние / скриншот\n" +
            "• нажми на «Войти» / прокрути вниз / введи текст привет\n" +
            "• включи не беспокоить / открой Wi-Fi\n" +
            "• который час / сколько заряда\n" +
            "• какая погода в Москве\n" +
            "• проложи маршрут до вокзала / найди рядом аптеку\n" +
            "• включи песню Дождь (поиск в YouTube)\n" +
            "• запомни купить хлеб / покажи заметки\n" +
            "• сколько будет 15 процентов от 200\n" +
            "• просто «выключи» — выключу то, что включали последним\n" +
            "Всё остальное — вопросы, переводы, идеи — поймёт ИИ. С бесплатным ключом он отвечает быстрее: Профиль → Быстрая настройка."
    }
}
