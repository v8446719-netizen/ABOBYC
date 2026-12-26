package com.abobyc.assistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Msg(val role: String, val text: String, val ts: Long)
data class Scenario(val name: String, val cmds: String)
data class Reminder(val id: Int, val at: Long, val text: String)

/** Все настройки приложения. Хранятся только на телефоне. */
class Prefs(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("abobyc", Context.MODE_PRIVATE)
    init { Persona.app = ctx.applicationContext }

    private fun str(k: String, d: String): String = sp.getString(k, d) ?: d
    private fun bool(k: String, d: Boolean): Boolean = sp.getBoolean(k, d)
    private fun int(k: String, d: Int): Int = sp.getInt(k, d)
    private fun flt(k: String, d: Float): Float = sp.getFloat(k, d)
    private fun putS(k: String, v: String) { sp.edit().putString(k, v).apply() }
    private fun putB(k: String, v: Boolean) { sp.edit().putBoolean(k, v).apply() }
    private fun putI(k: String, v: Int) { sp.edit().putInt(k, v).apply() }
    private fun putF(k: String, v: Float) { sp.edit().putFloat(k, v).apply() }

    /** Язык приложения: 0 русский, 1 English. */
    var appLang: Int
        get() = int("app_lang", 0)
        set(v) {
            putI("app_lang", v)
            L.en = v == 1
        }

    init {
        L.en = int("app_lang", 0) == 1
        LocalLlm.app = ctx.applicationContext
        Persona.key = voiceKey
    }

    // ---------- профиль ----------
    /** Имя и ник это одно и то же: если ник есть, приложение называет человека по нему. */
    var name: String
        get() {
            val n = nick
            if (n.isEmpty()) return str("name", "")
            return listOf(nickShown, str("name", "")).map { it.trim().removePrefix("@") }
                .firstOrNull { Nick.normalize(it) == n } ?: n
        }
        set(v) = putS("name", v)

    var onboarded: Boolean
        get() = bool("onboarded", false)
        set(v) = putB("onboarded", v)

    var city: String
        get() = str("city", "")
        set(v) = putS("city", v)

    var nick: String
        get() = str("nick", "")
        set(v) = putS("nick", v)

    /** Случайный ключ этого телефона: по нему сервер ников узнаёт владельца. */
    var nickSecret: String
        get() = str("nick_secret", "")
        set(v) = putS("nick_secret", v)

    /** Заставка знакомства уже показана. */
    var welcomed: Boolean
        get() = bool("welcomed", false)
        set(v) = putB("welcomed", v)

    /** Память включена в новых чатах (в каждом чате можно поменять). */
    var newChatMemory: Boolean
        get() = bool("new_chat_mem", true)
        set(v) = putB("new_chat_mem", v)

    /** Ассистент иногда сам спрашивает о вас, чтобы лучше помогать. */
    var getToKnow: Boolean
        get() = bool("get_to_know", true)
        set(v) = putB("get_to_know", v)

    /** Островок был включён: после перезагрузки он поднимется сам. */
    var islandOn: Boolean
        get() = bool("island_on", false)
        set(v) = putB("island_on", v)

    /** Показывать в островке то, что вы говорите. */
    var islandWords: Boolean
        get() = bool("island_words", false)
        set(v) = putB("island_words", v)

    var islandW: Int
        get() = int("isl_w", 100).coerceIn(60, 200)
        set(v) = putI("isl_w", v)

    var islandH: Int
        get() = int("isl_h", 100).coerceIn(60, 200)
        set(v) = putI("isl_h", v)

    /** Боковая полоска: 0 нет, 1 слева, 2 справа. */
    var islandDock: Int
        get() = int("isl_dock", 0)
        set(v) = putI("isl_dock", v)

    /** Боковая полоска только на рабочем столе. */
    var islandDockDesk: Boolean
        get() = bool("isl_dock_desk", false)
        set(v) = putB("isl_dock_desk", v)

    var lastUpdateCheck: Long
        get() = sp.getLong("upd_check", 0L)
        set(v) { sp.edit().putLong("upd_check", v).apply() }

    // ---------- ИИ ----------
    var ai: Boolean
        get() = bool("ai", true)
        set(v) = putB("ai", v)

    var aiProvider: Int
        get() = int("aiProvider", 0)
        set(v) = putI("aiProvider", v)

    var aiKey: String
        get() = str("aiKey", "")
        set(v) = putS("aiKey", v)

    var aiModel: String
        get() = str("aiModel", "")
        set(v) = putS("aiModel", v)

    var aiUrl: String
        get() = str("aiUrl", "")
        set(v) = putS("aiUrl", v)

    /** Идентификатор выбранного ИИ-сервиса (со старых версий переносится из номера). */
    var aiProv: String
        get() = sp.getString("aiProv", null) ?: legacyId()
        set(v) = putS("aiProv", v)

    private fun legacyId(): String = when (sp.getInt("aiProvider", 0)) {
        1 -> "gemini"
        2 -> "groq"
        3 -> "custom"
        else -> "poll"
    }

    /** Ключ для каждого сервиса хранится отдельно. */
    /** Ключ без пробелов, кавычек, слова Bearer и нелатинских символов (из-за них сервис «не отвечает»). */
    fun cleanKey(s: String): String =
        s.trim().replace(Regex("^(?i)bearer\\s+"), "").replace(Regex("[\\s\"'«»“”‘’]"), "").filter { it.code in 33..126 }

    fun keyFor(id: String): String {
        val v = sp.getString("key_$id", null)
        if (v != null) return cleanKey(v)
        if (id == legacyId()) return cleanKey(sp.getString("aiKey", "") ?: "")
        return ""
    }

    fun setKey(id: String, v: String) {
        sp.edit().putString("key_$id", cleanKey(v)).apply()
    }

    /** Если выбранный сервис занят или упал, пробовать остальные, где есть ключ. */
    var autoFallback: Boolean
        get() = bool("autoFallback", true)
        set(v) = putB("autoFallback", v)

    /** Адрес локального ИИ-сервера на этом телефоне (Termux: llama.cpp / Ollama). */
    var localUrl: String
        get() = str("local_url", "http://127.0.0.1:8080/v1/chat/completions")
        set(v) = putS("local_url", v)

    var localModel: String
        get() = str("local_model", "")
        set(v) = putS("local_model", v)

    /** Автоматически использовать локальный сервер, если он запущен. */
    var useLocal: Boolean
        get() = bool("use_local", true)
        set(v) = putB("use_local", v)

    /** Отправлять снимок экрана ИИ, когда вы просите «посмотри на экран». */
    var shareScreen: Boolean
        get() = bool("share_screen", true)
        set(v) = putB("share_screen", v)

    // ---------- слух ----------
    /** Шумоподавление: 0 выкл, 1 лёгкое, 2 среднее, 3 сильное, 4 только близкий голос. */
    var noise: Int
        get() = int("noise2", 2)
        set(v) = putI("noise2", v)

    /** Запомненная громкость вашего голоса (подстраивается сама). */
    var voicePeak: Float
        get() = flt("voice_peak", 0f)
        set(v) = putF("voice_peak", v)

    /** Сколько секунд ждать команду, пока вы молчите или рядом шум. */
    var listenSeconds: Int
        get() = int("listen_sec", 10)
        set(v) = putI("listen_sec", v)

    /** Пауза в конце фразы (мс): сколько тишины считать концом. */
    var endSilenceMs: Int
        get() = int("end_silence", 1400)
        set(v) = putI("end_silence", v)

    /** Распознавание прямо на телефоне, если установлен языковой пакет Google. */
    var onDevice: Boolean
        get() = bool("on_device", false)
        set(v) = putB("on_device", v)

    var muteBeeps: Boolean
        get() = bool("mute_beeps", true)
        set(v) = putB("mute_beeps", v)

    var continueVoice: Boolean
        get() = bool("continue_voice_v2", false)
        set(v) = putB("continue_voice_v2", v)

    /** Озвучивать ответы и на текстовые вопросы (иначе только на голосовые). */
    var speakAlways: Boolean
        get() = bool("speak_always", false)
        set(v) = putB("speak_always", v)

    var wake: Boolean
        get() = bool("wake", false)
        set(v) = putB("wake", v)

    var wakeWords: String
        get() {
            val own = sp.getString("wake_words", null).orEmpty()
            // свои слова остаются, имена помощников заменяются именем текущего голоса
            val names = Persona.NAMES.split("|")
            val mine = own.split(",", ";").map { it.trim() }.filter { it.isNotEmpty() && it.lowercase() !in names }
            return (listOf(Persona.words) + mine).joinToString(", ")
        }
        set(v) = putS("wake_words", v)

    // ---------- голос ----------
    /** Ник так, как его написал человек (с большими буквами). */
    var nickShown: String
        get() = str("nick_shown", "")
        set(v) = putS("nick_shown", v)

    var avatarCrop: String
        get() = str("avatar_crop", "")
        set(v) = putS("avatar_crop", v)

    var islandCard: Boolean
        get() = bool("island_card", true)
        set(v) = putB("island_card", v)

    var answerText: Int
        get() = int("answer_text", 14).coerceIn(11, 26)
        set(v) = putI("answer_text", v)

    var answerWidth: Int
        get() = int("answer_width", 86).coerceIn(50, 98)
        set(v) = putI("answer_width", v)

    var answerLines: Int
        get() = int("answer_lines", 12).coerceIn(3, 25)
        set(v) = putI("answer_lines", v)

    /** Пакет браузера для ссылок; пусто — как в телефоне. */
    var browser: String
        get() = str("browser", "")
        set(v) = putS("browser", v)

    var searchGoogle: Boolean
        get() = bool("search_google", appLang == 1)
        set(v) = putB("search_google", v)

    var setupShown: Boolean
        get() = bool("setup_shown", false)
        set(v) = putB("setup_shown", v)

    var greetOnOpen: Boolean
        get() = bool("greet_on_open", false)
        set(v) = putB("greet_on_open", v)

    var speak: Boolean
        get() = bool("speak", true)
        set(v) = putB("speak", v)

    /** Идентификатор голоса: hana, rin, kai или sys:<имя>. */
    var voiceKey: String
        get() {
            val k = sp.getString("voice_key", null) ?: return "hana"
            // Голос из старой версии, которого больше нет, заменяется на Хану
            return if (k.startsWith("sys:") || Neural.byKey(k) != null) k else "hana"
        }
        set(v) {
            putS("voice_key", v)
            Persona.key = v
        }

    var voiceSpeed: Float
        get() = flt("voice_speed", 1f)
        set(v) = putF("voice_speed", v)

    var voicePitch: Float
        get() = flt("voice_pitch", 1f)
        set(v) = putF("voice_pitch", v)

    // ---------- оформление ----------
    var theme: Int
        get() = int("theme2", 0)
        set(v) = putI("theme2", v)

    /** Фон: 0 чистый чёрный, 1 мягкое свечение, 2 живой мрамор, 3 живой туман, 4 своя картинка. */
    var bgStyle: Int
        get() = int("bg_style", 2)
        set(v) = putI("bg_style", v)

    /** Оживлять свою неподвижную картинку. */
    var bgMove: Boolean
        get() = bool("bg_move", true)
        set(v) = putB("bg_move", v)

    /** Прозрачность карточек в приложении, 0..85 %. */
    var cardClear: Int
        get() = int("card_clear", 0).coerceIn(0, 85)
        set(v) = putI("card_clear", v)

    /** Затемнение своей картинки: 0 слабое, 1 среднее, 2 сильное. */
    var bgDim: Int
        get() = int("bg_dim", 1)
        set(v) = putI("bg_dim", v)

    // ---------- островок ----------
    /** 0 постоянный, 1 по вызову, 2 без островка. */
    var islandMode: Int
        get() = int("island_mode", 0)
        set(v) = putI("island_mode", v)


    var islandScale: Float
        get() = flt("isl_s", 1f)
        set(v) = putF("isl_s", v)

    /** Своё положение: 0 приложения, 1 рабочий стол, 2 экран блокировки. */
    private fun zk(k: String): String = if (IslandRules.zone == 0) k else k + IslandRules.zone

    var islandX: Int
        get() = int(zk("isl_x"), 0)
        set(v) = putI(zk("isl_x"), v)

    var islandY: Int
        get() = int(zk("isl_y"), -1)
        set(v) = putI(zk("isl_y"), v)

    fun resetIslandPos() {
        for (z in listOf("", "1", "2")) {
            putI("isl_x" + z, 0)
            putI("isl_y" + z, -1)
        }
    }

    /** Островок поверх экрана блокировки (через службу доступности). */
    var islandOnLock: Boolean
        get() = bool("island_lock", false)
        set(v) = putB("island_lock", v)

    /** Островок вокруг камеры, закреплён там. */
    var islandCamera: Boolean
        get() = bool("island_camera", false)
        set(v) = putB("island_camera", v)

    /** Закрепить: без перетаскивания. */
    /** Где камера: 0 найти самому, 1 слева, 2 по центру, 3 справа. */
    var islandCamPos: Int
        get() = int("island_cam_pos", 0)
        set(v) = putI("island_cam_pos", v)

    /** Подстройка островка у камеры, dp. */
    var islandCamDx: Int
        get() = int("island_cam_dx", 0)
        set(v) = putI("island_cam_dx", v)

    var islandCamDy: Int
        get() = int("island_cam_dy", 0)
        set(v) = putI("island_cam_dy", v)

    /** Закреплён ли островок на экране z: 0 приложения, 1 рабочий стол, 2 блокировка. */
    fun pinnedOn(z: Int): Boolean = bool(if (z == 0) "island_pinned" else "island_pinned$z", bool("island_pinned", false))

    fun setPinnedOn(z: Int, v: Boolean) {
        // до первого изменения экраны брали общее значение: фиксируем его, чтобы они не менялись вместе
        val before = listOf(pinnedOn(0), pinnedOn(1), pinnedOn(2))
        for (i in 0..2) putB(if (i == 0) "island_pinned" else "island_pinned$i", if (i == z) v else before[i])
    }

    /** Замок того экрана, где островок находится сейчас. */
    val islandPinned: Boolean
        get() = pinnedOn(IslandRules.zone)

    /** 0 чёрный, 1 стекло, 2 акцент, 3 контур. */
    var islandStyle: Int
        get() = int("isl_style", 0)
        set(v) = putI("isl_style", v)

    /** Скругление 0..100 %. */
    var islandRadius: Int
        get() = int("isl_radius", 100)
        set(v) = putI("isl_radius", v)

    /** Прозрачность 30..100 %. */
    var islandAlpha: Int
        get() = int("isl_alpha", 100)
        set(v) = putI("isl_alpha", v)

    var islandGlow: Boolean
        get() = bool("isl_glow", true)
        set(v) = putB("isl_glow", v)

    /** 0 столбики, 1 точки, 2 кольцо. */
    var islandIndicator: Int
        get() = int("isl_ind", 0)
        set(v) = putI("isl_ind", v)

    /** В покое показывать только значок, без текста. */
    var islandCompact: Boolean
        get() = bool("isl_compact", false)
        set(v) = putB("isl_compact", v)

    var hideLandscape: Boolean
        get() = bool("hide_land", true)
        set(v) = putB("hide_land", v)

    var autoHideGames: Boolean
        get() = bool("hide_games", true)
        set(v) = putB("hide_games", v)

    var autoHideVideo: Boolean
        get() = bool("hide_video", true)
        set(v) = putB("hide_video", v)

    /** Правила по приложениям: пакет -> 1 всегда показывать, 2 всегда скрывать. */
    fun appRules(): MutableMap<String, Int> {
        val out = HashMap<String, Int>()
        try {
            val o = JSONObject(str("app_rules", "{}"))
            val it = o.keys()
            while (it.hasNext()) {
                val k = it.next()
                out[k] = o.optInt(k, 0)
            }
        } catch (e: Exception) {
        }
        return out
    }

    fun setAppRule(pkg: String, rule: Int) {
        val m = appRules()
        if (rule == 0) m.remove(pkg) else m[pkg] = rule
        val o = JSONObject()
        for ((k, v) in m) o.put(k, v)
        putS("app_rules", o.toString())
    }

    // ---------- управление телефоном ----------
    var phoneCommands: Boolean
        get() = bool("phone_cmds", true)
        set(v) = putB("phone_cmds", v)

    var visualControl: Boolean
        get() = bool("visual_ctl", true)
        set(v) = putB("visual_ctl", v)

    var showOpening: Boolean
        get() = bool("show_open", true)
        set(v) = putB("show_open", v)

    /** Спрашивать подтверждение перед отправкой сообщений. */
    /** Спрашивать «да/нет» перед отправкой любого сообщения. */
    var confirmSend: Boolean
        get() = bool("ask_before_send", true)
        set(v) = putB("ask_before_send", v)

    /** Спрашивать перед звонком, удалением и оплатой. */
    var askDanger: Boolean
        get() = bool("ask_danger", true)
        set(v) = putB("ask_danger", v)

    var macrosJson: String
        get() = str("macros", "{}")
        set(v) = putS("macros", v)


    /** Авто-выбор рабочего ИИ: сервисы проверяются по здоровью, неработающие пропускаются. */
    var aiAuto: Boolean
        get() = bool("ai_auto", true)
        set(v) = putB("ai_auto", v)


    /** Помогают ли мои ключи с картинками (и тратятся ли на них). */
    var imageKeys: Boolean
        get() = bool("image_keys", true)
        set(v) = putB("image_keys", v)

    /** ИИ дописывает и переводит описание картинки; выключено — идёт ровно то, что написал человек. */
    var imagePromptAi: Boolean
        get() = bool("image_prompt_ai", true)
        set(v) = putB("image_prompt_ai", v)

    /** ИИ понимает свободную речь (любой порядок слов, лишние слова). */
    /** Только ИИ: встроенный разбор команд выключен. */
    var aiOnly: Boolean
        get() = bool("ai_only", false)
        set(v) = putB("ai_only", v)

    var aiFirst: Boolean
        get() = bool("ai_first", true)
        set(v) = putB("ai_first", v)

    /** Упрощённые анимации (меньше движения). */
    var reduceMotion: Boolean
        get() = bool("reduce_motion", false)
        set(v) = putB("reduce_motion", v)

    /** Лёгкая вибрация при нажатии кнопок. */
    var haptics: Boolean
        get() = bool("haptics", true)
        set(v) = putB("haptics", v)

    /** Грамматика и перевод по команде («исправь ошибки», «переведи на английский»). */
    var gramOn: Boolean
        get() = bool("gram_on", true)
        set(v) = putB("gram_on", v)

    /** Исправлять ошибки в диктуемых сообщениях перед отправкой. */
    var autoFix: Boolean
        get() = bool("auto_fix", true)
        set(v) = putB("auto_fix", v)

    /** Язык ответов: 0 как у вопроса, 1 русский, 2 English. */
    var replyLang: Int
        get() = int("reply_lang", 0)
        set(v) = putI("reply_lang", v)

    /** Энергопотребление: 0 экономный, 1 сбалансированный, 2 максимальный. */
    var powerMode: Int
        get() = int("power_mode", 1)
        set(v) = putI("power_mode", v)

    var saveHistory: Boolean
        get() = bool("save_hist", true)
        set(v) = putB("save_hist", v)

    // ---------- память ----------
    var memoryOn: Boolean
        get() = bool("memory_on", true)
        set(v) = putB("memory_on", v)

    /** Сам запоминать факты из слов пользователя (имя, город, близкие, вкусы). */
    var autoMemory: Boolean
        get() = bool("auto_memory", true)
        set(v) = putB("auto_memory", v)

    /** Стиль ответов: 0 коротко, 1 обычно, 2 подробно. */
    var replyStyle: Int
        get() = int("reply_style", 1)
        set(v) = putI("reply_style", v)

    /** Размер текста в чате: 0 компактный, 1 обычный, 2 крупный. */
    var chatSize: Int
        get() = int("chat_size", 0)
        set(v) = putI("chat_size", v)

    fun memory(): MutableList<String> = uniqueFacts(readList("memory"))
    fun saveMemory(l: List<String>) = writeList("memory", uniqueFacts(l))

    /** «я живу в Жигулевск» и «Живет в Жигулёвске» — один факт: остаётся более новый. */
    private fun uniqueFacts(l: List<String>): MutableList<String> {
        val out = LinkedHashMap<String, String>()
        for (fact in l) {
            val key = fact.lowercase().replace('ё', 'е').split(Regex("[^\\p{L}\\p{N}]+"))
                .filter { it.isNotEmpty() && it != "я" }
                .joinToString(" ") { if (it.any { c -> c.isDigit() }) it else it.take(if (it.length <= 5) 3 else 6) }
            out[key] = fact
        }
        return out.values.toMutableList()
    }

    /** Псевдонимы контактов: «подруга» -> имя в телефонной книге. */
    fun aliases(): MutableMap<String, String> {
        val out = LinkedHashMap<String, String>()
        try {
            val o = JSONObject(str("aliases", "{}"))
            val it = o.keys()
            while (it.hasNext()) {
                val k = it.next()
                out[k] = o.optString(k, "")
            }
        } catch (e: Exception) {
        }
        return out
    }

    fun saveAliases(m: Map<String, String>) {
        val o = JSONObject()
        for ((k, v) in m) o.put(k, v)
        putS("aliases", o.toString())
    }

    // ---------- списки ----------
    private fun readList(key: String): MutableList<String> {
        val out = ArrayList<String>()
        try {
            val a = JSONArray(str(key, "[]"))
            for (i in 0 until a.length()) out.add(a.getString(i))
        } catch (e: Exception) {
        }
        return out
    }

    private fun writeList(key: String, l: List<String>) {
        val a = JSONArray()
        for (s in l) a.put(s)
        putS(key, a.toString())
    }

    fun notes(): MutableList<String> = readList("notes")
    fun saveNotes(l: List<String>) = writeList("notes", l)

    fun chat(): MutableList<Msg> {
        val out = ArrayList<Msg>()
        try {
            val a = JSONArray(str("chat", "[]"))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                out.add(Msg(o.getString("r"), o.getString("t"), o.optLong("ts")))
            }
        } catch (e: Exception) {
        }
        return out
    }

    fun clearOldChat() {
        sp.edit().remove("chat").apply()
    }

    fun scenarios(): MutableList<Scenario> {
        val out = ArrayList<Scenario>()
        try {
            val a = JSONArray(str("scenarios", "[]"))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                out.add(Scenario(o.getString("n"), o.getString("c")))
            }
        } catch (e: Exception) {
        }
        return out
    }

    fun saveScenarios(l: List<Scenario>) {
        val a = JSONArray()
        for (s in l) {
            val o = JSONObject()
            o.put("n", s.name)
            o.put("c", s.cmds)
            a.put(o)
        }
        putS("scenarios", a.toString())
    }

    fun reminders(): MutableList<Reminder> {
        val out = ArrayList<Reminder>()
        try {
            val a = JSONArray(str("reminders", "[]"))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                out.add(Reminder(o.getInt("i"), o.getLong("a"), o.getString("t")))
            }
        } catch (e: Exception) {
        }
        return out
    }

    fun saveReminders(l: List<Reminder>) {
        val a = JSONArray()
        for (r in l) {
            val o = JSONObject()
            o.put("i", r.id)
            o.put("a", r.at)
            o.put("t", r.text)
            a.put(o)
        }
        putS("reminders", a.toString())
    }

    fun runs(): MutableList<String> = readList("runs")
    fun saveRuns(l: List<String>) = writeList("runs", l)

    fun addRun(name: String) {
        val l = runs()
        l.add(0, name)
        while (l.size > 12) l.removeAt(l.size - 1)
        writeList("runs", l)
    }
}
