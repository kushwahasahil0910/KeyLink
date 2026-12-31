import argparse
import asyncio
import sys
import threading

from keylink_receiver.input.sendinput import Injector
from keylink_receiver.security.pairing import data_dir
from keylink_receiver.server.app import Receiver
from keylink_receiver.server.discovery import advertise, local_addresses
from keylink_receiver.server.protocol import DEFAULT_PORT


async def run(receiver, port, ready, stop):
    async with receiver.serve(port=port):
        zeroconf = None
        try:
            zeroconf = await advertise(receiver.name, port)
        except Exception as error:  # discovery is optional; QR and manual IP still work
            print(f"Discovery unavailable: {error}")
        ready.set()
        try:
            await stop.wait()
        finally:
            receiver.injector.release_all()
            if zeroconf:
                await zeroconf.async_close()


def main():
    parser = argparse.ArgumentParser(description="KeyLink Windows receiver")
    parser.add_argument("--port", type=int, default=DEFAULT_PORT)
    parser.add_argument("--console", action="store_true", help="no tray icon; print the pairing code")
    args = parser.parse_args()
    if sys.platform != "win32":
        sys.exit("The KeyLink receiver injects input with the Windows SendInput API.")
    import ctypes
    ctypes.windll.user32.SetProcessDPIAware()
    receiver = Receiver(data_dir(), Injector())

    if args.console:
        code = receiver.pairing.open()
        print(f"Address: {', '.join(local_addresses())}  port {args.port}\nPairing code: {code}")
        try:
            asyncio.run(run(receiver, args.port, threading.Event(), asyncio.Event()))
        except KeyboardInterrupt:
            receiver.injector.release_all()
        return

    from keylink_receiver.tray.ui import Tray
    loop, stop, ready, failure = asyncio.new_event_loop(), asyncio.Event(), threading.Event(), []

    def serve_in_background():
        asyncio.set_event_loop(loop)
        try:
            loop.run_until_complete(run(receiver, args.port, ready, stop))
        except OSError as error:
            failure.append(error)
            ready.set()

    thread = threading.Thread(target=serve_in_background, daemon=True)
    thread.start()
    ready.wait(15)
    if failure:
        ctypes.windll.user32.MessageBoxW(
            0, f"KeyLink could not listen on port {args.port}. Is it already running?\n\n{failure[0]}", "KeyLink", 0x10)
        sys.exit(1)
    tray = Tray(receiver, args.port, loop, stop)
    receiver.on_status = tray.set_status
    tray.run()
    thread.join(5)


if __name__ == "__main__":
    main()
