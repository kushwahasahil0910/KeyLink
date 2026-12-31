package com.keylink.core

/** USB HID keyboard usage codes. The same codes travel over Bluetooth and Wi-Fi. */
object Keys {
    const val A = 0x04; const val C = 0x06; const val V = 0x19; const val X = 0x1B; const val Z = 0x1D
    const val N1 = 0x1E; const val N0 = 0x27
    const val ENTER = 0x28; const val ESC = 0x29; const val BACKSPACE = 0x2A; const val TAB = 0x2B
    const val SPACE = 0x2C; const val MINUS = 0x2D; const val EQUAL = 0x2E; const val LBRACKET = 0x2F
    const val RBRACKET = 0x30; const val BACKSLASH = 0x31; const val SEMICOLON = 0x33; const val QUOTE = 0x34
    const val GRAVE = 0x35; const val COMMA = 0x36; const val PERIOD = 0x37; const val SLASH = 0x38
    const val CAPS = 0x39; const val F1 = 0x3A; const val F12 = 0x45
    const val INSERT = 0x49; const val HOME = 0x4A; const val PAGE_UP = 0x4B; const val DELETE = 0x4C
    const val END = 0x4D; const val PAGE_DOWN = 0x4E
    const val RIGHT = 0x4F; const val LEFT = 0x50; const val DOWN = 0x51; const val UP = 0x52
    const val MENU = 0x65
    const val CTRL = 0xE0; const val SHIFT = 0xE1; const val ALT = 0xE2; const val WIN = 0xE3
    const val RCTRL = 0xE4; const val RSHIFT = 0xE5; const val RALT = 0xE6; const val RWIN = 0xE7

    fun letter(c: Char): Int = A + (c.uppercaseChar() - 'A')
    fun digit(c: Char): Int = if (c == '0') N0 else N1 + (c - '1')
    fun function(n: Int): Int = F1 + n - 1
    fun isModifier(k: Int) = k in CTRL..RWIN
    fun isValid(k: Int) = k in A..MENU || isModifier(k)
}

object Buttons {
    const val LEFT = 1
    const val RIGHT = 2
    const val MIDDLE = 4
    fun isValid(b: Int) = b == LEFT || b == RIGHT || b == MIDDLE
}

sealed interface InputEvent {
    data class KeyDown(val key: Int) : InputEvent
    data class KeyUp(val key: Int) : InputEvent
    data class MouseMove(val dx: Int, val dy: Int) : InputEvent
    data class ButtonDown(val button: Int) : InputEvent
    data class ButtonUp(val button: Int) : InputEvent
    /** Positive v scrolls up, positive h scrolls right. */
    data class Scroll(val v: Int, val h: Int) : InputEvent
    data object ReleaseAll : InputEvent
}

fun interface InputSink { fun send(event: InputEvent) }

fun InputSink.click(button: Int) {
    send(InputEvent.ButtonDown(button)); send(InputEvent.ButtonUp(button))
}
