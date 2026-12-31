"""Certificate, pairing codes and device tokens."""
import datetime
import hashlib
import hmac
import json
import os
import secrets
import threading
import time
from pathlib import Path

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.x509.oid import NameOID

ALPHABET = "23456789ABCDEFGHJKMNPQRSTVWXYZ"


def data_dir():
    base = os.environ.get("APPDATA") or str(Path.home() / ".config")
    path = Path(base) / "KeyLink"
    path.mkdir(parents=True, exist_ok=True)
    return path


def load_certificate(folder):
    """Return (cert_path, key_path, sha256 fingerprint), creating them on first run."""
    cert_path, key_path = folder / "cert.pem", folder / "key.pem"
    if not (cert_path.exists() and key_path.exists()):
        key = ec.generate_private_key(ec.SECP256R1())
        name = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "KeyLink Receiver")])
        now = datetime.datetime.now(datetime.timezone.utc)
        cert = (x509.CertificateBuilder().subject_name(name).issuer_name(name)
                .public_key(key.public_key()).serial_number(x509.random_serial_number())
                .not_valid_before(now - datetime.timedelta(days=1))
                .not_valid_after(now + datetime.timedelta(days=3650))
                .sign(key, hashes.SHA256()))
        key_path.write_bytes(key.private_bytes(
            serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8,
            serialization.NoEncryption()))
        os.chmod(key_path, 0o600)
        cert_path.write_bytes(cert.public_bytes(serialization.Encoding.PEM))
    cert = x509.load_pem_x509_certificate(cert_path.read_bytes())
    der = cert.public_bytes(serialization.Encoding.DER)
    return cert_path, key_path, hashlib.sha256(der).hexdigest()


def normalize_code(code):
    return "".join(c for c in code.upper() if c in ALPHABET)


def pairing_key(code, server_nonce_hex):
    return hashlib.pbkdf2_hmac("sha256", normalize_code(code).encode(),
                               bytes.fromhex(server_nonce_hex), 100_000, 32)


def proof(key, role, fingerprint, client_nonce):
    return hmac.new(key, f"{role}|{fingerprint}|{client_nonce}".encode(), hashlib.sha256).hexdigest()


class PairingWindow:
    """A short-lived, single-use code. Five wrong guesses close it."""

    def __init__(self, clock=time.monotonic):
        self._clock, self._code, self._expires, self._failures = clock, None, 0.0, 0
        self._lock = threading.Lock()

    def open(self, lifetime=300):
        with self._lock:
            self._code = "".join(secrets.choice(ALPHABET) for _ in range(8))
            self._expires, self._failures = self._clock() + lifetime, 0
            return self._code

    def current(self):
        with self._lock:
            return self._code if self._code and self._clock() < self._expires else None

    def failed(self):
        with self._lock:
            self._failures += 1
            if self._failures >= 5:
                self._code = None

    def consume(self):
        with self._lock:
            self._code = None


class TokenStore:
    """Only hashes of device tokens are written to disk."""

    def __init__(self, path):
        self._path = path
        try:
            self._devices = json.loads(path.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            self._devices = {}

    def _save(self):
        temp = self._path.with_suffix(".tmp")
        temp.write_text(json.dumps(self._devices), encoding="utf-8")
        temp.replace(self._path)

    def add(self, token_hash, name):
        self._devices[token_hash] = name
        self._save()

    def contains(self, token_hash):
        return token_hash in self._devices

    def clear(self):
        self._devices = {}
        self._save()
