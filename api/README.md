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

## Demo account (test only)
- email: `demo@paceandreset.app`
- password: `Demo1234!`

Registration is out of scope for Milestone 1; the seeder creates this one user.

## Endpoints

| Method | Route          | Auth   | Notes |
|--------|----------------|--------|-------|
| GET    | `/health`      | none   | liveness |
| POST   | `/auth/login`  | none   | `{email,password}` → `{token,expiresAt,user}` |
| POST   | `/auth/logout` | bearer | revokes current session → 204 |
| GET    | `/runs`        | bearer | caller's runs, newest first |
| POST   | `/runs`        | bearer | `{date,distanceKm,durationMin}` → 201 created run |

Auth header: `Authorization: Bearer <token>`. Tokens are opaque 64-hex-char
server-side sessions with a 7-day expiry, revocable via logout (not JWT).

## Quick manual check (curl)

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

## Layout
```
api/
  Program.cs                 service registration, startup seeding
  Controllers/               HealthController, AuthController, RunsController
  Services/                  AuthService, RunService, PasswordHashing,
                             SessionAuthFilter (RequireSession), DemoSeeder
  Data/Db.cs                 opens MySQL connections from the connection string
  Models/                    Entities (rows) and Dtos (request/response)
```
