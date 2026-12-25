---
marp: true
title: Pace & Reset
paginate: true
---

# Pace & Reset
### Milestones 1 & 2

A running and sleep tracker. Milestone 1 built the first vertical slice;
Milestone 2 adds full CRUD for runs and sleep, with per-user ownership. Both
were built and verified end to end on the emulator against real MySQL.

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

# Milestone 2
### Runs + Sleep CRUD, filters, ownership

One record log becomes two types with full create/read/update/delete, scoped
per user.

---

## Smallest migration: `runs` → `activities`

Metadata-only, preserves every Milestone 1 run row:

```
+ type VARCHAR(10) DEFAULT 'run'   (existing rows -> 'run')
~ distance_km -> NULL allowed       (sleep has no distance)
run_date  -> activity_date
runs      -> activities             (table rename)
```

```
activities(id, user_id, type, activity_date, distance_km NULL,
           duration_min, created_at)
```

Idempotent: re-running reports "skip: already migrated".

---

## API — one resource, scoped to the user

| Method | Route | Notes |
|--------|-------|-------|
| GET | `/activities?type=` | caller's records; filter run/sleep |
| GET | `/activities/{id}` | 404 if not yours |
| POST | `/activities` | `{type,date,distanceKm?,durationMin}` |
| PUT | `/activities/{id}` | full update; 404 if not yours |
| DELETE | `/activities/{id}` | 204; 404 if not yours |

Update/delete use `WHERE id = @id AND user_id = @userId`. Runs need a positive
distance; sleep must omit it (400 otherwise). Two seeded accounts for ownership
tests.

---

## Android — History for both types

- **All / Runs / Sleep** filter chips (sent as `?type=`)
- "+" asks run or sleep; one shared dialog (distance hidden for sleep)
- Tap a row → **Edit** or **Delete**; delete asks to confirm
- Runs show distance + pace; sleep shows `Hh MMm`

---

## Verified on the emulator (real MySQL)

- Sign in; M1 runs preserved after the migration — **passed**
- Create / edit / delete **both** run and sleep — **passed**
- All/Runs/Sleep filters — **passed**
- Delete confirmation (confirm deletes, dismiss keeps) — **passed**
- Restart app → still signed in, records + edits intact — **passed**
- **Ownership**: user 2's list empty; GET/PUT/DELETE on user 1's record return
  404; user 2's own record invisible to user 1 — **passed**
- Sign-in / logout recheck (logout revokes session) — **passed**

Nothing is reported as passing that was not actually run.

---

# Milestone 3
### Assistant chatbot (local Ollama)

Ask a wellness question in the app; get a reply from a local LLM, saved per user.
No cloud API, no key.

---

## How it fits together

```
AssistantActivity (Kotlin) --Retrofit POST /chat--> ChatController (C#)
    -> ChatService --HttpClient--> Ollama (qwen3:4b, localhost:11434)
    -> INSERT chat_interactions (MySQL)
    -> { reply, model } --> shown on screen
```

- Authenticated like everything else: `[RequireSession]`, scoped to the user.
- Short system prompt: general running/sleep/wellness; no diagnoses or treatment.
- The user's stored records are **not** attached to the prompt.
- Backend-configurable: `Ollama:BaseUrl`, `Model`, `TimeoutSeconds`.

---

## Data + error handling

- New table `chat_interactions(id, user_id, question, reply, model, created_at)`.
- Migration `04_milestone3_chat.sql` is `CREATE TABLE IF NOT EXISTS` — safe on the
  existing Docker volume and on a fresh DB; existing data preserved.
- Only **successful** exchanges are saved.
- Model down / timeout → `503 { retryable: true }`; the app shows a retry message
  and keeps the question so Send retries it.

---

## Verified on the emulator (real Ollama + MySQL)

- Ask a wellness question → **real reply** on screen — **passed**
- Loading state ("Thinking…"), then reply — **passed**
- Question + reply + correct `user_id` in MySQL — **passed**
- Stop Ollama → app shows retry message, nothing saved — **passed**
- Restart Ollama → retry returns a reply and saves it — **passed**
- Sign-in / logout recheck; one Run and one Sleep CRUD — **passed**
- Existing Milestone 1–2 data preserved — **passed**

**Response times on this Mac (qwen3:4b):** cold first ≈ 14 s; warm follow-ups
≈ 17–21 s (varies with reply length).

---

# Milestone 4
### Graphite Mint UI + running goals

