package com.keylink.core

private var passed = 0
private fun test(name: String, body: () -> Unit) {
    try { body(); passed++; println("PASS $name") }
    catch (t: Throwable) { println("FAIL $name: $t"); throw t }
}
private fun <T> eq(expected: T, actual: T) = check(expected == actual) { "expected $expected, got $actual" }

private class Recorder : InputSink {
    val events = mutableListOf<InputEvent>()
    override fun send(event: InputEvent) { events += event }
    fun text() = events.joinToString(" ") {
        when (it) {
            is InputEvent.KeyDown -> "+%02x".format(it.key)
            is InputEvent.KeyUp -> "-%02x".format(it.key)
            else -> it.toString()
        }
    }
}

private class Memory : TokenStore {
    val hashes = mutableSetOf<String>()
    override fun add(tokenHash: String, deviceName: String) { hashes += tokenHash }
    override fun contains(tokenHash: String) = tokenHash in hashes
}

private class Rig(val tokens: Memory = Memory(), val pairing: PairingWindow = PairingWindow(), val slot: ControllerSlot = ControllerSlot()) {
    val sink = Recorder()
    val out = mutableListOf<String>()
    var closed = false
    val session = ServerSession("ab".repeat(32), "PC", "test", pairing, tokens, slot, sink, { out += it }, { closed = true })
    fun connect(c: Credential, fp: String = "ab".repeat(32)): ClientHandshake.Step {
        val client = ClientHandshake(c, fp, "Phone")
        session.start()
        val send = client.receive(out.last()) as ClientHandshake.Step.Send
        session.receive(send.text)
        return client.receive(out.last())
    }
}

