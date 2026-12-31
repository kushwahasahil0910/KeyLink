"""Tray icon, pairing window and the optional start-with-Windows entry."""
import asyncio
import sys
import threading
import tkinter
import urllib.parse

import pystray
import qrcode
from PIL import Image, ImageDraw, ImageTk

from ..server.discovery import local_addresses

RUN_KEY = r"Software\Microsoft\Windows\CurrentVersion\Run"


def pairing_link(receiver, port, code, hosts):
    return (f"keylink://pair?h={','.join(hosts)}&p={port}&fp={receiver.fingerprint}"
            f"&c={code}&n={urllib.parse.quote(receiver.name)}")


def _icon_image():
    image = Image.new("RGBA", (64, 64), (11, 13, 18, 255))
    draw = ImageDraw.Draw(image)
    draw.ellipse((8, 22, 30, 44), outline=(108, 140, 255, 255), width=6)
    draw.ellipse((34, 22, 56, 44), outline=(155, 123, 255, 255), width=6)
    draw.line((26, 33, 38, 33), fill=(245, 247, 255, 255), width=6)
    return image


def _startup_command():
    if getattr(sys, "frozen", False):
        return f'"{sys.executable}"'
    return f'"{sys.executable}" -m keylink_receiver'


def starts_with_windows():
    import winreg
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, RUN_KEY) as key:
            winreg.QueryValueEx(key, "KeyLink")
            return True
    except OSError:
        return False


def toggle_startup():
    import winreg
    enabled = starts_with_windows()
    with winreg.OpenKey(winreg.HKEY_CURRENT_USER, RUN_KEY, 0, winreg.KEY_SET_VALUE) as key:
        if enabled:
            winreg.DeleteValue(key, "KeyLink")
        else:
            winreg.SetValueEx(key, "KeyLink", 0, winreg.REG_SZ, _startup_command())


class Tray:
    def __init__(self, receiver, port, loop, stop):
        self.receiver, self.port, self.loop, self.stop = receiver, port, loop, stop
        self.status = "Waiting for a controller"
        self._window_open = threading.Lock()
        item = pystray.MenuItem
        self.icon = pystray.Icon("KeyLink", _icon_image(), "KeyLink", pystray.Menu(
            item(lambda _: self.status, None, enabled=False),
            item("Show pairing code", lambda: self.show_pairing(), default=True),
            item("Disconnect controller", lambda: self._run(receiver.disconnect())),
            item("Forget all paired phones", lambda: self._run(receiver.forget_all())),
            item("Start with Windows", lambda: toggle_startup(),
                 checked=lambda _: starts_with_windows()),
            item("Quit", lambda: self.quit()),
        ))

    def _run(self, coroutine):
        asyncio.run_coroutine_threadsafe(coroutine, self.loop)

    def set_status(self, text):
        self.status = text
        self.icon.title = f"KeyLink: {text}"[:63]
        self.icon.update_menu()

    def show_pairing(self):
        threading.Thread(target=self._pairing_window, daemon=True).start()

    def _pairing_window(self):
        if not self._window_open.acquire(blocking=False):
            return
        try:
            hosts = local_addresses()
            root = tkinter.Tk()
            root.title("Pair with KeyLink")
            root.configure(bg="#0B0D12", padx=24, pady=20)

            def label(text, size=11, color="#F5F7FF"):
                tkinter.Label(root, text=text, font=("Segoe UI", size), bg="#0B0D12", fg=color).pack(pady=4)

            if not hosts:
                label("No local network found. Connect to Wi-Fi or Ethernet.", color="#FF647C")
            else:
                code = self.receiver.pairing.open()
                image = qrcode.make(pairing_link(self.receiver, self.port, code, hosts)).get_image()
                photo = ImageTk.PhotoImage(image.resize((300, 300)), master=root)
                tkinter.Label(root, image=photo, bd=0).pack(pady=8)
                label("Scan this in KeyLink, or type the address and code:")
                label(f"{'  or  '.join(hosts)}   port {self.port}", color="#9299AA")
                label(f"{code[:4]} {code[4:]}", 24, "#6C8CFF")
                label("Single use. Expires in 5 minutes.", color="#9299AA")
                root.after(300_000, root.destroy)

                def close_when_used():
                    if self.receiver.pairing.current() is None:
                        root.destroy()
                    else:
                        root.after(500, close_when_used)

                root.after(500, close_when_used)
            root.mainloop()
        finally:
            self._window_open.release()

    def quit(self):
        self.loop.call_soon_threadsafe(self.stop.set)
        self.icon.stop()

    def run(self):
        self.icon.run(setup=self._ready)

    def _ready(self, icon):
        icon.visible = True
        self.show_pairing()
