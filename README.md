# Pace & Reset

A running tracker (sleep tracking is on the roadmap). **Milestone 1** delivers
one verified vertical slice: **Sign in → Save Run → MySQL → History**.

- `api/` — ASP.NET Core Web API (.NET 10, controllers, Dapper, MySqlConnector)
- `android/` — native Android app (Kotlin, XML + ViewBinding, Retrofit, RecyclerView)
- `database/` — MySQL schema, optional seed, Docker fallback
- `docs/` — architecture, team guide, presentation

## Start here
1. `docs/ARCHITECTURE.md` — the plan and what Milestone 1 covers.
2. `docs/TEAM_GUIDE.md` — exact setup and run commands, plus the verified flow.
3. `docs/PRESENTATION.md` — slides (Marp-compatible).

## Demo account (test only)
- email `demo@paceandreset.app`
- password `Demo1234!`

Registration is out of scope for Milestone 1; the API seeds this one account.

## Security
Credentials never live in Git. The API reads its connection string from
user-secrets or the `ConnectionStrings__MySql` environment variable; the Docker
fallback reads `database/.env`. Both are git-ignored.
