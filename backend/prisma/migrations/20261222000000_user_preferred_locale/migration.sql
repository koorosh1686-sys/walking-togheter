-- Safe additive migration for multilingual user locale preference
ALTER TABLE "users"
ADD COLUMN IF NOT EXISTS "preferred_locale" VARCHAR(16) NOT NULL DEFAULT 'en';
