# Pace & Reset — Team Guide (Milestones 1–3)

This guide gets a teammate from a clean checkout to the verified flows.
Everything here was run on macOS (Apple Silicon) and reflects what actually
worked, including the detours.

- **Milestone 1**: Sign in → Save Run → MySQL → History.
- **Milestone 2**: full CRUD for runs *and* sleep, All/Runs/Sleep filters,
  delete confirmation, and per-user ownership (see the Milestone 2 section).
- **Milestone 3**: an Assistant chatbot backed by a local Ollama model, with
  each exchange saved per user (see the Milestone 3 section).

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
  database/   MySQL schema, optional seed, Docker fallback
  docs/       ARCHITECTURE.md, TEAM_GUIDE.md, PRESENTATION.md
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
/usr/local/mysql/bin/mysql -u <user> -p < database/01_schema.sql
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
- `01_schema.sql` is applied automatically on first start, creating the
  `pace_and_reset` database and the `users`, `sessions`, `runs` tables.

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
