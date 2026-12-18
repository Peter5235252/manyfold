# Manyfold Desktop Bridge

Manyfold can pair with a small agent running on your PC and let a model request shell commands there. The phone talks to the agent over HTTPS, pairing is done by scanning a QR code, and **nothing runs on the PC until you tap Run in the app**.

Tested on the development desktop (CachyOS, x86-64, Python 3.14, OpenSSL 4.1) and on a Redmi 9AT running Yaoyoro Project 14.1 (Android 14, 2 GB RAM).

## Requirements

On the PC:

- Linux with `bash`
- Python 3.10+ (standard library only — no pip packages)
- `openssl` (creates the self-signed TLS certificate once)
- `qrencode` (optional but recommended: prints the QR in the terminal and saves `pairing.svg`)

No Android SDK, node, or daemon manager is needed. Run the agent as **your normal user**, never as root.

## Start the agent on the PC

From the repository root:

```bash
python3 desktop/manyfold_desktop.py serve
```

First run creates a private config directory (`~/.config/manyfold-desktop`, mode 700) with:

- `tls_cert.pem` / `tls_key.pem` — self-signed HTTPS certificate and key (key mode 600)
- `devices.json` — paired device IDs, names, creation times and **SHA-256 hashes of device tokens** (never the raw tokens)
- `pairing.svg` — the current pairing QR, removed once consumed

The agent prints something like:

```text
Manyfold Desktop Bridge
  Desktop:     cachyos-desktop
  Listening:   https://0.0.0.0:8765
  Advertised:  https://192.168.1.50:8765, https://100.64.0.10:8765
  Certificate: sha256:…
  Workdir:     /home/you
  Pairing expires in 10 min and works once.

Scan this QR in Manyfold → Settings → Desktop → Scan QR code:
<terminal QR code>

QR SVG saved to: /home/you/.config/manyfold-desktop/pairing.svg
```

Advertised URLs are auto-detected: LAN IPv4 addresses first, then Tailscale (`100.64.0.0/10`). They are embedded in the QR, so the phone can fall back from Wi-Fi to Tailscale without re-pairing. You can override them:

```bash
python3 desktop/manyfold_desktop.py serve --advertise-url https://192.168.1.50:8765
```

If the terminal QR is hard to scan, open `pairing.svg` in a browser at 100% zoom and scan the screen. The terminal also prints the same `manyfold://pair?d=…` link, which can be pasted into **Paste pairing link** in the app or opened from a phone camera/browser that supports custom links.

### Firewall

If pairing times out while `ping <PC-IP>` works, the desktop firewall is blocking TCP 8765. On this CachyOS desktop UFW was active with only KDE Connect allowed, so the bridge was unreachable until these narrow rules were added (adjust interface/subnet for your machine):

```bash
sudo ufw allow in on enp3s0 from 192.168.1.0/24 to any port 8765 proto tcp comment 'Manyfold Desktop Bridge LAN'
sudo ufw allow in on tailscale0 to any port 8765 proto tcp comment 'Manyfold Desktop Bridge Tailscale'
```

Only expose the port on your LAN and/or Tailscale interface — do not forward it from the internet.

### Options

| Flag | Default | Meaning |
|---|---|---|
| `--port` | `8765` | TCP port |
| `--bind` | `0.0.0.0` | Bind address (use `127.0.0.1` only with `adb reverse` for testing) |
| `--advertise-url` | auto-detect | URL placed in the QR; repeatable |
| `--name` | hostname | Desktop name shown in the app |
| `--workdir` | `$HOME` | Working directory for commands |
| `--config-dir` | `~/.config/manyfold-desktop` | Certificate and device store |
| `--pairing-ttl` | `600` | Seconds the QR stays valid (60–3600) |
| `--max-output-chars` | `16000` | Per-stream stdout/stderr clip |

## Pair the phone

1. Open **Manyfold → Settings → Desktop**.
2. Tap **Scan QR code**, allow camera access, and point at the QR shown by the agent.
3. The app connects over pinned HTTPS, exchanges the one-time pairing token, and stores the desktop name, URLs, certificate fingerprint, device ID and device token in Android Keystore-encrypted storage.
4. The pairing QR is consumed immediately; run the agent again (or get a new QR) to pair another device. A second pairing attempt with the same token returns HTTP 401.

No camera? Tap **Paste pairing link** and paste the `manyfold://pair?d=…` link. Android may also hand that link to Manyfold when scanned by a system camera app.

The old `adb reverse` path is useful for automated tests without Wi-Fi:

```bash
adb reverse tcp:8765 tcp:8765
python3 desktop/manyfold_desktop.py serve --bind 127.0.0.1 --advertise-url https://127.0.0.1:8765
adb shell am start -a android.intent.action.VIEW -d 'manyfold://pair?d=…'
```

