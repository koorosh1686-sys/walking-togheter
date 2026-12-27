-- Additive, non-destructive migration for Multiplayer Race Portal (2-4 players),
-- Friends/Blocks, Profile Media metadata, and Multi-Signal Anti-Cheat Evidence.
-- Existing users, friendships, races, conversations, messages, calls, and notifications are preserved intact.

DO $$ BEGIN
  CREATE TYPE "UserRole" AS ENUM ('USER', 'ADMIN');
EXCEPTION WHEN duplicate_object THEN NULL; END $$;

DO $$ BEGIN
  CREATE TYPE "RaceRoomStatus" AS ENUM (
    'WAITING_FOR_PLAYERS',
    'FULL',
    'READY',
    'COUNTDOWN',
    'IN_PROGRESS',
    'COMPLETED',
    'CANCELLED',
    'EXPIRED'
  );
EXCEPTION WHEN duplicate_object THEN NULL; END $$;

DO $$ BEGIN
  CREATE TYPE "RaceRoomVisibility" AS ENUM ('PUBLIC', 'FRIENDS_ONLY', 'PRIVATE');
EXCEPTION WHEN duplicate_object THEN NULL; END $$;

DO $$ BEGIN
  CREATE TYPE "RaceParticipantRole" AS ENUM ('CREATOR', 'PARTICIPANT');
EXCEPTION WHEN duplicate_object THEN NULL; END $$;

DO $$ BEGIN
  CREATE TYPE "RaceInvitationStatus" AS ENUM ('PENDING', 'ACCEPTED', 'DECLINED', 'EXPIRED', 'CANCELLED');
EXCEPTION WHEN duplicate_object THEN NULL; END $$;

DO $$ BEGIN
  CREATE TYPE "AntiCheatRiskLevel" AS ENUM ('NORMAL', 'SUSPICIOUS', 'UNDER_REVIEW', 'DISQUALIFIED');
EXCEPTION WHEN duplicate_object THEN NULL; END $$;

DO $$ BEGIN
  CREATE TYPE "EvidenceReviewStatus" AS ENUM ('AUTO_FLAGGED', 'PENDING_REVIEW', 'CONFIRMED_DQ', 'CLEARED');
EXCEPTION WHEN duplicate_object THEN NULL; END $$;

-- Additive user profile columns
ALTER TABLE "users"
  ADD COLUMN IF NOT EXISTS "username" VARCHAR(40),
  ADD COLUMN IF NOT EXISTS "avatar_thumb_url" VARCHAR(512),
  ADD COLUMN IF NOT EXISTS "avatar_object_key" VARCHAR(512),
  ADD COLUMN IF NOT EXISTS "avatar_updated_at" TIMESTAMPTZ(3),
  ADD COLUMN IF NOT EXISTS "role" "UserRole" NOT NULL DEFAULT 'USER',
  ADD COLUMN IF NOT EXISTS "show_online_status" BOOLEAN NOT NULL DEFAULT true,
  ADD COLUMN IF NOT EXISTS "show_last_seen" BOOLEAN NOT NULL DEFAULT true;

CREATE UNIQUE INDEX IF NOT EXISTS "users_username_key" ON "users"("username");
CREATE INDEX IF NOT EXISTS "users_username_idx" ON "users"("username");

-- User Blocks
CREATE TABLE IF NOT EXISTS "user_blocks" (
  "id" UUID NOT NULL DEFAULT gen_random_uuid(),
  "blocker_id" UUID NOT NULL,
  "blocked_id" UUID NOT NULL,
  "created_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT "user_blocks_pkey" PRIMARY KEY ("id"),
  CONSTRAINT "user_blocks_blocker_id_fkey" FOREIGN KEY ("blocker_id") REFERENCES "users"("id") ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT "user_blocks_blocked_id_fkey" FOREIGN KEY ("blocked_id") REFERENCES "users"("id") ON DELETE CASCADE ON UPDATE CASCADE
);
CREATE UNIQUE INDEX IF NOT EXISTS "user_blocks_blocker_id_blocked_id_key" ON "user_blocks"("blocker_id", "blocked_id");
CREATE INDEX IF NOT EXISTS "user_blocks_blocked_id_idx" ON "user_blocks"("blocked_id");

