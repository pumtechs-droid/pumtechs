# PUM-GUARD Wear OS Agent

A Wear OS companion build for owner registration, online self-sightings, authenticated `LOCK` / alarm / lost-message commands, owner-approved device administration, and the shared BLE recovery service. The watch uses the same `0000FE9F-0000-1000-8000-00805F9B34FB` UUID and rotating 16-byte lost token as Android.

## Build

```powershell
cd watch-agent
./gradlew assembleDebug
```

The release workflow builds `assembleRelease`. Android and Wear OS need separate application IDs and separate installs. A watch must support BLE, location, and the requested foreground service behavior for all functions to work. Permission prompts remain user-controlled.

The watch UI is a compact Compose companion screen. This prototype does not include phone-to-watch Data Layer pairing; owner sign-in is performed on the watch.
