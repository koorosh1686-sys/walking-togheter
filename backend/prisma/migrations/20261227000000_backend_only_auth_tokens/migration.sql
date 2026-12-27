-- Additive, non-destructive migration for backend-only authentication tokens and access-token revocation.
-- Existing user rows, races, friendships, conversations, messages, calls, and notifications are preserved intact.

ALTER TABLE "users"
  ADD COLUMN IF NOT EXISTS "token_version" INTEGER NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS "email_verification_token_hash" VARCHAR(128),
  ADD COLUMN IF NOT EXISTS "email_verification_expires_at" TIMESTAMPTZ(3),
  ADD COLUMN IF NOT EXISTS "password_reset_token_hash" VARCHAR(128),
  ADD COLUMN IF NOT EXISTS "password_reset_expires_at" TIMESTAMPTZ(3);
