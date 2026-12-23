# Grafana alert email (Gmail SMTP)

Alert **Test notification failed / SMTP not configured** means your **host Grafana** has no mail settings. **Explore (Loki/Tempo) does not need SMTP.**

## Quick fix

1. Create a Gmail **App password** (2FA required).
2. Apply config from [`config/grafana/`](../config/grafana/README.md):
   - **Docker:** `config/grafana/smtp-gmail.env.example` → `smtp-gmail.env`
   - **ini:** `config/grafana/grafana-smtp-gmail.ini.example` → your `grafana.ini` `[smtp]` section
3. Restart Grafana.
4. **Alerting → Contact points → Test** again.

Gmail values:

```
host=smtp.gmail.com:587
startTLS_policy=MandatoryStartTLS
user / from_address = you@gmail.com
password = 16-char app password
```