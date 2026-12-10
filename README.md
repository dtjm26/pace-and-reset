# Pace & Reset

A running and sleep tracker.

- **Milestone 1**: Sign in → Save Run → MySQL → History.
- **Milestone 2**: full CRUD for runs and sleep, All/Runs/Sleep filters, delete
  confirmation, and per-user record ownership.

- `api/` — ASP.NET Core Web API (.NET 10, controllers, Dapper, MySqlConnector)
- `android/` — native Android app (Kotlin, XML + ViewBinding, Retrofit, RecyclerView)
- `database/` — MySQL schema, migration, Docker fallback
- `docs/` — architecture, team guide, presentation

## Start here
1. `docs/ARCHITECTURE.md` — the plan and what each milestone covers.
2. `docs/TEAM_GUIDE.md` — exact setup/run commands and the verified results.
3. `docs/PRESENTATION.md` — slides (Marp-compatible).

## Demo accounts (test only)
- `demo@paceandreset.app` / `Demo1234!`  — owns the sample records
- `demo2@paceandreset.app` / `Demo5678!` — used to verify ownership isolation

In-app registration is out of scope; the API seeds both accounts on startup.

## Security
Credentials never live in Git. The API reads its connection string from
user-secrets or the `ConnectionStrings__MySql` environment variable; the Docker
fallback reads `database/.env`. Both are git-ignored.
