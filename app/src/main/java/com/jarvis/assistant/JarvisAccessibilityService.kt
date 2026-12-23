package com.jarvis.assistant

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class JarvisAccessibilityService : AccessibilityService() {

    companion object {
        var instance: JarvisAccessibilityService? = null
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) instance = null
    }

    private fun allNodes(): List<AccessibilityNodeInfo> {
        val root = rootInActiveWindow ?: return emptyList()
        val out = ArrayList<AccessibilityNodeInfo>()
        fun walk(n: AccessibilityNodeInfo) {
            out.add(n)
            for (i in 0 until n.childCount) {
                val c = n.getChild(i) ?: continue
                walk(c)
            }
        }
        walk(root)
        return out
    }

    fun readScreen(): String {
        val texts = allNodes().mapNotNull { n ->
            val t = n.text?.toString()
            val d = n.contentDescription?.toString()
            when {
                !t.isNullOrBlank() -> t
                !d.isNullOrBlank() -> d
                else -> null
            }
        }.distinct()
        return if (texts.isEmpty()) "(empty screen)" else texts.take(120).joinToString(" | ")
    }

    fun clickText(target: String): Boolean {
        val t = target.lowercase().trim()
        if (t.isEmpty()) return false
        val nodes = allNodes()
        val candidates = nodes.filter { n ->
            (n.text?.toString()?.lowercase()?.contains(t) == true) ||
            (n.contentDescription?.toString()?.lowercase()?.contains(t) == true)
        }
        for (m in candidates) {
            var n: AccessibilityNodeInfo? = m
            while (n != null) {
                if (n.isClickable) {
                    if (n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
                }
                n = n.parent
            }
            if (m.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        }
        return false
    }

    fun typeText(text: String): Boolean {
        val nodes = allNodes()
        val editable = nodes.firstOrNull { it.isEditable } ?: return false
        editable.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle()
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        return editable.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun scroll(forward: Boolean): Boolean {
        val nodes = allNodes()
        val scrollable = nodes.firstOrNull { it.isScrollable } ?: return false
        val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        return scrollable.performAction(action)
    }

    fun global(action: Int): Boolean = performGlobalAction(action)

    fun openApp(context: Context, pkg: String): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return true
    }
}
