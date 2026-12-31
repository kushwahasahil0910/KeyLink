"""Secure WebSocket server. Nothing is injected before the peer authenticates."""
import asyncio
import hashlib
import json
import secrets
import socket
import ssl
import time

from websockets.asyncio.server import serve
from websockets.exceptions import ConnectionClosed

from ..security import pairing as sec
from . import protocol

IDLE_TIMEOUT = 10
MAX_PENDING = 8


class Receiver:
    def __init__(self, folder, injector, name=None, on_status=lambda text: None):
        self.cert, self.key, self.fingerprint = sec.load_certificate(folder)
        self.tokens = sec.TokenStore(folder / "devices.json")
        self.pairing = sec.PairingWindow()
        self.injector = injector
        self.name = (name or socket.gethostname())[:40]
        self.on_status = on_status
        self._active = None
        self._pending = 0

    def ssl_context(self):
        context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        context.minimum_version = ssl.TLSVersion.TLSv1_2
        context.load_cert_chain(self.cert, self.key)
        return context

    def serve(self, host="0.0.0.0", port=protocol.DEFAULT_PORT):
        return serve(self._handle, host, port, ssl=self.ssl_context(),
                     max_size=1024, compression=None)

    async def disconnect(self):
        if self._active:
            await self._active.close()

    async def forget_all(self):
        self.tokens.clear()
        await self.disconnect()

    async def _refuse(self, ws, code, message):
        await ws.send(json.dumps({"t": "err", "code": code, "msg": message}))
        await ws.close()

    async def _handle(self, ws):
        if self._pending >= MAX_PENDING:
            return await ws.close()
        self._pending += 1
        try:
            name = await self._authenticate(ws)
        except (ConnectionClosed, asyncio.TimeoutError):
            return
        finally:
            self._pending -= 1
        if name is None:
            return
        self.on_status(f"Connected: {name}")
        window, count = time.monotonic(), 0
        try:
            while True:
                text = await asyncio.wait_for(ws.recv(), IDLE_TIMEOUT)
                now = time.monotonic()
                if now - window >= 1:
                    window, count = now, 0
                count += 1
                message = protocol.parse(text)
                if count > 1000 or message is None:
                    break
                if message.get("t") == "ping":
                    await ws.send('{"t":"pong"}')
                elif protocol.is_command(message):
                    self.injector.apply(message)
                else:
                    break
        except (ConnectionClosed, asyncio.TimeoutError):
            pass
        finally:
            self.injector.release_all()
            self._active = None
            self.on_status("Waiting for a controller")
            await ws.close()

    async def _authenticate(self, ws):
        """Return the controller name once it holds the single active slot, else None."""
        nonce = secrets.token_hex(16)
        await ws.send(json.dumps({"t": "hello", "v": 1, "nonce": nonce,
                                  "name": self.name, "platform": "windows"}))
        message = protocol.parse(await asyncio.wait_for(ws.recv(), IDLE_TIMEOUT))
        if message is None:
            return await self._refuse(ws, "bad", "Invalid message")
        name = str(message.get("name", "Controller"))[:40]
        if message.get("t") == "auth":
            token = message.get("token")
            if not isinstance(token, str) or not self.tokens.contains(
                    hashlib.sha256(token.encode()).hexdigest()):
                return await self._refuse(ws, "auth", "This phone is not paired. Pair again.")
            if self._active:
                return await self._refuse(ws, "busy", "Another controller is connected")
            self._active = ws
            reply = {"t": "ok"}
        elif message.get("t") == "pair":
            code = self.pairing.current()
            if code is None:
                return await self._refuse(ws, "expired", "Open a new pairing code on the receiver")
            client_nonce, given = message.get("nonce"), message.get("proof")
            if not isinstance(client_nonce, str) or not isinstance(given, str):
                return await self._refuse(ws, "bad", "Invalid pairing request")
            key = sec.pairing_key(code, nonce)
            expected = sec.proof(key, "client", self.fingerprint, client_nonce)
            if not secrets.compare_digest(given.encode(), expected.encode()):
                self.pairing.failed()
                return await self._refuse(ws, "auth", "Wrong pairing code")
            if self._active:
                return await self._refuse(ws, "busy", "Another controller is connected")
            self._active = ws
            self.pairing.consume()
            token = secrets.token_hex(32)
            self.tokens.add(hashlib.sha256(token.encode()).hexdigest(), name)
            reply = {"t": "paired", "token": token,
                     "proof": sec.proof(key, "server", self.fingerprint, client_nonce)}
        else:
            return await self._refuse(ws, "auth", "Authentication required")
        try:
            await ws.send(json.dumps(reply))
        except ConnectionClosed:
            self._active = None
            raise
        return name
