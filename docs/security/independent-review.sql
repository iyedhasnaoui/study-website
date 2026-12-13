-- Existing PostgreSQL databases. Apply before starting the updated API.
BEGIN;
SET LOCAL lock_timeout = '5s';
DO $$
DECLARE
    target text;
    check_name text;
BEGIN
    FOREACH target IN ARRAY ARRAY['forum_posts', 'roadmaps', 'resources'] LOOP
        check_name := target || '_moderation_status_check';
        EXECUTE format('ALTER TABLE %I ADD COLUMN IF NOT EXISTS revision_submitted_by_id bigint', target);
        EXECUTE format('ALTER TABLE %I DROP CONSTRAINT IF EXISTS %I', target, check_name);
        EXECUTE format('ALTER TABLE %I ADD CONSTRAINT %I CHECK
            (moderation_status IN (''PENDING'', ''APPROVED'', ''REJECTED'', ''NEEDS_FIXING'', ''WITHDRAWN''))',
            target, check_name);
    END LOOP;
END $$;
COMMIT;
