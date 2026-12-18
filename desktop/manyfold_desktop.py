#!/usr/bin/env python3
"""Manyfold Desktop Bridge.

A small, zero-Python-dependency companion that lets a paired Manyfold Android
app run shell commands on this computer after the user approves each command on
the phone.

Security model:
  * HTTPS only, using a self-signed certificate generated on first run.
  * The certificate's SHA-256 fingerprint and a single-use pairing token are
    delivered in a QR code; the phone pins the fingerprint and validates the
    token over that channel.
  * Device tokens are random 256-bit values; only their SHA-256 hashes are kept
    on the desktop.
  * Pairing tokens expire (default 10 minutes) and are consumed by one pairing.
  * Commands run as the invoking user (never run this as root). Every command
    must be approved in the app; the app also lets the user turn the tool off.

This tool is intentionally not a general remote shell daemon: it binds to the
configured interface, requires a paired device token, and caps request sizes,
timeouts and output. Run it only on a trusted LAN or Tailscale network.
"""

from __future__ import annotations

import argparse
import base64
import hashlib
import hmac
import json
import os
import secrets
import shutil
import signal
import socket
import ssl
import subprocess
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any

VERSION = "0.1.0"
DEFAULT_PORT = 8765
DEFAULT_PAIRING_TTL = 600
MAX_BODY_BYTES = 8192
MAX_COMMAND_CHARS = 4000
MAX_TIMEOUT_SECONDS = 300
DEFAULT_TIMEOUT_SECONDS = 60
DEFAULT_MAX_OUTPUT_CHARS = 16000


def clip_text(text: str, limit: int) -> str:
    """Keep the head and tail of long output so errors at the end are not lost."""
    if limit <= 0 or len(text) <= limit:
        return text
    marker = "\n…[output truncated]…\n"
    keep = max(0, limit - len(marker))
    if keep == 0:
        return text[:limit]
    head = (keep * 2) // 3
    tail = keep - head
    return text[:head] + marker + (text[-tail:] if tail else "")


