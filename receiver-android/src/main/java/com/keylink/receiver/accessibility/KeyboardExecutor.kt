package com.keylink.receiver.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.InputMethod
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.RequiresApi
import com.keylink.core.InputEvent
import com.keylink.core.Keys

/**
 * Android has no general key injection for apps. On Android 13+ keys go through the
 * accessibility input method into the focused editor; older versions edit the focused text
 * field. Navigation keys map to global actions.
 */
class KeyboardExecutor(
    private val service: AccessibilityService,
    private val pointer: PointerController,
    private val warn: (String) -> Unit,
) {
    private val held = HashSet<Int>()
    private var capsLock = false

    private fun down(vararg keys: Int) = keys.any { it in held }
    private val ctrl get() = down(Keys.CTRL, Keys.RCTRL)
    private val shift get() = down(Keys.SHIFT, Keys.RSHIFT)
    private val alt get() = down(Keys.ALT, Keys.RALT)

    fun handle(event: InputEvent): Boolean {
        when (event) {
            is InputEvent.KeyDown -> {
                held += event.key
                if (!Keys.isModifier(event.key)) press(event.key)
            }
            is InputEvent.KeyUp -> {
                val wasWinAlone = event.key == Keys.WIN && held.size == 1 && Keys.WIN in held
                held -= event.key
                if (wasWinAlone) global(AccessibilityService.GLOBAL_ACTION_HOME)
            }
            InputEvent.ReleaseAll -> held.clear()
            else -> return false
        }
        return true
    }

    private fun press(key: Int) {
        when {
            key == Keys.CAPS -> capsLock = !capsLock
            alt && key == Keys.TAB -> global(AccessibilityService.GLOBAL_ACTION_RECENTS)
            key == Keys.ESC && (ctrl || alt) -> unsupported()
            key == Keys.ESC -> global(AccessibilityService.GLOBAL_ACTION_BACK)
            key == Keys.MENU -> global(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
            down(Keys.WIN, Keys.RWIN) -> unsupported()
            else -> {
                if (Build.VERSION.SDK_INT >= 33 && typeWithInputMethod(key)) return
                if (editNode(key)) return
                navigate(key)
            }
        }
    }

    private fun character(key: Int): Char? {
        if (key in Keys.A..Keys.letter('Z')) {
            val c = 'a' + (key - Keys.A)
            return if (shift != capsLock) c.uppercaseChar() else c
        }
        if (key in Keys.N1..Keys.N0) return (if (shift) "!@#$%^&*()" else "1234567890")[key - Keys.N1]
        if (key == Keys.SPACE) return ' '
        val pair = when (key) {
            Keys.MINUS -> "-_"; Keys.EQUAL -> "=+"; Keys.LBRACKET -> "[{"; Keys.RBRACKET -> "]}"
            Keys.BACKSLASH -> "\\|"; Keys.SEMICOLON -> ";:"; Keys.QUOTE -> "'\""; Keys.GRAVE -> "`~"
            Keys.COMMA -> ",<"; Keys.PERIOD -> ".>"; Keys.SLASH -> "/?"
            else -> return null
        }
        return pair[if (shift) 1 else 0]
    }

    private fun androidKey(key: Int): Int? = when (key) {
        in Keys.A..Keys.letter('Z') -> KeyEvent.KEYCODE_A + (key - Keys.A)
        Keys.ENTER -> KeyEvent.KEYCODE_ENTER
        Keys.BACKSPACE -> KeyEvent.KEYCODE_DEL
        Keys.DELETE -> KeyEvent.KEYCODE_FORWARD_DEL
        Keys.TAB -> KeyEvent.KEYCODE_TAB
        Keys.LEFT -> KeyEvent.KEYCODE_DPAD_LEFT
        Keys.RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT
        Keys.UP -> KeyEvent.KEYCODE_DPAD_UP
        Keys.DOWN -> KeyEvent.KEYCODE_DPAD_DOWN
        Keys.HOME -> KeyEvent.KEYCODE_MOVE_HOME
        Keys.END -> KeyEvent.KEYCODE_MOVE_END
        Keys.PAGE_UP -> KeyEvent.KEYCODE_PAGE_UP
        Keys.PAGE_DOWN -> KeyEvent.KEYCODE_PAGE_DOWN
        Keys.INSERT -> KeyEvent.KEYCODE_INSERT
        in Keys.F1..Keys.F12 -> KeyEvent.KEYCODE_F1 + (key - Keys.F1)
        else -> null
    }

    private fun meta(): Int {
        var state = 0
        if (ctrl) state = state or KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        if (shift) state = state or KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
        if (alt) state = state or KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON
        return state
    }

    @RequiresApi(33)
    private fun typeWithInputMethod(key: Int): Boolean {
        val method: InputMethod = service.inputMethod ?: return false
        if (!method.currentInputStarted) return false
        val connection = method.currentInputConnection ?: return false
        val char = character(key)
        if (char != null && !ctrl && !alt) {
            connection.commitText(char.toString(), 1, null)
            return true
        }
        val code = androidKey(key) ?: return false
        val now = SystemClock.uptimeMillis()
        connection.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, meta()))
        connection.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0, meta()))
        return true
    }

    /** Fallback for Android 9 to 12: rewrite the focused editable field. */
    private fun editNode(key: Int): Boolean {
        val node = service.rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        if (!node.isEditable) return false
        if (ctrl) {
            val action = when (key) {
                Keys.C -> AccessibilityNodeInfo.ACTION_COPY
                Keys.V -> AccessibilityNodeInfo.ACTION_PASTE
                Keys.X -> AccessibilityNodeInfo.ACTION_CUT
                Keys.A -> return select(node, 0, node.text?.length ?: 0)
                else -> { unsupported(); return true }
            }
            node.performAction(action)
            return true
        }
        if (node.isPassword) {
            warn("Typing into password fields needs Android 13 or newer")
            return true
        }
        val text = if (node.isShowingHintText) "" else node.text?.toString().orEmpty()
        val a = node.textSelectionStart.takeIf { it in 0..text.length } ?: text.length
        val b = node.textSelectionEnd.takeIf { it in 0..text.length } ?: a
        val start = minOf(a, b)
        val end = maxOf(a, b)
        val insert = character(key) ?: if (key == Keys.ENTER && node.isMultiLine) '\n' else null
        return when {
            insert != null -> replace(node, text.substring(0, start) + insert + text.substring(end), start + 1)
            key == Keys.BACKSPACE -> {
                val from = if (start == end) maxOf(0, start - 1) else start
                replace(node, text.removeRange(from, end), from)
            }
            key == Keys.DELETE -> {
                val to = if (start == end) minOf(text.length, end + 1) else end
                replace(node, text.removeRange(start, to), start)
            }
            key == Keys.LEFT -> select(node, maxOf(0, start - 1))
            key == Keys.RIGHT -> select(node, minOf(text.length, end + 1))
            key == Keys.HOME -> select(node, 0)
            key == Keys.END -> select(node, text.length)
            else -> false
        }
    }

    private fun replace(node: AccessibilityNodeInfo, text: String, cursor: Int): Boolean {
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        return select(node, cursor)
    }

    private fun select(node: AccessibilityNodeInfo, start: Int, end: Int = start): Boolean {
        val args = Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, start)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, end)
        }
        node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, args)
        return true
    }

    private fun navigate(key: Int) {
        if (key == Keys.PAGE_UP || key == Keys.PAGE_DOWN) { pointer.page(key == Keys.PAGE_UP); return }
        if (Build.VERSION.SDK_INT >= 33) {
            val action = when (key) {
                Keys.UP -> AccessibilityService.GLOBAL_ACTION_DPAD_UP
                Keys.DOWN -> AccessibilityService.GLOBAL_ACTION_DPAD_DOWN
                Keys.LEFT -> AccessibilityService.GLOBAL_ACTION_DPAD_LEFT
                Keys.RIGHT -> AccessibilityService.GLOBAL_ACTION_DPAD_RIGHT
                Keys.ENTER -> AccessibilityService.GLOBAL_ACTION_DPAD_CENTER
                else -> null
            }
            if (action != null) { global(action); return }
        }
        if (key == Keys.ENTER) pointer.click() else unsupported()
    }

    private fun global(action: Int) {
        if (!service.performGlobalAction(action)) unsupported()
    }

    private fun unsupported() = warn("That key is not supported on this Android target")
}
