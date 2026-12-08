package com.erikraft.tool.chat

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AccessibilityNodeSnapshot(val packageName:String,val className:String,val text:String,val description:String,val viewId:String,val bounds:String,val clickable:Boolean,val focusable:Boolean)

class AccessibilityInspectorService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val root = rootInActiveWindow ?: return
        val result = mutableListOf<AccessibilityNodeSnapshot>()
        collect(root, result, 0)
        _snapshot.value = result
    }
    private fun collect(node: AccessibilityNodeInfo, result: MutableList<AccessibilityNodeSnapshot>, depth: Int) {
        if (depth > 12 || result.size >= 120) return
        val rect = Rect()
        node.getBoundsInScreen(rect)
        result += AccessibilityNodeSnapshot(
            node.packageName?.toString().orEmpty(), node.className?.toString().orEmpty(),
            if (node.isPassword) "[campo de senha oculto]" else node.text?.toString().orEmpty().take(500),
            if (node.isPassword) "" else node.contentDescription?.toString().orEmpty().take(500),
            node.viewIdResourceName.orEmpty(), "${rect.left},${rect.top} – ${rect.right},${rect.bottom}",
            node.isClickable, node.isFocusable
        )
        for (i in 0 until node.childCount) { if (result.size >= 120) break; node.getChild(i)?.let { collect(it, result, depth + 1) } }
    }
    override fun onInterrupt() = Unit
    override fun onServiceConnected() { super.onServiceConnected(); connected.value = true; active = this }
    override fun onDestroy() { connected.value = false; _snapshot.value = emptyList(); if (active === this) active = null; super.onDestroy() }
    companion object {
        @Volatile
        private var active: AccessibilityInspectorService? = null
        private val _snapshot = MutableStateFlow<List<AccessibilityNodeSnapshot>>(emptyList())
        val latestSnapshot = _snapshot.asStateFlow()
        private val connected = MutableStateFlow(false)
        val isServiceConnected = connected.asStateFlow()

        fun isConnected(): Boolean = active != null

        /** Sends the system HOME action through the accessibility service when it is enabled. */
        fun performHome(): Boolean =
            active?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) ?: false
    }
}
