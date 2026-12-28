-- Additive, backward-compatible migration linking each multiplayer RaceRoom
-- to a persistent PostgreSQL GROUP Conversation for portal group chat.
-- Does NOT modify, drop, or reset any existing tables or rows.

ALTER TABLE "race_rooms"
ADD COLUMN IF NOT EXISTS "conversation_id" UUID;

CREATE UNIQUE INDEX IF NOT EXISTS "race_rooms_conversation_id_key"
ON "race_rooms"("conversation_id");

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'race_rooms_conversation_id_fkey'
    ) THEN
        ALTER TABLE "race_rooms"
        ADD CONSTRAINT "race_rooms_conversation_id_fkey"
        FOREIGN KEY ("conversation_id")
        REFERENCES "conversations"("id")
        ON DELETE SET NULL
        ON UPDATE CASCADE;
    END IF;
END $$;
