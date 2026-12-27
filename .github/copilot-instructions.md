# PUM-GUARD repository instructions

Use `ARCHITECTURE.md` as the shared product and security contract.

- Never hardcode or commit credentials, tokens, signing material, or real location data. Use environment variables or platform secret stores. Never put a Supabase service-role key in browser or device code.
- Keep the BLE service UUID `0000FE9F-0000-1000-8000-00805F9B34FB` consistent across agents. Beacon payloads must not contain stable personal or account identifiers.
- Derive ownership from authenticated server identity. Enforce RLS and device-scoped authorization; do not trust client-supplied owner IDs.
- Preserve consent flows for SMS, background location, BLE, notifications, and device administration. Explain permission use in UI and release documentation.
- SMS commands must use the documented canonical HMAC format, freshness checks, replay protection, constant-time verification, and `LOCK` only. Never add remote wipe or other destructive commands without an explicit approved owner-confirmed design.
- Do not claim Android uninstall/tamper prevention for ordinary installs. Do not treat Shizuku as a way to grant Device Owner status.
- Keep online and offline behavior explicit. A queued command is not executed until an agent acknowledges success; report failures honestly.
- Add no hidden tracking, covert persistence, or OS security bypass. Keep location access owner-controlled and minimize collected/retained data.
- Before changing a protocol, update all clients, backend validation, docs, and migration notes together.
- Do not claim a platform component is complete unless it builds and its permissions and runtime behavior have been checked.
