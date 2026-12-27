# PUM-GUARD

**PUM TECHS owner and project contact:** [pumtechs@gmail.com](mailto:pumtechs@gmail.com). Use this address when creating the primary owner account in the connected Supabase project. Set the password directly in PUM-GUARD; do not commit or share it.

PUM-GUARD is an owner-controlled recovery system for Android phones, Wear OS watches, and Windows, Linux, or macOS computers. Online devices use authenticated Supabase sessions for sightings and commands. Lost Android/Wear devices can advertise a short-lived random BLE token; opted-in authenticated peers relay their own location through a server-side function. The offline SMS format accepts a time-bounded, replay-protected HMAC `LOCK` command only.

## Repository

- `android-agent/` - Android owner sign-in, device registration, opt-in permissions, online sightings and command polling, BLE scanning/advertising, Device Admin lock, and signed SMS lock.
- `watch-agent/` - Wear OS app with owner sign-in, watch registration, online sightings and command polling, BLE scanning/advertising, and Device Admin lock.
- `desktop-agent/` - Python agent for authenticated command polling, OS lock/alarm/lost-message actions, local offline dead-man lock, and BLE scan relay.
- `backend/` - owner-scoped PostgreSQL schema and the `relay-sighting` Supabase Edge Function.
- `web-dashboard/` - owner sign-in, RLS-backed devices/sightings, map, and remote command queue.
- `.github/workflows/release.yml` - tagged Android, Wear OS, and desktop builds with GitHub Release upload.

## Backend setup

1. For a fresh Supabase project, apply `backend/schema.sql` in the SQL editor. If you previously applied the older scaffold schema, review and apply `backend/migrations/2026-12-26-upgrade-prototype.sql`; it stops if any device is missing an owner and marks pending legacy WIPE commands as completed.
2. Deploy `backend/edge-functions/relay-sighting` with the Supabase CLI. The function uses runtime-provided `SUPABASE_URL`, `SUPABASE_ANON_KEY`, and `SUPABASE_SERVICE_ROLE_KEY`; never copy the service-role key into clients.
3. Create an owner account in either mobile app or the web dashboard. Register each phone/watch in its app. Register desktop devices by creating a device record through an owner session and supplying its UUID to the daemon.
4. RLS scopes device, command, sighting, and beacon-token access to the signed-in owner. Peer sightings go through the function, which checks the peer's session and registered reporter device.

The schema excludes remote wipe. A BLE report contains the reporter's approximate location and RSSI. The relay endpoint stores only the target device ID and location, not the raw beacon token.

## Web dashboard

Create `web-dashboard/.env.local` from `.env.example`, then run:

```powershell
cd web-dashboard
npm install
npm run dev
```

The first launch asks for your Supabase project URL and public anon or publishable key and checks the project before continuing. You can also configure these values in web-dashboard/.env.local. The dashboard requires owner sign-in, reads live RLS-protected records only, and has no sample devices or simulated actions. Apply backend/schema.sql and deploy backend/edge-functions/relay-sighting first. Its OpenStreetMap embed shares the selected device coordinates with the map provider.

## Android and Wear OS

Open either project directory in Android Studio, or use Gradle 8.9 and Java 17:

```powershell
cd android-agent
gradle assembleDebug
cd ..\watch-agent
gradle assembleDebug
```

Owners must grant each requested permission and Device Admin explicitly. Background location is optional in the current UI and affects background reporting on Android versions that require it. Remote `LOCK` needs active Device Admin. BLE and location behavior varies by watch and OS version. SMS uses `PUM#LOCK#<timestamp>#<full HMAC-SHA256 hex>`; the app can generate this string. Keep the secret with the owner.

## Desktop agent

Install the requirements and set `PUM_API_URL` (the Supabase `/rest/v1` URL), `PUM_GUARD_ANON_KEY`, `PUM_GUARD_ACCESS_TOKEN`, and `PUM_GUARD_REFRESH_TOKEN`. On first run the daemon registers a laptop for that owner and stores its ID at `~/.pum_guard_device_id`; set `PUM_DEVICE_ID` only to use an already registered device. The daemon refreshes its session in memory; after a process restart, update the environment with the latest refresh token. Set `PUM_LATITUDE` and `PUM_LONGITUDE` only when the owner approves using a fixed computer location for peer reports.

## Tagged releases

The release workflow requires these GitHub Actions secrets before a `v*` tag is pushed:

- `ANDROID_KEYSTORE_BASE64` - base64-encoded release keystore
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

Use the same stable signing key for Android and Wear OS updates. Never use a debug key for distribution. The workflow signs and verifies both APKs, builds desktop executables on each target OS, then attaches all outputs to the GitHub Release. macOS desktop builds still need the organization's signing/notarization process if required for distribution.

## Orion Store

After the Android release is signed and published in the GitHub Release, submit this public GitHub repository through Orion Store's in-app **Submit app** flow. Orion reviews community submissions; acceptance and listing are handled by Orion maintainers. The repository source and release artifacts are the distribution source. Do not submit an unsigned build or a build made with a temporary debug key.

## Security and platform limits

- The project is for devices the owner is authorized to manage. No hidden install or covert tracking.
- The anon key is project configuration, not owner authorization. Client reads/writes use owner sessions and RLS.
- Beacon tokens are random 128-bit values and expire after six hours. Old tokens are removed when lost mode is initiated again or disabled.
- Device Admin grants owner-authorized locking, not tamper-proof uninstall prevention. Shizuku does not grant Android Device Owner status by itself.
- Desktop BLE relay location needs explicit fixed coordinates because common laptops do not expose a portable location API. Desktop advertising and BLE behavior depend on platform capabilities.
- WorkManager and desktop polling are best-effort; OS scheduling and connectivity can delay commands. The dashboard shows queued commands, not guaranteed execution.
- Review Android permission descriptions and each platform's runtime behavior before public release.


