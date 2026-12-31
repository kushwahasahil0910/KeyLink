package com.keylink.core

/** Keyboard (report 1) and mouse (report 2) descriptor plus report state. */
object HidDescriptor {
    const val KEYBOARD_ID = 1
    const val MOUSE_ID = 2

    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    val bytes: ByteArray = bytes(
        // Keyboard
        0x05, 0x01, 0x09, 0x06, 0xA1, 0x01, 0x85, KEYBOARD_ID,
        0x05, 0x07, 0x19, 0xE0, 0x29, 0xE7, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x08, 0x81, 0x02,
        0x95, 0x01, 0x75, 0x08, 0x81, 0x01,
        0x05, 0x08, 0x19, 0x01, 0x29, 0x05, 0x95, 0x05, 0x75, 0x01, 0x91, 0x02,
        0x95, 0x01, 0x75, 0x03, 0x91, 0x01,
        0x05, 0x07, 0x19, 0x00, 0x29, 0x65, 0x15, 0x00, 0x25, 0x65, 0x95, 0x06, 0x75, 0x08, 0x81, 0x00,
        0xC0,
        // Mouse: 3 buttons, X, Y, wheel, horizontal pan
        0x05, 0x01, 0x09, 0x02, 0xA1, 0x01, 0x85, MOUSE_ID, 0x09, 0x01, 0xA1, 0x00,
        0x05, 0x09, 0x19, 0x01, 0x29, 0x03, 0x15, 0x00, 0x25, 0x01, 0x95, 0x03, 0x75, 0x01, 0x81, 0x02,
        0x95, 0x01, 0x75, 0x05, 0x81, 0x01,
        0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x38, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x03, 0x81, 0x06,
        0x05, 0x0C, 0x0A, 0x38, 0x02, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x01, 0x81, 0x06,
        0xC0, 0xC0,
    )
}

class HidReport(val id: Int, val data: ByteArray)

/** Tracks what is held down and converts events into input reports. */
class HidState {
    private var modifiers = 0
    private val keys = ArrayList<Int>(6)
    private var buttons = 0

    fun keyboardReport() = HidReport(HidDescriptor.KEYBOARD_ID, ByteArray(8).also { r ->
        r[0] = modifiers.toByte()
        keys.forEachIndexed { i, k -> r[2 + i] = k.toByte() }
    })

    private fun mouse(dx: Int = 0, dy: Int = 0, v: Int = 0, h: Int = 0) = HidReport(
        HidDescriptor.MOUSE_ID,
        byteArrayOf(buttons.toByte(), dx.toByte(), dy.toByte(), v.toByte(), h.toByte()),
    )

    fun reports(event: InputEvent): List<HidReport> = when (event) {
        is InputEvent.KeyDown -> {
            if (Keys.isModifier(event.key)) modifiers = modifiers or (1 shl (event.key - Keys.CTRL))
            else if (event.key !in keys && keys.size < 6) keys.add(event.key)
            listOf(keyboardReport())
        }
        is InputEvent.KeyUp -> {
            if (Keys.isModifier(event.key)) modifiers = modifiers and (1 shl (event.key - Keys.CTRL)).inv()
            else keys.remove(event.key)
            listOf(keyboardReport())
        }
        is InputEvent.MouseMove -> split(event.dx, event.dy) { x, y -> mouse(dx = x, dy = y) }
        is InputEvent.Scroll -> split(event.v, event.h) { v, h -> mouse(v = v, h = h) }
        is InputEvent.ButtonDown -> { buttons = buttons or event.button; listOf(mouse()) }
        is InputEvent.ButtonUp -> { buttons = buttons and event.button.inv(); listOf(mouse()) }
        InputEvent.ReleaseAll -> {
            modifiers = 0; keys.clear(); buttons = 0
            listOf(keyboardReport(), mouse())
        }
    }

    /** Reports carry signed bytes, so large deltas are sent as several reports. */
    private fun split(a: Int, b: Int, make: (Int, Int) -> HidReport): List<HidReport> {
        var x = a
        var y = b
        val out = mutableListOf<HidReport>()
        while (x != 0 || y != 0) {
            val sx = x.coerceIn(-127, 127)
            val sy = y.coerceIn(-127, 127)
            out += make(sx, sy)
            x -= sx; y -= sy
        }
        return out
    }
}
