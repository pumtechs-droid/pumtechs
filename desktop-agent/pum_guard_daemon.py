"""PUM-GUARD desktop owner agent.

Use owner Supabase access and refresh tokens. The public anon key is project
configuration only; it does not grant access to owner data.
"""
from __future__ import annotations

import asyncio
import os
import platform
import subprocess
import time
from pathlib import Path
from typing import Any
from urllib.parse import urlparse

import requests
from bleak import BleakScanner

API_URL = os.getenv("PUM_API_URL", "").rstrip("/")
API_KEY = os.getenv("PUM_GUARD_ANON_KEY", "")
ACCESS_TOKEN = os.getenv("PUM_GUARD_ACCESS_TOKEN", "")
REFRESH_TOKEN = os.getenv("PUM_GUARD_REFRESH_TOKEN", "")
PROJECT_URL = API_URL.split("/rest/v1", 1)[0].rstrip("/")
DEVICE_ID = os.getenv("PUM_DEVICE_ID", "")
DEVICE_NAME = os.getenv("PUM_DEVICE_NAME", platform.node() or "PUM-GUARD Laptop")[:100]
DEVICE_ID_FILE = Path(os.path.expanduser(os.getenv("PUM_DEVICE_ID_FILE", "~/.pum_guard_device_id")))
DEADMAN_SECONDS = max(60, int(os.getenv("PUM_DEADMAN_SECONDS", str(48 * 3600))))
STATE_FILE = Path(os.path.expanduser(os.getenv("PUM_HEARTBEAT_FILE", "~/.pum_guard_heartbeat")))
BLE_UUID = "0000fe9f-0000-1000-8000-00805f9b34fb"
LATITUDE = os.getenv("PUM_LATITUDE")
LONGITUDE = os.getenv("PUM_LONGITUDE")


def configured() -> bool:
    missing = [name for name, value in (
        ("PUM_API_URL", API_URL), ("PUM_GUARD_ANON_KEY", API_KEY),
        ("PUM_GUARD_ACCESS_TOKEN", ACCESS_TOKEN), ("PUM_GUARD_REFRESH_TOKEN", REFRESH_TOKEN),
    ) if not value]
    if missing:
        print("[CONFIG] Missing " + ", ".join(missing))
        return False
    parsed = urlparse(PROJECT_URL)
    if parsed.scheme != "https" or not parsed.netloc:
        print("[CONFIG] PUM_API_URL must use HTTPS and include a project host.")
        return False
    return True


def command_headers() -> dict[str, str]:
    return {"apikey": API_KEY, "Authorization": f"Bearer {ACCESS_TOKEN}", "Content-Type": "application/json"}


def refresh_owner_session() -> bool:
    global ACCESS_TOKEN, REFRESH_TOKEN
    if not PROJECT_URL or not API_KEY or not REFRESH_TOKEN:
        return False
    try:
        response = requests.post(
            f"{PROJECT_URL}/auth/v1/token", params={"grant_type": "refresh_token"},
            json={"refresh_token": REFRESH_TOKEN},
            headers={"apikey": API_KEY, "Content-Type": "application/json"}, timeout=10,
        )
        response.raise_for_status()
        session = response.json()
        ACCESS_TOKEN = session["access_token"]
        REFRESH_TOKEN = session["refresh_token"]
        print("[AUTH] Owner session refreshed. Update PUM_GUARD_REFRESH_TOKEN before restarting this daemon.")
        return True
    except (requests.RequestException, KeyError, ValueError) as error:
        print(f"[AUTH] Could not refresh owner session: {error}")
        return False


def authenticated_request(method: str, url: str, **kwargs: Any) -> requests.Response:
    extra_headers = kwargs.pop("headers", {})
    response = requests.request(method, url, headers={**command_headers(), **extra_headers}, **kwargs)
    if response.status_code == 401 and refresh_owner_session():
        response = requests.request(method, url, headers={**command_headers(), **extra_headers}, **kwargs)
    return response


