# Pace & Reset — Team Guide

This guide gets a teammate from a clean checkout to the verified flows.
Everything here was run on macOS (Apple Silicon) and reflects what actually
worked, including the detours.

> **Illustrated Walkthrough:** see [VERIFIED_FEATURES.md](VERIFIED_FEATURES.md)
> for annotated Pixel 9 screenshots of every flow (sign in, Overview, Run/Sleep
> CRUD, History, goals, Assistant) plus redacted JWT, persistence, isolation, and
> retry evidence captured on commit `f6e575b`.

- **Milestone 1**: Sign in → Save Run → MySQL → History.
- **Milestone 2**: full CRUD for runs *and* sleep, All/Runs/Sleep filters,
  delete confirmation, and per-user ownership (see the Milestone 2 section).
- **Milestone 3**: an Assistant chatbot backed by a local Ollama model, with
  each exchange saved per user (see the Milestone 3 section).
- **Milestone 4**: Graphite Mint UI with three bottom tabs (Overview, History,
  Assistant), weekly Overview stats, a prominent Log activity button, and a
  per-user running goal (see the Milestone 4 section).
- **Milestone 5**: JWT login (see the Milestone 5 section).
- **Milestone 6**: dark redesign and the Analyse My Sleep agent (see the
  Milestone 6 section).
