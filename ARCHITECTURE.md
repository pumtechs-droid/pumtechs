# PUM-GUARD Architecture

## Purpose and scope

PUM-GUARD helps an owner locate and protect devices they own or are authorized to manage: Android phones, Wear OS watches, and Windows, Linux, or macOS computers. Location reporting, BLE relay, SMS commands, and local locking are opt-in capabilities. The product must show what each permission does and let the owner disable features.

## Components

- `android-agent/`: Android owner app, local secure configuration, optional SMS lock receiver, online sighting worker, and BLE advertiser/scanner.
- `watch-agent/`: Wear OS companion. Reuse the protocol and consent rules; do not claim a functioning agent until a buildable app exists.
- `desktop-agent/`: Python background agent for authenticated command polling, offline dead-man policy, workstation locking, and BLE discovery.
- `backend/`: Supabase PostgreSQL schema, owner-scoped access policies, and server-side validation for peer sightings.
- `web-dashboard/`: Owner recovery interface. Production device data and commands require owner authentication and RLS.
- `.github/workflows/`: Build artifacts from tagged source. Signing credentials stay in repository secrets.

## Data and command flow

1. An owner signs in and registers a device. The server derives ownership from the authenticated user; clients cannot assign another owner.
2. An online device submits its own sighting and checks its own pending commands through a device-scoped credential or authenticated owner session.
3. A lost device may advertise a rotating, non-identifying BLE token. A nearby opted-in relay submits a token and its own location through a server endpoint that validates credentials, freshness, bounds, and rate limits. Public clients never write directly to the sightings table with a service-role key.
4. The owner may enqueue supported commands for their own device. Each agent validates command type and freshness before execution and acknowledges it only after execution.
5. Offline fallback is limited to local lock behavior and authenticated SMS `LOCK`; SMS must be time-bounded, replay-protected, and compared in constant time. Never accept a destructive command over SMS.

## Shared protocol

- BLE service UUID: `0000FE9F-0000-1000-8000-00805F9B34FB`.
- Keep beacon payloads short and unlinkable. Do not broadcast owner identity, phone number, device UUID, or a stable account identifier.
- SMS format: `PUM#LOCK#<timestamp>#<HMAC_HEX>`. Both ends must use the same canonical message, key provisioning, freshness window, replay store, and full-length HMAC. A protocol change must update every producer and receiver together.

## Security and privacy requirements

- Never commit credentials, signing keys, private BLE material, or real location samples.
- Keep service-role credentials server-side. RLS must deny cross-owner access, and device credentials must be scoped to one device and limited capabilities.
- Store local secrets with platform-protected storage. Do not show secret material in logs or analytics.
- Ask for explicit consent before enabling SMS, background location, BLE scanning/advertising, notifications, or device administration. Explain the behavior and provide a way to turn each feature off.
- Use only `LOCK` for the offline SMS path. No covert monitoring, hidden installation, or bypass of the operating system's consent and management controls.
- Do not promise tamper-proof uninstall protection. Android device-owner provisioning is an enterprise-managed setup flow and is not granted by a normal install or by Shizuku alone.
- Never implement remote wipe unless a separate, explicit, owner-confirmed design and recovery flow is approved.
- Treat peer sighting locations as sensitive: minimize precision/retention, prevent public lookup, and disclose relay behavior to users.

## Delivery

- Keep debug and release signing separate; release secrets are CI-only.
- Build on each target operating system for desktop artifacts. Do not publish artifacts until the permissions, command flows, and security notes are reviewed.
- The current repository contains prototype components. A README claim is not evidence that a component is complete; document platform limitations and test coverage honestly.
