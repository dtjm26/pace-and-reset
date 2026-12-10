# Pace & Reset — Team Guide (Milestone 1)

This guide gets a teammate from a clean checkout to the verified flow:
**Sign in → Save Run → MySQL → History**. Everything here was run on macOS
(Apple Silicon) and reflects what actually worked, including the detours.

## What Milestone 1 contains
- A seeded demo account (no registration yet).
- Sign in from Android using a server-side, expiring, revocable session token.
- Save a run (date, distance km, duration min) and persist it in MySQL.
- History shows only the signed-in user's runs.

Out of scope (roadmap): sleep logging, edit/delete runs, goals, Ollama chat,
JWT, sleep agent, cloud deployment.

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
