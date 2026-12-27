# PUM TECHS PUM-GUARD Dashboard

Brand assets are in `public/pumtechs-logo.svg` and `public/pumtechs-mark.svg`. The PUM TECHS palette uses electric blue `#0D4FEA`, cyan `#08B9EC`, navy `#0B164D`, and red `#E12536`.

Owner recovery dashboard with Supabase account creation/sign-in, live RLS-scoped device and sighting data, device search, approximate location map, and remote `LOCK`, `SOUND_ALARM`, and lost-device message actions.

## Run locally

Requires Node.js 20.9 or newer:

```powershell
Copy-Item .env.example .env.local
# Fill in the Supabase project URL and public anon key in .env.local
npm install
npm run dev
```

Open http://127.0.0.1:3000. You can also copy .env.example to .env.local and fill in the public Supabase values before starting Next.js.

The dashboard never displays sample devices or simulates security actions. On first launch, enter your Supabase project URL and public anon or publishable key. The dashboard checks the project, then requires an owner account and loads only records allowed by Supabase row-level security. Device registration is completed in the Android, Wear OS, or authenticated desktop agent.

The remote lost action rotates a random 128-bit token, stores only its digest in `ble_tokens`, marks the device lost, and queues a message/token for the device. Android and Wear agents advertise that token for six hours. The embedded map comes from OpenStreetMap; the selected approximate area is sent to the map provider to render tiles.

Never put a service-role key in `.env.local` or browser code. `NEXT_PUBLIC_*` values are bundled into the client and must be public configuration only.


Apply backend/schema.sql and deploy backend/edge-functions/relay-sighting in Supabase before connecting the dashboard. The dashboard requires a real project URL, public key, and owner account. It does not create sample devices or claim queued commands have already run.

The offline SMS generator signs `PUM#LOCK#<timestamp>#<HMAC_HEX>` in the browser using the secret copied from the protected Android app. The secret stays in page memory only. Commands expire after 10 minutes.

