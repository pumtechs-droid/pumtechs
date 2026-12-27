-- PUM-GUARD Supabase/PostgreSQL schema
-- Apply to a new Supabase project. Never expose the service-role key to clients.

CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE IF NOT EXISTS devices (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    owner_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    device_name TEXT NOT NULL CHECK (char_length(trim(device_name)) BETWEEN 1 AND 100),
    device_type TEXT NOT NULL CHECK (device_type IN ('PHONE', 'LAPTOP', 'WATCH')),
    status TEXT NOT NULL DEFAULT 'ACTIVE'
        CHECK (status IN ('ACTIVE', 'LOST', 'LOCKED', 'WIPED')),
    deadman_timeout_hours INTEGER NOT NULL DEFAULT 48
        CHECK (deadman_timeout_hours BETWEEN 1 AND 168),
    last_seen_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Store only SHA-256 digests of random beacon tokens. A token identifies a lost
-- device only for its bounded validity window and is never stored in sightings.
CREATE TABLE IF NOT EXISTS ble_tokens (
    token_hash TEXT PRIMARY KEY CHECK (token_hash ~ '^[0-9a-f]{64}$'),
    device_id UUID NOT NULL REFERENCES devices(id) ON DELETE CASCADE,
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS sightings (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    device_id UUID NOT NULL REFERENCES devices(id) ON DELETE CASCADE,
    reporter_device_id UUID REFERENCES devices(id) ON DELETE SET NULL,
    reporter_type TEXT NOT NULL CHECK (reporter_type IN ('SELF_ONLINE', 'PEER_BLE_MESH')),
    latitude DOUBLE PRECISION NOT NULL CHECK (latitude BETWEEN -90 AND 90),
    longitude DOUBLE PRECISION NOT NULL CHECK (longitude BETWEEN -180 AND 180),
    accuracy_meters REAL CHECK (accuracy_meters IS NULL OR accuracy_meters BETWEEN 0 AND 100000),
    battery_level INTEGER CHECK (battery_level IS NULL OR battery_level BETWEEN 0 AND 100),
    rssi INTEGER CHECK (rssi IS NULL OR rssi BETWEEN -127 AND 20),
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS commands (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    device_id UUID NOT NULL REFERENCES devices(id) ON DELETE CASCADE,
    command_type TEXT NOT NULL
        CHECK (command_type IN ('LOCK', 'SOUND_ALARM', 'LOST_MESSAGE')),
    payload JSONB NOT NULL DEFAULT '{}'::jsonb CHECK (jsonb_typeof(payload) = 'object'),
    executed BOOLEAN NOT NULL DEFAULT false,
    executed_at TIMESTAMPTZ,
    issued_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_devices_owner_id ON devices(owner_id);
CREATE INDEX IF NOT EXISTS idx_devices_owner_status ON devices(owner_id, status);
CREATE INDEX IF NOT EXISTS idx_tokens_device_expiry ON ble_tokens(device_id, expires_at DESC);
CREATE INDEX IF NOT EXISTS idx_sightings_device_recorded
    ON sightings(device_id, recorded_at DESC);
CREATE INDEX IF NOT EXISTS idx_commands_device_pending
    ON commands(device_id, issued_at)
    WHERE executed = false;

ALTER TABLE devices ENABLE ROW LEVEL SECURITY;
ALTER TABLE ble_tokens ENABLE ROW LEVEL SECURITY;
ALTER TABLE sightings ENABLE ROW LEVEL SECURITY;
ALTER TABLE commands ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "Owners manage own devices" ON devices;
CREATE POLICY "Owners manage own devices" ON devices
    FOR ALL TO authenticated
    USING (auth.uid() = owner_id)
    WITH CHECK (auth.uid() = owner_id);

DROP POLICY IF EXISTS "Owners manage own BLE tokens" ON ble_tokens;
CREATE POLICY "Owners manage own BLE tokens" ON ble_tokens
    FOR ALL TO authenticated
    USING (EXISTS (SELECT 1 FROM devices d
                   WHERE d.id = ble_tokens.device_id AND d.owner_id = auth.uid()))
    WITH CHECK (EXISTS (SELECT 1 FROM devices d
                        WHERE d.id = ble_tokens.device_id AND d.owner_id = auth.uid()));

DROP POLICY IF EXISTS "Owners read own device sightings" ON sightings;
CREATE POLICY "Owners read own device sightings" ON sightings
    FOR SELECT TO authenticated
    USING (EXISTS (SELECT 1 FROM devices d
                   WHERE d.id = sightings.device_id AND d.owner_id = auth.uid()));

DROP POLICY IF EXISTS "Owners report own sightings" ON sightings;
CREATE POLICY "Owners report own sightings" ON sightings
    FOR INSERT TO authenticated
    WITH CHECK (
        reporter_type = 'SELF_ONLINE'
        AND reporter_device_id = device_id
        AND EXISTS (SELECT 1 FROM devices d
                    WHERE d.id = sightings.device_id AND d.owner_id = auth.uid())
    );

DROP POLICY IF EXISTS "Owners manage own commands" ON commands;
CREATE POLICY "Owners manage own commands" ON commands
    FOR ALL TO authenticated
    USING (EXISTS (SELECT 1 FROM devices d
                   WHERE d.id = commands.device_id AND d.owner_id = auth.uid()))
    WITH CHECK (EXISTS (SELECT 1 FROM devices d
                        WHERE d.id = commands.device_id AND d.owner_id = auth.uid()));

-- Atomic service-side relay throttle: at most 20 reports per reporter per minute.
CREATE TABLE IF NOT EXISTS relay_rate_limits (
    reporter_device_id UUID NOT NULL REFERENCES devices(id) ON DELETE CASCADE,
    window_start TIMESTAMPTZ NOT NULL,
    report_count INTEGER NOT NULL,
    PRIMARY KEY (reporter_device_id, window_start)
);
ALTER TABLE relay_rate_limits ENABLE ROW LEVEL SECURITY;

CREATE OR REPLACE FUNCTION public.consume_relay_rate_limit(p_reporter UUID)
RETURNS BOOLEAN
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
DECLARE
    v_window TIMESTAMPTZ := date_trunc('minute', now());
    v_count INTEGER;
BEGIN
    INSERT INTO public.relay_rate_limits(reporter_device_id, window_start, report_count)
    VALUES (p_reporter, v_window, 1)
    ON CONFLICT (reporter_device_id, window_start)
    DO UPDATE SET report_count = relay_rate_limits.report_count + 1
    RETURNING report_count INTO v_count;
    DELETE FROM public.relay_rate_limits WHERE window_start < v_window - interval '10 minutes';
    RETURN v_count <= 20;
END;
$$;
REVOKE ALL ON FUNCTION public.consume_relay_rate_limit(UUID) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.consume_relay_rate_limit(UUID) TO service_role;
ALTER TABLE public.devices ALTER COLUMN owner_id SET DEFAULT auth.uid();
