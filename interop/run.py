"""Kotlin client <-> Python receiver over real TLS. Needs kotlinc and java on PATH."""
import asyncio
import pathlib
import subprocess
import sys
import tempfile

root = pathlib.Path(__file__).resolve().parent.parent
sys.path.insert(0, str(root / "receiver-windows"))
from keylink_receiver.server.app import Receiver  # noqa: E402


class Recorder:
    messages = []

    def apply(self, message):
        self.messages.append(message["t"])

    def release_all(self):
        pass


async def main():
    with tempfile.TemporaryDirectory() as folder:
        jar = pathlib.Path(folder) / "interop.jar"
        sources = [str(root / "core/src/main"), str(root / "interop/Interop.kt")]
        subprocess.run(["kotlinc", *sources, "-include-runtime", "-d", str(jar)], check=True)
        recorder = Recorder()
        receiver = Receiver(pathlib.Path(folder), recorder, "TestPC")
        async with receiver.serve("127.0.0.1", 0) as server:
            port = server.sockets[0].getsockname()[1]
            code = receiver.pairing.open()
            process = await asyncio.create_subprocess_exec(
                "java", "-cp", str(jar), "InteropKt", str(port), receiver.fingerprint, code)
            assert await asyncio.wait_for(process.wait(), 60) == 0
        assert recorder.messages == ["kd", "kd", "ku", "ku", "mm", "bd", "bu", "sc"], recorder.messages
        print("receiver got:", " ".join(recorder.messages))


asyncio.run(main())
