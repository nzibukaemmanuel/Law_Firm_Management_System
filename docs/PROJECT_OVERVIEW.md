# Lexora - Project Overview
**Manage with clarity. Practice with confidence.**

Lexora is a Law Firm Management System for a large law firm (20+ lawyers, single office) in Rwanda. Web + mobile, English first, cloud hosted. It replaces Excel and paper records with one secure platform covering clients, matters, documents, hearings, tasks, billing, communications, reporting and administration.

| Item | Decision |
|---|---|
| Frontend | Angular (standalone, signals, lazy routes), Tailwind CSS |
| Mobile | Ionic Angular + Capacitor (Phase 6) |
| Backend | Java 21, Spring Boot 4, modular monolith |
| Data | PostgreSQL 17, Redis, private S3-compatible storage (Phase 3) |

## Repository layout
```
backend/    Spring Boot modular monolith (Maven wrapper included)
frontend/   Angular web app
mobile/     Ionic + Capacitor app (Phase 6)
docs/       Project documentation
docker-compose.yml   Local PostgreSQL + Redis
```

## Run locally
```
copy .env.example .env            # then set local secrets
docker compose up -d              # PostgreSQL :5433, Redis :6380
cd backend  && ./mvnw spring-boot:run     # API on :8081 (SERVER_PORT to override)
cd frontend && npm install && npx ng serve  # http://localhost:4200 (proxies /api to :8081)
```

If something else on your machine already uses port 8081, run the API on another port (`SERVER_PORT=8085`) and tell the web app where it is with `LEXORA_API` (read by `frontend/proxy.conf.js`; default `http://localhost:8081`):

```
# PowerShell
$env:LEXORA_API = "http://localhost:8085"; npx ng serve
# bash
LEXORA_API=http://localhost:8085 npx ng serve
```
Load `.env` values into your shell before starting the backend. Required secrets: `JWT_SECRET`, `ENCRYPTION_KEY` and, for the first start, `BOOTSTRAP_ADMIN_EMAIL` / `BOOTSTRAP_ADMIN_PASSWORD` (see `.env.example`). With `SPRING_PROFILES_ACTIVE=dev` invite and reset links are printed in the API log. Swagger UI: `http://localhost:8081/api/v1/swagger-ui.html`.

Host ports 5433/6380/8081 are deliberately non-default to avoid clashes with software commonly installed on developer machines.