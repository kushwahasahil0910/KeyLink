package com.keylink.core

enum class Latch { OFF, ONCE, LOCKED }

/**
 * Turns on-screen key touches into key events.
 *
 * Modifiers are sent only when another key needs them, so touching ALT or WIN alone does not
 * open a menu on the host. Tap a modifier: off -> next key -> locked -> off. WIN is different:
 * a second tap sends WIN by itself.
 */
class KeyboardController(private val sink: InputSink) {
    private val latches = LinkedHashMap<Int, Latch>()
    private val heldMods = LinkedHashSet<Int>()      // finger currently on the modifier
    private val usedWhileHeld = HashSet<Int>()
    private val sentMods = LinkedHashSet<Int>()      // modifiers the host believes are down
    private val downKeys = LinkedHashSet<Int>()

    var onChange: () -> Unit = {}

    fun latch(mod: Int): Latch = latches[mod] ?: Latch.OFF
    fun isActive(mod: Int) = mod in heldMods || latch(mod) != Latch.OFF

    fun modifierDown(mod: Int) {
        heldMods += mod
        usedWhileHeld -= mod
        onChange()
    }

    fun modifierUp(mod: Int) {
        if (!heldMods.remove(mod)) return
        if (mod in usedWhileHeld) {
            if (latch(mod) != Latch.LOCKED) release(mod)
        } else when (latch(mod)) {
            Latch.OFF -> latches[mod] = Latch.ONCE
            Latch.ONCE ->
                if (mod == Keys.WIN) {
                    latches.remove(mod); sink.send(InputEvent.KeyDown(mod)); sink.send(InputEvent.KeyUp(mod))
                } else latches[mod] = Latch.LOCKED
            Latch.LOCKED -> { latches.remove(mod); release(mod) }
        }
        onChange()
    }

    fun keyDown(key: Int) {
        usedWhileHeld += heldMods
        for (mod in heldMods + latches.keys) if (sentMods.add(mod)) sink.send(InputEvent.KeyDown(mod))
        downKeys += key
        sink.send(InputEvent.KeyDown(key))
    }

    /** Auto-repeat for transports whose host does not repeat held keys itself. */
    fun repeat(key: Int) {
        if (key in downKeys) sink.send(InputEvent.KeyDown(key))
    }

    fun keyUp(key: Int) {
        if (!downKeys.remove(key)) return
        sink.send(InputEvent.KeyUp(key))
        if (downKeys.isNotEmpty()) return
        for (mod in sentMods.toList()) {
            if (mod in heldMods || latch(mod) == Latch.LOCKED) continue
            release(mod)
            latches.remove(mod)
        }
        onChange()
    }

    private fun release(mod: Int) {
        if (sentMods.remove(mod)) sink.send(InputEvent.KeyUp(mod))
    }

    /** Press a fixed shortcut such as CTRL+SHIFT+ESC, then release in reverse order. */
    fun combo(keys: List<Int>) {
        releaseAll()
        keys.forEach { sink.send(InputEvent.KeyDown(it)) }
        keys.asReversed().forEach { sink.send(InputEvent.KeyUp(it)) }
    }

    fun releaseAll() {
        latches.clear(); heldMods.clear(); usedWhileHeld.clear(); sentMods.clear(); downKeys.clear()
        sink.send(InputEvent.ReleaseAll)
        onChange()
    }
}
