package com.abobyc.assistant

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale

// ---------- Настройки: главная ----------

// ---------- Оформление ----------

fun Pages.themePage(): View {
    val col = vbox()
    col.addView(sectionLabel("Цветовая тема"))
    val rows = ArrayList<View>()
    for ((i, t) in C.themes.withIndex()) {
        val sw = FrameLayout(this)
        sw.background = grad(t.a1, t.a2, dp(16))
        val r = row(null, t.name, if (i == prefs.theme) "Выбрана" else null, null) {
            prefs.theme = i
            a.recreateTheme()
        }
        val inner = r as LinearLayout
        val swl = LinearLayout.LayoutParams(dp(46), dp(46))
        swl.rightMargin = dp(14)
        inner.addView(sw, 0, swl)
        rows.add(r)
    }
    col.addView(group(rows))
    col.addView(sectionLabel("Фон"))
    fun pickOwn(mime: String = "*/*") {
        a.pickContent(mime) { uri ->
            if (uri != null) {
                a.toast("Загружаю фон…")
                val app = a.applicationContext
                Thread {
                    val ok = UserBg.save(app, uri)
                    a.runOnUiThread {
                        if (ok) {
                            prefs.bgStyle = 4
                            a.recreateTheme()
                        } else a.toast("Не получилось открыть файл (картинка или видео до 150 МБ)")
                    }
                }.start()
            }
        }
    }
    col.addView(chipsRow("Фон приложения", listOf("Чистый чёрный", "Сияние", "Мрамор", "Туман", "Своя"), prefs.bgStyle) {
        if (it == 4 && !UserBg.exists(a)) pickOwn()
        else {
            prefs.bgStyle = it
            a.recreateTheme()
        }
    })
    col.addView(pillBtn("Фото или гифка", "image") { pickOwn("image/*") })
    col.addView(pillBtn("Видео", "play", false) { pickOwn("video/*") })
    col.addView(hintText("Подойдут фото, GIF, WebP и видео MP4 или WebM до 150 МБ. Видео идёт без звука. Анимация GIF и WebP работает с Android 9."))
    if (prefs.bgStyle == 4) {
        col.addView(group(
            toggleRow("sparkle", "Оживить фото", "Картинка плавно течёт. На гифки и видео не влияет", prefs.bgMove) {
                prefs.bgMove = it
                a.recreateTheme()
            },
            chipsRow("Затемнение", listOf("Слабое", "Среднее", "Сильное"), prefs.bgDim.coerceIn(0, 2)) {
                prefs.bgDim = it
                a.recreateTheme()
            }
        ))
    }
    col.addView(card(sliderRow("Прозрачность карточек", 0, 85, prefs.cardClear, { v -> "$v%" }) { v ->
        prefs.cardClear = v
        C.cardClear = v
        refreshCardBg(a.window.decorView)
    }, 0))
    col.addView(hintText("0% — сплошные карточки. Чем больше, тем сильнее сквозь них виден фон. На чистом чёрном фоне разница почти незаметна."))
    col.addView(hintText("Тема меняет цвет акцентов, кнопок и островка. Оформление самого островка — Вызов → Оформление островка."))
    col.addView(sectionLabel("Чат"))
    col.addView(chipsRow("Размер текста в чате", listOf("Компактный", "Обычный", "Крупный"), prefs.chatSize.coerceIn(0, 2)) { prefs.chatSize = it })
    return col
}

/** Как ассистент отвечает: голосом, текстом или и так, и так. */
fun Pages.answerModeRow(): View = card(vbox().also {
    val now = if (!prefs.speak) 1 else if (!prefs.islandCard) 2 else 0
    it.addView(chipsRow("Как отвечать", listOf("Голос и текст", "Только текст", "Только голос"), now) { v ->
        prefs.speak = v != 1
        prefs.islandCard = v != 2
    })
})

// ---------- Островок ----------

