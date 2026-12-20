# Walking Together — Production VPS Deployment Guide

This guide covers deploying the NestJS backend, PostgreSQL 16, Redis 7, WebSocket gateway, Firebase Admin SDK (ID token verification & FCM v1), and LiveKit Cloud server-side token generator on a fresh Ubuntu VPS.

## 1. Prerequisites
- Ubuntu 22.04 or 24.04 VPS (minimum 2 vCPU / 2 GB RAM)
- Domain pointing to your VPS IP (e.g., `api.yourdomain.com`)
- Docker Engine & Docker Compose plugin installed
- Firebase project `walking-togheter` (already created)
- LiveKit Cloud project `Walking Together` (already created)

## 2. Transfer Secrets Securely (NEVER commit to Git!)
AI Studio Secrets are **not** automatically available on an external VPS. Copy `.env.example` to `.env` on the VPS and populate:

```bash
cd backend
cp .env.example .env
chmod 600 .env
```

Generate strong secrets:
```bash
openssl rand -hex 32   # POSTGRES_PASSWORD
openssl rand -hex 48   # JWT_ACCESS_SECRET
openssl rand -hex 48   # JWT_REFRESH_SECRET
```

Set:
- `LIVEKIT_URL` (e.g., `wss://your-project.livekit.cloud`)
- `LIVEKIT_API_KEY` (from LiveKit Cloud dashboard)
- `LIVEKIT_API_SECRET` (from LiveKit Cloud dashboard — **server-only**)
- `FIREBASE_PROJECT_ID=walking-togheter`
- `FIREBASE_CLIENT_EMAIL` and `FIREBASE_PRIVATE_KEY` (from a dedicated Firebase Service Account generated in Firebase Console → Project Settings → Service Accounts)
  - Alternatively mount the JSON outside Git and set `GOOGLE_APPLICATION_CREDENTIALS=/run/secrets/firebase-sa.json`.
- `CORS_ORIGINS=https://yourdomain.com`

## 3. Deploy Firestore Security Rules
From your workstation with Firebase CLI authenticated:
```bash
firebase deploy --only firestore:rules --project walking-togheter
```

## 4. TLS Certificate (Let's Encrypt / Certbot)
```bash
sudo certbot certonly --standalone -d api.yourdomain.com
```
Replace `api.example.com` in `backend/deploy/nginx.conf` with your domain.

## 5. Start Services & Run Migrations
The Docker container automatically runs `./node_modules/.bin/prisma migrate deploy` on boot:
```bash
docker compose --profile production up --build -d
```

Check health:
```bash
curl -fsS https://api.yourdomain.com/api/v1/health
```

## 6. Database Backups & Restore
Daily backup cron example:
```bash
docker exec walking-together-postgres pg_dump -U walking_together walking_together | gzip > /backups/wt_$(date +%F).sql.gz
```
Restore:
```bash
gunzip -c /backups/wt_YYYY-MM-DD.sql.gz | docker exec -i walking-together-postgres psql -U walking_together walking_together
```

## 7. Connect Android Release Build
Set `API_BASE_URL=https://api.yourdomain.com/api/v1/` and `WS_BASE_URL=https://api.yourdomain.com` in your `.env` (or CI build secrets) before building the release APK/AAB.
