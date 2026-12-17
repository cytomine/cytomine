ALTER TABLE public.run_event
    ADD COLUMN IF NOT EXISTS details jsonb;