def b64url_encode(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode("ascii")


def b64url_decode(text: str) -> bytes:
    padding = "=" * ((4 - len(text) % 4) % 4)
    return base64.urlsafe_b64decode(text + padding)


def build_pairing_payload(name: str, urls: list[str], pairing_token: str, fingerprint: str) -> str:
    payload = {"v": 1, "name": name, "urls": urls, "pt": pairing_token, "fp": fingerprint}
    return json.dumps(payload, separators=(",", ":"))


def build_pairing_uri(payload_json: str) -> str:
    return "manyfold://pair?d=" + b64url_encode(payload_json.encode("utf-8"))


def device_token_hash(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def cert_fingerprint(cert_pem_path: Path) -> str:
    pem = cert_pem_path.read_text(encoding="ascii")
    der = ssl.PEM_cert_to_DER_cert(pem)
    return hashlib.sha256(der).hexdigest()


def detect_advertise_urls(port: int) -> list[str]:
    """Return LAN URL first, then Tailscale; fall back to loopback."""
    candidates: list[tuple[int, str]] = []
    if shutil.which("ip"):
        try:
            out = subprocess.run(
                ["ip", "-4", "-o", "addr", "show", "scope", "global"],
                capture_output=True, text=True, timeout=5, check=False,
            ).stdout
        except Exception:
            out = ""
        for line in out.splitlines():
            parts = line.split()
            if len(parts) < 4:
                continue
            iface = parts[1].rstrip(":")
            addr = parts[3].split("/")[0]
            if not addr:
                continue
            try:
                packed = socket.inet_aton(addr)
            except OSError:
                continue
            first = packed[0]
            if first == 100:  # CGNAT / Tailscale range: use after LAN addresses
                candidates.append((1, f"https://{addr}:{port}"))
            elif not addr.startswith("127."):
                candidates.append((0, f"https://{addr}:{port}"))
    urls: list[str] = []
    for _, url in sorted(candidates, key=lambda item: item[0]):
        if url not in urls:
            urls.append(url)
    if not urls:
        urls.append(f"https://127.0.0.1:{port}")
    return urls


class Config:
    def __init__(self, args: argparse.Namespace) -> None:
        self.config_dir = Path(args.config_dir).expanduser().resolve()
        self.config_dir.mkdir(parents=True, exist_ok=True)
        os.chmod(self.config_dir, 0o700)
        self.cert_path = self.config_dir / "tls_cert.pem"
        self.key_path = self.config_dir / "tls_key.pem"
        self.devices_path = self.config_dir / "devices.json"
        self.qr_svg_path = self.config_dir / "pairing.svg"
        self.port = args.port
        self.bind = args.bind
        self.name = args.name or socket.gethostname() or "Desktop"
        self.workdir = str(Path(args.workdir).expanduser().resolve())
        self.pairing_ttl = max(60, min(args.pairing_ttl, 3600))
        self.max_output_chars = max(1000, min(args.max_output_chars, 64000))
        self.advertise_urls = [u.rstrip("/") for u in (args.advertise_url or [])]
        if not self.advertise_urls:
            self.advertise_urls = detect_advertise_urls(self.port)


class DesktopState:
    def __init__(self, cfg: Config) -> None:
        self.cfg = cfg
        self.lock = threading.Lock()
        self.pairing_token = secrets.token_urlsafe(32)
        self.pairing_created = time.time()
        self.pairing_used = False
        self.devices = self._load_devices()

    def _load_devices(self) -> list[dict[str, Any]]:
        if not self.cfg.devices_path.exists():
            return []
        try:
            data = json.loads(self.cfg.devices_path.read_text(encoding="utf-8"))
            devices = data.get("devices", [])
            return [d for d in devices if isinstance(d, dict) and d.get("token_sha256")]
        except Exception:
            return []

    def save_devices(self) -> None:
        payload = {"devices": self.devices}
        tmp = self.cfg.devices_path.with_suffix(".json.tmp")
        tmp.write_text(json.dumps(payload, indent=2), encoding="utf-8")
        os.chmod(tmp, 0o600)
        os.replace(tmp, self.cfg.devices_path)

    def pairing_active(self) -> bool:
        return (
            not self.pairing_used
            and (time.time() - self.pairing_created) <= self.cfg.pairing_ttl
        )

    def pairing_seconds_left(self) -> int:
        return max(0, int(self.cfg.pairing_ttl - (time.time() - self.pairing_created)))

    def authenticate(self, header: str | None) -> dict[str, Any] | None:
        if not header or not header.startswith("Bearer "):
            return None
        token = header[7:].strip()
        if len(token) < 20:
            return None
        digest = device_token_hash(token)
        for device in self.devices:
            if hmac.compare_digest(str(device.get("token_sha256", "")), digest):
                return device
        return None


def ensure_certificate(cfg: Config) -> None:
    if cfg.cert_path.exists() and cfg.key_path.exists():
        return
    if not shutil.which("openssl"):
        raise SystemExit("openssl is required to create the desktop bridge certificate.")
    print("Generating a self-signed TLS certificate for the desktop bridge…", flush=True)
    proc = subprocess.run(
        [
            "openssl", "req", "-x509", "-newkey", "rsa:2048", "-sha256", "-nodes",
            "-days", "3650", "-subj", "/CN=manyfold-desktop",
            "-keyout", str(cfg.key_path), "-out", str(cfg.cert_path),
        ],
        capture_output=True, text=True, check=False,
    )
    if proc.returncode != 0:
        raise SystemExit(f"openssl failed: {proc.stderr.strip()[:300]}")
    os.chmod(cfg.key_path, 0o600)
    os.chmod(cfg.cert_path, 0o600)


def show_pairing_qr(cfg: Config, uri: str) -> None:
    qrencode = shutil.which("qrencode")
    if qrencode:
        proc = subprocess.run(
            [qrencode, "-t", "ANSIUTF8", "-l", "M", "-m", "2"],
            input=uri.encode("utf-8"), stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False,
        )
        if proc.returncode == 0 and proc.stdout:
            sys.stdout.buffer.write(proc.stdout)
            sys.stdout.buffer.flush()
        svg = subprocess.run(
            [qrencode, "-t", "SVG", "-l", "M", "-m", "4", "-o", str(cfg.qr_svg_path)],
            input=uri.encode("utf-8"), capture_output=True, check=False,
        )
        if svg.returncode == 0:
            os.chmod(cfg.qr_svg_path, 0o600)
    else:
        print("(qrencode not found — install it to display the QR here; the pairing link above still works.)")


def run_command(cfg: Config, command: str, timeout: int) -> dict[str, Any]:
    started = time.monotonic()
    timed_out = False
    try:
        proc = subprocess.Popen(
            ["/bin/bash", "-lc", command],
            cwd=cfg.workdir,
            stdin=subprocess.DEVNULL,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            start_new_session=True,
        )
    except Exception as exc:  # noqa: BLE001 - return a safe JSON error to the client
        return {
            "exit_code": 127,
            "stdout": "",
            "stderr": f"Could not start /bin/bash: {exc}",
            "timed_out": False,
            "duration_ms": int((time.monotonic() - started) * 1000),
        }

    try:
        out_b, err_b = proc.communicate(timeout=timeout)
    except subprocess.TimeoutExpired:
        timed_out = True
        try:
            os.killpg(proc.pid, signal.SIGKILL)
        except (ProcessLookupError, PermissionError):
            try:
                proc.kill()
            except Exception:
                pass
        out_b, err_b = proc.communicate()

    exit_code = 124 if timed_out else (proc.returncode if proc.returncode is not None else 1)
    stdout = clip_text(out_b.decode("utf-8", "replace"), cfg.max_output_chars)
    stderr = clip_text(err_b.decode("utf-8", "replace"), cfg.max_output_chars)
    return {
        "exit_code": int(exit_code),
        "stdout": stdout,
        "stderr": stderr,
        "timed_out": timed_out,
        "duration_ms": int((time.monotonic() - started) * 1000),
    }


class BridgeServer(ThreadingHTTPServer):
    daemon_threads = True
    allow_reuse_address = True

    def __init__(self, server_address: tuple[str, int], state: DesktopState) -> None:
        super().__init__(server_address, BridgeHandler)
        self.state = state


class BridgeHandler(BaseHTTPRequestHandler):
    server: BridgeServer

    def log_message(self, fmt: str, *args: Any) -> None:  # noqa: A003 - stdlib API
        # Deliberately quiet: never log headers, pairing tokens or command output.
        return

    @property
    def state(self) -> DesktopState:
        return self.server.state

    def _send(self, status: int, payload: dict[str, Any]) -> None:
        body = json.dumps(payload, separators=(",", ":")).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.end_headers()
        self.wfile.write(body)

    def _read_json(self) -> dict[str, Any] | None:
        try:
            length = int(self.headers.get("Content-Length", "0"))
        except ValueError:
            return None
        if length <= 0 or length > MAX_BODY_BYTES:
            return None
        raw = self.rfile.read(length)
        try:
            obj = json.loads(raw.decode("utf-8"))
            return obj if isinstance(obj, dict) else None
        except Exception:
            return None

    def do_GET(self) -> None:  # noqa: N802 - stdlib API
        if self.path.split("?")[0] == "/v1/health":
            self._send(200, {"ok": True, "name": self.state.cfg.name, "version": VERSION})
        else:
            self._send(404, {"error": "Not found."})

    def do_POST(self) -> None:  # noqa: N802 - stdlib API
        path = self.path.split("?")[0]
        if path == "/v1/pair":
            self._handle_pair()
        elif path == "/v1/exec":
            self._handle_exec()
        else:
            self._send(404, {"error": "Not found."})

    def _handle_pair(self) -> None:
        body = self._read_json()
        if body is None:
            self._send(400, {"error": "Invalid pairing request."})
            return
        supplied = str(body.get("pairing_token", ""))
        device_name = str(body.get("device_name", "")).strip()[:64] or "Android device"

        with self.state.lock:
            active = self.state.pairing_active()
            expected = self.state.pairing_token
            if not active or not hmac.compare_digest(supplied, expected):
                self._send(401, {"error": "Pairing code expired or already used. Generate a new QR on the desktop."})
                return
            token = secrets.token_urlsafe(32)
            device_id = secrets.token_hex(8)
            self.state.devices.append({
                "id": device_id,
                "name": device_name,
                "token_sha256": device_token_hash(token),
                "created_at": int(time.time()),
            })
            self.state.save_devices()
            self.state.pairing_used = True
            desktop_name = self.state.cfg.name
            try:
                self.state.cfg.qr_svg_path.unlink(missing_ok=True)
            except Exception:
                pass

        print(
            f"Paired with {device_name} ({device_id}). "
            f"{len(self.state.devices)} device(s) paired. Pairing QR is now consumed.",
            flush=True,
        )
        self._send(200, {"device_id": device_id, "token": token, "desktop_name": desktop_name})

    def _handle_exec(self) -> None:
        device = self.state.authenticate(self.headers.get("Authorization"))
        if device is None:
            self._send(401, {"error": "Unknown or revoked device token. Pair again."})
            return
        body = self._read_json()
        if body is None:
            self._send(400, {"error": "Invalid request."})
            return
        command = body.get("command")
        if not isinstance(command, str) or not command.strip():
            self._send(400, {"error": "Command is required."})
            return
        command = command.strip()
        if len(command) > MAX_COMMAND_CHARS:
            self._send(400, {"error": f"Command is longer than {MAX_COMMAND_CHARS} characters."})
            return
        try:
            timeout = int(body.get("timeout", DEFAULT_TIMEOUT_SECONDS))
        except (TypeError, ValueError):
            timeout = DEFAULT_TIMEOUT_SECONDS
        timeout = max(1, min(timeout, MAX_TIMEOUT_SECONDS))

        result = run_command(self.state.cfg, command, timeout)
        print(
            f"exec device={device.get('id')} exit={result['exit_code']} "
            f"duration_ms={result['duration_ms']} timed_out={result['timed_out']}",
            flush=True,
        )
        self._send(200, result)


def parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Manyfold Desktop Bridge")
    sub = parser.add_subparsers(dest="command", required=True)
    serve = sub.add_parser("serve", help="start the HTTPS bridge and show a pairing QR")
    serve.add_argument("--port", type=int, default=DEFAULT_PORT, help=f"TCP port (default {DEFAULT_PORT})")
    serve.add_argument("--bind", default="0.0.0.0", help="bind address (default 0.0.0.0; use 127.0.0.1 for adb reverse tests)")
    serve.add_argument("--advertise-url", action="append", default=[], help="URL to put in the QR; repeatable. Default: auto-detect LAN + Tailscale")
    serve.add_argument("--name", default=None, help="desktop display name (default: hostname)")
    serve.add_argument("--workdir", default=os.path.expanduser("~"), help="working directory for commands (default: home)")
    serve.add_argument("--config-dir", default=os.environ.get("XDG_CONFIG_HOME", os.path.expanduser("~/.config")) + "/manyfold-desktop")
    serve.add_argument("--pairing-ttl", type=int, default=DEFAULT_PAIRING_TTL, help="pairing QR lifetime in seconds (60-3600)")
    serve.add_argument("--max-output-chars", type=int, default=DEFAULT_MAX_OUTPUT_CHARS, help="stdout/stderr clip length per stream")
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)
    if args.command != "serve":
        return 2
    cfg = Config(args)
    ensure_certificate(cfg)
    fp = cert_fingerprint(cfg.cert_path)
    state = DesktopState(cfg)
    payload_json = build_pairing_payload(cfg.name, cfg.advertise_urls, state.pairing_token, fp)
    pairing_uri = build_pairing_uri(payload_json)

    server = BridgeServer((cfg.bind, cfg.port), state)
    ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    ctx.minimum_version = ssl.TLSVersion.TLSv1_2
    ctx.load_cert_chain(certfile=str(cfg.cert_path), keyfile=str(cfg.key_path))
    server.socket = ctx.wrap_socket(server.socket, server_side=True)

    print(flush=True)
    print("Manyfold Desktop Bridge", flush=True)
    print(f"  Desktop:     {cfg.name}", flush=True)
    print(f"  Listening:   https://{cfg.bind}:{cfg.port}", flush=True)
    print(f"  Advertised:  {', '.join(cfg.advertise_urls)}", flush=True)
    print(f"  Certificate: sha256:{fp}", flush=True)
    print(f"  Workdir:     {cfg.workdir}", flush=True)
    print(f"  Pairing expires in {cfg.pairing_ttl // 60} min and works once.", flush=True)
    print(flush=True)
    print("Scan this QR in Manyfold → Settings → Desktop → Scan QR code:", flush=True)
    print(flush=True)
    show_pairing_qr(cfg, pairing_uri)
    print(flush=True)
    if cfg.qr_svg_path.exists():
        print(f"QR SVG saved to: {cfg.qr_svg_path}", flush=True)
    print(f"Pairing link (same as QR): {pairing_uri}", flush=True)
    print("Waiting for a phone to pair… (Ctrl+C to stop)", flush=True)

    try:
        server.serve_forever(poll_interval=0.5)
    except KeyboardInterrupt:
        print("\nStopping Manyfold Desktop Bridge.", flush=True)
    finally:
        server.server_close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
