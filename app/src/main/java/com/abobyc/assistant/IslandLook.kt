package com.abobyc.assistant

/** Общие цвета островка: одинаковые на экране и в превью. */
class IslandLook(prefs: Prefs) {
    var fill = 0
    var stroke = 0
    var text = 0xFFFFFFFF.toInt()
    val wave: Int = if (prefs.islandStyle == 2) C.ON_ACC else C.ACC1

    init {
        val a = prefs.islandAlpha.coerceIn(30, 100) * 255 / 100
        when (prefs.islandStyle) {
            1 -> {
                fill = C.alpha(0xFF1A1A1E.toInt(), minOf(a, 190))
                stroke = C.alpha(0xFFFFFFFF.toInt(), 60)
            }
            2 -> {
                fill = C.alpha(C.ACC1, a)
                text = C.ON_ACC
            }
            3 -> {
                fill = C.alpha(0xFF000000.toInt(), minOf(a, 120))
                stroke = C.ACC1
            }
            else -> {
                fill = C.alpha(0xFF000000.toInt(), a)
                stroke = C.alpha(C.LINE, 255)
            }
        }
    }
}