Three persistent tabs, a records-driven Overview, and a per-user goal — built on
the verified `ca-baseline-m3` tag.

---

## Navigation + Overview

- **Bottom tabs**: Overview · History · Assistant (Assistant directly reachable).
- Sign out in each tab's account menu.
- **Overview** from the user's own records (this week, Mon–Sun):
  - distance this week, runs this week
  - average sleep this week (logged entries only; "No sleep logged" when none)
  - latest entry (all-time), current goal
- Prominent **Log activity** button opens the Run/Sleep add flow.
- Overview refreshes after create, edit, and delete.

---

## Running goal

- One picker: General running, 5 km, 10 km, Half marathon, Full marathon.
- Default General running; optional race date (save and clear).
- Stored per user on the `users` row (`GET/PUT /goal`), scoped by session.
- Changing the goal preserves all existing records.
- `05_milestone4_goals.sql` adds the columns; safe on the existing volume and a
  fresh setup.

---

## Graphite Mint

- Mint for primary actions, lavender for sleep, graphite ink.
- Subtle track lines on the sign-in screen.
- Simple XML layouts, no charts this milestone.

---

## Verified on the emulator (real MySQL + Ollama)

- Tabs, Log activity, and Sign out placement — **passed**
- Overview stats matched the DB; outside-week record excluded — **passed**
- "No sleep logged" empty state (user2) — **passed**
- Overview refreshed after create (12.70→15.70 km) and delete (back to 12.70) — **passed**
- Goal picker + optional race date; persists after relaunch — **passed**
- Goal isolated by account; records preserved on goal change — **passed**
- Sign in, logout, History, Assistant via new nav — **passed**

---

---

# Milestone 5
### JWT authentication

Login now issues a **signed, short-lived JWT**; the sign-in screen, password
check, and demo users are unchanged.

---

## How the JWT is secured

- ASP.NET Core **JWT bearer** validates signature, issuer, audience, expiry.
- Each JWT carries a `sid` claim tied to a server-side **session row**.
- **Logout revokes that session**, so the same JWT is rejected immediately —
  even before it expires.
- User identity resolved from the validated token; account isolation preserved
  for activities, goals, and chat.
- Signing key lives in user-secrets / env var, never in Git.
- Android keeps `Authorization: Bearer`; a missing/expired/rejected token (incl.
  an old opaque token) clears the local session and returns to Sign in.

---

## Verified (Pixel_9 + Docker MySQL + Ollama)