fun Pages.islandStylePage(): View {
    val col = vbox()
    fun apply() {
        IslandService.inst?.reloadLayout()
    }
    col.addView(answerModeRow())
    col.addView(hintText("«Только голос» убирает окно с ответом под островком. Погода показывается всегда."))
    col.addView(sectionLabel("Окно с ответом"))
    col.addView(card(vbox().also {
        it.addView(sliderRow("Размер текста", 11, 26, prefs.answerText, { v -> "$v" }) { v ->
            prefs.answerText = v
            apply()
        })
        it.addView(sliderRow("Ширина окна", 50, 98, prefs.answerWidth, { v -> "$v%" }) { v ->
            prefs.answerWidth = v
            apply()
        })
        it.addView(sliderRow("Высота: строк текста", 3, 25, prefs.answerLines, { v -> "$v" }) { v ->
            prefs.answerLines = v
            apply()
        })
    }))
    col.addView(sectionLabel("Островок"))
    col.addView(chipsRow("Стиль", listOf("Чёрный", "Стекло", "Акцент", "Контур"), prefs.islandStyle) {
        prefs.islandStyle = it
        apply()
    })
    col.addView(chipsRow("Индикатор", listOf("Столбики", "Точки", "Кольцо"), prefs.islandIndicator) {
        prefs.islandIndicator = it
        apply()
    })
    col.addView(card(vbox().also {
        it.addView(sliderRow("Размер", 60, 180, (prefs.islandScale * 100).toInt(), { v -> "$v%" }) { v ->
            prefs.islandScale = v / 100f
            apply()
        })
        it.addView(sliderRow("Ширина", 60, 200, prefs.islandW, { v -> "$v%" }) { v ->
            prefs.islandW = v
            apply()
        })
        it.addView(sliderRow("Высота", 60, 200, prefs.islandH, { v -> "$v%" }) { v ->
            prefs.islandH = v
            apply()
        })
        it.addView(sliderRow("Скругление", 0, 100, prefs.islandRadius, { v -> "$v%" }) { v ->
            prefs.islandRadius = v
            apply()
        })
        it.addView(sliderRow("Прозрачность", 30, 100, prefs.islandAlpha, { v -> "$v%" }) { v ->
            prefs.islandAlpha = v
            apply()
        })
    }))
    col.addView(group(
        toggleRow("sparkle", "Тень и свечение", null, prefs.islandGlow) {
            prefs.islandGlow = it
            apply()
        },
        toggleRow("island", "Компактный вид", "В покое только значок, без текста", prefs.islandCompact) {
            prefs.islandCompact = it
            apply()
        },
        toggleRow("island", "Встроить вокруг камеры", "Островок обнимает камеру и закрепляется там. Нужна служба доступности", prefs.islandCamera) {
            prefs.islandCamera = it
            IslandService.inst?.reloadLayout()
        },
        toggleRow("lock", "Закрепить в приложениях", "Выключает перетаскивание только в приложениях", prefs.pinnedOn(0)) { prefs.setPinnedOn(0, it) },
        toggleRow("lock", "Закрепить на рабочем столе", "Своё место и свой замок", prefs.pinnedOn(1)) { prefs.setPinnedOn(1, it) },
        toggleRow("lock", "Закрепить на экране блокировки", "Своё место и свой замок", prefs.pinnedOn(2)) { prefs.setPinnedOn(2, it) },
        menuRow("refresh", "Вернуть на место по умолчанию", null) {
            val s = IslandService.inst
            if (s != null) s.resetPosition() else {
                prefs.resetIslandPos()
            }
            a.toast("Готово")
        }
    ))
    col.addView(card(vbox().also {
        it.addView(chipsRow("Боковая полоска", listOf("Нет", "Слева", "Справа"), prefs.islandDock.coerceIn(0, 2)) { v ->
            prefs.islandDock = v
            apply()
        })
    }))
    col.addView(group(
        toggleRow("island", "Полоска только на рабочем столе", "В приложениях останется обычный островок. Нужна служба доступности", prefs.islandDockDesk) {
            prefs.islandDockDesk = it
            apply()
        },
        toggleRow("message", "Показывать мои слова в островке", "Выключено — островок не пишет то, что вы говорите", prefs.islandWords) {
            prefs.islandWords = it
        }
    ))
    col.addView(card(vbox().also {
        it.addView(chipsRow("Где камера", listOf("Найти самому", "Слева", "По центру", "Справа"), prefs.islandCamPos.coerceIn(0, 3)) { v ->
            prefs.islandCamPos = v
            apply()
        })
        it.addView(sliderRow("Подвинуть вбок", -40, 40, prefs.islandCamDx, { v -> "$v" }) { v ->
            prefs.islandCamDx = v
            apply()
        })
        it.addView(sliderRow("Подвинуть вверх-вниз", -20, 20, prefs.islandCamDy, { v -> "$v" }) { v ->
            prefs.islandCamDy = v
            apply()
        })
    }))
    col.addView(hintText("Эти три настройки работают, когда включено «Встроить вокруг камеры»."))
    col.addView(hintText("Перетащите островок пальцем, чтобы переместить. Долгое нажатие — открыть приложение."))
    if (!IslandService.running) col.addView(hintText("Включите островок на вкладке «Вызов», чтобы видеть изменения сразу."))
    return col
}

