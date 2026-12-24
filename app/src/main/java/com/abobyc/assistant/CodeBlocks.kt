package com.abobyc.assistant

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.Toast

/** Делит ответ на обычный текст (false) и код между ``` (true). */
fun splitCode(s: String): List<Pair<Boolean, String>> {
    val out = ArrayList<Pair<Boolean, String>>()
    val buf = StringBuilder()
    var code = false
    fun flush() {
        val part = if (code) buf.toString().trimEnd() else buf.toString().trim()
        if (part.isNotEmpty()) out.add(Pair(code, part))
        buf.setLength(0)
    }
    for (line in s.split("\n")) {
        if (line.trim().startsWith("```")) {
            flush()
            code = !code
        } else buf.append(line).append('\n')
    }
    flush()
    return out
}

/** Блок кода с кнопкой «Копировать». Длинные строки листаются вбок. */
fun Context.codeBlock(code: String, width: Int): View {
    val box = LinearLayout(this)
    box.orientation = LinearLayout.VERTICAL
    box.background = bg(0xFF0B0B0D.toInt(), dp(14), dp(1), C.LINE)
    box.setPadding(dp(12), dp(6), dp(12), dp(12))
    val copy = tv("Копировать", 12f, C.SUB, true)
    copy.setPadding(dp(8), dp(6), 0, dp(6))
    copy.gravity = Gravity.END
    copy.setOnClickListener {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("ABOBYC", code))
        Toast.makeText(this, L.tr("Скопировано"), Toast.LENGTH_SHORT).show()
    }
    box.addView(copy, LinearLayout.LayoutParams(MATCH, WRAP))
    val t = tv("", 13f, C.TEXT)
    t.text = code
    t.typeface = Typeface.MONOSPACE
    val side = HorizontalScrollView(this)
    side.addView(t)
    box.addView(side, LinearLayout.LayoutParams(MATCH, WRAP))
    val lp = LinearLayout.LayoutParams(width, WRAP)
    lp.topMargin = dp(4)
    lp.bottomMargin = dp(4)
    box.layoutParams = lp
    return box
}