-- Profile Media metadata (binary files live in S3-compatible object storage, NEVER PostgreSQL)
CREATE TABLE IF NOT EXISTS "profile_media" (
  "id" UUID NOT NULL DEFAULT gen_random_uuid(),
  "user_id" UUID NOT NULL,
  "object_key" VARCHAR(512) NOT NULL,
  "thumb_object_key" VARCHAR(512),
  "public_url" VARCHAR(512) NOT NULL,
  "thumb_url" VARCHAR(512),
  "mime_type" VARCHAR(64) NOT NULL,
  "size_bytes" INTEGER NOT NULL,
  "width" INTEGER,
  "height" INTEGER,
  "is_current" BOOLEAN NOT NULL DEFAULT true,
  "created_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT "profile_media_pkey" PRIMARY KEY ("id"),
  CONSTRAINT "profile_media_user_id_fkey" FOREIGN KEY ("user_id") REFERENCES "users"("id") ON DELETE CASCADE ON UPDATE CASCADE
);
CREATE INDEX IF NOT EXISTS "profile_media_user_id_is_current_idx" ON "profile_media"("user_id", "is_current");

-- Multiplayer Race Rooms (2-4 participants)
CREATE TABLE IF NOT EXISTS "race_rooms" (
  "id" UUID NOT NULL DEFAULT gen_random_uuid(),
  "creator_id" UUID NOT NULL,
  "room_name" VARCHAR(100) NOT NULL,
  "race_type" "RaceType" NOT NULL DEFAULT 'sprint',
  "duration_minutes" INTEGER NOT NULL DEFAULT 10,
  "capacity" INTEGER NOT NULL DEFAULT 2,
  "visibility" "RaceRoomVisibility" NOT NULL DEFAULT 'PUBLIC',
  "invite_only" BOOLEAN NOT NULL DEFAULT false,
  "status" "RaceRoomStatus" NOT NULL DEFAULT 'WAITING_FOR_PLAYERS',
  "invite_code" VARCHAR(16) NOT NULL,
  "countdown_seconds" INTEGER NOT NULL DEFAULT 5,
  "countdown_started_at" TIMESTAMPTZ(3),
  "started_at" TIMESTAMPTZ(3),
  "ended_at" TIMESTAMPTZ(3),
  "expires_at" TIMESTAMPTZ(3) NOT NULL,
  "cancelled_at" TIMESTAMPTZ(3),
  "cancel_reason" VARCHAR(200),
  "stats_applied" BOOLEAN NOT NULL DEFAULT false,
  "winner_id" UUID,
  "created_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  "updated_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT "race_rooms_pkey" PRIMARY KEY ("id"),
  CONSTRAINT "race_rooms_capacity_check" CHECK ("capacity" >= 2 AND "capacity" <= 4),
  CONSTRAINT "race_rooms_creator_id_fkey" FOREIGN KEY ("creator_id") REFERENCES "users"("id") ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT "race_rooms_winner_id_fkey" FOREIGN KEY ("winner_id") REFERENCES "users"("id") ON DELETE SET NULL ON UPDATE CASCADE
);
CREATE UNIQUE INDEX IF NOT EXISTS "race_rooms_invite_code_key" ON "race_rooms"("invite_code");
CREATE INDEX IF NOT EXISTS "race_rooms_status_visibility_created_at_idx" ON "race_rooms"("status", "visibility", "created_at" DESC);
CREATE INDEX IF NOT EXISTS "race_rooms_creator_id_status_idx" ON "race_rooms"("creator_id", "status");
CREATE INDEX IF NOT EXISTS "race_rooms_expires_at_idx" ON "race_rooms"("expires_at");

