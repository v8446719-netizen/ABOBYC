package com.abobyc.assistant

import android.content.Intent

import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.LinearLayout

/** Одна настройка: раздел, название, описание, слова для поиска и способ нарисовать строку. */
class SItem(
    val section: String,
    val title: String,
    val sub: String,
    val keys: String,
    val build: (String) -> View
)

private fun Pages.applyPower(m: Int) {
    prefs.powerMode = m
    when (m) {
        0 -> {
            prefs.islandMode = 2
            prefs.wake = false
            prefs.continueVoice = false
        }
        1 -> {
            prefs.islandMode = 1
            prefs.wake = false
            prefs.continueVoice = false
        }
        else -> {
            prefs.islandMode = 0
            prefs.wake = true
            prefs.continueVoice = false
        }
    }
    IslandService.inst?.evaluate()
    Dialogue.setWake(prefs.wake && IslandService.running)
}

/** Все настройки приложения в одном списке: по разделам и с поиском. */
fun Pages.settingsItems(): List<SItem> {
    val l = ArrayList<SItem>()

    l.add(SItem("Язык / Language", "Язык приложения / App language", "Русский или English", "язык приложения language english английский") { pre ->
        chipsRow(pre + "Язык приложения / App language", listOf("Русский", "English"), prefs.appLang.coerceIn(0, 1)) {
            if (it != prefs.appLang) {
                prefs.appLang = it
                a.recreate()
            }
        }
    })

    val ai = "ИИ и ответы"
    l.add(SItem(ai, "Сервисы ИИ и ключи", "Выбор сервиса, бесплатные ключи, свой сервер",
        "ключ gemini groq openrouter cerebras zai nvidia модель сервис провайдер бесплатный локальный") { pre ->
        menuRow("sparkle", pre + "Сервисы ИИ и ключи", Ai.byId(prefs.aiProv).name + (if (prefs.ai) "" else " · выключен")) { a.push("ИИ") { aiPage() } }
    })
    l.add(SItem(ai, "ИИ включён", "Отвечает на сложные вопросы и понимает свободные фразы", "ии выключить включить нейросеть") { pre ->
        toggleRow("sparkle", pre + "ИИ включён", "Отвечает на сложные вопросы и понимает свободные фразы", prefs.ai) { prefs.ai = it }
    })
    l.add(SItem(ai, "Только ИИ", "Без встроенных команд: всё понимает и выполняет ИИ", "только ии без встроенных команд шаблонов нейросеть") { pre ->
        toggleRow("bolt", pre + "Только ИИ", "Встроенные команды выключены. ИИ сам понимает и управляет телефоном. Нужен интернет или своя модель", prefs.aiOnly) {
            prefs.aiOnly = it
            if (it) prefs.ai = true
        }
    })
    l.add(SItem(ai, "Понимать свободную речь", "ИИ разбирает любой порядок слов и лишние слова (чуть медленнее, но точнее)", "свободная речь понимание порядок слов умно ии первым точность") { pre ->
        toggleRow("sparkle", pre + "Понимать свободную речь", "ИИ разбирает любой порядок слов и лишние слова", prefs.aiFirst) { prefs.aiFirst = it }
    })
    l.add(SItem(ai, "Авто-выбор рабочего сервиса", "Сам берёт тот, что отвечает, и пропускает сломанные", "авто выбор переключение работает сервис быстрее ошибка 402 404") { pre ->
        toggleRow("bolt", pre + "Авто-выбор рабочего сервиса", "Сам берёт тот, что отвечает, и пропускает сломанные", prefs.aiAuto) { prefs.aiAuto = it }
    })
    l.add(SItem(ai, "Проверить все сервисы ИИ", "Покажет, какие работают и как быстро", "проверка тест сервисы работает скорость") { pre ->
        menuRow("play", pre + "Проверить все сервисы ИИ", "Покажет, какие работают и как быстро") { checkServices() }
    })
    l.add(SItem(ai, "Резервные сервисы", "Если один не отвечает — спросить другой", "резерв запасной fallback") { pre ->
        toggleRow("refresh", pre + "Резервные сервисы", "Если один не отвечает — спросить другой", prefs.autoFallback) { prefs.autoFallback = it }
    })
    l.add(SItem(ai, "Локальный ИИ (Termux)", "Свой ИИ на телефоне без интернета", "локальный termux llama сервер офлайн проверка") { pre ->
        menuRow("brain", pre + "Локальный ИИ (Termux)", "Запуск, адрес и проверка") { a.push("ИИ") { aiPage() } }
    })
    l.add(SItem(ai, "Стиль ответов", "Коротко, обычно или подробно", "длина кратко подробно развернуто") { pre ->
        chipsRow(pre + "Стиль ответов", listOf("Коротко", "Обычно", "Подробно"), prefs.replyStyle.coerceIn(0, 2)) { prefs.replyStyle = it }
    })
    l.add(SItem(ai, "Язык ответов", "Русский, English или как у вопроса", "язык english русский английский перевод") { pre ->
        chipsRow(pre + "Язык ответов", listOf("Как у вопроса", "Русский", "English"), prefs.replyLang.coerceIn(0, 2)) { prefs.replyLang = it }
    })

    val mem = "Память и текст"
    l.add(SItem(mem, "Память", "Что ассистент помнит о вас", "факты помнит запомнить личное") { pre ->
        menuRow("brain", pre + "Память", "Факты о вас, их можно добавить и удалить") { a.push("Память") { memoryPage() } }
    })
    l.add(SItem(mem, "Память включена", "ИИ учитывает факты о вас в ответах", "память факты") { pre ->
        toggleRow("brain", pre + "Память включена", "ИИ учитывает факты о вас в ответах", prefs.memoryOn) { prefs.memoryOn = it }
    })
    l.add(SItem(mem, "Запоминать самому", "Имя, город, близкие, вкусы и привычки — из ваших слов", "автозапоминание сам запоминает") { pre ->
        toggleRow("sparkle", pre + "Запоминать самому", "Имя, город, близкие, вкусы и привычки — из ваших слов", prefs.autoMemory) { prefs.autoMemory = it }
    })
    l.add(SItem(mem, "Грамматика и перевод по команде", "«Исправь ошибки», «переведи на английский», «сделай вежливее»", "грамматика орфография ошибки перевод английский исправить текст") { pre ->
        toggleRow("check", pre + "Грамматика и перевод по команде", "«Исправь ошибки», «переведи на английский», «сделай вежливее»", prefs.gramOn) { prefs.gramOn = it }
    })
    l.add(SItem(mem, "Исправлять ошибки в диктовке", "Поправляет текст «напиши …» перед отправкой", "диктовка автоисправление ошибки голос опечатки") { pre ->
        toggleRow("pencil", pre + "Исправлять ошибки в диктовке", "Поправляет текст «напиши …» перед отправкой", prefs.autoFix) { prefs.autoFix = it }
    })

    val call = "Вызов и голос"
    l.add(SItem(call, "Когда показывать островок", "Всегда, по вызову или без островка", "остров остров island показывать") { pre ->
        chipsRow(pre + "Когда показывать островок", listOf("Всегда", "По вызову", "Без островка"), prefs.islandMode.coerceIn(0, 2)) {
            prefs.islandMode = it
            IslandService.inst?.evaluate()
        }
    })
    l.add(SItem(call, "Показывать на экране блокировки", "Островок поверх заблокированного экрана", "блокировка заблокированный экран замок lock островок поверх") { pre ->
        toggleRow("shield", pre + "Показывать на экране блокировки", "Нужна служба доступности", prefs.islandOnLock) {
            prefs.islandOnLock = it
            if (it && AbobycAccess.inst == null) a.toast("Включите службу доступности ABOBYC: Профиль → Разрешения Android")
            IslandService.inst?.reloadLayout()
        }
    })
    l.add(SItem(call, "Оформление островка", "Размер, форма, цвет, положение", "остров стиль размер прозрачность") { pre ->
        menuRow("island", pre + "Оформление островка", "Размер, форма, цвет, положение") { a.push("Оформление островка") { islandStylePage() } }
    })
    l.add(SItem(call, "Обращение «" + Persona.name + "»", "Слушает слово вызова, пока работает островок", "слово вызова wake голосовой активация") { pre ->
        toggleRow("mic", pre + "Обращение «" + Persona.name + "»", "Слушает слово вызова, пока работает островок", prefs.wake) {
            prefs.wake = it
            Dialogue.setWake(it && IslandService.running)
        }
    })
    l.add(SItem(call, "Продолжать голосовой ввод", "После ответа снова слушает команду", "голосовой диалог непрерывно") { pre ->
        toggleRow("wave", pre + "Продолжать голосовой ввод", "После ответа снова слушает команду", prefs.continueVoice) { prefs.continueVoice = it }
    })
    l.add(SItem(call, "Озвучивать ответы", "Голос выбирается в «Голос и озвучка»", "озвучка голос говорить tts") { pre ->
        toggleRow("volume", pre + "Озвучивать ответы", "Голос выбирается в «Голос и озвучка»", prefs.speak) { prefs.speak = it }
    })
    l.add(SItem(call, "Озвучивать и текстовые ответы", "Читать вслух ответы, даже если вы печатали", "озвучка текст вслух") { pre ->
        toggleRow("volume", pre + "Озвучивать и текстовые ответы", "Читать вслух ответы, даже если вы печатали", prefs.speakAlways) { prefs.speakAlways = it }
    })
    l.add(SItem(call, "Где показывать островок", "Для каждого приложения: показывать, скрывать или авто", "остров приложения игры видео скрывать правила где показывать") { pre ->
        menuRow("island", pre + "Где показывать островок", "Правила для каждого приложения") { a.push("Где показывать") { islandAppsPage() } }
    })
    l.add(SItem(call, "Цифровой помощник Android", "Вызов долгим нажатием «Домой» или кнопки питания", "ассистент помощник домой кнопка питания вызов система") { pre ->
        menuRow("headset", pre + "Цифровой помощник Android", "Сделать ABOBYC основным помощником") { openAssistSettings() }
    })
    l.add(SItem(call, "Распознавание речи", "Шумоподавление, время ожидания, слово вызова", "микрофон речь распознавание тишина") { pre ->
        menuRow("mic", pre + "Распознавание речи", "Шумоподавление, время ожидания, слово вызова") { a.push("Распознавание речи") { recognitionPage() } }
    })
    l.add(SItem(call, "Голос и озвучка", "Голоса, скорость, проверка", "голос скорость тон озвучка") { pre ->
        menuRow("volume", pre + "Голос и озвучка", "Голоса, скорость, проверка") { a.push("Голос и озвучка") { voicePage() } }
    })
    l.add(SItem(call, "Режим энергопотребления", "Экономный, сбалансированный или максимальный", "батарея энергия экономия заряд питание") { pre ->
        chipsRow(pre + "Режим энергопотребления", listOf("Экономный", "Сбалансированный", "Максимальный"), prefs.powerMode.coerceIn(0, 2)) {
            applyPower(it)
            a.toast(
                when (it) {
                    0 -> "Экономный: островок и слово вызова выключены"
                    1 -> "Сбалансированный: островок по вызову"
                    else -> "Максимальный: островок и слово вызова всегда включены"
                }
            )
        }
    })

    val ph = "Управление телефоном"
    l.add(SItem(ph, "Подтверждать отправку сообщений", "Перед отправкой покажу текст и спрошу «да» или «нет»", "подтверждение отправка сообщение спрашивать защита смс") { pre ->
        toggleRow("send", pre + "Подтверждать отправку сообщений", "Перед отправкой покажу текст и спрошу «да» или «нет»", prefs.confirmSend) { prefs.confirmSend = it }
    })
    l.add(SItem(ph, "Команды телефона", "Звонки, будильники, яркость, приложения", "команды звонки фонарик яркость громкость") { pre ->
        toggleRow("phone", pre + "Команды телефона", "Звонки, будильники, яркость, приложения", prefs.phoneCommands) { prefs.phoneCommands = it }
    })
    l.add(SItem(ph, "Визуальное управление", "Нажатия, ввод текста и чтение экрана по запросу", "экран доступность нажатия агент чат") { pre ->
        toggleRow("cursor", pre + "Визуальное управление", "Нажатия, ввод текста и чтение экрана по запросу", prefs.visualControl) { prefs.visualControl = it }
    })
    l.add(SItem(ph, "Показывать, как открываются приложения", "Подсвечивает места нажатий", "подсветка нажатий анимация") { pre ->
        toggleRow("sparkle", pre + "Показывать, как открываются приложения", "Подсвечивает места нажатий", prefs.showOpening) { prefs.showOpening = it }
    })
    l.add(SItem(ph, "Показывать экран ИИ", "Для «что на экране» отправляет снимок экрана", "снимок экрана скриншот что на экране") { pre ->
        toggleRow("eye", pre + "Показывать экран ИИ", "Для «что на экране» отправляет снимок экрана", prefs.shareScreen) { prefs.shareScreen = it }
    })
    l.add(SItem(ph, "Как управлять экраном", "Примеры команд", "помощь примеры команды") { pre ->
        menuRow("book", pre + "Как управлять экраном", "Примеры команд и подтверждения действий") { a.push("Управление экраном") { screenHelpPage() } }
    })
    l.add(SItem(ph, "Разрешения Android", "Микрофон, контакты, доступность, поверх окон", "разрешения доступ контакты уведомления") { pre ->
        menuRow("shield", pre + "Разрешения Android", "Микрофон, контакты, доступность, поверх окон") { a.push("Разрешения Android") { permsPage() } }
    })

    l.add(SItem(ph, "Сводка уведомлений", "Спросите «что мне писали?»", "уведомления сообщения сводка писали") { pre ->
        menuRow("bell", pre + "Сводка уведомлений", "Дать доступ. По команде тексты уходят в ваш ИИ") {
            try {
                a.startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            } catch (e: Exception) {
                a.toast("Откройте настройки Android: доступ к уведомлениям")
            }
        }
    })

    l.add(SItem(ph, "Подтверждать опасные действия", "Спрашивать перед звонком, удалением и оплатой", "подтверждение опасные звонок удалить оплата") { pre ->
        toggleRow("shield", pre + "Подтверждать опасные действия", "Спрошу перед звонком, удалением и оплатой", prefs.askDanger) { prefs.askDanger = it }
    })
    l.add(SItem(ph, "Мои действия", "Записанные показом команды", "обучение показом запись макрос действия") { pre ->
        menuRow("play", pre + "Мои действия", "Обучение показом") { a.push("Мои действия") { macrosPage() } }
    })

    val look = "Внешний вид"
    l.add(SItem(look, "Оформление", "Темы и фон", "тема цвет фон оформление тёмная прозрачность карточки") { pre ->
        menuRow("palette", pre + "Оформление", "Темы, фон · сейчас: " + C.themes[prefs.theme.coerceIn(0, C.themes.size - 1)].name) { a.push("Оформление") { themePage() } }
    })
    l.add(SItem(look, "Анимации", "Полные или упрощённые (меньше движения)", "анимации движение плавность эффекты красота уменьшить") { pre ->
        chipsRow(pre + "Анимации", listOf("Полные", "Упрощённые"), if (prefs.reduceMotion) 1 else 0) {
            prefs.reduceMotion = it == 1
            Fx.load(prefs)
        }
    })
    l.add(SItem(look, "Тактильный отклик", "Лёгкая вибрация при нажатии кнопок", "вибрация отклик haptic нажатие виброотклик") { pre ->
        toggleRow("bolt", pre + "Тактильный отклик", "Лёгкая вибрация при нажатии кнопок", prefs.haptics) {
            prefs.haptics = it
            Fx.load(prefs)
        }
    })
    l.add(SItem(look, "Размер текста в чате", "Компактный, обычный или крупный", "шрифт размер текст чат маленький") { pre ->
        chipsRow(pre + "Размер текста в чате", listOf("Компактный", "Обычный", "Крупный"), prefs.chatSize.coerceIn(0, 2)) { prefs.chatSize = it }
    })

    val data = "Данные и приватность"
    l.add(SItem(data, "Сохранять историю чатов", "Временный чат не сохраняется никогда", "история чаты хранить приватность") { pre ->
        toggleRow("db", pre + "Сохранять историю чатов", "Временный чат не сохраняется никогда", prefs.saveHistory) { prefs.saveHistory = it }
    })
    l.add(SItem(data, "Данные и чаты", "Очистка, заметки, сброс", "данные очистить удалить сбросить экспорт") { pre ->
        menuRow("folder", pre + "Данные и чаты", "Очистка истории, заметки, сброс данных") { a.push("Данные и чаты") { dataPage() } }
    })
    l.add(SItem(data, "Напоминания", "Список напоминаний", "напоминания будильник таймер") { pre ->
        menuRow("bell", pre + "Напоминания", "Что и когда напомнить") { a.push("Напоминания") { remindersPage() } }
    })

    val app = "Приложение"
    l.add(SItem(app, "Ваш ник", "Так приложение вас называет", "имя ник обращение называть") { pre ->
        menuRow("user", pre + "Ваш ник", if (prefs.name.isEmpty()) "Не задано" else prefs.name) {
            editNick { a.refreshTop() }
        }
    })
    l.add(SItem(app, "Браузер", "Где открывать ссылки", "браузер яндекс хром ссылки сайт открывать") { pre ->
        browserRow(pre)
    })
    l.add(SItem(app, "Поисковик", "Яндекс или Google", "поиск яндекс гугл google найти") { pre ->
        searchRow(pre)
    })
    l.add(SItem(app, "Город для погоды", "Используется для «какая погода»", "город погода место") { pre ->
        menuRow("globe", pre + "Город для погоды", if (prefs.city.isEmpty()) "Не задан" else prefs.city) {
            inputDialog("Город для погоды", "Например: Самара", prefs.city) {
                prefs.city = it
                a.refreshTop()
            }
        }
    })
    l.add(SItem(app, "Обновление приложения", "Проверить новую версию", "обновление версия скачать апдейт") { pre ->
        menuRow("download", pre + "Обновление приложения", "Проверить новую версию") { checkUpdate(true) }
    })
    l.add(SItem(app, "Поддержка и журнал", "Если что-то не работает", "поддержка журнал лог ошибка помощь") { pre ->
        menuRow("headset", pre + "Поддержка и журнал", "Если что-то не работает") { a.push("Поддержка") { supportPage() } }
    })
    l.add(SItem(app, "О приложении", "Версия и возможности", "версия о приложении инфо") { pre ->
        menuRow("info", pre + "О приложении", "Версия и возможности") { a.push("О приложении") { aboutPage() } }
    })
    return l
}

