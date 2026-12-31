# Testing report (31 December 2026)

## Run and passing
| What | How | Result |
|---|---|---|
| Keyboard state, HID reports and descriptor structure, gestures, protocol validation, pairing | `core` tests | 19 passed |
| Windows receiver: authentication, busy, revocation, release on disconnect, validation, SendInput structures | `pytest` on Linux with a recording injector | 13 passed |
| Kotlin client code against the Python receiver over real TLS: pair, send input, reconnect by token | `python interop/run.py` | passed |

## Not done
- **The two Android apps have not been compiled.** Android's build repositories were not reachable
  where this was written. Expect to fix some compile errors on the first build.
- The Windows `.exe` and installer have not been built, and SendInput has not run on Windows.
- The GitHub workflow has never run.
- No Bluetooth or Wi-Fi input has been tried on a physical device.

## Device checklist
Mark each on: Android phone target, Android TV, Windows 10, Windows 11.

| Test | Expected | Result |
|---|---|---|
| Bluetooth pair and connect | Status shows Connected only after the host connects | |
| Wi-Fi pair by QR, then by typed code | Connected; reconnects from Recent devices | |
| Wrong code, expired code | Clear refusal | |
| Type letters, numbers, symbols | Exact text (US layout on the target) | |
| Ctrl+C/V/X/Z/A, Alt+Tab, Ctrl+Shift+Esc | Work, or a "not supported" notice on Android | |
| Hold Backspace and an arrow | Repeats, stops on release | |
| Move, left/right/double click, drag, two-finger scroll | Smooth; scroll direction matches setting | |
| Turn Wi-Fi off while holding a key | Key released within 10 s; phone retries | |
| Background the app, return (Bluetooth) | Reconnects | |
| Deny Bluetooth and camera permissions | Message, no crash | |
| Second phone connects | "Another controller is connected" | |
| UI frame rate and input delay | No visible stutter or lag | |
