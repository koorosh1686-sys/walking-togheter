-- Extend users for Firebase Auth identity & profiles
ALTER TABLE "users"
  ADD COLUMN IF NOT EXISTS "firebase_uid" VARCHAR(128),
  ADD COLUMN IF NOT EXISTS "email_verified" BOOLEAN NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS "bio" VARCHAR(300),
  ADD COLUMN IF NOT EXISTS "last_seen_at" TIMESTAMPTZ(3);

CREATE UNIQUE INDEX IF NOT EXISTS "users_firebase_uid_key" ON "users"("firebase_uid");
CREATE INDEX IF NOT EXISTS "users_display_name_idx" ON "users"("display_name");

-- Idempotency key for syncing completed mobile races
ALTER TABLE "races"
  ADD COLUMN IF NOT EXISTS "client_race_key" VARCHAR(128);

CREATE UNIQUE INDEX IF NOT EXISTS "races_client_race_key_key" ON "races"("client_race_key");

-- Enums
DO $$ BEGIN
  CREATE TYPE "ConversationType" AS ENUM ('DIRECT', 'GROUP');
EXCEPTION WHEN duplicate_object THEN NULL; END $$;

DO $$ BEGIN
  CREATE TYPE "ConversationRole" AS ENUM ('OWNER', 'ADMIN', 'MEMBER');
EXCEPTION WHEN duplicate_object THEN NULL; END $$;

DO $$ BEGIN
  CREATE TYPE "MessageType" AS ENUM ('TEXT', 'SYSTEM', 'RACE_INVITE', 'CALL_EVENT');
EXCEPTION WHEN duplicate_object THEN NULL; END $$;

DO $$ BEGIN
  CREATE TYPE "CallType" AS ENUM ('AUDIO', 'VIDEO');
EXCEPTION WHEN duplicate_object THEN NULL; END $$;

DO $$ BEGIN
  CREATE TYPE "CallStatus" AS ENUM ('RINGING', 'ACTIVE', 'ENDED', 'MISSED', 'REJECTED');
EXCEPTION WHEN duplicate_object THEN NULL; END $$;

DO $$ BEGIN
  CREATE TYPE "CallParticipantStatus" AS ENUM ('INVITED', 'JOINED', 'DECLINED', 'LEFT', 'MISSED');
EXCEPTION WHEN duplicate_object THEN NULL; END $$;

DO $$ BEGIN
  CREATE TYPE "NotificationType" AS ENUM (
    'PRIVATE_MESSAGE',
    'GROUP_MESSAGE',
    'INCOMING_AUDIO_CALL',
    'INCOMING_VIDEO_CALL',
    'GROUP_CALL',
    'FRIEND_INVITE',
    'RACE_INVITE',
    'RACE_EVENT',
    'SYSTEM'
  );
EXCEPTION WHEN duplicate_object THEN NULL; END $$;

-- Device tokens for FCM push notifications
CREATE TABLE IF NOT EXISTS "device_tokens" (
  "id" UUID NOT NULL DEFAULT gen_random_uuid(),
  "user_id" UUID NOT NULL REFERENCES "users"("id") ON DELETE CASCADE,
  "token" VARCHAR(512) NOT NULL,
  "platform" VARCHAR(32) NOT NULL DEFAULT 'android',
  "device_name" VARCHAR(120),
  "created_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  "updated_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT "device_tokens_pkey" PRIMARY KEY ("id")
);
CREATE UNIQUE INDEX IF NOT EXISTS "device_tokens_token_key" ON "device_tokens"("token");
CREATE INDEX IF NOT EXISTS "device_tokens_user_id_idx" ON "device_tokens"("user_id");

-- Conversations (Direct & Group)
CREATE TABLE IF NOT EXISTS "conversations" (
  "id" UUID NOT NULL DEFAULT gen_random_uuid(),
  "type" "ConversationType" NOT NULL,
  "title" VARCHAR(120),
  "description" VARCHAR(400),
  "avatar_url" VARCHAR(512),
  "direct_key" VARCHAR(120),
  "creator_id" UUID NOT NULL REFERENCES "users"("id") ON DELETE CASCADE,
  "last_message_at" TIMESTAMPTZ(3),
  "created_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  "updated_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT "conversations_pkey" PRIMARY KEY ("id")
);
CREATE UNIQUE INDEX IF NOT EXISTS "conversations_direct_key_key" ON "conversations"("direct_key");
CREATE INDEX IF NOT EXISTS "conversations_last_message_at_idx" ON "conversations"("last_message_at" DESC);

-- Conversation Members
CREATE TABLE IF NOT EXISTS "conversation_members" (
  "id" UUID NOT NULL DEFAULT gen_random_uuid(),
  "conversation_id" UUID NOT NULL REFERENCES "conversations"("id") ON DELETE CASCADE,
  "user_id" UUID NOT NULL REFERENCES "users"("id") ON DELETE CASCADE,
  "role" "ConversationRole" NOT NULL DEFAULT 'MEMBER',
  "last_read_at" TIMESTAMPTZ(3),
  "muted" BOOLEAN NOT NULL DEFAULT false,
  "joined_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT "conversation_members_pkey" PRIMARY KEY ("id")
);
CREATE UNIQUE INDEX IF NOT EXISTS "conversation_members_conversation_id_user_id_key" ON "conversation_members"("conversation_id", "user_id");
CREATE INDEX IF NOT EXISTS "conversation_members_user_id_idx" ON "conversation_members"("user_id");

