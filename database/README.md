# Database — Pace & Reset

MySQL database `pace_and_reset`. These scripts create a **separate** database and
leave any existing databases untouched.

The simplest setup is the root `compose.yaml`, which runs MySQL with the rest of
the app and applies every script to a new database. See
[docs/docker-setup.md](../docs/docker-setup.md). Use the options below only if you
want MySQL on its own.

## Option A — use a local MySQL server

For a **new** database, run the schema and every migration in number order
(replace `<user>` with an account that can create databases, e.g. `root`). Run
this from the repository root:

```bash
cat database/01_schema.sql database/0[3-7]_*.sql | mysql -u <user> -p
```

If `mysql` is not on your PATH, use its full path, such as
`/usr/local/mysql/bin/mysql`. The API seeds the demo users on startup, so you do
not need `02_seed.sql`.

### Enabling TCP for the Android emulator
The Android emulator reaches the host at `10.0.2.2`, which requires MySQL to
listen on **TCP 3306**. On this machine MySQL currently answers only on its unix
socket (no TCP listener on 3306). If `GET /activities` from the emulator fails to reach
the DB, confirm MySQL is bound to TCP:

```bash
# Check whether anything listens on TCP 3306
lsof -iTCP:3306 -sTCP:LISTEN
```

If nothing listens, ensure `my.cnf` does **not** contain `skip-networking` and
that `bind-address = 127.0.0.1` (or `0.0.0.0`), then restart the server. The API
itself connects to `127.0.0.1:3306`, so the API runs on the host regardless; the
TCP requirement is for the DB connection from the API process.

## Option B — MySQL only, in Docker

Run this from the repository root:

```bash
cp database/.env.example database/.env   # then set the two passwords
docker compose -f database/docker-compose.yml up -d
```

All scripts except the optional `02_seed.sql` run automatically the first time.
The API connects at `127.0.0.1:3307`. The root `compose.yaml` uses the same port
and data volume, so don't run both at once.

## Updating an existing database

MySQL in Docker runs the scripts only when its volume is empty. If your database
is older than a script, features fail with errors such as
`Table 'pace_and_reset.food_logs' doesn't exist` or
`Unknown column 'goal_type'`.

With the root `compose.yaml` running, apply the migrations from the repository
root (on Windows, use Git Bash):

```bash
for f in database/0[3-7]_*.sql; do
  docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql -u"$MYSQL_USER"' < "$f"
done
```

For a local server, use
`cat database/0[3-7]_*.sql | mysql -u <user> -p`.

Scripts `03` to `07` keep existing data and are safe to run again. Don't re-run
`01_schema.sql` on a database that has already been migrated.

## Files

| File | What it adds |
|------|--------------|
| `01_schema.sql` | The database, `users`, `sessions` and `runs` |
| `02_seed.sql` | Optional manual seed (placeholder hash; see the file) |
| `03_milestone2_activities.sql` | Turns `runs` into `activities` for runs and sleep |
| `04_milestone3_chat.sql` | `chat_interactions` |
| `05_milestone4_goals.sql` | Running goal and race date on `users` |
| `06_milestone6_sleep_agent.sql` | Sleep target on `users`, and `sleep_recommendations` |
| `07_food_log.sql` | `food_logs`: meals with calories and optional macros |
| `docker-compose.yml` | MySQL on its own in Docker |

## Credentials
Never commit real credentials. The API reads the connection string from
environment variables / user-secrets (see `api/README.md`). Docker reads from a
local `.env` that is git-ignored.
