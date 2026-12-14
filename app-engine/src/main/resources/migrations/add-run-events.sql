CREATE TABLE IF NOT EXISTS public.run_event (
    id uuid NOT NULL,
    run_id uuid NOT NULL,
    created_at timestamp(6) without time zone NOT NULL,
    level varchar(16) NOT NULL,
    code varchar(64) NOT NULL,
    params jsonb,
    CONSTRAINT run_event_pkey PRIMARY KEY (id),
    CONSTRAINT fk_run_event_run FOREIGN KEY (run_id) REFERENCES public.run (id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_run_event_run_id_created_at ON public.run_event (run_id, created_at);
