# KeyLink

Use an Android phone as a wireless keyboard and mouse.

| Folder | What it is |
|---|---|
| `app/` | Controller app (Kotlin, Compose), Bluetooth HID and Wi-Fi |
| `receiver-android/` | Receiver for an Android phone or TV (accessibility service) |
| `receiver-windows/` | Windows tray receiver (Python, SendInput) |
| `core/` | Protocol, pairing, HID reports, key and gesture logic, with tests |
| `interop/` | Kotlin client against the Python receiver over TLS |

**Status:** see [docs/TESTING.md](docs/TESTING.md). Nothing has been run on a real device yet.

## Download
Free to download and use. Get the files from the [Releases page](https://github.com/kushwahasahil0910/KeyLink/releases):

| File | Install on |
|---|---|
| `KeyLink-Controller.apk` | the phone you type from |
| `KeyLink-Receiver-Android.apk` | an Android phone or TV you control over Wi-Fi |
| `KeyLinkReceiverSetup.exe` or `KeyLinkReceiver.exe` | a Windows PC you control over Wi-Fi |

## Build it yourself
- **Android:** open the folder in Android Studio, or run `./gradlew assembleDebug`
  (JDK 17 and Android SDK 35). APKs appear in `app/build/outputs/apk/debug/` and
  `receiver-android/build/outputs/apk/debug/`.
- **Windows:** Python 3.11+, then `powershell -File build.ps1` in `receiver-windows/`.
  The result is `dist\KeyLinkReceiver.exe`. For an installer, run Inno Setup on `installer.iss`.
  To run from source: `pip install -r requirements.txt` then `python -m keylink_receiver`.

These are debug-signed APKs. A build from another machine or CI run has a different key, so
uninstall the old one first. For distribution, add your own release signing key.

## Install
- **Phone:** open `KeyLink-Controller.apk` and allow installs from that source.
- **Android target:** install `KeyLink-Receiver-Android.apk`, open it, enable it under Accessibility,
  tap **Start receiving**. Android 13+ may block accessibility for sideloaded apps until you choose
  App info > menu > **Allow restricted settings**.
- **Windows:** run the installer or the `.exe`. Allow it through the firewall on **private** networks.
  The builds are unsigned, so SmartScreen will warn.

## Pair
**Wi-Fi** (both devices on the same network)
1. On the receiver choose **Show pairing code** (Windows tray) or **Pair a controller** (Android).
2. On the phone: Connect Device > Wi-Fi > **Scan pairing QR code**, or type the IP, port 8765 and code.
3. Later connections are automatic from **Recent devices**.

**Bluetooth** (no receiver app needed on the target)
1. If the target and phone are already paired, remove the pairing on both.
2. On the phone: Connect Device > Bluetooth > allow permissions > **Make discoverable**.
3. On the PC or TV, add a Bluetooth device and choose the phone.

Keep KeyLink in the foreground: Android removes the HID keyboard when the app leaves the screen
and KeyLink restores it when you return. Some phone makers disable the HID Device profile; the
app then says so, and Wi-Fi still works.

## Security
- Wi-Fi traffic uses TLS. The phone pins the receiver's certificate.
- Pairing codes are single-use, last 5 minutes, and close after 5 wrong tries. The code is proven
  with an HMAC bound to the certificate, so it is never sent and cannot be relayed by an interceptor.
- Each phone gets a random 256-bit token. Receivers store only its hash. The phone keeps the token
  in app-private storage with backups disabled.
- One controller at a time. Silent sessions are dropped after 10 s and held keys are released.
- No analytics, accounts or internet services. Do not forward port 8765 on your router.

## Platform limits
**Android receiver.** Android does not let an ordinary app inject keys system-wide.
- Android 13+: typing and editor shortcuts go to the focused text field.
- Android 9-12: the field's text is rewritten; Ctrl+C/V/X/A work, Ctrl+Z does not.
- Esc = Back, Win = Home, Alt+Tab = Recents. Function keys do nothing outside editors that use them.
- A drag is performed when you release. Middle click is unsupported.
- TV launchers, lock screens and some apps ignore simulated input. For Android TV use Bluetooth.

**Windows receiver.** Windows blocks input into apps running as administrator and the UAC and
lock screens. Ctrl+Alt+Del cannot be sent.

**Fn** is handled on the phone: number keys become F1-F12, arrows become Home/PgUp/PgDn/End and
Backspace becomes Delete. "Customizable layout" covers showing or hiding the function and navigation
rows, key height and which shortcut buttons appear; keys cannot be remapped or moved.

If a receiver's IP address changes, pair again.
