package com.abobyc.assistant

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

object C {
    val BG = Color.parseColor("#000000")
    val CARD = Color.parseColor("#14141A")
    val LINE = Color.parseColor("#2A2A33")
    val TEXT = Color.parseColor("#FFFFFF")
    val SUB = Color.parseColor("#8E8E99")
    val OK = Color.parseColor("#4CD964")
    val BAD = Color.parseColor("#FF453A")
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

fun bg(color: Int, radiusPx: Int, strokePx: Int = 0, strokeColor: Int = 0): GradientDrawable {
    val d = GradientDrawable()
    d.shape = GradientDrawable.RECTANGLE
    d.setColor(color)
    d.cornerRadius = radiusPx.toFloat()
    if (strokePx > 0) d.setStroke(strokePx, strokeColor)
    return d
}

fun Context.tv(text: String, sp: Float = 15f, color: Int = C.TEXT, bold: Boolean = false): TextView {
    val t = TextView(this)
    t.text = text
    t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
    t.setTextColor(color)
    if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD)
    return t
}

fun Context.menuRow(title: String, sub: String, onClick: () -> Unit): View {
    val r = LinearLayout(this)
    r.orientation = LinearLayout.VERTICAL
    r.setPadding(dp(16), dp(14), dp(16), dp(14))
    r.background = bg(C.CARD, dp(16))
    r.addView(tv(title, 16f, C.TEXT, true))
    if (sub.isNotEmpty()) r.addView(tv(sub, 12f, C.SUB))
    r.setOnClickListener { onClick() }
    val lp = LinearLayout.LayoutParams(MATCH, WRAP)
    lp.topMargin = dp(8)
    r.layoutParams = lp
    return r
}

fun Context.switchRow(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit): View {
    val r = LinearLayout(this)
    r.orientation = LinearLayout.HORIZONTAL
    r.gravity = Gravity.CENTER_VERTICAL
    r.setPadding(dp(16), dp(12), dp(16), dp(12))
    r.background = bg(C.CARD, dp(16))
    val left = LinearLayout(this)
    left.orientation = LinearLayout.VERTICAL
    left.addView(tv(title, 16f, C.TEXT, true))
    if (sub.isNotEmpty()) left.addView(tv(sub, 12f, C.SUB))
    r.addView(left, LinearLayout.LayoutParams(0, WRAP, 1f))
    val sw = Switch(this)
    sw.isChecked = checked
    sw.setOnCheckedChangeListener { _, v -> onChange(v) }
    r.addView(sw, LinearLayout.LayoutParams(WRAP, WRAP))
    val lp = LinearLayout.LayoutParams(MATCH, WRAP)
    lp.topMargin = dp(8)
    r.layoutParams = lp
    return r
}
