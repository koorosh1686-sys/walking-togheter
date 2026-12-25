# Walking Together — Production VPS Deployment Guide

Deployment runbook for the existing Ubuntu 24.04 VPS (`195.248.242.204`) serving `https://api.walkingtogether.ir` with NestJS, PostgreSQL 16, Redis 7, Socket.IO (`/ws` over `/socket.io/`), Nginx, Let's Encrypt TLS, Firebase Admin SDK (`walking-togheter`), and LiveKit Cloud.

## 1. Prerequisites (Verified DNS)
- `walkingtogether.ir` → `195.248.242.204`
- `www.walkingtogether.ir` → `195.248.242.204`
- `api.walkingtogether.ir` → `195.248.242.204`
- Ports `80/tcp` and `443/tcp` open in UFW / provider firewall (do **not** close your SSH port).

```bash
sudo ufw allow OpenSSH
sudo ufw allow 80/tcp
sudo ufw allow 443/tcp
sudo ufw status
```

## 2. Production `.env` (Server-Only Secrets — NEVER commit to Git!)
In `/path/to/walking-togheter/backend`:
```bash
chmod 600 .env
```
Confirm these production values are set (without printing secrets to logs):
- `NODE_ENV=production`
- `PORT=3000`
- `API_PREFIX=api/v1`
- `CORS_ORIGINS=https://walkingtogether.ir,https://www.walkingtogether.ir,https://api.walkingtogether.ir`
- `POSTGRES_USER`, `POSTGRES_PASSWORD`, `POSTGRES_DB` (strong random password)
- `JWT_ACCESS_SECRET`, `JWT_REFRESH_SECRET` (distinct, min 32 chars; e.g., `openssl rand -hex 48`)
- `FIREBASE_PROJECT_ID=walking-togheter`
- `FIREBASE_CLIENT_EMAIL`, `FIREBASE_PRIVATE_KEY` (or `GOOGLE_APPLICATION_CREDENTIALS`)
- `LIVEKIT_URL`, `LIVEKIT_API_KEY`, `LIVEKIT_API_SECRET` (server-side only)

## 3. Initial TLS Certificate (Let's Encrypt) + Nginx
Create webroot directory and issue certificate cleanly:
```bash
sudo mkdir -p /var/www/certbot
sudo certbot certonly --webroot -w /var/www/certbot -d api.walkingtogether.ir --agree-tos --email koorosh1686@gmail.com --non-interactive
```
If ports 80/443 are not serving webroot yet, run standalone briefly:
```bash
sudo certbot certonly --standalone -d api.walkingtogether.ir --agree-tos --email koorosh1686@gmail.com --non-interactive
```
Enable automatic renewal reload hook:
```bash
echo '0 3 * * * root certbot renew --quiet --deploy-hook "docker exec walking-together-nginx nginx -s reload"' | sudo tee /etc/cron.d/certbot-walking-together
```

## 4. Start Production Stack (API + Postgres + Redis + Nginx)
From `backend/`:
```bash
docker compose --profile production up -d --build
docker compose --profile production ps
```
The API container automatically runs `./node_modules/.bin/prisma migrate deploy && node dist/main` on boot.

## 5. External Verification Checklist
```bash
# HTTP -> HTTPS redirect
curl -sS -I http://api.walkingtogether.ir/api/v1/health | head -n 5

# HTTPS health check (real NestJS endpoint: HealthController)
curl -fsS https://api.walkingtogether.ir/api/v1/health

# Swagger docs
curl -sS -I https://api.walkingtogether.ir/api/v1/docs | head -n 5

# TLS certificate expiry
echo | openssl s_client -servername api.walkingtogether.ir -connect api.walkingtogether.ir:443 2>/dev/null | openssl x509 -noout -dates -subject
```

## 6. Deploy Firestore Security Rules
From an authenticated Firebase CLI environment:
```bash
firebase deploy --only firestore:rules --project walking-togheter
```

## 7. Daily PostgreSQL Backups
```bash
mkdir -p /backups
docker exec walking-together-postgres pg_dump -U walking_together walking_together | gzip > /backups/wt_$(date +%F).sql.gz
```
