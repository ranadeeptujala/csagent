# Grafana (host) — Gmail SMTP for alert emails

csagent does **not** bundle Grafana. Use your install at **http://localhost:3000/a/grafana**, or the optional Compose file here.

## Gmail setup (required for Email contact points)

1. Turn on **2-Step Verification** on the Google account.
2. Create an **App password**: Google Account → Security → App passwords → Mail → copy 16 characters.
3. Configure Grafana (pick one method below).
4. In Grafana: **Alerting → Contact points → Email → Test**.

Use the **app password**, not your normal Gmail password.

| Setting | Value |
|---------|--------|
| Host | `smtp.gmail.com:587` |
| StartTLS | `MandatoryStartTLS` |
| User / From | your full `@gmail.com` address |

## Method A — Environment variables (Docker Grafana)

```bash
cd config/grafana
cp smtp-gmail.env.example smtp-gmail.env
# edit smtp-gmail.env — GRAFANA_SMTP_USER, GRAFANA_SMTP_PASSWORD, from address
```

If Grafana already runs in Docker, add to that container:

```yaml
env_file:
  - /path/to/csagent/config/grafana/smtp-gmail.env
```

Or pass the same `GF_SMTP_*` variables in your existing compose/stack.

Restart Grafana, then test the email contact point.

## Method B — `grafana.ini`

Copy `[smtp]` from `grafana-smtp-gmail.ini.example` into your `grafana.ini`, set `user`, `password`, `from_address`, restart Grafana.

Do not commit real passwords; use env vars when possible (`GF_SMTP_PASSWORD` overrides ini).

## Method C — Optional Grafana container from this repo

Only if nothing is using host port **3000**:

```bash
cd config/grafana
cp smtp-gmail.env.example smtp-gmail.env   # edit
docker compose -f docker-compose.grafana-smtp.yml up -d
```

Add datasources in the UI:

- Loki → `http://host.docker.internal:3100`
- Tempo → `http://host.docker.internal:3200`

## Troubleshooting

| Error | Fix |
|-------|-----|
| SMTP not configured | Enable `[smtp]` or `GF_SMTP_ENABLED=true` and restart |
| Authentication failed | App password + 2FA; check user is full email |
| Connection refused | Use port **587**, not 465, unless you switch TLS settings |
| Test works, no mail | Check spam; `from_address` must match Gmail account |

See also: `docs/GRAFANA_TRACES.md` (Loki/Tempo, no SMTP required for Explore).