def lock_workstation() -> bool:
    commands = {
        "Windows": ["rundll32.exe", "user32.dll,LockWorkStation"],
        "Linux": ["loginctl", "lock-sessions"],
        "Darwin": ["pmset", "displaysleepnow"],
    }
    command = commands.get(platform.system())
    if not command:
        print(f"[ERROR] Lock is unsupported on {platform.system()}.")
        return False
    try:
        return subprocess.run(command, check=False, timeout=15, capture_output=True).returncode == 0
    except (OSError, subprocess.SubprocessError) as error:
        print(f"[ERROR] Could not lock workstation: {error}")
        return False


def sound_alarm() -> bool:
    try:
        if platform.system() == "Windows":
            import winsound
            winsound.MessageBeep(winsound.MB_ICONEXCLAMATION)
            return True
        if platform.system() == "Darwin":
            return subprocess.run(["osascript", "-e", "beep 3"], timeout=8, check=False).returncode == 0
        for command in (["canberra-gtk-play", "-i", "bell"], ["paplay", "/usr/share/sounds/freedesktop/stereo/alarm-clock-elapsed.oga"]):
            try:
                if subprocess.run(command, timeout=8, check=False, capture_output=True).returncode == 0:
                    return True
            except FileNotFoundError:
                continue
    except (OSError, subprocess.SubprocessError) as error:
        print(f"[ERROR] Could not sound alarm: {error}")
    print("[ERROR] No supported alarm output is available.")
    return False


def show_lost_message(message: str) -> bool:
    message = message.strip()[:240] or "This device has been marked lost by its owner."
    try:
        if platform.system() == "Darwin":
            safe = message.replace("\\", "\\\\").replace('"', '\\"')
            return subprocess.run(["osascript", "-e", f'display notification "{safe}" with title "PUM-GUARD"'], timeout=8).returncode == 0
        if platform.system() == "Linux":
            return subprocess.run(["notify-send", "PUM-GUARD", message], timeout=8).returncode == 0
        if platform.system() == "Windows":
            safe = message.replace("'", "''")
            script = f"Add-Type -AssemblyName PresentationFramework; [System.Windows.MessageBox]::Show('{safe}','PUM-GUARD') | Out-Null"
            return subprocess.run(["powershell", "-NoProfile", "-NonInteractive", "-Command", script], timeout=30).returncode == 0
    except (OSError, subprocess.SubprocessError) as error:
        print(f"[ERROR] Could not display lost message: {error}")
    return False


def update_local_heartbeat() -> None:
    STATE_FILE.parent.mkdir(parents=True, exist_ok=True)
    temporary = STATE_FILE.with_suffix(STATE_FILE.suffix + ".tmp")
    temporary.write_text(str(int(time.time())), encoding="utf-8")
    os.replace(temporary, STATE_FILE)


def check_deadman_switch() -> None:
    if not STATE_FILE.exists():
        update_local_heartbeat()
        return
    try:
        last_online = int(STATE_FILE.read_text(encoding="utf-8").strip())
    except (ValueError, OSError):
        print("[ERROR] Invalid dead-man heartbeat file; leaving device unlocked.")
        return
    if time.time() - last_online > DEADMAN_SECONDS:
        print("[ALERT] Dead-man threshold exceeded while offline. Locking workstation.")
        if lock_workstation():
            update_local_heartbeat()


def command_succeeded(command: dict[str, Any]) -> bool:
    command_type = command.get("command_type")
    payload = command.get("payload") or {}
    if command_type == "LOCK":
        return lock_workstation()
    if command_type == "SOUND_ALARM":
        return sound_alarm()
    if command_type == "LOST_MESSAGE":
        return show_lost_message(str(payload.get("message", "")))
    print(f"[ERROR] Unsupported command type: {command_type!r}")
    return False


def ensure_registered_device() -> bool:
    global DEVICE_ID
    if DEVICE_ID:
        return True
    try:
        if DEVICE_ID_FILE.exists():
            DEVICE_ID = DEVICE_ID_FILE.read_text(encoding="utf-8").strip()
            if DEVICE_ID:
                return True
    except OSError as error:
        print(f"[CONFIG] Could not read device ID file: {error}")
        return False
    response = authenticated_request(
        "POST", f"{API_URL}/devices?select=id",
        json={"device_name": DEVICE_NAME, "device_type": "LAPTOP"},
        headers={"Prefer": "return=representation"}, timeout=10,
    )
    response.raise_for_status()
    rows = response.json()
    if not rows or not rows[0].get("id"):
        raise ValueError("Server did not return a registered device ID.")
    DEVICE_ID = str(rows[0]["id"])
    DEVICE_ID_FILE.parent.mkdir(parents=True, exist_ok=True)
    temporary = DEVICE_ID_FILE.with_suffix(DEVICE_ID_FILE.suffix + ".tmp")
    temporary.write_text(DEVICE_ID, encoding="utf-8")
    os.replace(temporary, DEVICE_ID_FILE)
    print(f"[CONFIG] Registered laptop as {DEVICE_ID}.")
    return True