- Valid JWT → 200; missing / modified / expired / revoked → **401**
- Old opaque token from the previous build → 401 → app returns to Sign in
- Logout → same JWT rejected immediately
- Account isolation holds (user2 cannot reach user1's data)
- Run + Sleep CRUD regression and one real Ollama reply stored under the user
- Android: sign in, History, Assistant, sign out, reopen; session persists
  while valid
- API build, Android build, Android lint all pass

---

# Illustrated walkthrough
### Real Pixel 9 screenshots (commit `f6e575b`)

Full set + redacted backend evidence: **docs/VERIFIED_FEATURES.md**.

---

## Overview — Graphite Mint dashboard

![h:520](screenshots/10_overview_after_change.png)

Weekly distance, run count, average sleep, latest entry, current goal — refreshes
after every record change.

---

## Logging a Run and Sleep

![h:500](screenshots/07_create_run_editor.png) ![h:500](screenshots/08_create_sleep_editor.png)

Run editor (distance + duration); Sleep editor (duration only, no distance).

---

## History — list and filters

![h:520](screenshots/09_history_all_after_create.png) ![h:520](screenshots/12_history_filter_sleep.png)

All / Runs / Sleep filters; records persist across relaunch.

---

## Assistant — reply, retry, recover

![h:460](screenshots/20_assistant_reply.png) ![h:460](screenshots/21_assistant_retry_unavailable.png) ![h:460](screenshots/22_assistant_retry_success.png)

Real local-Ollama reply · unavailable (question retained) · success after retry.

---

## JWT evidence (compact)

```
valid JWT    -> 200
missing      -> 401
modified     -> 401
expired      -> 401
old opaque   -> 401
logout       -> 204 ; same JWT reused -> 401 (revoked immediately)
isolation    -> user2 GET/PUT/DELETE of user1 record = 404 ; user2 list = 0
```
Captured live on `f6e575b`. Tokens, keys, and credentials redacted.

---

# Milestone 6
### Graphite Mint redesign + Analyse My Sleep agent

Two separate commits on `feature/graphite-mint-sleep-agent`:
**Part 1** — a dark Graphite Mint redesign of all six screens.
**Part 2** — a local tool-calling agent that analyses sleep.

---

## Part 1 — dark Graphite Mint

- `Theme.Material3.Dark.NoActionBar`; graphite surfaces, mint primary, lavender
  sleep accent, light text.
- Reusable component styles (card, stat, section title, primary button, chip,
  text field) in `styles.xml`; one dark palette in `colors.xml`.
- All six screens rebuilt to the mockup: Sign in, Overview, History, Add/Edit,
  Goal picker, Assistant.
- "1 run" vs "3 runs" fixed with an Android **plural** resource.
- Screenshots captured at commit `c38ffdc` (`docs/screenshots/graphite_01..06`).

---

## Part 2 — how the agent is wired

```
Android ─(user JWT)─► .NET API ─(user JWT + loopback URL)─► Python agent ─► Ollama qwen3:4b
                         ▲                                      │
                         └──── tool callbacks carry the JWT ─────┘
```

- **.NET owns identity, access, and the DB.** It forwards the *user's own* bearer
  to the local Python/FastAPI agent.
- The agent runs a **bounded loop**; the **model chooses** which of three tools
  to call. Each call is an authenticated callback — **the model never sees a
  user id.**
- Three tools: `get_sleep_goal`, `get_sleep_records` (bounded window, optional
  more history), `save_sleep_recommendation` (one general-wellness suggestion).
- **At most one recommendation per analysis**; a retry reuses the row, never
  duplicates. General wellness only — no goals/settings/reminders, no diagnosis.

---

## Part 2 — two real outcomes (live Ollama)

**Below target** → the model calls `get_sleep_goal` → `get_sleep_records` →
`save_sleep_recommendation`; one owned row written; the app shows
**RECOMMENDATION SAVED** with the tool-call trace.

**Target met** → the model reads the goal and records, calls **no** save tool;
the recommendation count is unchanged; the app shows **YOU'RE ON TRACK**.

The nightly target is editable in the app; lowering it flips the same user from
"saved" to "on track" — a personal demo target, not medical advice.

---

## Part 2 — verified (real Ollama + MySQL)

- Below target → **one** owned recommendation row; target met → **zero** rows.
- Sparse data (1 record) → `insufficient_data`, nothing saved.
- Retry of an analysis → **no duplicate** (same row id reused).
- Agent unavailable → **503 retryable**; works after restart.
- Account isolation: each user sees only its own records; no-token / bad-token /
  revoked-JWT on `/sleep/*` → **401**.
- Combined Android regression (CRUD, filters, refresh, goals, Assistant retry,
  sign-out) all passed on the dark build.

Analyse latency on this Mac: ~105–140s (2–3 tool rounds, qwen3:4b).

---

# Food log
### A fourth tab for meals and daily calories

Runs and sleep show how you train and recover. Food adds what you eat.

---

## Food log — what it does

- Log a meal as breakfast, lunch, dinner or snack, with calories and optional
  protein, carbs and fat
- Edit and delete entries, with a confirmation before deleting
- Move between days; future dates are blocked
- See totals for the day and for each meal
- See today's calories on Overview; tap to open the food log

---

## Food log — how it fits in

```
Food tab ─► FoodController ─► FoodLogService ─► food_logs (MySQL)
```

| Method | Route | Notes |
|--------|-------|-------|
| GET | `/food?date=` or `?from=&to=` | caller's entries |
| GET | `/food/summary?date=` | totals for the day and per meal |
| POST | `/food` | 201, created entry |
| GET / PUT / DELETE | `/food/{id}` | 404 if not yours |

Same rules as runs and sleep: JWT required, and every query is limited to the
signed-in user.

---

## Assistant — answers from our own documents (RAG)

- Eight PDFs on running, recovery and nutrition, including a Singapore hawker
  food guide
- Each question finds the most relevant sections, and the model answers using them
- If retrieval is down, the Assistant still replies without the PDFs

---

## Roadmap (later milestones)

- Refresh tokens
- Packaging the agent as a managed service
- CI
- Cloud deployment

Local Ollama is used throughout. No cloud deployment or OpenAI key needed.
In-app user registration also remains out of scope.

---

# Thank you

Run it yourself: `docs/TEAM_GUIDE.md` has the exact commands, routes, ports, the
two demo accounts, the Ollama setup, the local JWT config, and the Milestone 6
agent startup. Tags: `ca-baseline-m3`, `ca-demo-m4`.
