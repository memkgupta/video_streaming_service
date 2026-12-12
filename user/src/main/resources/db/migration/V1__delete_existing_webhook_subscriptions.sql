-- Existing callback URLs predate delivery-side SSRF protections. The table is
-- created by Hibernate on a fresh database, so this migration is a no-op there.
DO $$
BEGIN
    IF to_regclass('public.subscriptions') IS NOT NULL THEN
        DELETE FROM public.subscriptions;
    END IF;
END $$;
