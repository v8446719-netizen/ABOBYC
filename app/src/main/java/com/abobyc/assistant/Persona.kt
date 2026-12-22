package com.abobyc.assistant

import android.content.Context
import java.util.Calendar

/** Имя, обращение и приветствия следуют за выбранным голосом. */
object Persona {
    var app: Context? = null
    const val NAMES = "джарвис|мику|астра|юки|абобус|абобыч|абобич|абобик|абобас|кортекс"

    private val key: String get() = app?.let { Prefs(it).voiceKey } ?: "jarvis"
    val name: String get() = when (key) { "jarvis" -> "Джарвис"; "miku" -> "Мику"; "astra" -> "Астра"; "yuki" -> "Юки"; else -> "Абобус" }
    val words: String get() = if (name == "Абобус") "абобус, абобыч" else name.lowercase()

    private fun part(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
        in 5..11 -> "Доброе утро"; in 12..17 -> "Добрый день"; in 18..22 -> "Добрый вечер"; else -> "Доброй ночи"
    }

    /** Случайная фраза, не из последних нескольких. */
    private fun pick(tag: String, list: List<String>): String {
        val sp = app?.getSharedPreferences("abobyc_persona", Context.MODE_PRIVATE)
        val recent = sp?.getString(tag, "").orEmpty().split(",").mapNotNull { it.toIntOrNull() }
        val i = list.indices.filter { it !in recent }.randomOrNull() ?: 0
        sp?.edit()?.putString(tag, (listOf(i) + recent).take(list.size / 2).joinToString(","))?.apply()
        return list[i]
    }

    fun greeting(): String {
        val n = app?.let { Prefs(it).name }.orEmpty()
        val you = if (n.isNotEmpty()) ", " + n else ""
        val day = part()
        val list = when (key) {
            "jarvis" -> listOf(
                "$day, сэр. Все системы в норме.",
                "К вашим услугам, сэр.",
                "С возвращением, сэр. Чем займёмся?",
                "Для вас, сэр, я всегда на связи.",
                "$day, сэр. Я взял на себя смелость быть наготове.",
                "Системы запущены. Жду ваших распоряжений, сэр.",
                "Рад вас слышать, сэр. Что на повестке?",
                "Слушаю, сэр. Надеюсь, сегодня обойдётся без взрывов в мастерской.",
                "Приветствую, сэр. Протоколы активированы.",
                "Да, сэр. Как всегда, в вашем распоряжении.")
            "miku" -> listOf("Приветик$you! Мику тут!", "Ура, это ты$you! Что делаем?", "$day$you! Я готова!",
                "Хей-хей! Чем порадовать?", "Привет-привет! Я соскучилась.", "Мику на связи! Командуй.")
            "astra" -> listOf("$day$you. Чем помочь?", "Здравствуйте$you. Я рядом.", "Рада вас слышать$you.",
                "Привет$you. Как ваши дела?", "Я слушаю$you. С чего начнём?", "Снова вместе$you. Что нужно сделать?")
            "yuki" -> listOf("Приветствую$you! Юки готова!", "О, привет! Что сегодня?", "$day$you! Полна энергии!",
                "Юки здесь! Говори.", "Йо$you! Какой план?", "Привет! Давай что-нибудь сделаем!")
            else -> listOf("Привет$you! Чем помочь?", "$day$you!", "Здорово$you! Слушаю.",
                "О, привет! Что нужно?", "Я тут$you. Командуй.", "Приветствую$you! Что делаем?")
        }
        return pick("hi_" + key, list)
    }

    fun ready(): String = pick("ready_" + key, if (key == "jarvis")
        listOf("Да, сэр?", "Слушаю, сэр.", "К вашим услугам.", "Я здесь, сэр.", "Чем могу помочь, сэр?")
        else listOf("Да?", "Слушаю!", "Я здесь.", "Говорите.", "Чем помочь?"))

    fun style(): String = if (key == "jarvis")
        " Говори как Джарвис, учтивый дворецкий: обращайся «сэр», с лёгкой иронией." else ""
}
