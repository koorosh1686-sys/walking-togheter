-- CreateEnum
CREATE TYPE "FriendshipStatus" AS ENUM ('PENDING', 'ACCEPTED', 'REJECTED');

-- CreateEnum
CREATE TYPE "RaceType" AS ENUM ('sprint', 'endurance', 'solo', 'friendly');

-- CreateEnum
CREATE TYPE "RaceStatus" AS ENUM ('waiting', 'active', 'finished', 'cancelled', 'invalidated');

-- CreateEnum
CREATE TYPE "AntiCheatDecision" AS ENUM ('VALID', 'VALID_BUT_FLAGGED', 'NEEDS_REVIEW', 'INVALIDATED');

-- CreateTable
CREATE TABLE "users" (
    "id" UUID NOT NULL,
    "email" VARCHAR(255),
    "password_hash" VARCHAR(255),
    "display_name" VARCHAR(80) NOT NULL,
    "avatar_url" VARCHAR(512),
    "friend_code" VARCHAR(16) NOT NULL,
    "is_guest" BOOLEAN NOT NULL DEFAULT false,
    "weight_kg" DOUBLE PRECISION NOT NULL DEFAULT 70,
    "daily_goal_km" DOUBLE PRECISION NOT NULL DEFAULT 5,
    "total_distance_meters" DOUBLE PRECISION NOT NULL DEFAULT 0,
    "total_wins" INTEGER NOT NULL DEFAULT 0,
    "level" INTEGER NOT NULL DEFAULT 1,
    "total_calories" DOUBLE PRECISION NOT NULL DEFAULT 0,
    "races_completed" INTEGER NOT NULL DEFAULT 0,
    "refresh_token_hash" VARCHAR(255),
    "created_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "updated_at" TIMESTAMPTZ(3) NOT NULL,

    CONSTRAINT "users_pkey" PRIMARY KEY ("id")
);

-- CreateTable
CREATE TABLE "friendships" (
    "id" UUID NOT NULL,
    "requester_id" UUID NOT NULL,
    "addressee_id" UUID NOT NULL,
    "status" "FriendshipStatus" NOT NULL DEFAULT 'PENDING',
    "created_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "updated_at" TIMESTAMPTZ(3) NOT NULL,

    CONSTRAINT "friendships_pkey" PRIMARY KEY ("id")
);

-- CreateTable
CREATE TABLE "races" (
    "id" UUID NOT NULL,
    "creator_id" UUID NOT NULL,
    "opponent_id" UUID,
    "type" "RaceType" NOT NULL,
    "duration_minutes" INTEGER NOT NULL,
    "status" "RaceStatus" NOT NULL DEFAULT 'waiting',
    "is_public" BOOLEAN NOT NULL DEFAULT true,
    "start_time" TIMESTAMPTZ(3),
    "end_time" TIMESTAMPTZ(3),
    "creator_ready" BOOLEAN NOT NULL DEFAULT false,
    "opponent_ready" BOOLEAN NOT NULL DEFAULT false,
    "creator_submitted" BOOLEAN NOT NULL DEFAULT false,
    "opponent_submitted" BOOLEAN NOT NULL DEFAULT false,
    "creator_distance_meters" DOUBLE PRECISION NOT NULL DEFAULT 0,
    "opponent_distance_meters" DOUBLE PRECISION NOT NULL DEFAULT 0,
    "creator_steps" INTEGER NOT NULL DEFAULT 0,
    "opponent_steps" INTEGER NOT NULL DEFAULT 0,
    "creator_calories" DOUBLE PRECISION NOT NULL DEFAULT 0,
    "opponent_calories" DOUBLE PRECISION NOT NULL DEFAULT 0,
    "winner_id" UUID,
    "creator_suspicion_score" INTEGER NOT NULL DEFAULT 0,
    "opponent_suspicion_score" INTEGER NOT NULL DEFAULT 0,
    "creator_client_suspicion_score" INTEGER,
    "opponent_client_suspicion_score" INTEGER,
    "creator_anti_cheat_decision" "AntiCheatDecision",
    "opponent_anti_cheat_decision" "AntiCheatDecision",
    "creator_suspicion_events" JSONB NOT NULL DEFAULT '[]',
    "opponent_suspicion_events" JSONB NOT NULL DEFAULT '[]',
    "stats_applied" BOOLEAN NOT NULL DEFAULT false,
    "invite_code" VARCHAR(16),
    "created_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "updated_at" TIMESTAMPTZ(3) NOT NULL,

    CONSTRAINT "races_pkey" PRIMARY KEY ("id")
);