fun Pages.islandAppsPage(): View {
    val col = vbox()
    col.addView(hintText(
        "Для каждого приложения: «Авто» — по общим правилам, «Показывать» — островок всегда виден, «Скрывать» — никогда. " +
            "Работает, пока включена служба доступности."
    ))
    val curPkg = (AbobycAccess.inst?.foreground() ?: "").ifEmpty { IslandRules.fg }
    col.addView(hintText(
        "Сейчас определено приложение: " + (if (curPkg.isEmpty()) "неизвестно" else Exec.labelOf(this, curPkg)) +
            (if (AbobycAccess.inst == null) " (служба доступности выключена)" else "")
    ))
    if (AbobycAccess.inst == null) {
        col.addView(group(menuRow("cursor", "Включить службу доступности", "Без неё приложение не определяется") {
            a.startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }))
    }
    val pm = packageManager
    val main = Intent(Intent.ACTION_MAIN)
    main.addCategory(Intent.CATEGORY_LAUNCHER)
    val seen = HashSet<String>()
    val apps = ArrayList<Pair<String, String>>()
    for (ri in pm.queryIntentActivities(main, 0)) {
        val p = ri.activityInfo.packageName
        if (p == packageName || !seen.add(p)) continue
        apps.add(Pair(ri.loadLabel(pm).toString(), p))
    }
    apps.sortBy { it.first.lowercase() }
    val rules = prefs.appRules()
    val names = listOf("Авто", "Показывать", "Скрывать")
    val rows = ArrayList<View>()
    for (ap in apps) {
        val rule = rules[ap.second] ?: 0
        // у одинаковых названий показываем конец имени пакета
        val title = if (apps.count { it.first == ap.first } > 1) ap.first + " (" + ap.second.substringAfterLast('.') + ")" else ap.first
        val r = valueRow(null, title, names[rule.coerceIn(0, 2)]) {
            choiceDialog(ap.first, names, rule.coerceIn(0, 2)) { i ->
                prefs.setAppRule(ap.second, i)
                IslandService.inst?.evaluate()
                a.refreshTop()
            }
        }
        val icon = android.widget.ImageView(this)
        try {
            icon.setImageDrawable(pm.getApplicationIcon(ap.second))
        } catch (e: Exception) {
        }
        val lp = LinearLayout.LayoutParams(dp(36), dp(36))
        lp.rightMargin = dp(8)
        (r as LinearLayout).addView(icon, 0, lp)
        rows.add(r)
    }
    col.addView(group(rows))
    return col
}

// ---------- Распознавание ----------

