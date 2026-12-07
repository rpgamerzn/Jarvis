package com.jarvis.assistant.core

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.ArrayDeque

/**
 * Optional helper that lets JARVIS operate FlixPlay's own buttons.
 * It only ever inspects FlixPlay (see res/xml/accessibility_service.xml).
 */
class FlixAccessibilityService : AccessibilityService() {

    companion object {
        const val FLIX_PACKAGE = "com.flixplay.app"

        @Volatile
        var instance: FlixAccessibilityService? = null
            private set

        fun isEnabled(context: Context): Boolean {
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            return enabled.split(':').any { component ->
                component.contains(context.packageName, ignoreCase = true) &&
                    component.contains("FlixAccessibilityService", ignoreCase = true)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onInterrupt() = Unit

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    fun isFlixForeground(): Boolean {
        val root = runCatching { rootInActiveWindow }.getOrNull() ?: return false
        return root.packageName?.toString() == FLIX_PACKAGE
    }

    fun findEditable(): AccessibilityNodeInfo? {
        val root = runCatching { rootInActiveWindow }.getOrNull() ?: return null
        for (node in walk(root)) {
            if (node.isEditable && node.isVisibleToUser) return node
            val cls = node.className?.toString().orEmpty()
            if (cls.contains("EditText") && node.isVisibleToUser) return node
        }
        return null
    }

    /** True only on FlixPlay's Search tab, never on the login screen. */
    fun isSearchScreen(): Boolean {
        val root = runCatching { rootInActiveWindow }.getOrNull() ?: return false
        var heading = false
        var editable = false
        for (node in walk(root)) {
            val text = node.text?.toString()?.trim().orEmpty()
            val hint = node.hintText?.toString()?.trim().orEmpty()
            if (text.equals("Search", ignoreCase = true) ||
                hint.contains("Search movies", ignoreCase = true) ||
                text.contains("Search movies", ignoreCase = true)
            ) {
                heading = true
            }
            if (node.isEditable) editable = true
        }
        return heading && editable
    }

    fun setTextInEditable(text: String): Boolean {
        val node = findEditable() ?: return false
        val arguments = Bundle().apply {
            putCharSequence(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                text
            )
        }
        if (node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)) {
            // Best effort; some nodes don't accept focus.
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
    }

    fun clickById(id: String): Boolean {
        val root = runCatching { rootInActiveWindow }.getOrNull() ?: return false
        val target = walk(root).firstOrNull { node ->
            val viewId = node.viewIdResourceName.orEmpty()
            (viewId == "$FLIX_PACKAGE:id/$id" || viewId.endsWith(":id/$id")) && node.isVisibleToUser
        } ?: return false
        return clickNodeOrAncestor(target)
    }

    fun clickByDescription(description: String): Boolean {
        val root = runCatching { rootInActiveWindow }.getOrNull() ?: return false
        val target = walk(root).firstOrNull { node ->
            val desc = node.contentDescription?.toString().orEmpty()
            desc.equals(description, ignoreCase = true) ||
                desc.contains(description, ignoreCase = true)
        } ?: return false
        return clickNodeOrAncestor(target)
    }

    fun clickByText(text: String, exact: Boolean = false): Boolean {
        val root = runCatching { rootInActiveWindow }.getOrNull() ?: return false
        val target = walk(root).firstOrNull { node ->
            val label = node.text?.toString().orEmpty()
            if (exact) label.equals(text, ignoreCase = true)
            else label.contains(text, ignoreCase = true)
        } ?: return false
        return clickNodeOrAncestor(target)
    }

    fun clickNodeOrAncestor(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        var depth = 0
        while (current != null && depth < 7) {
            if (current.isClickable && current.isVisibleToUser) {
                return current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            current = current.parent
            depth++
        }
        return false
    }

    fun tapCenter(): Boolean {
        val metrics = resources.displayMetrics
        val x = metrics.widthPixels / 2f
        val y = metrics.heightPixels / 2f
        val path = Path().apply { moveTo(x, y); lineTo(x + 1f, y + 1f) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun back(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)

    private fun walk(root: AccessibilityNodeInfo): Sequence<AccessibilityNodeInfo> = sequence {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < 800) {
            val node = queue.removeFirst()
            visited++
            yield(node)
            for (i in 0 until node.childCount) {
                val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
                queue.add(child)
            }
        }
    }
}
