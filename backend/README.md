# Walking Together — Backend API

Production-ready backend for the **Walking Together** Android fitness competition app, built with **NestJS**, **TypeScript**, **PostgreSQL**, **Prisma ORM**, **Redis**, **JWT (Access + Refresh Tokens)**, **Swagger/OpenAPI**, and **Docker Compose**.

> **Scope Note:** Real-money betting is strictly excluded.

## Features

- **Authentication & Users**
  - Email + password registration with `bcrypt` hashing (cost 12)
  - Login with JWT access + refresh tokens (SHA-256 hashed refresh tokens with rotation & timing-safe comparison)
  - Limited **Guest Mode** (can run Solo/Friendly sessions and view public leaderboards/training plan; blocked from friend management and ranked Sprint/Endurance races)
  - Profile view/update (`display_name`, `username`, `bio`, `weight_kg`, `daily_goal_km`) and personal stats
- **Friends System**
  - Send friend request by `user_id` or unique `friend_code` (e.g., `WT-DAN01`)
  - Accept / reject requests, list friends, list incoming/outgoing pending requests, remove friend
- **Race System (UTC-Safe)**
  - Types: `sprint` (`5 | 10 | 15 | 30 | 45 | 60` min), `endurance` (fixed `1440` min / 24h UTC), `solo`, `friendly`
  - Lifecycle: `waiting` → `active` → `finished | cancelled | invalidated`
  - Invite a specific friend or share a generated `invite_code`
  - Max 1 active race per user enforced atomically inside a Prisma transaction
  - Automatic expiry finalization every 15 seconds via UTC cron job + Redis distributed lock
  - Solo/Friendly count toward distance, calories, races completed, and level (no winner)
- **Server-Authoritative Anti-Cheat Engine**
  - Stores raw GPS & sensor telemetry (`race_progress_points`) with a 14-day retention TTL and daily cleanup job
  - Re-evaluates all raw points server-side at finalization:
    - Mock location detected → **+100** (automatic invalidation)
    - GPS jump (`> 40m` in `< 3s`) → **+25** per jump
    - Speed `> 28 km/h` → **+20** | Speed `> 35 km/h` → **+40**
    - Step-to-distance mismatch `> 40%` (avg stride `0.74m`) → **+30**
    - Unnatural shaking frequency `> 3.5 Hz` → **+25**
    - High acceleration (`> 20 m/s²`) without step delta → **+20**
    - GPS signal loss (`> 45s`) → **+15**
    - Abnormal stationary pause in Sprint (`>= 120s`) → **+12**
    - Severe poor GPS accuracy (`> 50%` of points `> 100m`) → **+10**
  - Decision thresholds: `0–34` (`VALID`), `35–69` (`VALID_BUT_FLAGGED`), `70–99` (`NEEDS_REVIEW`), `100+` (`INVALIDATED`)
  - Only `VALID` and `VALID_BUT_FLAGGED` results credit user stats and leaderboards
- **Leveling & Leaderboards**
  - Formula: `level = floor(total_distance_km / 10) + 1`
  - Paginated leaderboards for `distance`, `wins`, and `level` with `all_time`, `weekly`, and `monthly` filters (Redis-cached for 60s, invalidated on race finalization)
- **Live Races & Beginner Training Plan**
  - Live active races endpoint (public + personal + friends), Redis-cached for 10s
  - 7-day beginner daily walking/running plan endpoint
- **Consistent API Envelope**
  - Success: `{ "success": true, "data": {}, "message": "Optional message" }`
  - Error: `{ "success": false, "data": null, "message": "Readable error", "errors": [] }`

---

## Quick Start (Docker Compose)

1. Copy environment variables and fill in strong secrets:
   ```bash
   cd backend
   cp .env.example .env
   ```
   Generate strong secrets (example):
   ```bash
   openssl rand -hex 32   # use for JWT_ACCESS_SECRET
   openssl rand -hex 32   # use for JWT_REFRESH_SECRET
   ```
   Also set `POSTGRES_PASSWORD` (and optionally `SEED_DEFAULT_PASSWORD` for demo accounts).