fun Pages.recognitionPage(): View {
    val col = vbox()
    col.addView(hintText(
        "«Умный слух»: фоновые слова, шум и далёкие голоса не завершают запись — она тихо продолжается. " +
            "Чем выше уровень, тем строже фильтр: нужен чёткий и достаточно громкий голос."
    ))
    col.addView(chipsRow("Шумоподавление", listOf("Выкл", "Лёгкое", "Среднее", "Сильное", "Максимум"), prefs.noise.coerceIn(0, 4)) {
        prefs.noise = it
    })
    col.addView(card(vbox().also {
        it.addView(sliderRow("Ждать команду", 4, 30, prefs.listenSeconds.coerceIn(4, 30), { v -> "$v с" }) { v -> prefs.listenSeconds = v })
        it.addView(sliderRow("Пауза до конца фразы", 7, 30, prefs.endSilenceMs / 100, { v -> String.format(Locale.US, "%.1f с", v / 10f) }) { v ->
            prefs.endSilenceMs = v * 100
        })
    }))
    col.addView(group(
        toggleRow("shield", "Распознавать на устройстве", "Без отправки звука в интернет, если язык скачан (Android 12+)", prefs.onDevice) { prefs.onDevice = it },
        toggleRow("volume", "Заглушать системный писк", "Убирает звук начала и конца записи", prefs.muteBeeps) { prefs.muteBeeps = it },
        toggleRow("wave", "Продолжать голосовой ввод", "После ответа слушает следующую команду", prefs.continueVoice) { prefs.continueVoice = it }
    ))
    col.addView(sectionLabel("Слово вызова"))
    col.addView(group(
        toggleRow("mic", "Обращение по имени", "Скажите «" + Persona.name + ", …» — работает вместе с островком", prefs.wake) {
            prefs.wake = it
            Dialogue.setWake(it && IslandService.running)
        },
        menuRow("pencil", "Слова вызова", prefs.wakeWords) {
            inputDialog("Слова вызова", "через запятую", prefs.wakeWords) { t ->
                if (t.isNotEmpty()) prefs.wakeWords = t
                a.refreshTop()
            }
        }
    ))
    col.addView(hintText(
        "Честно о пределах: распознавание делает системный сервис Google. Приложение не может переписать его звуковой тракт, " +
            "поэтому шум отсекается фильтром по громкости и уверенности, а не «как в Discord». " +
            "Чем ближе микрофон и чем меньше речи вокруг, тем точнее."
    ))
    return col
}

// ---------- Голос ----------

fun Pages.voicePage(): View {
    // модель грузим заранее: выбранный голос заговорит сразу
    Neural.warm(a)
    Speaker.prepare(a, listOf("Привет! Так звучит этот голос.", "Сегодня хороший день. Температура плюс двадцать градусов, заряд батареи восемьдесят процентов."))
    val col = vbox()
    col.addView(group(

        toggleRow("message", "Озвучивать и текстовые ответы", "Иначе голос только на голосовые вопросы", prefs.speakAlways) { prefs.speakAlways = it },
        toggleRow("volume", "Приветствовать при открытии", "Голосом, когда вы открываете приложение", prefs.greetOnOpen) { prefs.greetOnOpen = it }
    ))
    col.addView(answerModeRow())
    col.addView(sectionLabel("Голос"))
    val list = Speaker.voices(this)
    val rows = ArrayList<View>()
    for (v in list) {
        val on = prefs.voiceKey == v.key
        val rv = RadioView(this, on)
        val r = row(null, v.name, v.desc, rv) {
            prefs.voiceKey = v.key
            IslandService.inst?.evaluate()
            Speaker.preview(a, "Привет! Так звучит этот голос.")
            a.refreshTop()
        }
        rows.add(r)
    }
    col.addView(group(rows))
    col.addView(card(vbox().also {
        it.addView(sliderRow("Скорость речи", 60, 160, (prefs.voiceSpeed * 100).toInt(), { v -> "$v%" }) { v -> prefs.voiceSpeed = v / 100f })
        it.addView(sliderRow("Высота (голоса телефона)", 70, 140, (prefs.voicePitch * 100).toInt(), { v -> "$v%" }) { v -> prefs.voicePitch = v / 100f })
    }))
    col.addView(group(menuRow("play", "Проверить голос", null) {
        Speaker.preview(a, "Сегодня хороший день. Температура плюс двадцать градусов, заряд батареи восемьдесят процентов.")
    }))
    col.addView(hintText(
        "Нейроголоса работают без интернета и встроены в приложение. Хана, Рин и Кай — оригинальные голоса, а не голоса персонажей из конкретных аниме."
    ))
    return col
}

// ---------- ИИ ----------

