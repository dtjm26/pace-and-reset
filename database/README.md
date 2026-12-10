# Database — Pace & Reset

MySQL database `pace_and_reset`. These scripts create a **separate** database and
leave any existing databases untouched.

## Option A — use the local MySQL server (preferred)

A MySQL 9.x server is installed at `/usr/local/mysql` on this Mac. Create the
schema (replace `<user>` with an account that can create databases, e.g. `root`):

```bash
/usr/local/mysql/bin/mysql -u <user> -p < database/01_schema.sql
```

The API seeds the demo user on startup, so you do not need `02_seed.sql`.

### Enabling TCP for the Android emulator
The Android emulator reaches the host at `10.0.2.2`, which requires MySQL to
listen on **TCP 3306**. On this machine MySQL currently answers only on its unix
socket (no TCP listener on 3306). If `GET /runs` from the emulator fails to reach
the DB, confirm MySQL is bound to TCP:

```bash
# Check whether anything listens on TCP 3306
lsof -iTCP:3306 -sTCP:LISTEN
```

If nothing listens, ensure `my.cnf` does **not** contain `skip-networking` and
that `bind-address = 127.0.0.1` (or `0.0.0.0`), then restart the server. The API
itself connects to `127.0.0.1:3306`, so the API runs on the host regardless; the
TCP requirement is for the DB connection from the API process.

## Option B — Docker fallback

If you prefer an isolated MySQL, use the Compose file:

```bash
cp .env.example .env     # then edit MYSQL_ROOT_PASSWORD / MYSQL_PASSWORD
docker compose -f database/docker-compose.yml up -d
# schema is applied automatically from 01_schema.sql on first start
```

The container publishes `3306` on the host, which the API connects to at
`127.0.0.1:3306`.

## Files
- `01_schema.sql` — creates the database and the `users`, `sessions`, `runs` tables.
- `02_seed.sql` — optional manual seed (placeholder hash; see the file).
- `docker-compose.yml` — fallback MySQL in Docker.

## Credentials
Never commit real credentials. The API reads the connection string from
environment variables / user-secrets (see `api/README.md`). Docker reads from a
local `.env` that is git-ignored.