def poll_and_execute_commands() -> bool:
    if not configured():
        return False
    if not ensure_registered_device():
        return False
    response = authenticated_request(
        "GET", f"{API_URL}/commands",
        params={"device_id": f"eq.{DEVICE_ID}", "executed": "eq.false", "select": "*", "order": "issued_at.asc"},
        timeout=10,
    )
    response.raise_for_status()
    update_local_heartbeat()
    seen_at = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
    try:
        authenticated_request("PATCH", f"{API_URL}/devices", params={"id": f"eq.{DEVICE_ID}"},
            json={"last_seen_at": seen_at}, headers={"Prefer": "return=minimal"}, timeout=10).raise_for_status()
    except requests.RequestException as error:
        print(f"[SYNC] Could not update device check-in: {error}")

    for command in response.json():
        if not command_succeeded(command):
            continue
        if command.get("command_type") == "LOCK":
            authenticated_request("PATCH", f"{API_URL}/devices", params={"id": f"eq.{DEVICE_ID}"},
                json={"status": "LOCKED", "last_seen_at": seen_at}, headers={"Prefer": "return=minimal"}, timeout=10).raise_for_status()
        authenticated_request("PATCH", f"{API_URL}/commands",
            params={"id": f"eq.{command['id']}", "device_id": f"eq.{DEVICE_ID}", "executed": "eq.false"},
            json={"executed": True, "executed_at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())},
            headers={"Prefer": "return=minimal"}, timeout=10).raise_for_status()
    return True


def edge_function_url() -> str:
    parsed = urlparse(API_URL)
    return f"{parsed.scheme}://{parsed.netloc}/functions/v1/relay-sighting"


def report_peer_sighting(token: str, rssi: int) -> None:
    if not LATITUDE or not LONGITUDE or not configured():
        return
    try:
        latitude, longitude = float(LATITUDE), float(LONGITUDE)
    except ValueError:
        print("[CONFIG] PUM_LATITUDE and PUM_LONGITUDE must be numbers.")
        return
    authenticated_request("POST", edge_function_url(),
        json={"reporter_device_id": DEVICE_ID, "lost_token": token,
              "latitude": latitude, "longitude": longitude, "rssi": rssi}, timeout=10).raise_for_status()
    print("[MESH] Nearby PUM-GUARD beacon sighting relayed.")


def service_data_for(device: Any) -> bytes | None:
    for uuid, payload in (device.metadata or {}).get("service_data", {}).items():
        if uuid.lower() == BLE_UUID and isinstance(payload, (bytes, bytearray)):
            return bytes(payload)
    return None


async def sync_and_scan() -> None:
    while True:
        try:
            if not poll_and_execute_commands():
                check_deadman_switch()
        except requests.RequestException as error:
            print(f"[OFFLINE] Cloud synchronization unavailable: {error}")
            check_deadman_switch()
        except (KeyError, ValueError, TypeError) as error:
            print(f"[ERROR] Invalid command or configuration: {error}")

        try:
            devices = await BleakScanner.discover(timeout=5.0)
            for device in devices:
                payload = service_data_for(device)
                if payload is None:
                    continue
                token = payload.hex() if len(payload) == 16 else payload.decode("ascii", errors="ignore").strip().lower()
                if len(token) == 32 and all(char in "0123456789abcdef" for char in token):
                    try:
                        report_peer_sighting(token, int(device.rssi))
                    except requests.RequestException as error:
                        print(f"[MESH] Sighting relay failed: {error}")
        except Exception as error:
            print(f"[BLE] Scan unavailable: {error}")
        await asyncio.sleep(300)


if __name__ == "__main__":
    asyncio.run(sync_and_scan())