fun Pages.aiPage(): View {
    val col = vbox()
    col.addView(group(
        toggleRow("sparkle", "Умный режим (ИИ)", "Понимает вопросы и сложные команды", prefs.ai) { prefs.ai = it },
        toggleRow("bolt", "Авто-выбор рабочего сервиса", "Сам берёт тот, что отвечает, и пропускает сломанные", prefs.aiAuto) { prefs.aiAuto = it },
        toggleRow("refresh", "Резервные сервисы", "Если один не отвечает — спросить другой", prefs.autoFallback) { prefs.autoFallback = it }
    ))
    col.addView(group(
        menuRow("play", "Проверить все сервисы", "Покажет, какие работают и как быстро") { checkServices() }
    ))
    col.addView(hintText(Ai.healthLines(prefs).joinToString("\n")))
    col.addView(chipsRow("Стиль ответов", listOf("Коротко", "Обычно", "Подробно"), prefs.replyStyle.coerceIn(0, 2)) { prefs.replyStyle = it })
    col.addView(sectionLabel("Сервис"))
    val p = Ai.byId(prefs.aiProv)
    col.addView(group(
        valueRow("globe", "Сервис ИИ", p.name) {
            val ids = Ai.providers.map { it.name }
            choiceDialog("Сервис ИИ", ids, Ai.providers.indexOfFirst { it.id == p.id }) { i ->
                prefs.aiProv = Ai.providers[i].id
                a.refreshTop()
            }
        },
        valueRow("key", "Ключ", if (prefs.keyFor(p.id).isNotBlank()) "Задан" else if (p.needsKey) "Нужен" else "Не нужен") { keyDialog(p) }
    ))
    col.addView(hintText(p.note))
    if (p.id == "custom") {
        col.addView(group(
            valueRow("globe", "Адрес сервера", if (prefs.aiUrl.isEmpty()) "Не задан" else prefs.aiUrl.take(24)) {
                inputDialog("Адрес сервера", "https://…/v1/chat/completions", prefs.aiUrl) {
                    prefs.aiUrl = it
                    a.refreshTop()
                }
            }
        ))
    }
    col.addView(group(
        valueRow("brain", "Модель", if (prefs.aiModel.isEmpty()) "По умолчанию" else prefs.aiModel.take(22)) {
            inputDialog("Модель", "пусто — по умолчанию", prefs.aiModel) {
                prefs.aiModel = it
                a.refreshTop()
            }
        }
    ))

    col.addView(group(
        toggleRow("sparkle", "ИИ составляет описание картинки", "Выключите, и запрос уйдёт точно так, как вы написали", prefs.imagePromptAi) { prefs.imagePromptAi = it },
        toggleRow("sparkle", "Мои ключи помогают с картинками", "Выключите, чтобы не тратить ключи и деньги на картинки", prefs.imageKeys) { prefs.imageKeys = it }
    ))
    col.addView(hintText("Картинки: ключи Gemini, SiliconFlow, OpenRouter, NVIDIA, Z.ai и Hugging Face пробуются первыми. NVIDIA и Z.ai только рисуют, фото не меняют. Если на аккаунте есть платный баланс, за картинки могут списать деньги."))

    col.addView(sectionLabel("Локальный ИИ на телефоне"))
    for (m in LocalLlm.models) if (LocalLlm.progress(m) != null) col.addView(downloadBar(m))
    col.addView(group(
        *LocalLlm.models.map { m ->
            menuRow("brain", m.title, LocalLlm.status(m)) {
                if (LocalLlm.has(m)) {
                    sheet(m.title) { box, dismiss ->
                        box.addView(hintText("Выбрать эту модель или удалить и освободить " + m.gb + "?"))
                        dialogButtons(box, "Выбрать", "Отмена", dismiss, {
                            LocalLlm.select(m)
                            prefs.useLocal = true
                            dismiss()
                            a.refreshTop()
                        }, "Удалить", {
                            LocalLlm.delete(m)
                            a.refreshTop()
                        })
                    }
                } else if (LocalLlm.busy(m)) {
                    a.toast(LocalLlm.status(m))
                    a.refreshTop()
                } else {
                    sheet(m.title) { box, dismiss ->
                        box.addView(hintText("Скачать " + m.gb + "? Лучше по Wi-Fi. Нужно: " + m.need + ". Отвечает на вопросы без интернета, действиями не управляет."))
                        dialogButtons(box, "Скачать", "Отмена", dismiss, {
                            LocalLlm.download(m)
                            prefs.useLocal = true
                            dismiss()
                            a.refreshTop()
                        })
                    }
                }
            }
        }.toTypedArray(),
        toggleRow("bolt", "Использовать локальный ИИ", "Отвечает первым, без интернета", prefs.useLocal) {
            prefs.useLocal = it
            Ai.resetLocalCache()
        },
        valueRow("globe", "Адрес", prefs.localUrl.ifEmpty { "127.0.0.1:8080" }.take(26)) {
            inputDialog("Адрес локального сервера", "http://127.0.0.1:8080/v1/chat/completions", prefs.localUrl) {
                prefs.localUrl = it
                Ai.resetLocalCache()
                a.refreshTop()
            }
        },
        valueRow("brain", "Модель на сервере", prefs.localModel.ifEmpty { "local" }) {
            inputDialog("Название модели", "local", prefs.localModel) {
                prefs.localModel = it
                a.refreshTop()
            }
        },
        menuRow("refresh", "Проверить локальный ИИ", "Покажет причину, если не работает") {
            Ai.resetLocalCache()
            a.toast("Проверяю локальный сервер…")
            Thread {
                val msg = Ai.testLocal(prefs)
                a.runOnUiThread {
                    sheet("Локальный ИИ") { box, dismiss ->
                        box.addView(tv(msg, 14f, C.TEXT))
                    }
                }
            }.start()
        }
    ))
    col.addView(hintText(
        "Встроенному ИИ Termux не нужен: скачайте модель один раз. Адрес и модель сервера нужны только тем, кто сам запускает сервер."
    ))
    col.addView(group(
        menuRow("play", "Проверить ответ ИИ", "Покажет время ответа") { aiTest() }
    ))
    return col
}

