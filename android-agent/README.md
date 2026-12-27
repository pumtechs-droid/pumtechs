# PUM-GUARD Android Agent

The Android app supports owner account creation/sign-in, device registration, online location sightings and command polling, owner-approved Device Admin locking, authenticated SMS `LOCK`, and opt-in BLE scanning/advertising.

## Build

With Java 17 and Gradle 8.9 installed:

```powershell
cd android-agent
gradle assembleDebug
```

For a signed release, set `PUM_RELEASE_STORE_FILE`, `PUM_RELEASE_STORE_PASSWORD`, `PUM_RELEASE_KEY_ALIAS`, and `PUM_RELEASE_KEY_PASSWORD` in the build environment. The GitHub release workflow reads the matching `ANDROID_KEYSTORE_*` repository secrets. Never commit the keystore.

## Setup and consent

1. Enter the Supabase project URL and public anon key, then sign in or create an owner account.
2. Register the phone. Its owner-scoped device UUID is saved in encrypted local preferences.
3. Review SMS, location, BLE, notification, and Device Admin prompts. Each system permission is granted separately by the user.
4. Device Admin is used only for owner-authorized locking. Standard Device Admin does not prevent uninstall or factory reset.
5. Lost mode creates a random 128-bit beacon token, stores its SHA-256 hash in Supabase, and advertises it for six hours. Nearby opted-in agents may relay their own location.

The Supabase anon key is not an owner credential. The app stores the owner session in Android encrypted preferences and refreshes it when needed.

## SMS lock

The app generates `PUM#LOCK#<timestamp>#<full HMAC-SHA256 hex>`. The receiver accepts only a valid command within its ten-minute freshness window and rejects replayed timestamps. SMS carries no wipe or other destructive command. Keep the displayed secret with the owner.

Background reporting can be delayed by Android power management and location permissions. Android 14+ foreground-service and location rules vary by version and device; review behavior on supported phones before distribution.
