"""Turns protocol commands into Windows SendInput calls."""
import ctypes
from ctypes import c_int32, c_size_t, c_uint16, c_uint32

# USB HID usage -> (set 1 scan code, is extended)
_PLAIN = {
    **dict(zip(range(0x04, 0x1E), [
        0x1E, 0x30, 0x2E, 0x20, 0x12, 0x21, 0x22, 0x23, 0x17, 0x24, 0x25, 0x26, 0x32,
        0x31, 0x18, 0x19, 0x10, 0x13, 0x1F, 0x14, 0x16, 0x2F, 0x11, 0x2D, 0x15, 0x2C])),
    **dict(zip(range(0x1E, 0x28), range(0x02, 0x0C))),
    0x28: 0x1C, 0x29: 0x01, 0x2A: 0x0E, 0x2B: 0x0F, 0x2C: 0x39, 0x2D: 0x0C, 0x2E: 0x0D,
    0x2F: 0x1A, 0x30: 0x1B, 0x31: 0x2B, 0x32: 0x2B, 0x33: 0x27, 0x34: 0x28, 0x35: 0x29,
    0x36: 0x33, 0x37: 0x34, 0x38: 0x35, 0x39: 0x3A,
    **dict(zip(range(0x3A, 0x44), range(0x3B, 0x45))),
    0x44: 0x57, 0x45: 0x58, 0x47: 0x46, 0x53: 0x45, 0x55: 0x37, 0x56: 0x4A, 0x57: 0x4E,
    **dict(zip(range(0x59, 0x64), [0x4F, 0x50, 0x51, 0x4B, 0x4C, 0x4D, 0x47, 0x48, 0x49, 0x52, 0x53])),
    0x64: 0x56, 0xE0: 0x1D, 0xE1: 0x2A, 0xE2: 0x38, 0xE5: 0x36,
}
_EXTENDED = {
    0x46: 0x37, 0x49: 0x52, 0x4A: 0x47, 0x4B: 0x49, 0x4C: 0x53, 0x4D: 0x4F, 0x4E: 0x51,
    0x4F: 0x4D, 0x50: 0x4B, 0x51: 0x50, 0x52: 0x48, 0x54: 0x35, 0x58: 0x1C, 0x65: 0x5D,
    0xE3: 0x5B, 0xE4: 0x1D, 0xE6: 0x38, 0xE7: 0x5C,
}
SCANCODES = {**{k: (v, False) for k, v in _PLAIN.items()}, **{k: (v, True) for k, v in _EXTENDED.items()}}

KEY_EXTENDED, KEY_UP, KEY_SCANCODE = 0x1, 0x2, 0x8
MOVE, WHEEL, HWHEEL = 0x0001, 0x0800, 0x1000
BUTTON_FLAGS = {1: (0x0002, 0x0004), 2: (0x0008, 0x0010), 4: (0x0020, 0x0040)}


class MOUSEINPUT(ctypes.Structure):
    _fields_ = [("dx", c_int32), ("dy", c_int32), ("mouseData", c_uint32),
                ("dwFlags", c_uint32), ("time", c_uint32), ("dwExtraInfo", c_size_t)]


class KEYBDINPUT(ctypes.Structure):
    _fields_ = [("wVk", c_uint16), ("wScan", c_uint16), ("dwFlags", c_uint32),
                ("time", c_uint32), ("dwExtraInfo", c_size_t)]


class _UNION(ctypes.Union):
    _fields_ = [("mi", MOUSEINPUT), ("ki", KEYBDINPUT)]


class INPUT(ctypes.Structure):
    _fields_ = [("type", c_uint32), ("u", _UNION)]


def key_input(usage, up):
    scan, extended = SCANCODES[usage]
    flags = KEY_SCANCODE | (KEY_EXTENDED if extended else 0) | (KEY_UP if up else 0)
    return INPUT(1, _UNION(ki=KEYBDINPUT(0, scan, flags, 0, 0)))


def mouse_input(flags, dx=0, dy=0, data=0):
    return INPUT(0, _UNION(mi=MOUSEINPUT(dx, dy, data & 0xFFFFFFFF, flags, 0, 0)))


def _send_windows(items):
    array = (INPUT * len(items))(*items)
    ctypes.windll.user32.SendInput(len(items), array, ctypes.sizeof(INPUT))


class Injector:
    """Remembers what is held so that a lost connection can never leave a key stuck."""

    def __init__(self, send=_send_windows):
        self._send = send
        self._keys = []
        self._buttons = set()

    def apply(self, message):
        kind = message["t"]
        if kind in ("kd", "ku"):
            usage, up = message["k"], kind == "ku"
            if usage not in SCANCODES:
                return
            if up and usage in self._keys:
                self._keys.remove(usage)
            elif not up and usage not in self._keys:
                self._keys.append(usage)
            self._send([key_input(usage, up)])
        elif kind == "mm":
            self._send([mouse_input(MOVE, message["x"], message["y"])])
        elif kind in ("bd", "bu"):
            button, up = message["b"], kind == "bu"
            (self._buttons.discard if up else self._buttons.add)(button)
            self._send([mouse_input(BUTTON_FLAGS[button][up])])
        elif kind == "sc":
            items = []
            if message["v"]:
                items.append(mouse_input(WHEEL, data=message["v"] * 120))
            if message["h"]:
                items.append(mouse_input(HWHEEL, data=message["h"] * 120))
            if items:
                self._send(items)
        elif kind == "ra":
            self.release_all()

    def release_all(self):
        items = [key_input(k, True) for k in reversed(self._keys)]
        items += [mouse_input(BUTTON_FLAGS[b][1]) for b in self._buttons]
        self._keys.clear()
        self._buttons.clear()
        if items:
            self._send(items)
