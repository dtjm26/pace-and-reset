---
marp: true
title: Pace & Reset — Milestone 1
paginate: true
---

# Pace & Reset
### Milestone 1: Sign in → Save Run → MySQL → History

A running tracker (sleep comes later). This milestone is one vertical slice,
built and verified end to end.

---

## Scope of Milestone 1

**In**
- Seeded demo account (hashed password); no registration yet
- Sign in with a server-side, expiring, revocable session
- Save a run: date, distance (km), duration (min)
- Persist in MySQL; History shows only your own runs

**Out (roadmap)**
- Sleep logging + sleep agent, edit/delete runs, goals
- Ollama chat, JWT, cloud deployment

---

## Architecture

```
Android (Kotlin, XML, Retrofit, RecyclerView)
        │  HTTP + bearer token
        ▼
ASP.NET Core Web API (.NET 10, controllers, Dapper, MySqlConnector)
        │  parameterised SQL
        ▼
MySQL  (database: pace_and_reset)
```

- Emulator → host via `10.0.2.2:5273`
- API → MySQL over TCP `127.0.0.1`

---

## The stack, concretely

| Layer | Choice |
|-------|--------|
| API | .NET 10, controllers, **Dapper**, **MySqlConnector** |
| Auth | PBKDF2 (`PasswordHasher`); opaque 64-hex token, 7-day expiry, revocable |
| DB | MySQL `pace_and_reset`: `users`, `sessions`, `runs` |
| App | Kotlin, XML + ViewBinding, **Retrofit** + Moshi, **RecyclerView** |
| Build | AGP 8.7.3, Gradle 8.11.1, Kotlin 2.0.21, compileSdk 36, minSdk 26 |

---

## API surface

| Method | Route | Auth | Result |
|--------|-------|------|--------|
| GET | `/health` | none | liveness |
| POST | `/auth/login` | none | `{token, expiresAt, user}` |
| POST | `/auth/logout` | bearer | 204, revokes session |
| GET | `/runs` | bearer | your runs, newest first |
| POST | `/runs` | bearer | 201, created run |

Session token flows as `Authorization: Bearer <token>`. `[RequireSession]`
resolves it to a user id; expired/revoked → 401.

---

## Data model

```sql
users(id, email UNIQUE, display_name, password_hash, created_at)
sessions(id, token UNIQUE, user_id FK, created_at, expires_at, revoked_at)
runs(id, user_id FK, run_date, distance_km, duration_min, created_at)
```

- Runs are scoped by `user_id` — History can only show your own data.
- Pace is **derived in the app** (min/km), not stored.

---

## Verified flow (not a claim — it ran)

On a `Pixel_9` emulator against the API + MySQL:

1. **Sign in** with the demo account → History screen.
2. **Save Run** via the "+" dialog → "Run saved" toast, row appears on top.
3. **MySQL** holds the rows (demo user `user_id = 1`):
   - `2025-12-09 — 6.00 km — 38 min`  ← the required run
   - `2026-12-10 — 8.00 km — 50 min`  ← saved in-app during the test
4. **Restart** the app → still signed in (token persisted), run still shown.
   Sign out → the same token is then rejected with **401**.

---

## What we hit along the way

- **Homebrew installed .NET 11**, not 10. Switched to the official
  `dotnet-install.sh --channel 10.0`.
- **JDK 25 broke Gradle** (bare version error). Built with **JDK 21**.
- **Local MySQL was socket-only + password unknown**, so we used the
  **Docker fallback** on host port **3307** (local DBs untouched).
- **Login 500**: validation attributes must sit on record constructor params,
  not the generated property. Fixed.
- **Toolbar overlapped the status bar**: fixed with `AppBarLayout` + insets.

Each was found by actually building and running, not by assuming.

---

## Roadmap

- Sleep logging and the optional sleep agent
- Edit/delete runs; running goals
- User registration in the app
- JWT as an optional auth mode
- Local Ollama chat

No cloud deployment or OpenAI key needed for Milestone 1.

---

# Thank you

Run it yourself: `docs/TEAM_GUIDE.md` has the exact commands, ports, and
credentials for the demo account.
