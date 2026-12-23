# CS Agent UI (React)

Questionnaire on **port 6789**; proxies `/api/*` to csagent on **8080**.

## Run

```bash
cd ui
npm install
npm run dev
```

Open http://localhost:6789

**Nginx (UI + API on one port):** from repo root, run csagent on :8080 then:

```bash
docker compose -f docker-compose.nginx.yml up -d --build
```

Open http://localhost:8088

**Five-step questionnaire:** (1) context → (2) HITL (default **full**) → (3) question → (4) approve tools + **draft answer** → (5) sent. After you approve the reply, the UI moves to **Sent**; use **Next ticket** to start again. Restart csagent after backend changes (`app.agent.hitl.enabled=true`).

Use `npm run dev` while developing. Hard-refresh after UI changes.

## Build

```bash
npm run build
npm run preview   # static build, still port 6789 + API proxy
```

Start `mvn spring-boot:run` in the project root before submitting tickets.