2. Start PostgreSQL, Redis, and the NestJS API:
   ```bash
   docker compose up --build -d
   ```
   The API automatically runs `prisma migrate deploy` on startup.

3. Open Swagger/OpenAPI docs:
   ```
   http://localhost:3000/api/v1/docs
   ```

4. Optional local demo seed (do **not** run in production):
   ```bash
   NODE_ENV=development SEED_DEFAULT_PASSWORD="ChangeMeLocal123!" npx ts-node prisma/seed.ts
   ```

---

## Local Development (Without Docker for API)

```bash
cd backend
npm install
npx prisma generate
npx prisma migrate deploy
npm run start:dev
```

Run unit tests:
```bash
npm test
```

---

## Main API Endpoints (`/api/v1`)

| Method | Endpoint | Auth | Description |
| --- | --- | --- | --- |
| `GET` | `/health` | Public | DB + Redis health status |
| `POST` | `/auth/register` | Public | Register with email & password |
| `POST` | `/auth/login` | Public | Sign in and receive access + refresh tokens |
| `POST` | `/auth/guest` | Public | Start limited Guest Mode session |
| `POST` | `/auth/refresh` | Public | Rotate JWT access & refresh tokens |
| `POST` | `/auth/logout` | Bearer | Revoke refresh token |
| `GET` | `/users/me` | Bearer | Current user profile |
| `PATCH` | `/users/me` | Bearer | Update display name, username, bio, privacy settings, weight, daily goal |
| `GET` | `/users/me/stats` | Bearer | Personal stats and 10 km level progress |
| `GET` | `/friends` | Bearer (non-guest) | List accepted friends |
| `GET` | `/friends/requests/pending` | Bearer (non-guest) | Incoming & outgoing pending requests |
| `POST` | `/friends/requests` | Bearer (non-guest) | Send request by `user_id` or `friend_code` |
| `POST` | `/friends/requests/:requestId/accept` | Bearer (non-guest) | Accept friend request |
| `POST` | `/friends/requests/:requestId/reject` | Bearer (non-guest) | Reject friend request |
| `DELETE` | `/friends/:friendUserId` | Bearer (non-guest) | Remove friend |
| `POST` | `/races` | Bearer | Create Sprint / 24h Endurance / Solo / Friendly race |
| `GET` | `/races/live` | Bearer | Active public, personal, and friend races |
| `GET` | `/races/history` | Bearer | Paginated personal race history |
| `POST` | `/races/join-by-code` | Bearer | Join waiting race by `invite_code` |
| `GET` | `/races/:raceId` | Bearer | Race details & anti-cheat audit |
| `POST` | `/races/:raceId/accept` | Bearer | Accept invitation |
| `POST` | `/races/:raceId/ready` | Bearer | Mark ready (starts race when both ready) |
| `POST` | `/races/:raceId/cancel` | Bearer | Cancel waiting race (creator only) |
| `POST` | `/races/:raceId/progress` | Bearer | Submit GPS + sensor telemetry (every 10–15s) |
| `POST` | `/races/:raceId/finish` | Bearer | Submit final telemetry & finalize race |
| `GET` | `/leaderboards/distance` | Public | Top users by distance (`?page=&limit=&period=all_time\|weekly\|monthly`) |
| `GET` | `/leaderboards/wins` | Public | Top users by wins |
| `GET` | `/leaderboards/level` | Public | Top users by level |
| `GET` | `/training-plan/beginner` | Public | 7-day beginner daily plan |

---

## Connecting to the Existing Android App

The Android app already isolates its remote boundary inside `com.example.data.remote.RemoteRaceBackend`. To connect it to this server:
1. Enable Retrofit/OkHttp/Moshi dependencies in `app/build.gradle.kts` (validating versions first).
2. Point `API_BASE_URL` to your deployed backend URL (e.g., `http://10.0.2.2:3000/api/v1/` on local Android emulator, HTTPS in production).
3. Replace `LocalCommunityBackendAdapter` in `WalkingTogetherApp.kt` with a Retrofit implementation sending `Authorization: Bearer <access_token>` and forwarding live telemetry points every 10–15 seconds to `POST /races/:raceId/progress`.