/** Живая полоса загрузки модели: проценты и мегабайты, обновляется сама. */
private fun Pages.downloadBar(m: LocalLlm.Model): View {
    val box = android.widget.LinearLayout(a)
    box.orientation = android.widget.LinearLayout.VERTICAL
    box.setPadding(a.dp(16), a.dp(10), a.dp(16), a.dp(10))
    val label = a.tv(m.title, 14f, C.TEXT, true)
    val bar = android.widget.ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal)
    bar.max = 1000
    bar.progressTintList = android.content.res.ColorStateList.valueOf(C.ACC1)
    box.addView(label)
    box.addView(bar, android.widget.LinearLayout.LayoutParams(MATCH, a.dp(14)))
    val tick = object : Runnable {
        override fun run() {
            val p = LocalLlm.progress(m)
            if (p == null) {
                // скачалась или оборвалась: перерисовываем страницу, там будет статус модели
                if (box.isAttachedToWindow) a.refreshTop()
                return
            }
            val part = (p.first * 1000 / m.size).toInt().coerceIn(0, 1000)
            bar.progress = part
            label.text = m.title + ": " + part / 10 + "% · " + p.first / 1000000 + " из " + m.size / 1000000 + " МБ" +
                (if (p.second) " · ждёт сеть" else "")
            box.postDelayed(this, 700L)
        }
    }
    box.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            box.post(tick)
        }

        override fun onViewDetachedFromWindow(v: View) {
            box.removeCallbacks(tick)
        }
    })
    return box
}

fun Pages.keyDialog(p: Provider) {
    sheet("Ключ: " + p.name) { box, dismiss ->
        val et = field("Вставьте ключ", prefs.keyFor(p.id))
        box.addView(et, LinearLayout.LayoutParams(MATCH, WRAP))
        if (p.keyUrl.isNotEmpty()) {
            val l = tv("Получить ключ: " + p.keyUrl, 13f, C.ACC1)
            l.setPadding(0, dp(10), 0, dp(4))
            l.setOnClickListener {
                try {
                    a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(p.keyUrl)))
                } catch (e: Exception) {
                }
            }
            box.addView(l)
        }
        box.addView(hintText("Ключ хранится только на этом телефоне."))
        dialogButtons(box, "Сохранить", "Отмена", dismiss, {
            prefs.setKey(p.id, et.text.toString().trim())
            dismiss()
            a.refreshTop()
        })
    }
}
