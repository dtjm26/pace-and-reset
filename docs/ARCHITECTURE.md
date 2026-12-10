# Pace & Reset — Architecture Plan

Pace & Reset tracks running and, later, sleep. This document describes the whole
intended system and marks what Milestone 1 actually builds. Everything outside
Milestone 1 is roadmap only.

## System overview

```
┌─────────────────────────┐        HTTPS/HTTP (JSON)        ┌──────────────────────────┐
│  Android app (Kotlin)    │  ───────────────────────────>  │  ASP.NET Core Web API     │
│  XML layouts, ViewBinding│   Retrofit + OkHttp             │  Controllers + Dapper      │
│  RecyclerView History    │  <───────────────────────────  │  MySqlConnector            │
└─────────────────────────┘        session token            └────────────┬─────────────┘
                                                                          │ SQL
                                                                          ▼
                                                                ┌──────────────────┐
                                                                │  MySQL 9.x        │
                                                                │  db: pace_and_reset│
                                                                └──────────────────┘
```

- Emulator reaches the host machine at `10.0.2.2`. The API listens on the host;
  the app's base URL is `http://10.0.2.2:<port>/`.
- The API talks to MySQL over TCP `127.0.0.1:3306`.

## Components

### 1. Database (`database/`)
- MySQL database `pace_and_reset`, created separately so existing databases are
  left untouched.
- Tables (Milestone 1):
  - `users` — seeded demo account, hashed password.
  - `sessions` — server-side, expiring, revocable tokens.
  - `runs` — one row per saved run, owned by a user.
- Plain SQL scripts run in order. No ORM migrations framework in M1; the scripts
  are the source of truth and are reproducible by hand.

### 2. API (`api/`) — ASP.NET Core Web API on .NET 10
- Controllers (not minimal APIs), as specified.
- **Dapper** for queries, **MySqlConnector** as the ADO.NET driver.
- Password hashing: ASP.NET Core `PasswordHasher<T>` (PBKDF2). The seed password
  is hashed; plaintext is never stored.
- Sessions: opaque random token (not JWT). Stored in `sessions` with an
  `expires_at` and a `revoked_at`. Sent by the client as `Authorization: Bearer <token>`.
  A small middleware/filter resolves the token to a user and rejects expired or
  revoked tokens. This is the "simple expiring, revocable server-side session".
- Config and secrets via `appsettings.json` + environment variables /
  user-secrets. Real credentials are never committed.

### 3. Android app (`android/`) — Kotlin
- XML layouts + ViewBinding (no Compose, no Jetpack Navigation requirement).
- **Retrofit** (+ Moshi/Gson converter, OkHttp logging) for the API.
- Screens in M1:
  - **Sign in** — email + password, calls `POST /auth/login`, stores the token.
  - **History** — `RecyclerView` listing the signed-in user's runs
    (`GET /runs`), plus a form/dialog to save a run (`POST /runs`).
- Token stored in `EncryptedSharedPreferences` (or plain SharedPreferences as a
  documented fallback) so it survives an app restart.

## API surface (Milestone 1)

| Method | Route           | Auth   | Body / result |
|--------|-----------------|--------|---------------|
| POST   | `/auth/login`   | none   | `{email,password}` -> `{token, expiresAt, user}` |
| POST   | `/auth/logout`  | bearer | revokes current session -> 204 |
| GET    | `/runs`         | bearer | list the caller's runs, newest first |
| POST   | `/runs`         | bearer | `{date, distanceKm, durationMin}` -> created run |
| GET    | `/health`       | none   | liveness check |

Run fields: `date` (DATE), `distanceKm` (decimal), `durationMin` (int). Pace is
derived later, not stored.

## Data model (Milestone 1)

```
users(id PK, email UNIQUE, display_name, password_hash, created_at)
sessions(id PK, token UNIQUE, user_id FK, created_at, expires_at, revoked_at NULL)
runs(id PK, user_id FK, run_date, distance_km, duration_min, created_at)
```

`runs.user_id` scopes History: `GET /runs` returns only rows for the
authenticated user.

## Security notes
- Passwords hashed with PBKDF2 via `PasswordHasher`. No plaintext at rest or in logs.
- Session tokens are random 256-bit values, compared as opaque strings.
- Credentials (DB password) come from environment / user-secrets, not Git.
  `.gitignore` excludes `appsettings.*.local.json`, `.env`, and build outputs.
- Parameterised SQL everywhere via Dapper (no string concatenation).

## Verification plan (Milestone 1 acceptance)
1. Create `pace_and_reset` DB and tables; seed the demo user.
2. Run the API; hit `/health`, then `/auth/login` with the demo account.
3. From the Android emulator: sign in, save a **6 km run in 38 minutes**.
4. Restart the app; sign in again if required; confirm the run shows in History.
5. Confirm the row exists in MySQL and is scoped to the demo user.

A check is only reported as passed if it actually ran. Blocked checks (missing
credentials, no TCP, uninstalled tools) are reported as blocked.

## Roadmap (NOT in Milestone 1)
- Sleep logging and the sleep agent.
- Remaining CRUD (edit/delete runs), running goals.
- User registration from the app.
- JWT as an optional auth mode.
- Local Ollama chat.
- No cloud deployment and no OpenAI key in this milestone.
