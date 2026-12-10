# Pace & Reset API

ASP.NET Core Web API (.NET 10, controllers) using Dapper + MySqlConnector.

## Prerequisites
- .NET 10 SDK (`dotnet --version` → `10.0.x`).
- A MySQL database `pace_and_reset` (see `../database/`).

## Configure the connection string (keep it out of Git)

Use user-secrets (preferred for local dev):

```bash
cd api
dotnet user-secrets init
dotnet user-secrets set "ConnectionStrings:MySql" \
  "Server=127.0.0.1;Port=3306;Database=pace_and_reset;User ID=<user>;Password=<password>;"
```

Or an environment variable:

```bash
export ConnectionStrings__MySql="Server=127.0.0.1;Port=3306;Database=pace_and_reset;User ID=<user>;Password=<password>;"
```

For the **Docker fallback** DB the port is `3307` and the user is `pace_app`
(see `../database/docker-compose.yml`).

## Run

```bash
cd api
dotnet run --launch-profile http
# listens on http://0.0.0.0:5273
```

Binding to `0.0.0.0` lets the Android emulator reach the API at
`http://10.0.2.2:5273/`. On startup the API seeds the demo account if missing.

## Demo accounts (test only)
- `demo@paceandreset.app` / `Demo1234!`  — "Demo Runner" (owns the sample runs + sleep)
- `demo2@paceandreset.app` / `Demo5678!` — "Second User" (used for ownership checks)

Registration is out of scope; the seeder creates both users on startup.

## Endpoints

| Method | Route               | Auth   | Notes |
|--------|---------------------|--------|-------|
| GET    | `/health`           | none   | liveness |
| POST   | `/auth/login`       | none   | `{email,password}` → `{token,expiresAt,user}` |
| POST   | `/auth/logout`      | bearer | revokes current session → 204 |
| GET    | `/activities`       | bearer | caller's activities, newest first. `?type=run` or `?type=sleep` filters |
| GET    | `/activities/{id}`  | bearer | one activity owned by the caller, or 404 |
| POST   | `/activities`       | bearer | `{type,date,distanceKm?,durationMin}` → 201 |
| PUT    | `/activities/{id}`  | bearer | full update → 200, or 404 if not the caller's |
| DELETE | `/activities/{id}`  | bearer | 204, or 404 if not the caller's |

`type` is `"run"` or `"sleep"`. Runs require a positive `distanceKm`; sleep must
omit it (both enforced with a 400 on violation). Every read/update/delete is
scoped to the signed-in user via `WHERE ... AND user_id = @userId`, so another
user's record returns 404.

Auth header: `Authorization: Bearer <token>`. Tokens are opaque 64-hex-char
server-side sessions with a 7-day expiry, revocable via logout (not JWT).

## Quick manual check (curl)

```bash
B=http://localhost:5273
curl -s $B/health
TOKEN=$(curl -s -X POST $B/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"demo@paceandreset.app","password":"Demo1234!"}' \
  | sed -n 's/.*"token":"\([^"]*\)".*/\1/p')
# create a run and a sleep
curl -s -X POST $B/activities -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"type":"run","date":"2025-12-11","distanceKm":5.0,"durationMin":30}'
curl -s -X POST $B/activities -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"type":"sleep","date":"2025-12-11","durationMin":420}'
curl -s "$B/activities?type=sleep" -H "Authorization: Bearer $TOKEN"
```

## Layout
```
api/
  Program.cs                 service registration, startup seeding (2 demo users)
  Controllers/               HealthController, AuthController, ActivitiesController
  Services/                  AuthService, ActivityService, PasswordHashing,
                             SessionAuthFilter (RequireSession), DemoSeeder
  Data/Db.cs                 opens MySQL connections from the connection string
  Models/                    Entities (Activity row) and Dtos (request/response)
```