fun main() {
    test("latched CTRL applies to one key only") {
        val r = Recorder(); val k = KeyboardController(r)
        k.modifierDown(Keys.CTRL); k.modifierUp(Keys.CTRL)
        eq("", r.text())
        k.keyDown(Keys.C); k.keyUp(Keys.C); k.keyDown(Keys.V); k.keyUp(Keys.V)
        eq("+e0 +06 -06 -e0 +19 -19", r.text())
    }
    test("held SHIFT covers several keys and does not latch") {
        val r = Recorder(); val k = KeyboardController(r)
        k.modifierDown(Keys.SHIFT)
        k.keyDown(Keys.A); k.keyUp(Keys.A); k.keyDown(Keys.C); k.keyUp(Keys.C)
        k.modifierUp(Keys.SHIFT)
        eq("+e1 +04 -04 +06 -06 -e1", r.text())
        eq(Latch.OFF, k.latch(Keys.SHIFT))
    }
    test("locked ALT stays down until tapped again") {
        val r = Recorder(); val k = KeyboardController(r)
        repeat(2) { k.modifierDown(Keys.ALT); k.modifierUp(Keys.ALT) }
        k.keyDown(Keys.TAB); k.keyUp(Keys.TAB); k.keyDown(Keys.TAB); k.keyUp(Keys.TAB)
        k.modifierDown(Keys.ALT); k.modifierUp(Keys.ALT)
        eq("+e2 +2b -2b +2b -2b -e2", r.text())
    }
    test("WIN tapped twice sends WIN alone") {
        val r = Recorder(); val k = KeyboardController(r)
        repeat(2) { k.modifierDown(Keys.WIN); k.modifierUp(Keys.WIN) }
        eq("+e3 -e3", r.text())
    }
    test("shortcut releases in reverse order") {
        val r = Recorder(); KeyboardController(r).combo(listOf(Keys.CTRL, Keys.SHIFT, Keys.ESC))
        eq("ReleaseAll +e0 +e1 +29 -29 -e1 -e0", r.text())
    }
    test("HID keyboard report and release") {
        val s = HidState()
        s.reports(InputEvent.KeyDown(Keys.CTRL))
        eq(listOf<Byte>(1, 0, 6, 0, 0, 0, 0, 0), s.reports(InputEvent.KeyDown(Keys.C)).single().data.toList())
        check(s.reports(InputEvent.ReleaseAll).all { rep -> rep.data.all { it == 0.toByte() } })
    }
    test("HID six key limit") {
        val s = HidState()
        repeat(8) { s.reports(InputEvent.KeyDown(Keys.A + it)) }
        eq(6, s.keyboardReport().data.drop(2).count { it != 0.toByte() })
    }
    test("HID large movement is split without loss") {
        val reports = HidState().reports(InputEvent.MouseMove(300, -200))
        eq(300, reports.sumOf { it.data[1].toInt() })
        eq(-200, reports.sumOf { it.data[2].toInt() })
    }
    test("HID descriptor collections balance") {
        var depth = 0; var i = 0; val d = HidDescriptor.bytes
        while (i < d.size) {
            val p = d[i].toInt() and 0xFF
            if (p and 0xFC == 0xA0) depth++
            if (p == 0xC0) depth--
            i += 1 + listOf(0, 1, 2, 4)[p and 3]
        }
        eq(d.size, i); eq(0, depth)
    }
    test("fractional movement accumulates") {
        val a = Accumulator(); var total = 0
        repeat(10) { a.add(0.3f, 0f); total += a.drain()?.first ?: 0 }
        check(total in 2..3)
    }
    test("tap, two finger tap, scroll, long press, drag") {
        val g = GestureEngine()
        fun f(id: Long, x: Float, y: Float) = Finger(id, x, y)
        g.frame(0, listOf(f(1, 0f, 0f)))
        eq(listOf(Gesture.Click(Buttons.LEFT)), g.frame(80, emptyList()))
        g.frame(100, listOf(f(1, 0f, 0f), f(2, 50f, 0f)))
        eq(listOf(Gesture.Click(Buttons.RIGHT)), g.frame(160, emptyList()))
        g.frame(200, listOf(f(1, 0f, 0f), f(2, 50f, 0f)))
        eq(listOf(Gesture.Scroll(0f, 20f)), g.frame(220, listOf(f(1, 0f, 20f), f(2, 50f, 20f))))
        eq(emptyList(), g.frame(240, emptyList()))
        g.frame(1000, listOf(f(1, 0f, 0f)))
        eq(listOf(Gesture.LongPress), g.tick(1500))
        eq(listOf(Gesture.Click(Buttons.RIGHT)), g.frame(1600, emptyList()))
        g.frame(2000, listOf(f(1, 0f, 0f))); g.tick(2500)
        eq(listOf(Gesture.DragStart, Gesture.Move(30f, 0f)), g.frame(2520, listOf(f(1, 30f, 0f))))
        eq(listOf(Gesture.DragEnd), g.frame(2600, emptyList()))
    }
    test("every event survives the wire format") {
        listOf(
            InputEvent.KeyDown(4), InputEvent.KeyUp(0xE3), InputEvent.MouseMove(-5, 9),
            InputEvent.ButtonDown(2), InputEvent.ButtonUp(4), InputEvent.Scroll(-1, 2), InputEvent.ReleaseAll,
        ).forEach { eq(it, Protocol.decode(Json.read(Protocol.encode(it))!!)) }
    }
    test("out of range and malformed commands are rejected") {
        listOf("""{"t":"kd","k":999}""", """{"t":"mm","x":99999,"y":0}""", """{"t":"bd","b":3}""", """{"t":"run"}""")
            .forEach { eq(null, Protocol.decode(Json.read(it)!!)) }
        listOf("", "{", """{"a":{}}""", """{"a":1}x""", "[1]", """{"a":-}""").forEach { eq(null, Json.read(it)) }
    }
    test("pair with code, then reconnect with token") {
        val pairing = PairingWindow(); val tokens = Memory()
        val first = Rig(tokens, pairing)
        val ready = first.connect(Credential.Code(pairing.open())) as ClientHandshake.Step.Ready
        val token = ready.newToken!!
        eq(null, pairing.current())
        val second = Rig(tokens, pairing)
        check(second.connect(Credential.Token(token)) is ClientHandshake.Step.Ready)
        second.session.receive("""{"t":"kd","k":4}""")
        second.session.closed()
        eq("+04 ReleaseAll", second.sink.text())
    }
    test("wrong code, intercepted certificate and unknown token are refused") {
        val pairing = PairingWindow(); pairing.open()
        check(Rig(pairing = pairing).connect(Credential.Code("22222222")) is ClientHandshake.Step.Fail)
        val code = pairing.open()
        check(Rig(pairing = pairing).connect(Credential.Code(code), "cd".repeat(32)) is ClientHandshake.Step.Fail)
        check(Rig().connect(Credential.Token("nope")) is ClientHandshake.Step.Fail)
    }
    test("five wrong codes close the pairing window") {
        val pairing = PairingWindow(); pairing.open()
        repeat(5) { Rig(pairing = pairing).connect(Credential.Code("22222222")) }
        eq(null, pairing.current())
    }
    test("input before authentication is dropped and closes") {
        val r = Rig(); r.session.start(); r.session.receive("""{"t":"kd","k":4}""")
        check(r.closed); eq("", r.sink.text())
    }
    test("second controller is told busy") {
        val pairing = PairingWindow(); val tokens = Memory(); val slot = ControllerSlot()
        Rig(tokens, pairing, slot).connect(Credential.Code(pairing.open()))
        val fail = Rig(tokens, pairing, slot).connect(Credential.Code(pairing.open())) as ClientHandshake.Step.Fail
        eq("busy", fail.code)
    }
    test("pairing link parsing only accepts local addresses") {
        val link = PairingLink(listOf("192.168.1.5"), 8765, "ab".repeat(32), "ABCD2345", "My PC")
        eq(link, PairingLink.parse(link.encode()))
        eq(null, PairingLink.parse(link.encode().replace("192.168.1.5", "8.8.8.8")))
    }
    println("$passed tests passed")
}
