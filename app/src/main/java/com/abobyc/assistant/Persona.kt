package com.abobyc.assistant

import android.content.Context
import java.util.Calendar

/** Кто сейчас говорит: имя и фразы зависят от выбранного голоса и языка приложения. */
object Persona {
    @Volatile var key = "jarvis"
    var app: Context? = null

    /** Все имена помощников, для разбора команд. */
    const val NAMES = "джарвис|jarvis|мику|miku|астра|astra|юки|yuki|абобус|абобыч|абобич|абобик|абобас|кортекс"

    /** Слово вызова текущего голоса. */
    val words: String get() = wakeWords().firstOrNull() ?: "абобус, абобыч"

    fun greeting(): String = greet(app?.let { Prefs(it).name }.orEmpty())

    private val last = HashMap<String, String>()

    /** Имя по-русски или по-английски; у голосов телефона остаётся имя приложения. */
    val name: String
        get() = when (key) {
            "jarvis" -> if (L.en) "Jarvis" else "Джарвис"
            "miku" -> if (L.en) "Miku" else "Мику"
            "astra" -> if (L.en) "Astra" else "Астра"
            "yuki" -> if (L.en) "Yuki" else "Юки"
            else -> if (L.en) "Abobus" else "Абобус"
        }

    /** Слова, на которые откликается текущий голос. */
    fun wakeWords(): List<String> = when (key) {
        "jarvis" -> listOf("джарвис", "jarvis")
        "miku" -> listOf("мику", "miku")
        "astra" -> listOf("астра", "astra")
        "yuki" -> listOf("юки", "yuki")
        else -> emptyList()
    }

    /** Случайная фраза, не та же, что в прошлый раз. */
    @Synchronized
    private fun pick(group: String, list: List<String>): String {
        val prev = last[group]
        val next = list.filter { it != prev }.randomOrNull() ?: list.first()
        last[group] = next
        return next
    }

    private fun dayPart(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
        in 5..11 -> if (L.en) "Good morning" else "Доброе утро"
        in 12..17 -> if (L.en) "Good afternoon" else "Добрый день"
        in 18..22 -> if (L.en) "Good evening" else "Добрый вечер"
        else -> if (L.en) "Good night" else "Доброй ночи"
    }

    fun greet(user: String): String {
        val u = if (user.isBlank()) "" else ", $user"
        val d = dayPart()
        val list = if (L.en) when (key) {
            "jarvis" -> listOf("$d, sir. All systems are online.", "Welcome back, sir. How may I help?", "At your service, sir.",
                "$d$u. Ready for your instructions.", "Good to see you again, sir.", "Systems are running. What shall we do, sir?")
            "miku", "yuki" -> listOf("Hi$u! Miss me?", "$d$u! What are we doing today?", "Yay, you are back! How can I help?",
                "Hello! I am ready$u!", "Hi hi! Tell me what you need.")
            else -> listOf("$d$u.", "Hello$u. How can I help?", "Nice to hear you$u.", "I am here. What do you need?", "Ready when you are$u.")
        } else when (key) {
            "jarvis" -> listOf("$d, сэр. Все системы в норме.", "С возвращением, сэр. Чем могу помочь?", "К вашим услугам, сэр.",
                "$d$u. Жду ваших указаний.", "Рад снова вас видеть, сэр.", "Системы запущены. Что будем делать, сэр?")
            "miku", "yuki" -> listOf("Привет$u! Скучали?", "$d$u! Что делаем сегодня?", "Ура, вы вернулись! Чем помочь?",
                "Приветик! Я уже готова!", "Привет-привет! Говорите, что нужно.")
            else -> listOf("$d$u.", "Здравствуйте$u. Чем помочь?", "Рада вас слышать$u.", "Я здесь. Что нужно сделать?", "Готова помочь$u.")
        }
        return pick("greet", list)
    }

    /** Отклик, когда позвали по имени без команды. */
    fun ack(): String = pick("ack", if (L.en) {
        if (key == "jarvis") listOf("Yes, sir?", "Listening, sir.", "At your service.") else listOf("Yes?", "I am listening.", "I am here.")
    } else {
        if (key == "jarvis") listOf("Да, сэр?", "Слушаю, сэр.", "К вашим услугам.") else listOf("Да?", "Слушаю.", "Я тут.")
    })

    fun howAreYou(): String = pick("how", if (L.en) listOf("All good, ready to help. What shall we do?",
        "Running perfectly. And you?", "Great, thanks for asking. What do you need?")
    else if (key == "jarvis") listOf("Все системы работают штатно, сэр. А у вас?", "Превосходно, сэр. Чем займёмся?", "В полном порядке. Жду указаний.")
    else listOf("Отлично! А у вас как?", "Всё хорошо, спасибо! Что сделать?", "Прекрасно, особенно когда вы здесь."))

    fun whoAmI(): String = if (L.en) "I am $name, the voice assistant on your phone. Ask what I can do, and I will show examples."
    else "Я $name, голосовой помощник на вашем телефоне. Скажите «что ты умеешь», и покажу примеры."

    fun thanks(): String = pick("thanks", if (L.en) listOf("You are welcome!", "Any time.", "My pleasure.")
    else if (key == "jarvis") listOf("Всегда пожалуйста, сэр.", "Рад помочь.", "Это моя работа, сэр.")
    else listOf("Пожалуйста!", "Всегда рада помочь!", "Обращайтесь!"))

    fun bye(): String = pick("bye", if (L.en) listOf("Goodbye!", "See you soon.", "I will be here if you need me.")
    else if (key == "jarvis") listOf("До связи, сэр.", "Всего доброго, сэр.", "Остаюсь на связи.")
    else listOf("Пока! Я рядом, если что.", "До встречи!", "Увидимся!"))
}
