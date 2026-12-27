-- Upgrade a database created from the earlier PUM-GUARD prototype schema.
-- Review owner assignments first. This migration deliberately aborts if any
-- existing device has no owner, rather than guessing who owns that data.
CREATE EXTENSION IF NOT EXISTS pgcrypto;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM public.devices WHERE owner_id IS NULL) THEN
        RAISE EXCEPTION 'Assign every existing device an owner_id before applying this migration.';
    END IF;
END;
$$;

ALTER TABLE public.devices ALTER COLUMN owner_id SET DEFAULT auth.uid();
ALTER TABLE public.devices ALTER COLUMN owner_id SET NOT NULL;
-- Legacy fields are retained for data compatibility but are no longer required.
ALTER TABLE public.devices ALTER COLUMN public_ble_key DROP NOT NULL;
ALTER TABLE public.devices ALTER COLUMN offline_pin_hash DROP NOT NULL;

ALTER TABLE public.sightings
    ADD COLUMN IF NOT EXISTS reporter_device_id UUID REFERENCES public.devices(id) ON DELETE SET NULL;
ALTER TABLE public.sightings ADD COLUMN IF NOT EXISTS rssi INTEGER;
ALTER TABLE public.commands ADD COLUMN IF NOT EXISTS executed_at TIMESTAMPTZ;

-- Stop any queued destructive legacy command. Keep completed historical rows,
-- but reject new WIPE commands at insert time.
UPDATE public.commands
SET executed = true, executed_at = COALESCE(executed_at, now())
WHERE command_type = 'WIPE' AND executed = false;

ALTER TABLE public.sightings DROP CONSTRAINT IF EXISTS sightings_reporter_type_check;
ALTER TABLE public.sightings ADD CONSTRAINT sightings_reporter_type_check
    CHECK (reporter_type IN ('SELF_ONLINE', 'PEER_BLE_MESH', 'SMS_GATEWAY'));
ALTER TABLE public.commands DROP CONSTRAINT IF EXISTS commands_command_type_check;
ALTER TABLE public.commands ADD CONSTRAINT commands_command_type_check
    CHECK (
        command_type IN ('LOCK', 'SOUND_ALARM', 'LOST_MESSAGE')
        OR (command_type = 'WIPE' AND executed = true)
    );

CREATE TABLE IF NOT EXISTS public.ble_tokens (
    token_hash TEXT PRIMARY KEY CHECK (token_hash ~ '^[0-9a-f]{64}$'),
    device_id UUID NOT NULL REFERENCES public.devices(id) ON DELETE CASCADE,
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE IF NOT EXISTS public.relay_rate_limits (
    reporter_device_id UUID NOT NULL REFERENCES public.devices(id) ON DELETE CASCADE,
    window_start TIMESTAMPTZ NOT NULL,
    report_count INTEGER NOT NULL,
    PRIMARY KEY (reporter_device_id, window_start)
);

CREATE INDEX IF NOT EXISTS idx_tokens_device_expiry ON public.ble_tokens(device_id, expires_at DESC);
CREATE INDEX IF NOT EXISTS idx_commands_device_pending
    ON public.commands(device_id, issued_at) WHERE executed = false;
ALTER TABLE public.ble_tokens ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.relay_rate_limits ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "Owners manage own devices" ON public.devices;
CREATE POLICY "Owners manage own devices" ON public.devices
    FOR ALL TO authenticated USING (auth.uid() = owner_id) WITH CHECK (auth.uid() = owner_id);
DROP POLICY IF EXISTS "Owners manage own BLE tokens" ON public.ble_tokens;
CREATE POLICY "Owners manage own BLE tokens" ON public.ble_tokens
    FOR ALL TO authenticated
    USING (EXISTS (SELECT 1 FROM public.devices d WHERE d.id = ble_tokens.device_id AND d.owner_id = auth.uid()))
    WITH CHECK (EXISTS (SELECT 1 FROM public.devices d WHERE d.id = ble_tokens.device_id AND d.owner_id = auth.uid()));
DROP POLICY IF EXISTS "Owners read own device sightings" ON public.sightings;
CREATE POLICY "Owners read own device sightings" ON public.sightings
    FOR SELECT TO authenticated
    USING (EXISTS (SELECT 1 FROM public.devices d WHERE d.id = sightings.device_id AND d.owner_id = auth.uid()));
DROP POLICY IF EXISTS "Relay service inserts sightings" ON public.sightings;
DROP POLICY IF EXISTS "Owners report own sightings" ON public.sightings;
CREATE POLICY "Owners report own sightings" ON public.sightings
    FOR INSERT TO authenticated
    WITH CHECK (reporter_type = 'SELF_ONLINE' AND reporter_device_id = device_id
        AND EXISTS (SELECT 1 FROM public.devices d WHERE d.id = sightings.device_id AND d.owner_id = auth.uid()));
DROP POLICY IF EXISTS "Owners manage own commands" ON public.commands;
DROP POLICY IF EXISTS "Owners issue commands to own devices" ON public.commands;
CREATE POLICY "Owners manage own commands" ON public.commands
    FOR ALL TO authenticated
    USING (EXISTS (SELECT 1 FROM public.devices d WHERE d.id = commands.device_id AND d.owner_id = auth.uid()))
    WITH CHECK (EXISTS (SELECT 1 FROM public.devices d WHERE d.id = commands.device_id AND d.owner_id = auth.uid()));

CREATE OR REPLACE FUNCTION public.consume_relay_rate_limit(p_reporter UUID)
RETURNS BOOLEAN LANGUAGE plpgsql SECURITY DEFINER SET search_path = public, pg_temp AS $$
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
