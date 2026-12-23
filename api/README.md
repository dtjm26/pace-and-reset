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

## Configure the JWT signing key (keep it out of Git) — Milestone 5

Login issues a signed, short-lived JWT. The signing key must come from
user-secrets or an environment variable; never commit it. Issuer/audience/expiry
are non-secret and live in `appsettings.json` (`Jwt` section).

```bash
cd api
# generate a strong local-dev key and store it in user-secrets
dotnet user-secrets set "Jwt:SigningKey" "$(openssl rand -base64 48)"
```

Or an environment variable (note the double underscore):

```bash
export Jwt__SigningKey="<a long random secret>"
# optional overrides:
export Jwt__Issuer="pace-and-reset"
export Jwt__Audience="pace-and-reset-app"
export Jwt__ExpiryMinutes="60"
```

The API refuses to start if `Jwt:SigningKey` is unset.

## Run

```bash
cd api
dotnet run --launch-profile http
# listens on http://0.0.0.0:5273
```

Binding to `0.0.0.0` lets the Android emulator reach the API at
`http://10.0.2.2:5273/`. On startup the API seeds the demo account if missing.

## Demo accounts (test only)

- `demo@paceandreset.app` / `Demo1234!` — "Demo Runner" (owns the sample runs + sleep)
- `demo2@paceandreset.app` / `Demo5678!` — "Second User" (used for ownership checks)

Registration is out of scope; the seeder creates both users on startup.

## Endpoints

| Method | Route              | Auth   | Notes                                                                                    |
| ------ | ------------------ | ------ | ---------------------------------------------------------------------------------------- |
| GET    | `/health`          | none   | liveness                                                                                 |
| POST   | `/auth/login`      | none   | `{email,password}` → `{token,expiresAt,user}`; `token` is a signed JWT (M5)              |
| POST   | `/auth/logout`     | JWT    | revokes the JWT's session → 204; the same JWT is rejected afterwards                     |
| GET    | `/activities`      | bearer | caller's activities, newest first. `?type=run` or `?type=sleep` filters                  |
| GET    | `/activities/{id}` | bearer | one activity owned by the caller, or 404                                                 |
| POST   | `/activities`      | bearer | `{type,date,distanceKm?,durationMin}` → 201                                              |
| PUT    | `/activities/{id}` | bearer | full update → 200, or 404 if not the caller's                                            |
| DELETE | `/activities/{id}` | bearer | 204, or 404 if not the caller's                                                          |
| POST   | `/chat`            | bearer | `{question}` → `{reply,model}`; 503 `{retryable:true}` if the model is unavailable       |
| GET    | `/goal`            | bearer | `{goalType, raceDate?}` for the caller                                                   |
| PUT    | `/goal`            | bearer | `{goalType, raceDate?}` → updated goal; `raceDate:null` clears it; 400 on bad `goalType` |
| GET    | `/food`            | bearer | caller's entries, newest day first. `?date=` for one day, or `?from=&to=` for an inclusive range |
| GET    | `/food/{id}`       | bearer | one entry owned by the caller, or 404 |
| POST   | `/food`            | bearer | `{date,mealType,foodName,serving?,calories,proteinG?,carbsG?,fatG?}` → 201 |
| PUT    | `/food/{id}`       | bearer | full update → 200, or 404 if not the caller's |
| DELETE | `/food/{id}`       | bearer | 204, or 404 if not the caller's |
| GET    | `/food/summary`    | bearer | `?date=` (required) → day totals plus totals per meal |
| GET    | `/sleep/goal`      | bearer | `{targetMinutes, goalType}` for the caller |
| PUT    | `/sleep/target`    | bearer | `{targetMinutes}` (60 to 1440) → updated goal |
| GET    | `/sleep/records`   | bearer | sleep records for the last 30 days, or `?fromDate=&toDate=` (at most 180 days) |
| POST   | `/sleep/recommendation` | bearer | used by the sleep agent to save its recommendation |
| POST   | `/sleep/analyse`   | bearer | runs the sleep agent; 503 `{retryable:true}` if it is unavailable |

`type` is `"run"` or `"sleep"`. Runs require a positive `distanceKm`; sleep must
omit it (both enforced with a 400 on violation). Every read/update/delete is
scoped to the signed-in user via `WHERE ... AND user_id = @userId`, so another
user's record returns 404.

For food, `mealType` is `breakfast`, `lunch`, `dinner` or `snack`. `foodName` is
1 to 200 characters, `serving` up to 100, `calories` 0 to 10,000, and each macro
0 to 1,000 g. Leave out a macro you don't know: it is stored as `NULL` and counts
as 0 in the totals. Using `date` together with `from` or `to`, or a `from` later
than `to`, returns 400.

Auth header: `Authorization: Bearer <JWT>`. Tokens are **signed JWTs**
(HMAC-SHA256) validated for signature, issuer, audience, and expiry. Each JWT
carries a `sid` claim tied to a server-side session row; logout revokes that
session, so the same JWT is rejected immediately even before it expires.

### Assistant / chat (Milestone 3)

`POST /chat` sends the question to a local Ollama model and, on success, saves
the exchange to `chat_interactions` under the caller. The user's stored wellness
records are **not** attached to the prompt. Ollama settings are backend-configurable
under the `Ollama` section of `appsettings.json` (override with env vars):

```json
"Ollama": { "BaseUrl": "http://localhost:11434", "Model": "qwen3:1.7b", "TimeoutSeconds": 120 }
```

A failed model call (server down, timeout, bad response) returns
`503 { "error": "...", "retryable": true }` and saves nothing. Requires a local
Ollama server with the configured model pulled (`ollama pull qwen3:1.7b`).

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
# log a meal, then see that day's totals
curl -s -X POST $B/food -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"date":"2025-12-11","mealType":"lunch","foodName":"Chicken rice","serving":"1 plate","calories":600}'
curl -s "$B/food/summary?date=2025-12-11" -H "Authorization: Bearer $TOKEN"
# ask the assistant (needs local Ollama running)
curl -s -X POST $B/chat -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"question":"Any tips for better sleep before a morning run?"}'
```

### Optimized Ollama Chat Provider

The Assistant uses the `IChatProvider` abstraction with `OllamaChatProvider` as the active implementation.

The provider sends requests to Ollama's `/api/chat` endpoint using:

- `stream: false` — returns a complete response.
- `think: false` — requests non-thinking mode for supported models.
- `options.num_predict: 500` — limits generated tokens.

These generation settings are currently defined in `OllamaChatProvider.cs`.

The model remains configurable through the `Ollama` section:

```json
{
  "Ollama": {
    "BaseUrl": "http://localhost:11434",
    "Model": "qwen3:1.7b",
    "TimeoutSeconds": 120
  }
}
```

**Important:** `SleepAgentService` also reads `Ollama:Model`. The Python agent's source remains unchanged, but changing the shared model setting can affect sleep analysis.

The existing `/chat` API contract, JWT authentication, successful-exchange persistence, and retryable provider-error behavior are preserved.

## Layout

```
api/
  Program.cs                 service registration, startup seeding (2 demo users),
                             Ollama options + typed HttpClient for ChatService
  Controllers/               HealthController, AuthController, ActivitiesController,
                             ChatController, GoalController
  Services/                  AuthService, ActivityService, PasswordHashing,
                             SessionAuthFilter (RequireSession), DemoSeeder,
                             ChatService, OllamaOptions, GoalService
  Data/Db.cs                 opens MySQL connections from the connection string
  Models/                    Entities (Activity, ChatInteraction) and Dtos
```
