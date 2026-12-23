# Pace & Reset

A running and sleep tracker.

- **Milestone 1**: Sign in → Save Run → MySQL → History.
- **Milestone 2**: full CRUD for runs and sleep, All/Runs/Sleep filters, delete
  confirmation, and per-user record ownership.
- **Milestone 3**: an Assistant chatbot backed by a local Ollama model
  (`qwen3:1.7b`), with each exchange saved per user. No cloud API or key.
- **Milestone 4**: Graphite Mint UI with three bottom tabs (Overview, History,
  Assistant), a records-driven weekly Overview, a prominent Log activity button,
  and a per-user running goal. Verified baseline tag: `ca-baseline-m3`.

- `api/` — ASP.NET Core Web API (.NET 10, controllers, Dapper, MySqlConnector)
- `android/` — native Android app (Kotlin, XML + ViewBinding, Retrofit, RecyclerView)
- `database/` — MySQL schema, migrations, Docker fallback
- `docs/` — architecture, team guide, presentation

## Milestone 3 needs local Ollama

```bash
ollama pull qwen3:1.7b
ollama serve        # or launch the Ollama app
```

The API's Ollama settings live under the `Ollama` section of
`api/appsettings.json` (base URL, model, timeout).

## Start here

1. `docs/ARCHITECTURE.md` — the plan and what each milestone covers.
2. `docs/TEAM_GUIDE.md` — exact setup/run commands and the verified results.
3. `docs/PRESENTATION.md` — slides (Marp-compatible).

## Demo accounts (test only)

- `demo@paceandreset.app` / `Demo1234!` — owns the sample records
- `demo2@paceandreset.app` / `Demo5678!` — used to verify ownership isolation

In-app registration is out of scope; the API seeds both accounts on startup.

## Security

Credentials never live in Git. The API reads its connection string from
user-secrets or the `ConnectionStrings__MySql` environment variable; the Docker
fallback reads `database/.env`. Both are git-ignored.

## AI Assistant Performance Optimization - 14/Dec/2026 - Syahmul

The Pace & Reset Assistant supports local AI inference using Ollama.

### Implementation Improvements

- Introduced `IChatProvider` to separate AI generation from application business logic. The original intention was to give option whether to run on Ollama or OpenRouter, but that is no longer needed for now.
- Extracted Ollama HTTP communication into `OllamaChatProvider`.
- Preserved the existing JWT-protected chat endpoint and MySQL conversation persistence.
- Added non-thinking mode (`think: false`) to reduce unnecessary reasoning overhead.
- Limited generated output to 200 tokens for concise wellness responses.

### Performance Evaluation

Testing was performed on a Windows ARM64 Snapdragon development machine.

| Configuration                     | Observed latency                    |
| --------------------------------- | ----------------------------------- |
| Qwen3 4B, original implementation | Approximately 120 seconds or longer |
| Qwen3 1.7B, before optimization   | Approximately 30 seconds            |
| Qwen3 1.7B, non-thinking mode     | 7s, 4s, 2s                          |

The optimized configuration averaged **4.33 seconds** across three requests.

Results are local development measurements rather than controlled benchmarks.

### Running the Optimized Assistant

Install the smaller model:

```powershell
ollama pull qwen3:1.7b
```

### Compatibility

- Existing Android chat request and response contracts remain unchanged.
- Successful AI exchanges continue to be saved in MySQL.
- Existing Ollama error handling is preserved.
- Python sleep-agent source code remains unchanged.
- OpenRouter integration has not been implemented.

### Future Improvements

- Separate model configuration for the Assistant and sleep agent.
- Add configurable thinking mode and generation limits.
- Benchmark performance under consistent test conditions.
- Consider OpenRouter as an optional hosted inference provider.

## Docker Development

Pace & Reset supports a cross-platform Docker Compose development environment for Linux ARM64 and AMD64.

The setup includes MySQL, ASP.NET Core, FastAPI and optional containerized Ollama.

See the [Docker Development Setup](docs/docker-setup.md) guide for installation, configuration, startup, shutdown and troubleshooting.