- **Food log**: a fourth tab for logging meals and daily totals (see the
  [Food log](#food-log) section).

Each milestone section describes the app as it was at that point. To run the
current version, use [docker-setup.md](docker-setup.md).

The verified baseline before Milestone 4 is the Git tag `ca-baseline-m3`.

## What Milestone 1 contains
- A seeded demo account (no registration yet).
- Sign in from Android using a server-side, expiring, revocable session token.
- Save a run (date, distance km, duration min) and persist it in MySQL.
- History shows only the signed-in user's runs.

Milestone 1's `/runs` resource has been generalised into `/activities` in
Milestone 2; the run data from Milestone 1 is preserved by the migration.

Still out of scope (roadmap): running goals, a dashboard redesign, JWT, the
sleep agent, CI, and cloud deployment.

## Repository layout
```
pace-and-reset/
  api/        ASP.NET Core Web API (.NET 10, controllers, Dapper, MySqlConnector)
  android/    Native Android app (Kotlin, XML + ViewBinding, Retrofit, RecyclerView)
  agent/      Python sleep-analysis agent (FastAPI), also serves RAG retrieval
  rag/        PDF knowledge base, loading and retrieval (ChromaDB)
  database/   MySQL schema, migrations, optional seed, Docker fallback
  docs/       Architecture, setup, team guide, presentation, verified features
```

## Prerequisites (and what was found on the build machine)
| Tool | Needed | Notes from setup |
|------|--------|------------------|
| .NET 10 SDK | yes | Installed to `~/.dotnet` via the official `dotnet-install.sh` (`10.0.405`). The Homebrew `dotnet-sdk` cask pulls **.NET 11**, which is the wrong major version, and its installer needs `sudo`. Use `dotnet-install.sh --channel 10.0` or the `dotnet-sdk@10` cask. |
| JDK | yes | The Android build needs **JDK 17 or 21**. JDK 25 (and Android Studio's bundled JBR 25) is too new for Gradle 8.11.1 and fails with a bare version string error. JDK 21 at `/Library/Java/JavaVirtualMachines/jdk-21.jdk` worked. |
| Android SDK | yes | Present at `~/Library/Android/sdk` with `platform-tools`, `emulator`, build-tools 36, and AVDs (`Pixel_9` was used). |
| MySQL | yes | See the database section — the local server was reachable but TCP/credentials were blocked, so the **Docker fallback** was used for verification. |
| Docker | for fallback | Docker Desktop present; daemon had to be started. |

## 1. Database

### What we found
- A local MySQL 9.x server (`/usr/local/mysql`) was **running**, but:
  - it answered only on its unix socket (no TCP listener on `3306`), and
  - `root` required a password we did not have.
- Both facts block the API (which connects over TCP) and the emulator path, so
  per the plan we used the **Docker fallback**, which leaves the local databases
  untouched.

### Use the local MySQL (if you have the password and TCP)
```bash
cat database/01_schema.sql database/0[3-7]_*.sql | /usr/local/mysql/bin/mysql -u <user> -p
```
Then set the API connection string to `Server=127.0.0.1;Port=3306;...`.
Ensure MySQL listens on TCP 3306 (no `skip-networking`).

### Use the Docker fallback (what we verified)
```bash
cd database
cp .env.example .env            # fill MYSQL_ROOT_PASSWORD / MYSQL_PASSWORD
docker compose -f docker-compose.yml up -d
```
Notes:
- The container maps host port **3307** (not 3306) to avoid colliding with the
  local MySQL already bound to 3306.
- The schema and all migrations are applied automatically on first start only. If
  your volume is older, see
  [Updating an existing database](../database/README.md#updating-an-existing-database).

Verify:
```bash
docker exec pace_and_reset_mysql \
  mysql -uroot -p<root_pw> -e "USE pace_and_reset; SHOW TABLES;"
```

## 2. API

Point the API at the database with user-secrets (keeps credentials out of Git):
```bash
cd api
dotnet user-secrets init
# Docker fallback values:
dotnet user-secrets set "ConnectionStrings:MySql" \
  "Server=127.0.0.1;Port=3307;Database=pace_and_reset;User ID=pace_app;Password=<app_pw>;"
```
Run it (uses `~/.dotnet/dotnet` if .NET isn't on your PATH):
```bash
cd api
dotnet run --launch-profile http
# -> Now listening on: http://0.0.0.0:5273
```
On startup the API seeds the demo account if it is missing and logs
`Seeded demo user demo@paceandreset.app`.

Demo credentials (test only):
- email `demo@paceandreset.app`
- password `Demo1234!`

Smoke-test with curl:
```bash
B=http://localhost:5273
curl -s $B/health
TOKEN=$(curl -s -X POST $B/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"demo@paceandreset.app","password":"Demo1234!"}' \
  | sed -n 's/.*"token":"\([^"]*\)".*/\1/p')
curl -s -X POST $B/runs -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"date":"2025-12-09","distanceKm":6.0,"durationMin":38}'
curl -s $B/runs -H "Authorization: Bearer $TOKEN"
```

### Endpoints
| Method | Route | Auth | Notes |
|--------|-------|------|-------|
| GET | `/health` | none | liveness |
| POST | `/auth/login` | none | `{email,password}` → `{token,expiresAt,user}` |
| POST | `/auth/logout` | bearer | revokes session → 204 |
| GET | `/runs` | bearer | caller's runs, newest first |
| POST | `/runs` | bearer | `{date,distanceKm,durationMin}` → 201 |

### Key source files
- `api/Program.cs` — DI registration, JSON (camelCase), startup seeding.
- `api/Controllers/{Health,Auth,Runs}Controller.cs` — the routes above.
- `api/Services/AuthService.cs` — login, logout, token resolution (opaque
  64-hex-char token, 7-day expiry, revocable).
- `api/Services/SessionAuthFilter.cs` — `[RequireSession]`, reads the bearer
  token and puts the user id in `HttpContext.Items`.
- `api/Services/RunService.cs` — runs scoped to a user id (Dapper, parameterised).
- `api/Services/PasswordHashing.cs` — PBKDF2 via `PasswordHasher`.
- `api/Data/Db.cs` — opens MySQL connections from `ConnectionStrings:MySql`.

## 3. Android app

Open `android/` in Android Studio, or build from the command line:
```bash
cd android
export JAVA_HOME="/Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home"
export ANDROID_HOME="$HOME/Library/Android/sdk"
./gradlew :app:assembleDebug
# -> app/build/outputs/apk/debug/app-debug.apk
```
The app targets `compileSdk 36`, `minSdk 26`, AGP 8.7.3, Gradle 8.11.1, Kotlin 2.0.21.

Base URL: the app reaches the API via `http://10.0.2.2:5273/` (the emulator's
alias for the host). It is set in `app/build.gradle.kts` as
`BuildConfig.API_BASE_URL`. Cleartext HTTP to `10.0.2.2` is allowed only through
`res/xml/network_security_config.xml`; all other traffic stays HTTPS.

Install and run on an emulator:
```bash
SDK=~/Library/Android/sdk
"$SDK/emulator/emulator" -avd Pixel_9 &
"$SDK/platform-tools/adb" install -r android/app/build/outputs/apk/debug/app-debug.apk
"$SDK/platform-tools/adb" shell am start -n com.paceandreset.app/.ui.LoginActivity
```

### Key source files
- `ui/LoginActivity.kt` — sign in; if a token already exists, skips to History.
- `ui/HistoryActivity.kt` — loads `/runs`, save-run dialog, sign out; a 401 clears
  the token and returns to sign in.
- `ui/RunAdapter.kt` — RecyclerView rows; derives pace (min/km) for display.
- `net/ApiService.kt`, `net/ApiClient.kt`, `net/ApiModels.kt` — Retrofit + Moshi.
- `data/SessionStore.kt` — persists the token (SharedPreferences) so it survives
  an app restart.

## 4. Verified flow (what actually ran)

All steps below were executed on a `Pixel_9` emulator against the API + Docker
MySQL. Screens were confirmed from screenshots; rows were confirmed in MySQL.

1. **Sign in** — launched the app, entered the demo credentials, tapped Sign in.
   The app moved to the History screen. (A wrong password returns 401 and the
   login-failed message; this was confirmed via the API.)
2. **Save Run** — tapped the "+" button, entered a run, tapped Save, saw the
   "Run saved" toast, and the row appeared at the top of History.
3. **MySQL** — the rows are present in `pace_and_reset.runs`:
   ```
   id  run_date    distance_km  duration_min
   1   2025-12-09  6.00         38
   2   2026-12-10  8.00         50
   ```
   Row 1 is the required **6 km / 38 min** run; row 2 was saved from inside the
   app during verification (8 km / 50 min). Both are owned by the demo user
   (`user_id = 1`), and `GET /runs` returns only that user's rows.
4. **Restart** — force-stopped and relaunched the app. Because the token is
   persisted, it went straight to History (no re-login needed) and the saved run
   was still shown. Signing out revokes the session server-side; the same token
   is then rejected with 401.

### Issues found and fixed during verification
- **Login returned HTTP 500**: validation attributes on a record's generated
  property are rejected by ASP.NET Core. Fixed by moving `[Required]`/`[Range]`
  onto the record constructor parameters (`api/Models/Dtos.cs`).
- **Toolbar title overlapped the status bar** on History. Fixed by wrapping the
  toolbar in an `AppBarLayout` with `fitsSystemWindows` on the CoordinatorLayout
  (`res/layout/activity_history.xml`).

## 5. Troubleshooting
- **App can't reach the API**: confirm the API prints `listening on http://0.0.0.0:5273`
  and that you used an emulator (host alias `10.0.2.2`). A physical device needs a
  different base URL.
- **API logs "Demo seeding skipped: database not reachable"**: the connection
  string is wrong, the schema is missing, or MySQL isn't on the expected TCP port.
- **`dotnet` not found**: use `~/.dotnet/dotnet` or add `~/.dotnet` to `PATH`.
- **Gradle fails with a bare version like `25.0.4.1`**: your `JAVA_HOME` points at
  JDK 25. Use JDK 17 or 21.
```

---

# Milestone 2 — Runs + Sleep CRUD, filters, ownership

Milestone 2 turns the single-purpose run log into full CRUD over two record
types (run and sleep), scoped to the signed-in user.

## What changed

### Database — `runs` becomes `activities`
`database/03_milestone2_activities.sql` migrates the Milestone 1 table in place,
preserving every run row. It is a metadata-only migration (no data copy):

1. add `type VARCHAR(10) NOT NULL DEFAULT 'run'` (existing rows become `run`)
2. make `distance_km` nullable (sleep has no distance)
3. rename `run_date` → `activity_date`
4. rename index `ix_runs_user_date` → `ix_activities_user_date`
5. rename table `runs` → `activities`

The script is idempotent: if `activities` already exists it does nothing. Apply
it with:

```bash
docker exec -i pace_and_reset_mysql mysql -uroot -p<root_pw> pace_and_reset \
  < database/03_milestone2_activities.sql
```

Final shape:
```
activities(id, user_id, type ['run'|'sleep'], activity_date,
           distance_km NULL, duration_min, created_at)
```
Runs set `distance_km`; sleep leaves it NULL. `duration_min` is minutes for both.

Fresh Docker installs apply `01_schema.sql` then `03_milestone2_activities.sql`
automatically (both are mounted into `/docker-entrypoint-initdb.d`).

### API — `/activities` resource (replaces `/runs`)
- `api/Controllers/ActivitiesController.cs` — `GET /activities[?type=]`,
  `GET /activities/{id}`, `POST`, `PUT /activities/{id}`, `DELETE /activities/{id}`.
- `api/Services/ActivityService.cs` — all five operations. Reads filter by
  `user_id` (and optional `type`); update and delete use
  `WHERE id = @id AND user_id = @userId` and report rows affected, which the
  controller turns into **404** when the record belongs to someone else.
- `api/Models/Dtos.cs` — `UpsertActivityRequest` (type, date, distanceKm?,
  durationMin) and `ActivityDto`. Runs require a positive `distanceKm`; sleep
  must omit it (both return **400** on violation).
- `api/Services/DemoSeeder.cs` — now seeds a **second** account,
  `demo2@paceandreset.app` / `Demo5678!`, used for ownership checks.

### Android — runs + sleep in History
- `ui/HistoryActivity.kt` — All/Runs/Sleep filter chips (filter sent as
  `?type=`), a "+" that asks run-or-sleep, a shared create/edit dialog, and a
  delete confirmation. A row tap opens Edit/Delete.
- `ui/ActivityAdapter.kt` + `res/layout/item_activity.xml` — a row shows a
  type badge and the right fields: runs show distance + pace; sleep shows
  duration as `Hh MMm` plus minutes.
- `res/layout/dialog_edit_activity.xml` — the shared form; the distance field is
  hidden for sleep. Used for both create and edit (form reuse).
- `net/ApiService.kt`, `net/ApiModels.kt` — `listActivities(type)`,
  `createActivity`, `updateActivity(id)`, `deleteActivity(id)`;
  `ActivityDto` / `UpsertActivityRequest` with a nullable `distanceKm`.

## Verified on the emulator (Pixel_9) against Docker MySQL

All steps below were executed and confirmed via screenshots and direct DB reads.

| Check | Result |
|-------|--------|
| Sign in (demo account) | **Passed** — reached History |
| Existing M1 runs preserved after migration | **Passed** — both runs shown as type `run` |
| Create **sleep** from the app | **Passed** — row `type=sleep, distance=NULL, 420 min` |
| Create **run** (M1 path still works) | **Passed** — exercised via edit/create |
| **Sleep filter** chip | **Passed** — only sleep shown; runs hidden |
| **Edit sleep** (420 → 450 min) | **Passed** — DB row updated, UI shows 7h 30m |
| **Edit run** (distance field visible; 8.0 → 8.5 km) | **Passed** — DB row `8.50`, pace recomputed |
| **Delete** with confirmation dialog | **Passed** — dialog shown; confirm removed the row; dismiss kept it |
| **Persistence after restart** | **Passed** — force-stop + relaunch went straight to History with all records and the edits intact |
| **Ownership** — user 2 sees user 1's data | **Passed (blocked, as intended)** — user 2's list is empty; GET/PUT/DELETE on user 1's record return 404; the record stays untouched |
| **Ownership** — user 2 creates their own record | **Passed** — row owned by `user_id=2`, invisible to user 1 |
| **Validation** — sleep with distance / run without distance | **Passed** — both return 400 |
| **Sign-in / logout recheck** | **Passed** — logout returns to the login screen and revokes the session (token then 401) |

Final sample data left in the DB (demo user, `user_id=1`):
```
id  type   distance_km  duration_min
1   run    6.00         38
2   run    8.50         50     (edited during verification)
6   sleep  NULL         400
```

### Notes / detours
- Driving the dialog through `adb input` is sensitive to the soft keyboard
  shifting field and button positions. The fix during testing was to read live
  element bounds from `uiautomator dump` between steps. This is a test-harness
  detail, not an app behaviour; the app itself validated and saved correctly.
- The migration's first draft was not idempotent after the table rename (its
  guards still referenced `runs`). It was rewritten to short-circuit when
  `activities` already exists, and re-running it now reports "skip: already
  migrated".

## Blocked / not done (unchanged from M1)
- The **local MySQL** path is still unverified (socket-only, password unknown).
  Verification used the Docker fallback on host port 3307.

---

# Milestone 3 — Assistant chatbot (local Ollama)

A mandatory chatbot: the user asks a wellness question in the app and gets a
reply from a local LLM, saved per user. No cloud API or key is used.

## Prerequisites (added this milestone)
- **Ollama** running locally with the model pulled:
  ```bash
  ollama pull qwen3:4b
  ollama serve        # or just launch the Ollama macOS app
  ```
  On the build machine Ollama ran as the macOS app (`/Applications/Ollama.app`),
  serving on `http://localhost:11434`. `qwen3:4b` (2.5 GB) was already present.

## What changed

### Database — `chat_interactions`
`database/04_milestone3_chat.sql` adds one table; it does not touch existing
tables, so all runs, sleep, users, and sessions are preserved.
```
chat_interactions(id, user_id, question, reply, model, created_at)
```
`CREATE TABLE IF NOT EXISTS` makes it safe on the existing Docker volume and on a
fresh setup. Apply on the running container with:
```bash
docker exec -i pace_and_reset_mysql mysql -uroot -p<root_pw> pace_and_reset \
  < database/04_milestone3_chat.sql
```
Fresh Docker installs also run it automatically (mounted into
`/docker-entrypoint-initdb.d` as `04_...`).

### API — `POST /chat`
- `api/Controllers/ChatController.cs` — small controller: `[RequireSession]`,
  validates the question (1–2000 chars via `ChatRequest`), delegates to
  `ChatService`, and maps a `ChatUnavailableException` to
  `503 { error, retryable: true }`.
- `api/Services/ChatService.cs` — builds a short system prompt (general running,
  sleep, wellness guidance; no diagnoses or treatment), calls Ollama's
  `POST /api/chat` with `stream:false` over a typed `HttpClient`, strips any
  `<think>…</think>` block (qwen3 is a thinking model), saves the successful
  exchange, and returns `{reply, model}`. The user's stored records are **not**
  attached to the prompt.
- `api/Services/OllamaOptions.cs` — bound from the `Ollama` config section
  (`BaseUrl`, `Model`, `TimeoutSeconds`), overridable with env vars like
  `Ollama__Model`. `Program.cs` registers the typed HttpClient with that base URL
  and timeout.

### Android — Assistant screen
- `ui/AssistantActivity.kt` + `res/layout/activity_assistant.xml` — question
  field, Send button, a "Thinking…" loading row, a scrollable selectable reply,
  and a retry message on failure (the question is kept so Send retries it).
  Uses the Graphite Mint palette (green toolbar, brand text colours).
- `res/menu/history_menu.xml` — a new **Assistant** item opens the screen from
  History's overflow menu.
- `net/ApiService.kt` / `net/ApiModels.kt` — `chat(bearer, ChatRequest)` →
  `ChatResponse`.
- `net/ApiClient.kt` — the OkHttp read/call timeouts were raised to 130s/135s,
  because a local LLM reply can take tens of seconds; the backend caps its own
  Ollama call at 120s so the server's clear error wins over a client timeout.

## Trace: Send → reply on screen
```
AssistantActivity.send()
  -> ApiClient.service.chat(bearer, ChatRequest(question))        [Retrofit]
  -> POST http://10.0.2.2:5273/chat                               [emulator -> host]
  -> ChatController.Ask()           validates + [RequireSession]  [C# controller]
  -> ChatService.AskAsync(userId, question)
       -> HttpClient POST http://localhost:11434/api/chat         [Ollama]
       -> parse reply, strip <think>…</think>
       -> INSERT INTO chat_interactions (...)                     [MySQL]
  -> 200 { reply, model }
  -> AssistantActivity shows reply in replyText                   [displayed]
```
On failure anywhere in the Ollama call, `ChatService` throws
`ChatUnavailableException`, the controller returns 503 `retryable:true`, and the
app shows the retry message without saving a row.

## Verified on the Pixel_9 emulator (real local Ollama + Docker MySQL)

| Check | Result |
|-------|--------|
| Sign in, open Assistant, ask a wellness question | **Passed** — real reply shown (e.g. a pre-run eating guide) |
| Loading state while waiting | **Passed** — "Thinking…" spinner, Send disabled |
| Question + reply + correct user id in MySQL | **Passed** — rows in `chat_interactions`, all `user_id = 1`, model `qwen3:4b` |
| Stop Ollama, send a question | **Passed** — app shows the retry message; API returns 503 `retryable:true`; no row saved |
| Restart Ollama, retry | **Passed** — tapping Send returned a real reply and saved the row |
| Sign-in / logout recheck | **Passed** — logout returns to login; sign-in returns to History |
| Run CRUD regression | **Passed** — created a run (4.20 km / 25 min) from the app |
| Sleep CRUD regression | **Passed** — created a sleep (465 min), then deleted it with confirmation |
| Existing data preserved | **Passed** — the Milestone 2 run/sleep rows remained throughout |

### Observed response times on this Mac (Apple Silicon, qwen3:4b)
Measured through `POST /chat` at steady state (nothing else heavy running):
- **Cold first response** (model just loaded): **~14 s**
- **Warm follow-ups**: **~17–21 s** (varies with reply length)

Earlier readings during the emulator boot + Gradle build were much slower
(60–80 s) because the machine was under load; the numbers above are
representative of steady state. The client and backend timeouts (130s / 120s) are
set well above these so normal replies never time out.

## Blocked / not run
- Nothing in the Milestone 3 checklist was blocked; every step above ran on the
  emulator against a real local Ollama and the Docker MySQL on port 3307.
- The **local (non-Docker) MySQL** path remains unverified from earlier
  milestones (socket-only, password unknown); verification continues to use the
  Docker fallback.

---

# Milestone 4 — Graphite Mint UI + running goals

Three persistent bottom tabs, a records-driven Overview, and a per-user running
goal. Sign-in, logout, `/activities` CRUD, and `/chat` are unchanged and still
work through the new navigation.

## What changed

### Database — per-user goal on `users`
`database/05_milestone4_goals.sql` adds two columns to `users`:
`goal_type VARCHAR(20) NOT NULL DEFAULT 'general'` and `race_date DATE NULL`.
Adding columns leaves `activities` and `chat_interactions` untouched, so all
records are preserved. Each column is added only if missing, so the script is
safe on the existing Docker volume and on a fresh database. Apply on the running
container with:
```bash
docker exec -i pace_and_reset_mysql mysql -uroot -p<root_pw> pace_and_reset \
  < database/05_milestone4_goals.sql
```
Fresh Docker installs run it automatically (mounted as `05_...`).

### API — `GET /goal` and `PUT /goal`
- `api/Controllers/GoalController.cs` — `[RequireSession]`, scoped to
  `CurrentUserId`. `GET` returns `{goalType, raceDate?}`; `PUT` validates
  `goalType ∈ {general,5k,10k,half,full}` (400 otherwise) and `raceDate:null`
  clears the date.
- `api/Services/GoalService.cs` — reads/writes `goal_type` / `race_date` on the
  user's row. Updating the goal only touches those columns, never activities.
- `api/Models/Dtos.cs` — `GoalDto`, `UpdateGoalRequest`.

### Android — single-Activity tabs
- `ui/MainActivity.kt` — hosts three fragments in a `BottomNavigationView`
  (`res/layout/activity_main.xml`, `res/menu/bottom_nav_menu.xml`). Fragments are
  kept (show/hide) so tab state is preserved. `refreshOverview()` lets History
  tell Overview to reload after a change.
- `ui/OverviewFragment.kt` + `res/layout/fragment_overview.xml` — computes
  this-week stats (Mon–Sun) from the user's records: distance this week, runs
  this week, average sleep this week (over logged sleep entries only; shows
  "No sleep logged" when none), latest entry (all-time), and current goal.
  Reloads in `onResume()` and after create/edit/delete. Hosts the prominent
  **Log activity** button (opens the History add flow) and the goal picker
  (`res/layout/dialog_goal.xml`).
- `ui/HistoryFragment.kt` + `res/layout/fragment_history.xml` — the Milestone 2
  History (filters, edit, delete confirmation), ported from the old activity;
  calls `refreshOverview()` after a successful create/edit/delete.
- `ui/AssistantFragment.kt` + `res/layout/fragment_assistant.xml` — the
  Milestone 3 Assistant, now a tab reached directly from the bottom bar.
- `ui/AccountActions.kt` — shared Sign out + expired-session handling; Sign out
  lives in each tab's account (overflow) menu (`res/menu/account_menu.xml`).
- The old `HistoryActivity`/`AssistantActivity` were removed; `LoginActivity`
  now routes to `MainActivity`.

### Graphite Mint styling
- `res/values/colors.xml` — mint primary (`#2E6E4E`), lavender for sleep
  (`#7C6CB0` / `#EDE9F6`), graphite ink (`#2B2B2F`), mint stat surfaces.
- Sign-in has subtle mint "track lines" (`res/drawable/bg_track_lines.xml`).
- Simple XML layouts, no charts.

## Verified on the emulator (real MySQL + Ollama)

Screenshots captured during the run (redacted of any credentials):
`m4_overview.png`, `m4_logactivity.png`, `m4_overview_refreshed.png`,
`m4_goal_saved.png`, `m4_user2.png`, `m4_history_tab.png`,
`m4_assistant_reply.png` (under `/tmp` on the build machine).

| Check | Result |
|-------|--------|
| Three bottom tabs; Assistant directly reachable; Sign out in account menu | **Passed** |
| Overview stats from records (distance/runs/avg sleep this week, latest, goal) | **Passed** — matched the DB exactly |
| "This week" window labelled Mon–Sun; record outside the week excluded | **Passed** — 2025-12-09 run excluded |
| Average sleep over logged entries only; "No sleep logged" when none | **Passed** — user2 showed "No sleep logged" |
| Log activity opens the Run/Sleep add flow | **Passed** — switches to History and opens Add |
| Overview refreshes after create / delete | **Passed** — 12.70→15.70 km on create, back to 12.70 on delete |
| Goal picker: all five goals, optional race date, save/clear | **Passed** |
| Goal persists after relaunch | **Passed** — 10 km + 2027-05-01 survived force-stop |
| Goal isolated between accounts | **Passed** — user2 still "general" while user1 was 10 km |
| Changing goal preserves records | **Passed** — user1 activity count unchanged |
| Sign in / logout / History / Assistant via new nav | **Passed** |
| Graphite Mint review (clipping, status bar, keyboard) | **Passed** — no clipped text or status-bar overlap; goal dialog Save reachable with keyboard up |

### Observed response times (qwen3:4b, emulator booted, builds done)
Through the Assistant tab: a cold-ish first reply ~31 s; earlier warm API calls
~14 s. These match the Milestone 3 range and vary with reply length.

## Out of scope (unchanged)
JWT, the sleep agent, CI, and cloud deployment remain for later milestones.

---

# Milestone 5 — JWT authentication

Sign-in now issues a **signed, short-lived JWT** instead of returning the opaque
session token to the client. The password check, demo users, and sign-in screen
are unchanged. The existing revocable `sessions` table is reused as the
revocation anchor, so logout still invalidates a token immediately.

## How it works

- `api/Services/AuthService.cs` — `LoginAsync` verifies the password (unchanged),
  inserts a `sessions` row (the revocation anchor), then returns a JWT whose
  claims are `sub` = user id, `sid` = that session row's token, plus `iss`,
  `aud`, `exp`. `ResolveActiveSessionUserAsync` checks the `sid` session is still
  active; `LogoutAsync` revokes it.
- `api/Program.cs` — adds `AddAuthentication().AddJwtBearer(...)` with
  `TokenValidationParameters` validating signing key, issuer, audience, and
  lifetime (30s clock skew); `UseAuthentication()` runs before
  `UseAuthorization()`. Startup fails fast if `Jwt:SigningKey` is missing.
- `api/Services/SessionAuthFilter.cs` — `[RequireSession]` now runs after the
  JwtBearer middleware: it reads the validated `sub`/`sid` claims and confirms
  the session is still active (revocation check), then stores the user id in
  `HttpContext.Items`. Controllers are unchanged.
- `api/Services/JwtOptions.cs` — bound from the `Jwt` config section.
- Android: **no code change needed**. The app already sends
  `Authorization: Bearer <token>` and treats the token as opaque
  (`net/ApiClient.kt`, `data/SessionStore.kt`). On any 401 it calls
  `AccountActions.handleExpiredSession` (clears the local token, returns to Sign
  in) — see `ui/HistoryFragment.kt`, `ui/OverviewFragment.kt`,
  `ui/AssistantFragment.kt`.

## Local JWT configuration
Set the signing key in user-secrets (or `Jwt__SigningKey` env var); see
`api/README.md`. Issuer/audience/expiry are non-secret in `appsettings.json`.
The signing key is never committed.

## Login → logout request flow
```
POST /auth/login {email,password}
  -> verify password (PasswordHasher)                     [unchanged]
  -> INSERT sessions(token=sid, user_id, expires_at)      [revocation anchor]
  -> sign JWT { sub=userId, sid, iss, aud, exp }          [HMAC-SHA256]
  -> 200 { token=<JWT>, expiresAt, user }

GET/POST protected  Authorization: Bearer <JWT>
  -> JwtBearer middleware validates signature/iss/aud/exp -> else 401
  -> [RequireSession] checks sid session active + sub matches -> else 401
  -> controller runs scoped to HttpContext.Items["UserId"]

POST /auth/logout  Authorization: Bearer <JWT>
  -> UPDATE sessions SET revoked_at = now WHERE token = sid
  -> 204 ; the same JWT now fails the revocation check -> 401
```

## Verified results (commit on feature/jwt-auth; Pixel_9 + Docker MySQL 3307 + Ollama)

| Check | Result |
|-------|--------|
| Login returns a JWT (3-part `eyJ...`) | **Passed** |
| Valid JWT on protected routes | **Passed** (200) |
| Missing token | **Passed** (401) |
| Modified signature | **Passed** (401) |
| Old opaque token from the previous build | **Passed** (401; Android cleared token and returned to Sign in) |
| Expired JWT (0-min expiry past clock skew) | **Passed** (401) |
| Logout then reuse same JWT | **Passed** (204 then 401 — revoked immediately) |
| Account isolation (user2 vs user1 records/goal) | **Passed** (404 / empty list) |
| Run + Sleep CRUD regression | **Passed** (create/validate/update/delete) |
| Real Ollama reply stored under correct user | **Passed** (~13s, saved under user 1) |
| Android: sign in, History, Assistant, sign out, reopen | **Passed** |
| Android: session persists while valid (force-stop + reopen) | **Passed** (straight to Overview) |
| Android: returns to Sign in after logout/reopen | **Passed** |
| API build, Android build, Android lint | **Passed** |

Response times (qwen3:4b, warm): first/API chat ~13s, on-device ~20s.

## Out of scope (unchanged)
Refresh tokens, CI, and cloud deployment are not part of this milestone. The
sleep agent arrives in Milestone 6 below.

---
# Milestone 6 — Graphite Mint dark redesign + Analyse My Sleep agent

Branch `feature/graphite-mint-sleep-agent`, two separate commits:
**Part 1** (`c38ffdc`) redesigns every screen to a dark Graphite Mint look;
**Part 2** adds the "Analyse My Sleep" tool-calling agent. Nothing in
Milestones 1–5 was removed — the API contracts, Fragments, ViewBinding, and JWT
auth are reused.

## Part 1 — dark Graphite Mint UI

- Theme switched to `Theme.Material3.Dark.NoActionBar`; `res/values/colors.xml`
  holds the dark palette (graphite surfaces, mint primary, lavender sleep
  accent, light text). Old colour names are kept as back-compat aliases so no
  layout breaks.
- `res/values/styles.xml` gains reusable components: `Widget.PaceAndReset.Card`,
  `.StatLabel`, `.StatValue`, `.SectionTitle`, `.Button.Primary`, `.Chip`,
  `.TextField`. All six screens (Sign in, Overview, History, Add/Edit, Goal
  picker, Assistant) were rebuilt to the mockup.
- Plural fix: the week run count uses an Android plural resource
  (`res/values/plurals.xml`, `run_count`) so it reads "1 run" / "3 runs"
  correctly, on both the Overview card and the "at a glance" line.
- Screenshots: `docs/screenshots/graphite_01..06_*.png`, captured at `c38ffdc`.

## Part 2 — Analyse My Sleep agent

### Architecture (local service-to-service)
```
Android app ─(user JWT)─► .NET API ─(user JWT + loopback callback URL)─► Python agent
                             ▲                                              │ bounded tool loop
                             └──────── tool callbacks carry the SAME JWT ────┘  Ollama qwen3:4b
```
The **.NET API owns identity, access, and the database**. On `POST /sleep/analyse`
it authenticates the user, then calls the local Python/FastAPI agent
(`http://localhost:8099`) with the user's own bearer token and a loopback
callback URL (`SleepAgent:CallbackBaseUrl`, not the client Host header). The
agent runs a bounded loop where the **model chooses** which of three tools to
call; each tool call is an authenticated callback to the API. **The model never
receives a user id** — ownership is enforced by `[RequireSession]` on every
callback.

### Database — `database/06_milestone6_sleep_agent.sql` (idempotent)
- Adds `users.sleep_target_minutes` (default 480 = 8h — the user's own demo
  target, not medical advice).
- Adds `sleep_recommendations` (id, user_id, analysis_summary, recommendation,
  model, tool_trace, created_at), FK to `users`.
- Mounted in `database/docker-compose.yml` initdb; apply to an existing volume
  with: `docker exec -i pace_and_reset_mysql mysql -uroot -p<root_pw> < database/06_milestone6_sleep_agent.sql`.

### API — `/sleep/*` (all `[RequireSession]`, scoped to the signed-in user)
- `GET  /sleep/goal` — tool `get_sleep_goal`: target + running goal.
- `GET  /sleep/records?fromDate=&toDate=` — tool `get_sleep_records`: sleep
  records in a bounded window (default 30 days, clamped to 180 days / 120 rows;
  the agent can ask for "more history" without pulling everything).
- `POST /sleep/recommendation` — tool `save_sleep_recommendation`: saves one
  general-wellness suggestion. De-duplicates within a 5-minute window so a retry
  reuses the existing row instead of creating a duplicate.
- `PUT  /sleep/target` — set the editable nightly target (60–1440 min).
- `POST /sleep/analyse` — orchestration; returns `{status, summary,
  recommendation?, saved, toolCalls[], model}`. 503 `retryable` if the agent is
  unavailable.
- Key source: `api/Controllers/SleepController.cs`, `api/Services/SleepService.cs`,
  `api/Services/SleepAgentService.cs`, `api/Services/SleepAgentOptions.cs`.

### Python agent — `agent/` (FastAPI + httpx)

Use **Python 3.15.3** for the sleep agent. Create a separate `.venv315` if
an older `.venv` already exists. See [agent/README.md](../agent/README.md)
for the install and health check.
- `agent/app.py` exposes `POST /analyse`. It defines the three tools, calls
  Ollama `/api/chat` with `tools`, lets the model pick tools (no hard-coded
  sequence), executes each as an authenticated callback, caps the loop
  (`MAX_TOOL_ROUNDS=6`), and enforces **at most one save per analysis**.
- Save **policy is authoritative on the agent/server side**: below target with
  ≥3 records → save one; target met → never save; too little data → never save.
  This keeps the outcome reliable regardless of the model's phrasing, while the
  model still drives tool selection.
- Run it:
  ```
  cd agent
  python3.15 -m venv .venv315
  .venv315/bin/python -m pip install -r requirements.txt
  .venv315/bin/python -m uvicorn app:app --host 127.0.0.1 --port 8099
  ```
  `GET /health` → `{"status":"ok"}`. See `agent/README.md`.

### Android — "Analyse my sleep"
- An outlined lavender button sits **below the sleep card** on Overview
  (`fragment_overview.xml`, `analyseSleepButton`).
- It opens `SleepAnalysisSheet` (a `BottomSheetDialogFragment`,
  `sheet_sleep_analysis.xml`) which runs the analysis once, shows the status
  (saved / on-track / not-enough-data), the summary, a saved recommendation
  bubble, the **tool-call trace** (`item_tool_call.xml`), and the **editable
  nightly target**. Retry re-runs; the backend prevents duplicates.
- The analyse call can take a couple of minutes on this Mac, so the OkHttp
  read/call timeouts in `net/ApiClient.kt` were raised to 300s/310s.

## Start everything for a Milestone 6 demo
```
# 1. MySQL (Docker fallback) — apply the M6 migration if the volume predates it
docker compose -f database/docker-compose.yml up -d
docker exec -i pace_and_reset_mysql mysql -uroot -p<root_pw> < database/06_milestone6_sleep_agent.sql

# 2. Python sleep agent
cd agent && python3.15 -m venv .venv315
.venv315/bin/python -m pip install -r requirements.txt
.venv315/bin/python -m uvicorn app:app --host 127.0.0.1 --port 8099 &

# 3. API (reaches Ollama at 11434 and the agent at 8099)
cd ../api && export DOTNET_ROOT="$HOME/.dotnet" && export PATH="$HOME/.dotnet:$PATH"
dotnet run --launch-profile http        # http://0.0.0.0:5273

# 4. Android (emulator reaches the API via 10.0.2.2:5273)
cd ../android && ./gradlew :app:assembleDebug
```

## Verified results (Pixel_9 + Docker MySQL 3307 + real Ollama + local agent)

| Check | Result |
|-------|--------|
| Below target → agent saves exactly one owned recommendation | **Passed** |
| Target met → agent saves nothing (count unchanged) | **Passed** |
| Editable target flips outcome (8h→5h = on track) | **Passed** |
| Sparse data (1 record) → `insufficient_data`, nothing saved | **Passed** |
| Retry of an analysis → no duplicate row (same id reused) | **Passed** |
| Agent unavailable → 503 `retryable`; works after restart | **Passed** |
| Account isolation (each user sees only own data; saved row owned by signer) | **Passed** |
| No-token / bad-token / revoked-JWT on `/sleep/*` → 401 | **Passed** |
| Tool-call trace shown in the app | **Passed** |
| Combined Android regression (CRUD, filters, refresh, goals, Assistant retry, sign-out) | **Passed** |
| API build, Android build + lint, agent import | **Passed** |

Observed analyse latency on this Mac (qwen3:4b, 2–3 tool rounds): ~105–140s.

## Out of scope (Milestone 6)
Refresh tokens, packaging the agent as a service, CI, and cloud deployment are
not part of this milestone. The agent gives general wellness guidance only and
makes no goal/settings/reminder/notification changes and no diagnosis or
treatment recommendations.

---

# Food log

Lets a signed-in user log what they eat and see calories and macros for each day.
Design: [2026-12-19-food-log-design.md](superpowers/specs/2026-12-19-food-log-design.md).

## What changed

### Database — `food_logs`
`database/07_food_log.sql` adds one row per food item: date, meal, name, optional
serving, calories and optional protein, carbs and fat. Existing tables are not
touched. If your database predates it, see
[Updating an existing database](../database/README.md#updating-an-existing-database).

### API — `/food` (all `[RequireSession]`, scoped to the signed-in user)
- `api/Controllers/FoodController.cs` — create, read, update, delete, and
  `GET /food/summary?date=` for the day's totals.
- `api/Services/FoodLogService.cs` — queries and totals.
- `api/Models/Dtos.cs`, `api/Models/Entities.cs` — request, response and row types.

Routes and limits are in [api/README.md](../api/README.md#endpoints).

### Android — Food tab
- `ui/FoodFragment.kt` + `res/layout/fragment_food.xml` — day picker (no future
  dates), summary, entries grouped by meal, and a link to an external hawker
  calorie calculator. If a day fails to load, it shows a **Try again** button.
- `ui/FoodAdapter.kt` — the summary card, meal headings and entries. A macro that
  no entry recorded shows as a dash.
- `ui/MealLabels.kt` — meal names, and the default meal for the time of day.
- `res/layout/dialog_edit_food.xml` — shared add/edit form with an error on each
  invalid field.
- `ui/OverviewFragment.kt` — a **Food today** card with the day's calories and item
  count. It refreshes after every food change, and tapping it opens the Food tab.
- `ui/MainActivity.kt` — now hosts four tabs: Overview, History, Food, Assistant.

## How to use it
1. Open **Food** and tap **+**.
2. Choose the meal, then enter a name and calories. Serving and macros are optional.
3. Tap an entry to edit or delete it.
4. Use the arrows or tap the date to see another day.

## Current limits
- An entry's date can't be changed; delete it and add it on the right day.
- There is no daily calorie target or food database.
- Overview shows only today's calories, and the Assistant can't read logged entries.
