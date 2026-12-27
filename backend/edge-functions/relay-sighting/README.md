# Relay Sighting Edge Function

Deploy as `relay-sighting` with the standard Supabase Edge Function secrets (`SUPABASE_URL`, `SUPABASE_ANON_KEY`, and `SUPABASE_SERVICE_ROLE_KEY`). The service-role secret is used only inside the function.

Authenticated PUM-GUARD peers POST a 32-character random lost-device token, their own registered `reporter_device_id`, coordinates, optional accuracy, and RSSI. The function verifies the user's session and reporter ownership, validates input, applies the database-backed 20/minute per-reporter limit, hashes the token, resolves an unexpired `ble_tokens` row, and inserts a sighting for the lost device. Raw beacon tokens and reporter account details are omitted from the response and sighting row.

The owner agent must create a random token when entering lost mode, store only its SHA-256 digest in `ble_tokens`, and advertise the raw token for a bounded period. Expire and replace the token when lost mode ends or rotates. Apply `backend/schema.sql` before deploying this function.