## Let models run commands

On **Settings → Desktop**, after pairing, turn on **Shell commands**. With it on, Manyfold adds a small system instruction telling the model it may request one shell command using a fenced `desktop-exec` block:

````text
I'll check the desktop kernel:

```desktop-exec
uname -sm
```
````

The app parses that block when the reply settles and shows a **Desktop command** card with **Cancel** and **Run**. The model cannot execute anything on its own:

1. Tap **Run** → the app calls `POST /v1/exec` over pinned HTTPS.
2. The agent runs `/bin/bash -lc '<command>'` as your user in `--workdir`, captures stdout/stderr, and returns exit code, duration and timeout flag.
3. The output appears in the chat as a `Desktop · exit N` card and is sent back to the model as a tool result.
4. The model gets one automatic follow-up turn (which may request another command, again requiring approval).

Turn **Shell commands** off to stop new commands; pending cards are cancelled. Pending approval state is per-session and is not restored after killing the app.

**Offline test:** with a desktop paired and Shell commands on, the Demo stream emits a `desktop-exec` block for `uname -sm`; approving it runs on the real PC and the Demo stream acknowledges the result. This exercises the complete chain without any API key.

Limits: up to 2 command blocks parsed per assistant reply, 2,000 characters per command, default 60 s timeout (server clamps 1–300 s), 16,000 characters of stdout and stderr each on the desktop, and 6,000 characters of combined output sent back/shown. Commands are killed by process group on timeout. Output is clipped head-and-tail.

## Security model

| Concern | Mitigation |
|---|---|
| Eavesdropping on LAN | HTTPS with a self-signed certificate generated on the PC; the phone pins the exact leaf certificate SHA-256 from the QR and ignores hostname mismatch (identity is the pinned key) |
| Fake desktop / MITM | A different certificate fails the pin; pairing token only travels inside the pinned TLS channel |
| Replay of QR | Pairing token is 256-bit, single-use, expires after 10 minutes (same or configured TTL) |
| Stolen device token | Tokens are 256-bit random values; only SHA-256 hashes are stored on the PC; `devices.json` is mode 600; revoke by stopping the agent and deleting the device entry/file |
| Unauthorized commands | Every `/v1/exec` requires a valid device token; every command in the app requires an explicit Run tap; commands cannot be queued silently |
| Blast radius | Agent runs as the invoking user, not root; commands inherit that user's permissions, so review commands before tapping Run |
| Command/output leakage in logs | Agent logs only `exec device=<id> exit=<code> duration_ms=<ms> timed_out=<bool>`; never headers, tokens or output |
| Resource abuse | Request bodies limited to 8 KB, commands to 4,000 chars, timeouts to 300 s, process-group kill on timeout, 16 KB per stream |
| App-side storage | Pairing (including device token) is encrypted with Android Keystore AES-256-GCM; excluded from backups |

This is intentionally remote code execution on the paired PC. Treat the phone and its pairing as sensitive. If the phone is lost, stop the agent and remove `devices.json` (or the specific device entry) before restarting it, and revoke provider keys separately where needed. The bridge does not implement file transfer, screen viewing, or persistent background agents.

## API reference

All endpoints are HTTPS on the same port. JSON only.

### `GET /v1/health`

No auth required. Returns `{"ok":true,"name":"<desktop>","version":"0.1.0"}`. Used by **Test** in the app.

### `POST /v1/pair`

```json
{"pairing_token": "<single-use token from QR>", "device_name": "Xiaomi M2006C3LVG"}
```

Returns `{"device_id":"…","token":"<device token>","desktop_name":"cachyos-desktop"}`. Errors: 400 malformed, 401 expired/used/wrong token.

### `POST /v1/exec`

Header: `Authorization: Bearer <device token>`.

```json
{"command": "uname -sm", "timeout": 60}
```

Returns:

```json
{"exit_code":0,"stdout":"Linux x86_64\n","stderr":"","timed_out":false,"duration_ms":27}
```

Exit code `124` means the timeout killed the process. Errors: 401 unknown/revoked token, 400 invalid request, 404 unknown path.

## Development and testing

```bash
# Python helper tests (stdlib only)
(cd desktop && python3 -m unittest -q test_manyfold_desktop.py)

# Android protocol/codec tests (includes pairing-link parsing and tool prompt mapping)
./gradlew :app:testDebugUnitTest
```

Manual LAN test done on the target phone: start agent on default bind, pair via the generated LAN URL, enable Shell commands, send a Demo prompt, verify the card stays at **Needs approval** until Run is tapped, then verify `Linux x86_64` is returned and the Desktop log records `exec device=… exit=0`.
