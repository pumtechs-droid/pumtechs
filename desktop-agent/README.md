# PUM-GUARD Desktop Agent

Cross-platform Python agent for Windows, Linux, and macOS. It checks the authenticated owner's command queue, locks the active workstation, sounds an alarm or displays a lost-device message when supported, and discovers BLE lost-mode tokens.

## Configure and run

Set the Supabase project REST URL, public anon key, and owner access and refresh tokens. On first run, the agent registers a laptop under that owner and saves the returned device ID locally. The refresh token is rotated in memory while the agent runs. After restarting, set the latest refresh token again. Never use a service-role key here.

```powershell
python -m venv .venv
.venv\Scripts\Activate.ps1
python -m pip install -r requirements.txt
$env:PUM_API_URL="https://YOUR_PROJECT.supabase.co/rest/v1"
$env:PUM_GUARD_ANON_KEY="YOUR_PUBLIC_ANON_KEY"
$env:PUM_GUARD_ACCESS_TOKEN="OWNER_ACCESS_TOKEN"
$env:PUM_GUARD_REFRESH_TOKEN="OWNER_REFRESH_TOKEN"
$env:PUM_DEVICE_NAME="My work laptop"
python .\pum_guard_daemon.py
```

Set `PUM_DEVICE_ID` to use an existing registered device, or `PUM_DEVICE_ID_FILE` to change where the generated UUID is stored. Optional `PUM_LATITUDE` and `PUM_LONGITUDE` configure a fixed relay location for a computer without location hardware; only enable this if the owner approves sharing that location. Other settings: `PUM_DEADMAN_SECONDS` (default 48 hours) and `PUM_HEARTBEAT_FILE`.

The daemon acknowledges a command only after the requested OS action succeeds. Alarm and notification support varies by desktop environment. BLE scan reporting requires an authenticated session and the deployed `relay-sighting` function. Desktop BLE advertising is not implemented; a computer can relay another device's beacon.

## Build binaries

```bash
python -m PyInstaller --onefile --name pum_guard_daemon pum_guard_daemon.py
```

Build on each target OS. macOS distribution may require code signing/notarization. The daemon is not currently a service installer; configure it with the OS service manager only after reviewing its owner-controlled behavior.
