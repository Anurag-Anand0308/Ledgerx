# Deployment Guide — AWS EC2 (LedgerX)

> Educational single-node deployment blueprint using Docker Compose (`docker-compose.full.yml`).  
> **Never** deploy LedgerX with default dev passwords or simulated-funds flags exposed as real banking services.

---

## 1. Instance Sizing

- **Recommended baseline (demo / portfolio):** `t3.small` or `t3.medium` (Ubuntu 24.04 LTS, 2 vCPU, 2–4 GB RAM, 30 GB gp3 EBS).
- Note: Kafka + PostgreSQL + Redis + Spring Boot + Prometheus + Grafana comfortably fit on **4 GB RAM (`t3.medium`)**. On `t3.small` (2 GB), keep `KAFKA_ENABLED=false` and `REDIS_ENABLED=false` or disable Prometheus/Grafana.

---

## 2. EC2 Security Group (Firewall)

| Port | Source | Purpose |
|---|---|---|
| `22` | Your IP only | SSH administration |
| `80` / `443` | `0.0.0.0/0` | Public HTTPS entrypoint (Nginx / Caddy / ALB) |
| `5432`, `6379`, `9092`, `8080`, `9090`, `3000` | **Blocked publicly** | Bound to `127.0.0.1` inside `docker-compose.full.yml` |

Access Grafana (`3000`) and Prometheus (`9090`) securely via SSH port forwarding:
```bash
ssh -L 3000:127.0.0.1:3000 -L 9090:127.0.0.1:9090 ubuntu@<EC2_PUBLIC_IP>
```

---

## 3. Secrets & Production Environment

Generate a strong random `JWT_SECRET` (>= 32 bytes):
```bash
openssl rand -base64 48
```

Store secrets in `/opt/ledgerx/.env` with `chmod 600` (or fetch from AWS Systems Manager Parameter Store):
```env
SPRING_PROFILES_ACTIVE=prod
POSTGRES_DB=ledgerx
POSTGRES_USER=ledgerx_app
POSTGRES_PASSWORD=<strong-db-password>
JWT_SECRET=<generated-base64-secret>
FRONTEND_ORIGIN=https://<your-domain>
REDIS_ENABLED=true
KAFKA_ENABLED=true
GRAFANA_ADMIN_PASSWORD=<strong-grafana-password>
ADMIN_BOOTSTRAP_ENABLED=true
ADMIN_BOOTSTRAP_EMAIL=admin@<your-domain>
ADMIN_BOOTSTRAP_MOBILE=9000000000
ADMIN_BOOTSTRAP_FULL_NAME=LedgerX Admin
ADMIN_BOOTSTRAP_PASSWORD=<strong-admin-password>
```

Notice in `prod` profile (`application-prod.yml`):
- `refresh_cookie_secure: true` (requires HTTPS!).
- Swagger UI and OpenAPI docs are disabled (`enabled: false`).
- `X-Mock-Gateway-Outcome` simulation header is strictly ignored.
- Actuator health details are hidden (`show-details: never`).

---

## 4. TLS Termination & Reverse Proxy

Place Caddy or Nginx + Certbot in front of `ledgerx-frontend` (`127.0.0.1:8088`) or terminate TLS at an AWS Application Load Balancer (ACM certificate). Ensure `X-Forwarded-Proto: https` is forwarded cleanly.

---

## 5. Launch & Smoke Test

```bash
cd /opt/ledgerx
docker compose -f docker-compose.full.yml up --build -d
docker compose -f docker-compose.full.yml ps
curl -fsS http://127.0.0.1:8080/actuator/health/readiness
```

Post-deploy checks:
1. Verify `http://<your-domain>/actuator/prometheus` returns `403` externally (blocked by `nginx.conf`).
2. Verify Swagger UI is disabled in `prod`.
3. Sign in as `ADMIN` and trigger `POST /api/v1/admin/reconciliation/run` (`MATCHED`, `discrepanciesFound: 0`).

---

## 6. PostgreSQL Backup & Restore

```bash
# Backup (schedule via cron + upload encrypted copy to S3)
docker exec ledgerx-postgres pg_dump -U ledgerx_app ledgerx | gzip > ledgerx_$(date +%F).sql.gz

# Restore
gunzip -c ledgerx_YYYY-MM-DD.sql.gz | docker exec -i ledgerx-postgres psql -U ledgerx_app -d ledgerx
```
