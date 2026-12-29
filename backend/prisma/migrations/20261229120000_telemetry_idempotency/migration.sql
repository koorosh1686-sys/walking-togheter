-- Additive migration: idempotent client_sample_id for multiplayer race telemetry
ALTER TABLE "race_progress_points"
ADD COLUMN IF NOT EXISTS "client_sample_id" VARCHAR(64);

CREATE UNIQUE INDEX IF NOT EXISTS "race_progress_points_room_id_user_id_client_sample_id_key"
ON "race_progress_points"("room_id", "user_id", "client_sample_id");