-- Race Room Participants
CREATE TABLE IF NOT EXISTS "race_room_participants" (
  "id" UUID NOT NULL DEFAULT gen_random_uuid(),
  "room_id" UUID NOT NULL,
  "user_id" UUID NOT NULL,
  "role" "RaceParticipantRole" NOT NULL DEFAULT 'PARTICIPANT',
  "is_ready" BOOLEAN NOT NULL DEFAULT false,
  "is_connected" BOOLEAN NOT NULL DEFAULT true,
  "disconnected_at" TIMESTAMPTZ(3),
  "reconnect_deadline_at" TIMESTAMPTZ(3),
  "joined_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  "left_at" TIMESTAMPTZ(3),
  "finished_at" TIMESTAMPTZ(3),
  "result_submitted" BOOLEAN NOT NULL DEFAULT false,
  "validated_distance_meters" DOUBLE PRECISION NOT NULL DEFAULT 0,
  "steps" INTEGER NOT NULL DEFAULT 0,
  "calories" DOUBLE PRECISION NOT NULL DEFAULT 0,
  "avg_speed_kmh" DOUBLE PRECISION NOT NULL DEFAULT 0,
  "tracking_quality" DOUBLE PRECISION NOT NULL DEFAULT 100,
  "suspicion_score" INTEGER NOT NULL DEFAULT 0,
  "anti_cheat_risk_level" "AntiCheatRiskLevel" NOT NULL DEFAULT 'NORMAL',
  "disqualified" BOOLEAN NOT NULL DEFAULT false,
  "disqualification_reason" VARCHAR(240),
  "final_position" INTEGER,
  "last_sequence" INTEGER NOT NULL DEFAULT -1,
  "last_sample_at" TIMESTAMPTZ(3),
  "updated_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT "race_room_participants_pkey" PRIMARY KEY ("id"),
  CONSTRAINT "race_room_participants_room_id_fkey" FOREIGN KEY ("room_id") REFERENCES "race_rooms"("id") ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT "race_room_participants_user_id_fkey" FOREIGN KEY ("user_id") REFERENCES "users"("id") ON DELETE CASCADE ON UPDATE CASCADE
);
CREATE UNIQUE INDEX IF NOT EXISTS "race_room_participants_room_id_user_id_key" ON "race_room_participants"("room_id", "user_id");
CREATE INDEX IF NOT EXISTS "race_room_participants_user_id_left_at_idx" ON "race_room_participants"("user_id", "left_at");

-- Persistent Race Invitations
CREATE TABLE IF NOT EXISTS "race_invitations" (
  "id" UUID NOT NULL DEFAULT gen_random_uuid(),
  "room_id" UUID NOT NULL,
  "inviter_id" UUID NOT NULL,
  "invitee_id" UUID NOT NULL,
  "status" "RaceInvitationStatus" NOT NULL DEFAULT 'PENDING',
  "message" VARCHAR(200),
  "expires_at" TIMESTAMPTZ(3) NOT NULL,
  "responded_at" TIMESTAMPTZ(3),
  "created_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  "updated_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT "race_invitations_pkey" PRIMARY KEY ("id"),
  CONSTRAINT "race_invitations_room_id_fkey" FOREIGN KEY ("room_id") REFERENCES "race_rooms"("id") ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT "race_invitations_inviter_id_fkey" FOREIGN KEY ("inviter_id") REFERENCES "users"("id") ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT "race_invitations_invitee_id_fkey" FOREIGN KEY ("invitee_id") REFERENCES "users"("id") ON DELETE CASCADE ON UPDATE CASCADE
);
CREATE INDEX IF NOT EXISTS "race_invitations_invitee_id_status_expires_at_idx" ON "race_invitations"("invitee_id", "status", "expires_at");
CREATE INDEX IF NOT EXISTS "race_invitations_room_id_status_idx" ON "race_invitations"("room_id", "status");

-- Authoritative Race Results (idempotent per room + user)
CREATE TABLE IF NOT EXISTS "race_results" (
  "id" UUID NOT NULL DEFAULT gen_random_uuid(),
  "room_id" UUID NOT NULL,
  "user_id" UUID NOT NULL,
  "final_position" INTEGER,
  "distance_meters" DOUBLE PRECISION NOT NULL DEFAULT 0,
  "steps" INTEGER NOT NULL DEFAULT 0,
  "calories" DOUBLE PRECISION NOT NULL DEFAULT 0,
  "avg_speed_kmh" DOUBLE PRECISION NOT NULL DEFAULT 0,
  "duration_seconds" INTEGER NOT NULL DEFAULT 0,
  "anti_cheat_risk_level" "AntiCheatRiskLevel" NOT NULL DEFAULT 'NORMAL',
  "suspicion_score" INTEGER NOT NULL DEFAULT 0,
  "disqualified" BOOLEAN NOT NULL DEFAULT false,
  "disqualification_reason" VARCHAR(240),
  "counted_toward_stats" BOOLEAN NOT NULL DEFAULT true,
  "completed_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT "race_results_pkey" PRIMARY KEY ("id"),
  CONSTRAINT "race_results_room_id_fkey" FOREIGN KEY ("room_id") REFERENCES "race_rooms"("id") ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT "race_results_user_id_fkey" FOREIGN KEY ("user_id") REFERENCES "users"("id") ON DELETE CASCADE ON UPDATE CASCADE
);
CREATE UNIQUE INDEX IF NOT EXISTS "race_results_room_id_user_id_key" ON "race_results"("room_id", "user_id");
CREATE INDEX IF NOT EXISTS "race_results_user_id_completed_at_idx" ON "race_results"("user_id", "completed_at" DESC);

