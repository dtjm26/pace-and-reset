# Pace & Reset — Docker Development Setup

## Overview

Pace & Reset supports a Docker Compose development environment for Windows ARM64, Windows x64, macOS Apple Silicon and macOS Intel.

The application consists of separate services:

| Service       | Technology            | Purpose                                     |
| ------------- | --------------------- | ------------------------------------------- |
| `mysql`       | MySQL 8.4             | Persistent application database             |
| `api`         | ASP.NET Core .NET 10  | REST API, authentication and business logic |
| `sleep-agent` | FastAPI / Python 3.15 | AI sleep-analysis agent                     |
| `chroma`      | ChromaDB              | Vector database for RAG                     |
| `rag-init`    | Python                | One-time loading of the RAG PDFs, then exits |
| `ollama`      | Ollama                | Optional containerized LLM inference        |

The Android application runs separately on an emulator or physical device.

## Prerequisites

- Docker Desktop or a compatible Docker Engine with Compose
- Git
- Sufficient memory and disk space for the selected Ollama models
- Native Ollama installed if using hybrid mode

Docker must support Linux containers.

## Initial configuration

1. Clone the repository and check out the intended development branch.
2. Copy `.env.example` to `.env` in the repository root.
3. Configure `MYSQL_ROOT_PASSWORD`, `MYSQL_USER`, `MYSQL_PASSWORD` and `JWT_SIGNING_KEY`.
4. Keep `.env` out of Git.
5. Run `docker compose config --quiet` to validate the configuration.

On first initialization of an empty database volume, the official MySQL image creates the application database and application account using the configured environment variables.

Changing database passwords in `.env` does not automatically update accounts in an existing MySQL volume.

## Hybrid mode — Native Ollama

Start native Ollama and install the chat and embedding models:

```bash
ollama pull qwen3:1.7b
ollama pull nomic-embed-text
```

From the repository root:

```bash
docker compose up -d --build
```

ASP.NET Core and FastAPI connect to native Ollama through `host.docker.internal`.

This mode is recommended when native Ollama provides better hardware acceleration.

## Full-Docker Mode — Automatic Ollama Setup

Full-Docker mode runs MySQL, ASP.NET Core, FastAPI and Ollama together using Docker Compose. No separate Ollama installation is required.

### Start the application

From the repository root:

```bash
docker compose -f compose.yaml -f compose.ollama.yaml up -d --build
```

On the first startup, Docker automatically:

1. Starts the Ollama server.
2. Waits for Ollama to become healthy.
3. Downloads the required `qwen3:1.7b` model.
4. Starts the dependent application services after model provisioning succeeds.

The initial download requires internet access and may take several minutes.

### Verify startup

Check the containers:

```bash
docker compose -f compose.yaml -f compose.ollama.yaml ps -a
```

The expected states are:

| Service      | Expected state    |
| ------------ | ----------------- |
| MySQL        | Running (healthy) |
| ASP.NET Core | Running           |
| FastAPI      | Running           |
| Ollama       | Running (healthy) |
| Ollama Init  | Exited (0)        |
| Chroma       | Running           |
| RAG Init     | Exited (0)        |

**Note:** `ollama-init` is a temporary setup service. Its `Exited (0)` status means model provisioning completed successfully. It is normal for this container to remain visible in Docker Desktop.

### Verify the installed model

```bash
docker compose -f compose.yaml -f compose.ollama.yaml exec ollama ollama list
```

The output should include `qwen3:1.7b`.

The model is stored in a persistent Docker volume and is reused across container restarts. It does not need to be downloaded manually.

### Troubleshooting model initialization

If the AI Assistant cannot connect to Ollama, inspect the initialization logs:

```bash
docker compose -f compose.yaml -f compose.ollama.yaml logs ollama-init
```

Check that the model was downloaded successfully and that the Ollama container is running.

If provisioning fails, resolve the reported error and rerun the Full-Docker startup command.

## Service access

| Service         | Host access                  |
| --------------- | ---------------------------- |
| ASP.NET Core    | `http://127.0.0.1:5273`      |
| MySQL Workbench | `127.0.0.1:3307`             |
| FastAPI         | Internal Docker network only |
| Docker Ollama   | Internal Docker network only |

MySQL Workbench should use Standard TCP/IP with host `127.0.0.1`, port `3307`, and the configured application credentials.

Workbench manages its own saved passwords; it does not automatically read the Compose `.env` file.

## Database initialization and migrations

The database uses a named volume for persistent storage.

Initialization scripts in `/docker-entrypoint-initdb.d/` run only when the MySQL data directory is initially empty.

Existing databases must be migrated separately when new SQL migration files are introduced. If Overview, Food or the Assistant fails with a missing table or column, follow [Updating an existing database](../database/README.md#updating-an-existing-database).

The newest migration is `database/07_food_log.sql`, for the Food Log feature.

Back up the database before applying migrations.

Do not use `docker compose down -v` during normal development because it can remove persistent volumes.

## Useful commands

Start the hybrid stack:

```bash
docker compose up -d
```

Start the full-Docker stack:

```bash
docker compose -f compose.yaml -f compose.ollama.yaml up -d
```

Check status:

```bash
docker compose ps
```

View logs:

```bash
docker compose logs -f
```

Stop the hybrid stack:

```bash
docker compose down
```

Stop the full-Docker stack:

```bash
docker compose -f compose.yaml -f compose.ollama.yaml down
```

When switching between hybrid and full-Docker modes, recreate the API and sleep-agent containers using the intended Compose configuration.

## Cross-platform support

The API Dockerfile uses BuildKit's native build platform and .NET target architecture support to produce Linux ARM64 and AMD64 images.

The FastAPI image uses Python 3.15 and the team's pinned dependencies.

Both architectures have been built successfully. Actual runtime validation on teammates' Windows x64 and macOS machines remains required.

## Android connectivity

Android emulators may use `10.0.2.2:5273` to reach the host API.

Physical Android devices can use ADB reverse to forward port 5273 to the development laptop.

## Troubleshooting

**MySQL access denied:** Check whether shell environment variables override `.env`. Verify credentials against the initialized MySQL account and recreate the affected API container.

**API health works but login fails:** Inspect API startup logs. The health endpoint alone does not prove database connectivity.

**Ollama unavailable:** Verify the model exists in the selected native or Docker Ollama instance.

**Slow inference:** Compare cold and warm inference latency. Performance depends on model size, hardware acceleration and tool-calling behavior.

**AMD64 build crashes under QEMU:** Use the multi-platform .NET Dockerfile that builds using the native SDK architecture.

## Current validation status

- ARM64 Docker stack: verified.
- AMD64 image builds: verified.
- JWT authentication: verified.
- Database persistence: verified.
- FastAPI internal networking: verified.
- Containerized Ollama inference: verified.
- Full-Docker normal chat: response verified; persistence regression pending.
- Full-Docker sleep-analysis regression and latency optimization: tracked separately.
- Windows x64 and macOS teammate runtime validation: pending.