-- Messages
CREATE TABLE IF NOT EXISTS "messages" (
  "id" UUID NOT NULL DEFAULT gen_random_uuid(),
  "conversation_id" UUID NOT NULL REFERENCES "conversations"("id") ON DELETE CASCADE,
  "sender_id" UUID NOT NULL REFERENCES "users"("id") ON DELETE CASCADE,
  "type" "MessageType" NOT NULL DEFAULT 'TEXT',
  "body" VARCHAR(4000) NOT NULL,
  "metadata" JSONB NOT NULL DEFAULT '{}'::jsonb,
  "client_msg_id" VARCHAR(128),
  "created_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  "updated_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  "deleted_at" TIMESTAMPTZ(3),
  CONSTRAINT "messages_pkey" PRIMARY KEY ("id")
);
CREATE UNIQUE INDEX IF NOT EXISTS "messages_conversation_id_client_msg_id_key" ON "messages"("conversation_id", "client_msg_id");
CREATE INDEX IF NOT EXISTS "messages_conversation_id_created_at_idx" ON "messages"("conversation_id", "created_at" DESC);
CREATE INDEX IF NOT EXISTS "messages_sender_id_idx" ON "messages"("sender_id");

-- Message delivery / read receipts
CREATE TABLE IF NOT EXISTS "message_receipts" (
  "id" UUID NOT NULL DEFAULT gen_random_uuid(),
  "message_id" UUID NOT NULL REFERENCES "messages"("id") ON DELETE CASCADE,
  "user_id" UUID NOT NULL REFERENCES "users"("id") ON DELETE CASCADE,
  "delivered_at" TIMESTAMPTZ(3),
  "read_at" TIMESTAMPTZ(3),
  CONSTRAINT "message_receipts_pkey" PRIMARY KEY ("id")
);
CREATE UNIQUE INDEX IF NOT EXISTS "message_receipts_message_id_user_id_key" ON "message_receipts"("message_id", "user_id");
CREATE INDEX IF NOT EXISTS "message_receipts_user_id_idx" ON "message_receipts"("user_id");

-- LiveKit call sessions
CREATE TABLE IF NOT EXISTS "call_sessions" (
  "id" UUID NOT NULL DEFAULT gen_random_uuid(),
  "conversation_id" UUID REFERENCES "conversations"("id") ON DELETE SET NULL,
  "initiator_id" UUID NOT NULL REFERENCES "users"("id") ON DELETE CASCADE,
  "room_name" VARCHAR(128) NOT NULL,
  "type" "CallType" NOT NULL,
  "is_group" BOOLEAN NOT NULL DEFAULT false,
  "status" "CallStatus" NOT NULL DEFAULT 'RINGING',
  "started_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  "answered_at" TIMESTAMPTZ(3),
  "ended_at" TIMESTAMPTZ(3),
  CONSTRAINT "call_sessions_pkey" PRIMARY KEY ("id")
);
CREATE UNIQUE INDEX IF NOT EXISTS "call_sessions_room_name_key" ON "call_sessions"("room_name");
CREATE INDEX IF NOT EXISTS "call_sessions_conversation_id_status_idx" ON "call_sessions"("conversation_id", "status");
CREATE INDEX IF NOT EXISTS "call_sessions_initiator_id_status_idx" ON "call_sessions"("initiator_id", "status");

-- Call participants
CREATE TABLE IF NOT EXISTS "call_participants" (
  "id" UUID NOT NULL DEFAULT gen_random_uuid(),
  "call_id" UUID NOT NULL REFERENCES "call_sessions"("id") ON DELETE CASCADE,
  "user_id" UUID NOT NULL REFERENCES "users"("id") ON DELETE CASCADE,
  "status" "CallParticipantStatus" NOT NULL DEFAULT 'INVITED',
  "joined_at" TIMESTAMPTZ(3),
  "left_at" TIMESTAMPTZ(3),
  CONSTRAINT "call_participants_pkey" PRIMARY KEY ("id")
);
CREATE UNIQUE INDEX IF NOT EXISTS "call_participants_call_id_user_id_key" ON "call_participants"("call_id", "user_id");
CREATE INDEX IF NOT EXISTS "call_participants_user_id_status_idx" ON "call_participants"("user_id", "status");

-- Notifications inbox
CREATE TABLE IF NOT EXISTS "notifications" (
  "id" UUID NOT NULL DEFAULT gen_random_uuid(),
  "user_id" UUID NOT NULL REFERENCES "users"("id") ON DELETE CASCADE,
  "type" "NotificationType" NOT NULL,
  "title" VARCHAR(160) NOT NULL,
  "body" VARCHAR(500) NOT NULL,
  "data" JSONB NOT NULL DEFAULT '{}'::jsonb,
  "is_read" BOOLEAN NOT NULL DEFAULT false,
  "created_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT "notifications_pkey" PRIMARY KEY ("id")
);
CREATE INDEX IF NOT EXISTS "notifications_user_id_is_read_created_at_idx" ON "notifications"("user_id", "is_read", "created_at" DESC);