/** Экран «Настройки»: поиск сверху, ниже разделы. Найденные настройки можно менять прямо в результатах. */
fun Pages.settingsPage(): View {
    val items = settingsItems() + listOf(
        Triple("Ждать команду", "время секунды тишина таймер", "mic"),
        Triple("Пауза до конца фразы", "обрывает перебивает тишина", "mic"),
        Triple("Шумоподавление", "шум фон микрофон умный слух", "wave"),
        Triple("Слова вызова", "имя обращение абобус хана рин кай", "pencil")
    ).map { t ->
        SItem("Распознавание", t.first, "Открыть «Распознавание речи»", t.second) { pre ->
            menuRow(t.third, pre + t.first, "Распознавание речи") { a.push("Распознавание речи") { recognitionPage() } }
        }
    }
    val col = vbox()
    val et = field("Найти настройку: например «ключ», «голос», «ошибки»", "")
    et.setSingleLine(true)
    col.addView(et, LinearLayout.LayoutParams(-1, -2))
    val body = vbox()
    col.addView(body)

    fun norm(s: String): String = s.lowercase().replace('ё', 'е')

    fun render(q0: String) {
        body.removeAllViews()
        val q = norm(q0).trim()
        if (q.isEmpty()) {
            var last = ""
            var rows = ArrayList<View>()
            for (item in items) {
                if (item.section != last) {
                    if (rows.isNotEmpty()) body.addView(group(rows))
                    rows = ArrayList()
                    body.addView(sectionLabel(item.section))
                    last = item.section
                }
                rows.add(item.build(""))
            }
            if (rows.isNotEmpty()) body.addView(group(rows))
            return
        }
        val words = q.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val hits = items.filter { st ->
            val more = when (st.title) {
                "Оформление островка" -> "размер цвет форма прозрачность скругление свечение положение закрепить перетащить компактный камера вырез центр"
                "Голос и озвучка" -> "хана рин кай google аниме скорость высота тон имя"
                "Оформление" -> "тема цвет акцент фон прозрачность карточек"
                else -> ""
            }
            val hay = norm(st.section + " " + st.title + " " + st.sub + " " + st.keys + " " + more)
            words.all { hay.contains(if (it.length > 4) it.dropLast(2) else it) }
        }
        if (hits.isEmpty()) {
            body.addView(hintText("Ничего не нашлось. Попробуйте другое слово, например «голос», «ключ», «память»."))
            return
        }
        body.addView(sectionLabel("Найдено: " + hits.size))
        val rows = ArrayList<View>()
        for (h in hits) rows.add(h.build(h.section + " · "))
        body.addView(group(rows))
    }

    et.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, aft: Int) {}
        override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
        override fun afterTextChanged(s: Editable?) = render(s?.toString() ?: "")
    })
    render("")
    return col
}
