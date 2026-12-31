package com.keylink.core

import kotlin.math.abs
import kotlin.math.hypot

/** Collects fractional movement so slow finger motion is not lost to rounding. */
class Accumulator {
    private var x = 0f
    private var y = 0f
    fun add(dx: Float, dy: Float) { x += dx; y += dy }
    fun drain(): Pair<Int, Int>? {
        val ix = x.toInt()
        val iy = y.toInt()
        if (ix == 0 && iy == 0) return null
        x -= ix; y -= iy
        return ix to iy
    }
    fun clear() { x = 0f; y = 0f }
}

data class Finger(val id: Long, val x: Float, val y: Float)

sealed interface Gesture {
    data class Move(val dx: Float, val dy: Float) : Gesture
    /** Finger travel in dp. */
    data class Scroll(val dx: Float, val dy: Float) : Gesture
    data class Click(val button: Int) : Gesture
    data object DragStart : Gesture
    data object DragEnd : Gesture
    data object LongPress : Gesture
}

/**
 * Touchpad gestures. Feed every pointer frame to [frame] and call [tick] when the long-press
 * timer expires. Coordinates are in dp.
 *
 * 1 finger: move, tap = left click, hold = right click, hold then move = drag.
 * 2 fingers: scroll, tap = right click. 3 fingers: tap = middle click.
 */
class GestureEngine(
    private val slop: Float = 8f,
    private val tapMs: Long = 220,
    val longPressMs: Long = 450,
) {
    private var last = emptyMap<Long, Finger>()
    private var startTime = 0L
    private var travel = 0f
    private var maxFingers = 0
    private var armed = false
    private var dragging = false

    fun frame(time: Long, fingers: List<Finger>): List<Gesture> {
        val out = mutableListOf<Gesture>()
        if (last.isEmpty() && fingers.isNotEmpty()) {
            startTime = time; travel = 0f; maxFingers = 0; armed = false; dragging = false
        }
        maxFingers = maxOf(maxFingers, fingers.size)
        val moved = fingers.mapNotNull { f -> last[f.id]?.let { (f.x - it.x) to (f.y - it.y) } }
        if (moved.isNotEmpty()) {
            val dx = moved.map { it.first }.average().toFloat()
            val dy = moved.map { it.second }.average().toFloat()
            travel += hypot(dx, dy)
            if (abs(dx) > 0f || abs(dy) > 0f) when {
                maxFingers == 1 -> {
                    if (armed && !dragging && travel > slop) { dragging = true; out += Gesture.DragStart }
                    // An armed press stays still until it becomes a drag.
                    if (!armed || dragging) out += Gesture.Move(dx, dy)
                }
                maxFingers == 2 && fingers.size == 2 -> out += Gesture.Scroll(dx, dy)
            }
        }
        if (fingers.isEmpty() && last.isNotEmpty()) {
            when {
                dragging -> out += Gesture.DragEnd
                armed -> out += Gesture.Click(Buttons.RIGHT)
                time - startTime <= tapMs && travel <= slop * maxFingers -> out += Gesture.Click(
                    when (maxFingers) { 1 -> Buttons.LEFT; 2 -> Buttons.RIGHT; else -> Buttons.MIDDLE }
                )
            }
            armed = false; dragging = false
        }
        last = fingers.associateBy { it.id }
        return out
    }

    fun tick(time: Long): List<Gesture> {
        if (armed || last.size != 1 || maxFingers != 1) return emptyList()
        if (time - startTime < longPressMs || travel > slop) return emptyList()
        armed = true
        travel = 0f
        return listOf(Gesture.LongPress)
    }

    /** Call when the touchpad loses its touches without a normal lift. */
    fun cancel(): List<Gesture> {
        val out = if (dragging) listOf(Gesture.DragEnd) else emptyList()
        last = emptyMap(); armed = false; dragging = false
        return out
    }
}
