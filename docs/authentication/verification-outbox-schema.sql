-- Apply as schema owner before deploying durable verification-email delivery.
-- Adapt public to the deployment schema; grant runtime DML privileges separately.
BEGIN;
CREATE TABLE IF NOT EXISTS public.verification_mail_outbox (
    token_hash VARCHAR(64) PRIMARY KEY,
    email VARCHAR(254) NOT NULL,
    encrypted_token VARCHAR(512) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    next_attempt_at TIMESTAMPTZ NOT NULL,
    attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0)
);
CREATE INDEX IF NOT EXISTS verification_mail_due_idx
    ON public.verification_mail_outbox (next_attempt_at);
COMMIT;
