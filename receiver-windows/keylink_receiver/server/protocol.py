"""Message validation. Mirrors core/Protocol.kt."""
import json

MAX_MESSAGE = 512
DEFAULT_PORT = 8765
_RANGES = {
    "kd": {"k": (0, 255)}, "ku": {"k": (0, 255)},
    "mm": {"x": (-2000, 2000), "y": (-2000, 2000)},
    "bd": {"b": (1, 4)}, "bu": {"b": (1, 4)},
    "sc": {"v": (-50, 50), "h": (-50, 50)},
    "ra": {},
}


def parse(text):
    if not isinstance(text, str) or len(text) > MAX_MESSAGE:
        return None
    try:
        value = json.loads(text)
    except (ValueError, RecursionError):
        return None
    return value if isinstance(value, dict) else None


def is_command(message):
    kind = message.get("t")
    if not isinstance(kind, str) or kind not in _RANGES:
        return False
    for field, (low, high) in _RANGES[kind].items():
        value = message.get(field)
        if type(value) is not int or not low <= value <= high:
            return False
    if kind in ("kd", "ku"):
        return 0x04 <= message["k"] <= 0x65 or 0xE0 <= message["k"] <= 0xE7
    if kind in ("bd", "bu"):
        return message["b"] in (1, 2, 4)
    return True