-- Anti-Cheat Evidence Audit Records
CREATE TABLE IF NOT EXISTS "anti_cheat_evidence" (
  "id" UUID NOT NULL DEFAULT gen_random_uuid(),
  "room_id" UUID,
  "race_id" UUID,
  "user_id" UUID NOT NULL,
  "risk_level" "AntiCheatRiskLevel" NOT NULL DEFAULT 'NORMAL',
  "suspicion_score" INTEGER NOT NULL DEFAULT 0,
  "confidence" DOUBLE PRECISION NOT NULL DEFAULT 0,
  "signals" JSONB NOT NULL DEFAULT '[]'::jsonb,
  "evidence_summary" VARCHAR(600) NOT NULL,
  "review_status" "EvidenceReviewStatus" NOT NULL DEFAULT 'AUTO_FLAGGED',
  "reviewed_by_id" UUID,
  "reviewed_at" TIMESTAMPTZ(3),
  "review_note" VARCHAR(400),
  "created_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT "anti_cheat_evidence_pkey" PRIMARY KEY ("id"),
  CONSTRAINT "anti_cheat_evidence_room_id_fkey" FOREIGN KEY ("room_id") REFERENCES "race_rooms"("id") ON DELETE SET NULL ON UPDATE CASCADE,
  CONSTRAINT "anti_cheat_evidence_race_id_fkey" FOREIGN KEY ("race_id") REFERENCES "races"("id") ON DELETE SET NULL ON UPDATE CASCADE,
  CONSTRAINT "anti_cheat_evidence_user_id_fkey" FOREIGN KEY ("user_id") REFERENCES "users"("id") ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT "anti_cheat_evidence_reviewed_by_id_fkey" FOREIGN KEY ("reviewed_by_id") REFERENCES "users"("id") ON DELETE SET NULL ON UPDATE CASCADE
);
CREATE INDEX IF NOT EXISTS "anti_cheat_evidence_review_status_created_at_idx" ON "anti_cheat_evidence"("review_status", "created_at" DESC);
CREATE INDEX IF NOT EXISTS "anti_cheat_evidence_room_id_user_id_idx" ON "anti_cheat_evidence"("room_id", "user_id");

-- Additive telemetry columns on race_progress_points (allows multiplayer room telemetry)
ALTER TABLE "race_progress_points"
  ALTER COLUMN "race_id" DROP NOT NULL,
  ADD COLUMN IF NOT EXISTS "room_id" UUID,
  ADD COLUMN IF NOT EXISTS "sequence" INTEGER,
  ADD COLUMN IF NOT EXISTS "gyro_magnitude" DOUBLE PRECISION,
  ADD COLUMN IF NOT EXISTS "activity_type" VARCHAR(32),
  ADD COLUMN IF NOT EXISTS "sample_hash" VARCHAR(64),
  ADD COLUMN IF NOT EXISTS "validation_status" VARCHAR(24),
  ADD COLUMN IF NOT EXISTS "rejection_reason" VARCHAR(160),
  ADD COLUMN IF NOT EXISTS "has_step_sensor" BOOLEAN,
  ADD COLUMN IF NOT EXISTS "has_gyro_sensor" BOOLEAN;

DO $$ BEGIN
  ALTER TABLE "race_progress_points"
    ADD CONSTRAINT "race_progress_points_room_id_fkey"
    FOREIGN KEY ("room_id") REFERENCES "race_rooms"("id") ON DELETE CASCADE ON UPDATE CASCADE;
EXCEPTION WHEN duplicate_object THEN NULL; END $$;

CREATE UNIQUE INDEX IF NOT EXISTS "race_progress_points_sample_hash_key" ON "race_progress_points"("sample_hash");
CREATE INDEX IF NOT EXISTS "race_progress_points_room_id_user_id_recorded_at_idx" ON "race_progress_points"("room_id", "user_id", "recorded_at" ASC);
