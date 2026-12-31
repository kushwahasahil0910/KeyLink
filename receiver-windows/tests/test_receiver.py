import asyncio
import ctypes
import json
import ssl

import pytest
from websockets.asyncio.client import connect

from keylink_receiver.input import sendinput
from keylink_receiver.security import pairing as sec
from keylink_receiver.server import app, protocol


class Recorder:
    def __init__(self):
        self.messages, self.released = [], 0

    def apply(self, message):
        self.messages.append(message)

    def release_all(self):
        self.released += 1


def test_input_struct_matches_windows_size():
    assert ctypes.sizeof(sendinput.INPUT) == (40 if ctypes.sizeof(ctypes.c_void_p) == 8 else 28)


def test_every_keyboard_ui_key_has_a_scancode():
    wanted = [*range(0x04, 0x46), *range(0x49, 0x53), 0x65, *range(0xE0, 0xE8)]
    assert [k for k in wanted if k not in sendinput.SCANCODES] == []


def test_release_all_lifts_held_keys_and_buttons():
    sent = []
    injector = sendinput.Injector(sent.extend)
    for message in ({"t": "kd", "k": 0xE0}, {"t": "kd", "k": 0x06}, {"t": "bd", "b": 1}):
        injector.apply(message)
    sent.clear()
    injector.release_all()
    assert [i.u.ki.wScan for i in sent[:2]] == [0x2E, 0x1D]
    assert all(i.u.ki.dwFlags & sendinput.KEY_UP for i in sent[:2])
    assert sent[2].u.mi.dwFlags == 0x0004


def test_scroll_uses_wheel_notches():
    sent = []
    sendinput.Injector(sent.extend).apply({"t": "sc", "v": -2, "h": 0})
    assert ctypes.c_int32(sent[0].u.mi.mouseData).value == -240


@pytest.mark.parametrize("message", [
    {"t": "kd", "k": 999}, {"t": "kd", "k": True}, {"t": "kd"}, {"t": "bd", "b": 3},
    {"t": "mm", "x": 1.5, "y": 0}, {"t": "exec"}, {"t": []},
])
def test_invalid_commands_rejected(message):
    assert not protocol.is_command(message)


async def _session(receiver, port, first_message):
    context = ssl.create_default_context()
    context.check_hostname, context.verify_mode = False, ssl.CERT_NONE
    ws = await connect(f"wss://127.0.0.1:{port}", ssl=context, proxy=None)
    hello = json.loads(await ws.recv())
    await ws.send(json.dumps(first_message(hello)))
    return ws, json.loads(await ws.recv())


def test_pair_authenticate_busy_and_release(tmp_path):
    async def scenario():
        recorder = Recorder()
        receiver = app.Receiver(tmp_path, recorder, "PC")
        async with receiver.serve("127.0.0.1", 0) as server:
            port = server.sockets[0].getsockname()[1]
            code = receiver.pairing.open()

            def pair(hello):
                key = sec.pairing_key(code, hello["nonce"])
                return {"t": "pair", "nonce": "n", "name": "Phone",
                        "proof": sec.proof(key, "client", receiver.fingerprint, "n")}

            ws, reply = await _session(receiver, port, pair)
            assert reply["t"] == "paired"
            token = reply["token"]
            assert token not in (tmp_path / "devices.json").read_text()

            other, refused = await _session(receiver, port, lambda _: {"t": "auth", "token": token})
            assert refused["code"] == "busy"

            await ws.send('{"t":"kd","k":4}')
            await ws.send('{"t":"ping"}')
            assert json.loads(await ws.recv())["t"] == "pong"
            await ws.close()
            await asyncio.sleep(0.1)
            assert recorder.messages == [{"t": "kd", "k": 4}]
            assert recorder.released == 1

            again, reply = await _session(receiver, port, lambda _: {"t": "auth", "token": token})
            assert reply == {"t": "ok"}
            await receiver.forget_all()
            await asyncio.sleep(0.1)
            _, reply = await _session(receiver, port, lambda _: {"t": "auth", "token": token})
            assert reply["code"] == "auth"

    asyncio.run(scenario())


def test_unauthenticated_input_is_never_injected(tmp_path):
    async def scenario():
        recorder = Recorder()
        receiver = app.Receiver(tmp_path, recorder, "PC")
        async with receiver.serve("127.0.0.1", 0) as server:
            port = server.sockets[0].getsockname()[1]
            _, reply = await _session(receiver, port, lambda _: {"t": "kd", "k": 4})
            assert reply["code"] == "auth"
        assert recorder.messages == []

    asyncio.run(scenario())
