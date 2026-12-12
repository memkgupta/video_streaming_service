DO $$
BEGIN
    IF to_regclass('public._user') IS NOT NULL THEN
        ALTER TABLE _user
            ADD COLUMN IF NOT EXISTS email_verified BOOLEAN NOT NULL DEFAULT TRUE,
            ADD COLUMN IF NOT EXISTS email_verification_otp_hash VARCHAR(100),
            ADD COLUMN IF NOT EXISTS email_verification_otp_expires_at TIMESTAMP,
            ADD COLUMN IF NOT EXISTS email_verification_otp_sent_at TIMESTAMP,
            ADD COLUMN IF NOT EXISTS email_verification_otp_attempts INTEGER NOT NULL DEFAULT 0;
    END IF;
END $$;