-- CreateTable
CREATE TABLE "race_progress_points" (
    "id" UUID NOT NULL,
    "race_id" UUID NOT NULL,
    "user_id" UUID NOT NULL,
    "recorded_at" TIMESTAMPTZ(3) NOT NULL,
    "latitude" DOUBLE PRECISION NOT NULL,
    "longitude" DOUBLE PRECISION NOT NULL,
    "accuracy" DOUBLE PRECISION NOT NULL,
    "distance_meters" DOUBLE PRECISION NOT NULL,
    "steps" INTEGER NOT NULL,
    "calories" DOUBLE PRECISION NOT NULL,
    "speed_kmh" DOUBLE PRECISION NOT NULL,
    "acceleration_magnitude" DOUBLE PRECISION NOT NULL,
    "accelerometer_freq_hz" DOUBLE PRECISION,
    "mock_location" BOOLEAN NOT NULL DEFAULT false,
    "provider" VARCHAR(32) NOT NULL DEFAULT 'gps',
    "client_suspicion_score" INTEGER,
    "is_final" BOOLEAN NOT NULL DEFAULT false,
    "expires_at" TIMESTAMPTZ(3) NOT NULL,
    "created_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT "race_progress_points_pkey" PRIMARY KEY ("id")
);

-- CreateIndex
CREATE UNIQUE INDEX "users_email_key" ON "users"("email");
CREATE UNIQUE INDEX "users_friend_code_key" ON "users"("friend_code");
CREATE INDEX "users_total_distance_meters_idx" ON "users"("total_distance_meters" DESC);
CREATE INDEX "users_total_wins_idx" ON "users"("total_wins" DESC);
CREATE INDEX "users_level_idx" ON "users"("level" DESC);

-- CreateIndex
CREATE INDEX "friendships_requester_id_status_idx" ON "friendships"("requester_id", "status");
CREATE INDEX "friendships_addressee_id_status_idx" ON "friendships"("addressee_id", "status");
CREATE UNIQUE INDEX "friendships_requester_id_addressee_id_key" ON "friendships"("requester_id", "addressee_id");

-- CreateIndex
CREATE UNIQUE INDEX "races_invite_code_key" ON "races"("invite_code");
CREATE INDEX "races_status_end_time_idx" ON "races"("status", "end_time");
CREATE INDEX "races_status_is_public_idx" ON "races"("status", "is_public");
CREATE INDEX "races_creator_id_status_idx" ON "races"("creator_id", "status");
CREATE INDEX "races_opponent_id_status_idx" ON "races"("opponent_id", "status");
CREATE INDEX "races_created_at_idx" ON "races"("created_at" DESC);

-- CreateIndex
CREATE INDEX "race_progress_points_race_id_user_id_recorded_at_idx" ON "race_progress_points"("race_id", "user_id", "recorded_at" ASC);
CREATE INDEX "race_progress_points_expires_at_idx" ON "race_progress_points"("expires_at");

-- AddForeignKey
ALTER TABLE "friendships" ADD CONSTRAINT "friendships_requester_id_fkey" FOREIGN KEY ("requester_id") REFERENCES "users"("id") ON DELETE CASCADE ON UPDATE CASCADE;
ALTER TABLE "friendships" ADD CONSTRAINT "friendships_addressee_id_fkey" FOREIGN KEY ("addressee_id") REFERENCES "users"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "races" ADD CONSTRAINT "races_creator_id_fkey" FOREIGN KEY ("creator_id") REFERENCES "users"("id") ON DELETE CASCADE ON UPDATE CASCADE;
ALTER TABLE "races" ADD CONSTRAINT "races_opponent_id_fkey" FOREIGN KEY ("opponent_id") REFERENCES "users"("id") ON DELETE SET NULL ON UPDATE CASCADE;
ALTER TABLE "races" ADD CONSTRAINT "races_winner_id_fkey" FOREIGN KEY ("winner_id") REFERENCES "users"("id") ON DELETE SET NULL ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "race_progress_points" ADD CONSTRAINT "race_progress_points_race_id_fkey" FOREIGN KEY ("race_id") REFERENCES "races"("id") ON DELETE CASCADE ON UPDATE CASCADE;
ALTER TABLE "race_progress_points" ADD CONSTRAINT "race_progress_points_user_id_fkey" FOREIGN KEY ("user_id") REFERENCES "users"("id") ON DELETE CASCADE ON UPDATE CASCADE;
