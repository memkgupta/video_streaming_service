-- Keep this list aligned with the event enums in common-lib. The event service
-- stores the concrete event name (for example MEDIA_PROCESSING), not just its
-- category (MEDIA / ASSET / LIVE).
DO $$
BEGIN
    -- On a new database Hibernate creates the table after Flyway runs; the
    -- entity's @Check annotation installs the same constraint in that case.
    IF to_regclass('event_logs') IS NOT NULL THEN
        ALTER TABLE event_logs
            DROP CONSTRAINT IF EXISTS event_logs_event_type_check;

        ALTER TABLE event_logs
            ADD CONSTRAINT event_logs_event_type_check
                CHECK (event_type IN (
                    -- Retain the category values accepted by older versions.
                    'MEDIA',
                    'ASSET',
                    'LIVE',
                    'MEDIA_PUBLISHED',
                    'MEDIA_BLOCKED',
                    'MEDIA_PROCESSING',
                    'MEDIA_UNDER_REVIEW',
                    'MEDIA_VIEWED',
                    'ASSET_PROCESSING_STARTED',
                    'ASSET_PROCESSING_COMPLETED',
                    'ASSET_TRANSCODING_STARTED',
                    'ASSET_TRANSCODING_COMPLETED',
                    'ASSET_TRANSCODING_FAILED',
                    'ASSET_TRANSCODING_PROGRESS',
                    'ASSET_UPLOADING',
                    'ASSET_UPLOADED',
                    'LIVE_STARTED',
                    'LIVE_ENDED',
                    'LIVE_CONVERTED'
                ));
    END IF;
END $$;
