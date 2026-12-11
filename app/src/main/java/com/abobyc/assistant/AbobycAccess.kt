package com.abobyc.assistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/** Служба доступности: позволяет нажимать кнопки, прокручивать и вводить текст по голосовой команде. */
class AbobycAccess : AccessibilityService() {

    companion object {
        @Volatile
        var inst: AbobycAccess? = null
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        inst = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        IslandDim.onApp(event?.packageName?.toString() ?: return)
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        inst = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        inst = null
        super.onDestroy()
    }

    fun global(action: Int): Boolean {
        return performGlobalAction(action)
    }

    fun scroll(down: Boolean) {
        val w = resources.displayMetrics.widthPixels.toFloat()
        val h = resources.displayMetrics.heightPixels.toFloat()
        if (down) {
            swipe(w / 2f, h * 0.72f, w / 2f, h * 0.28f)
        } else {
            swipe(w / 2f, h * 0.28f, w / 2f, h * 0.72f)
        }
    }

    private fun swipe(x1: Float, y1: Float, x2: Float, y2: Float) {
        val p = Path()
        p.moveTo(x1, y1)
        p.lineTo(x2, y2)
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p, 0L, 350L))
            .build()
        dispatchGesture(g, null, null)
    }

    private fun tap(x: Float, y: Float) {
        val p = Path()
        p.moveTo(x, y)
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p, 0L, 60L))
            .build()
        dispatchGesture(g, null, null)
    }

    fun clickText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val nodes = root.findAccessibilityNodeInfosByText(text)
        if (nodes == null || nodes.isEmpty()) return false
        for (n in nodes) {
            var cur: AccessibilityNodeInfo? = n
            var depth = 0
            while (cur != null && depth < 8) {
                if (cur.isClickable && cur.isEnabled) {
                    return cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                }
                cur = cur.parent
                depth++
            }
        }
        val r = Rect()
        nodes[0].getBoundsInScreen(r)
        tap(r.centerX().toFloat(), r.centerY().toFloat())
        return true
    }

    fun typeInOtherApp(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        if (root.packageName?.toString() == packageName) return false
        val f = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: editable(root, 0) ?: return false
        if (!f.isEditable || f.isPassword) return false
        val b = Bundle()
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        return f.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)
    }

    private fun editable(n: AccessibilityNodeInfo, depth: Int): AccessibilityNodeInfo? {
        if (n.isEditable && n.isVisibleToUser) return n
        if (depth > 40) return null
        for (i in 0 until n.childCount) {
            val found = editable(n.getChild(i) ?: continue, depth + 1)
            if (found != null) return found
        }
        return null
    }

    fun typeText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val f = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        val b = Bundle()
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        return f.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)
    }
}
